<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Delete, Plus } from '@element-plus/icons-vue'

import MarkdownText from '@/components/common/MarkdownText.vue'
import PageHeader from '@/components/common/PageHeader.vue'
import {
  createConversation,
  deleteConversation,
  fetchConversations,
  fetchMessages,
  streamMessage,
} from '@/api/ai'
import { errorMessageOf } from '@/api/error'
import type { AiMessageVO, CitationItem, ConversationVO } from '@/api/types'
import { PERMISSIONS } from '@/constants/enums'
import { useAuthStore } from '@/stores/auth'
import { formatDateTime, formatDurationMs } from '@/utils/format'

const CONVERSATION_PAGE_SIZE = 20
const MESSAGE_PAGE_SIZE = 30
/** 距底部小于该值视为“贴近底部”，此时才自动滚动 */
const STICK_THRESHOLD = 80

/** 本地消息状态：服务端消息为 idle，占位消息随流式进展变化 */
type LocalStatus = 'idle' | 'pending' | 'streaming' | 'done' | 'stopped' | 'failed'

/** 消息视图模型：在接口 VO 上补充纯前端的临时状态 */
interface ChatMessage extends AiMessageVO {
  localStatus: LocalStatus
  localCitations: CitationItem[]
  localError: string
  degraded: boolean
}

const EXAMPLES = [
  '公司 VPN 连接失败，应该怎么排查？',
  '申请生产数据库只读权限需要走什么流程？',
  'Outlook 提示邮箱空间不足，如何清理？',
]

const auth = useAuthStore()
const canChat = computed(() => auth.has(PERMISSIONS.aiChat))

/* ============================ 会话列表 ============================ */

const conversations = ref<ConversationVO[]>([])
const convTotal = ref(0)
const convPageNum = ref(1)
const convLoading = ref(false)
const convLoadingMore = ref(false)
const convError = ref('')
const creating = ref(false)
const deletingId = ref<number | null>(null)
const convBodyRef = ref<HTMLElement | null>(null)
const activeId = ref<number | null>(null)

const convHasMore = computed(() => conversations.value.length < convTotal.value)
const activeConversation = computed(
  () => conversations.value.find((item) => item.id === activeId.value) ?? null,
)
const activeTitle = computed(() =>
  activeConversation.value ? conversationTitle(activeConversation.value) : '会话',
)

/** 标题为空时后端会异步生成，前端先用占位文案 */
function conversationTitle(item: ConversationVO): string {
  return (item.title ?? '').trim() || '新会话'
}

function conversationTime(item: ConversationVO): string {
  return formatDateTime(item.lastMessageAt ?? item.createdAt)
}

async function loadConversations(reset = false) {
  if (!reset && (convLoading.value || convLoadingMore.value || !convHasMore.value)) {
    return
  }
  if (reset) {
    convLoading.value = true
  } else {
    convLoadingMore.value = true
  }
  convError.value = ''
  const targetPage = reset ? 1 : convPageNum.value + 1
  try {
    const page = await fetchConversations({ pageNum: targetPage, pageSize: CONVERSATION_PAGE_SIZE })
    if (reset) {
      conversations.value = page.list
      convPageNum.value = 1
    } else {
      const existing = new Set(conversations.value.map((item) => item.id))
      conversations.value = [
        ...conversations.value,
        ...page.list.filter((item) => !existing.has(item.id)),
      ]
      convPageNum.value = targetPage
    }
    convTotal.value = page.total
  } catch (error) {
    if (reset) {
      convError.value = errorMessageOf(error, '会话列表加载失败')
    } else {
      ElMessage.error(errorMessageOf(error, '加载更多会话失败'))
    }
  } finally {
    convLoading.value = false
    convLoadingMore.value = false
  }
}

function onConvScroll() {
  const el = convBodyRef.value
  if (!el) {
    return
  }
  if (el.scrollHeight - el.scrollTop - el.clientHeight > 60) {
    return
  }
  void loadConversations(false)
}

async function createNewConversation(): Promise<number | null> {
  if (!canChat.value) {
    ElMessage.warning('当前账号无 AI 对话权限')
    return null
  }
  if (creating.value) {
    return null
  }
  creating.value = true
  try {
    const created = await createConversation({ mode: 'AUTO' })
    conversations.value = [
      created,
      ...conversations.value.filter((item) => item.id !== created.id),
    ]
    convTotal.value += 1
    cancelActiveStream()
    resetChatState()
    activeId.value = created.id
    return created.id
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '新建会话失败'))
    return null
  } finally {
    creating.value = false
  }
}

/** 发送前确保存在会话：没有选中会话时自动创建一个 */
async function ensureConversation(): Promise<number | null> {
  if (activeId.value !== null) {
    return activeId.value
  }
  return createNewConversation()
}

async function removeConversation(item: ConversationVO) {
  try {
    await ElMessageBox.confirm(
      `删除后会话「${conversationTitle(item)}」及其消息记录将不可恢复，确定继续吗？`,
      '删除会话',
      {
        type: 'warning',
        confirmButtonText: '删除',
        cancelButtonText: '取消',
        confirmButtonClass: 'el-button--danger',
      },
    )
  } catch {
    // 用户取消，保持现状
    return
  }
  const wasActive = activeId.value === item.id
  deletingId.value = item.id
  try {
    await deleteConversation(item.id)
    ElMessage.success('会话已删除')
    if (wasActive) {
      cancelActiveStream()
      resetChatState()
      activeId.value = null
    }
    await loadConversations(true)
    if (wasActive) {
      const next = conversations.value[0]
      if (next) {
        await selectConversation(next)
      }
    }
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '删除会话失败'))
  } finally {
    deletingId.value = null
  }
}

/* ============================ 消息区 ============================ */

const messages = ref<ChatMessage[]>([])
const messageLoading = ref(false)
const messageLoadingMore = ref(false)
const messageHasMore = ref(false)
const messageError = ref('')
const chatBodyRef = ref<HTMLElement | null>(null)
const stickToBottom = ref(true)
let messageSeq = 0
let tempSeq = 0

const streaming = ref(false)
const draft = ref('')
const composing = ref(false)

const canSend = computed(
  () => canChat.value && !streaming.value && draft.value.trim().length > 0,
)

function nextTempId(): number {
  tempSeq += 1
  return -tempSeq
}

function nowText(): string {
  const date = new Date()
  const pad = (value: number) => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} `
    + `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`
}

function toCitation(raw: unknown): CitationItem | null {
  if (!raw || typeof raw !== 'object') {
    return null
  }
  const source = raw as Record<string, unknown>
  if (typeof source.documentId !== 'number' || typeof source.documentTitle !== 'string') {
    return null
  }
  return {
    documentId: source.documentId,
    documentTitle: source.documentTitle,
    chunkIndex: typeof source.chunkIndex === 'number' ? source.chunkIndex : 0,
    score: typeof source.score === 'number' ? source.score : undefined,
  }
}

/** citations 为后端 JSON 列：数组或数组字符串都尝试解析，失败时忽略而不是报错 */
function parseCitations(raw: unknown): CitationItem[] {
  if (!raw) {
    return []
  }
  let value: unknown = raw
  if (typeof raw === 'string') {
    try {
      value = JSON.parse(raw) as unknown
    } catch {
      return []
    }
  }
  if (!Array.isArray(value)) {
    return []
  }
  return value
    .map((item) => toCitation(item))
    .filter((item): item is CitationItem => item !== null)
}

function formatScore(score: number): string {
  return Number.isFinite(score) ? score.toFixed(3) : '—'
}

function toChatMessage(item: AiMessageVO): ChatMessage {
  return {
    ...item,
    role: normalizeRole(item.role),
    localStatus: 'idle',
    localCitations: parseCitations(item.citations),
    localError: '',
    degraded: false,
  }
}

/** 后端 role 序列化为枚举名（USER / ASSISTANT），前端统一按小写分支渲染 */
function normalizeRole(raw: string): 'user' | 'assistant' {
  return String(raw).toLowerCase() === 'user' ? 'user' : 'assistant'
}

function createLocalMessage(role: 'user' | 'assistant', content: string): ChatMessage {
  return {
    id: nextTempId(),
    role,
    content,
    citations: null,
    modelName: null,
    promptTokens: null,
    completionTokens: null,
    latencyMs: null,
    createdAt: nowText(),
    localStatus: role === 'assistant' ? 'pending' : 'idle',
    localCitations: [],
    localError: '',
    degraded: false,
  }
}

/** 返回数组中的响应式引用：流式增量必须改这个代理对象才会触发渲染 */
function appendMessage(message: ChatMessage): ChatMessage {
  messages.value.push(message)
  return messages.value[messages.value.length - 1]
}

function resetChatState() {
  messages.value = []
  messageHasMore.value = false
  messageError.value = ''
  messageLoading.value = false
  messageLoadingMore.value = false
}

async function loadMessages(conversationId: number) {
  const seq = (messageSeq += 1)
  messageLoading.value = true
  messageError.value = ''
  messages.value = []
  messageHasMore.value = false
  try {
    const page = await fetchMessages(conversationId, { pageSize: MESSAGE_PAGE_SIZE })
    if (seq !== messageSeq || activeId.value !== conversationId) {
      return
    }
    messages.value = page.list.map((item) => toChatMessage(item))
    messageHasMore.value = page.hasMore
    stickToBottom.value = true
    scheduleScroll(true)
  } catch (error) {
    if (seq !== messageSeq) {
      return
    }
    messageError.value = errorMessageOf(error, '消息加载失败')
  } finally {
    if (seq === messageSeq) {
      messageLoading.value = false
    }
  }
}

function reloadActiveMessages() {
  if (activeId.value === null) {
    return
  }
  void loadMessages(activeId.value)
}

/** done 事件里只有本次运行的信息，刷新列表时需要合并回持久化消息 */
interface StreamResult {
  assistantMessageId: number | null
  degraded: boolean
  citations: CitationItem[]
}

/** 流式结束后以服务端持久化结果为准，替换本地临时消息 */
async function refreshMessages(conversationId: number, token: number, result: StreamResult) {
  const seq = (messageSeq += 1)
  try {
    const page = await fetchMessages(conversationId, { pageSize: MESSAGE_PAGE_SIZE })
    if (seq !== messageSeq || token !== streamToken || activeId.value !== conversationId) {
      return
    }
    const list = page.list.map((item) => toChatMessage(item))
    // 消息表不存 degraded，只能把本次 done 的标记合并到对应助手消息上
    const target = (result.assistantMessageId === null
      ? undefined
      : list.find((item) => item.id === result.assistantMessageId))
      ?? [...list].reverse().find((item) => item.role === 'assistant')
    if (target) {
      if (result.degraded) {
        target.degraded = true
      }
      if (target.localCitations.length === 0 && result.citations.length > 0) {
        target.localCitations = [...result.citations]
      }
    }
    messages.value = list
    messageHasMore.value = page.hasMore
    messageError.value = ''
    scheduleScroll()
  } catch {
    // 同步失败时保留本地已输出内容，不打断阅读
  }
}

async function selectConversation(item: ConversationVO) {
  if (activeId.value === item.id) {
    return
  }
  cancelActiveStream()
  resetChatState()
  activeId.value = item.id
  stickToBottom.value = true
  await loadMessages(item.id)
}

async function loadEarlier() {
  const el = chatBodyRef.value
  const conversationId = activeId.value
  if (!el || conversationId === null || messageLoadingMore.value || !messageHasMore.value) {
    return
  }
  const earliest = messages.value.find((item) => item.id > 0)
  if (!earliest) {
    return
  }
  const beforeId = earliest.id
  const prevHeight = el.scrollHeight
  const prevTop = el.scrollTop
  messageLoadingMore.value = true
  try {
    const page = await fetchMessages(conversationId, {
      pageSize: MESSAGE_PAGE_SIZE,
      beforeId,
    })
    if (activeId.value !== conversationId) {
      return
    }
    const existing = new Set(messages.value.map((item) => item.id))
    const earlierMessages = page.list
      .map((item) => toChatMessage(item))
      .filter((item) => !existing.has(item.id))
    messages.value = [...earlierMessages, ...messages.value]
    messageHasMore.value = page.hasMore
    await nextTick()
    const target = chatBodyRef.value
    if (target) {
      target.scrollTop = target.scrollHeight - prevHeight + prevTop
    }
    stickToBottom.value = false
  } catch (error) {
    ElMessage.error(errorMessageOf(error, '加载更早消息失败'))
  } finally {
    messageLoadingMore.value = false
  }
}

/* ============================ 滚动策略 ============================ */

function onChatScroll() {
  const el = chatBodyRef.value
  if (!el) {
    return
  }
  stickToBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight <= STICK_THRESHOLD
}

let scrollFrame = 0

/** 合并同一帧内的多次滚动请求；force = 忽略“贴近底部”判断 */
function scheduleScroll(force = false) {
  if (!force && !stickToBottom.value) {
    return
  }
  if (scrollFrame) {
    return
  }
  scrollFrame = window.requestAnimationFrame(() => {
    scrollFrame = 0
    const el = chatBodyRef.value
    if (!el) {
      return
    }
    if (!force && !stickToBottom.value) {
      return
    }
    el.scrollTop = el.scrollHeight
    stickToBottom.value = true
  })
}

/* ============================ 流式问答 ============================ */

let streamController: AbortController | null = null
let streamingMessage: ChatMessage | null = null
let streamToken = 0

function markStopped(message: ChatMessage | null) {
  if (!message) {
    return
  }
  if (message.localStatus === 'pending' || message.localStatus === 'streaming') {
    message.localStatus = 'stopped'
  }
}

/** 停止按钮：中断当前流，保留已输出的内容 */
function stopStreaming() {
  const controller = streamController
  if (!controller) {
    return
  }
  markStopped(streamingMessage)
  controller.abort()
}

/** 切换会话、删除会话、卸载、路由离开：中断并让旧请求的结果失效 */
function cancelActiveStream() {
  streamToken += 1
  if (streamController) {
    streamController.abort()
    streamController = null
  }
  markStopped(streamingMessage)
  streamingMessage = null
  streaming.value = false
}

function onKeydown(event: Event | KeyboardEvent) {
  if (!(event instanceof KeyboardEvent)) {
    return
  }
  if (event.key !== 'Enter' || event.shiftKey || event.isComposing || composing.value) {
    return
  }
  event.preventDefault()
  void handleSend()
}

function fillDraft(text: string) {
  draft.value = text
}

async function handleSend() {
  if (!canChat.value || streaming.value) {
    return
  }
  const content = draft.value.trim()
  if (!content) {
    return
  }
  const conversationId = await ensureConversation()
  if (conversationId === null) {
    return
  }

  draft.value = ''
  appendMessage(createLocalMessage('user', content))
  const assistantMessage = appendMessage(createLocalMessage('assistant', ''))
  const token = (streamToken += 1)
  const controller = new AbortController()
  streamController = controller
  streamingMessage = assistantMessage
  streaming.value = true
  stickToBottom.value = true
  scheduleScroll(true)

  const citations: CitationItem[] = []

  try {
    await streamMessage(
      conversationId,
      { content },
      {
        onMessage(delta) {
          if (token !== streamToken) {
            return
          }
          assistantMessage.content += delta
          assistantMessage.localStatus = 'streaming'
          scheduleScroll()
        },
        onCitation(citation) {
          if (token !== streamToken) {
            return
          }
          citations.push(citation)
          assistantMessage.localCitations = [...citations]
        },
        onDone(done) {
          if (token !== streamToken) {
            return
          }
          if (!assistantMessage.content && done.content) {
            assistantMessage.content = done.content
          }
          if (done.modelName) {
            assistantMessage.modelName = done.modelName
          }
          if (citations.length === 0 && done.citations && done.citations.length > 0) {
            assistantMessage.localCitations = [...done.citations]
          }
          assistantMessage.localStatus = 'done'
          assistantMessage.degraded = done.degraded
          void refreshMessages(conversationId, token, {
            assistantMessageId: done.assistantMessageId,
            degraded: done.degraded,
            citations: citations.length > 0 ? [...citations] : (done.citations ?? []),
          })
          // 会话标题由后端按首条消息生成，顺带刷新列表拿到真实标题与消息数
          void loadConversations(true)
        },
        onError(error) {
          if (token !== streamToken) {
            return
          }
          assistantMessage.localStatus = 'failed'
          assistantMessage.localError = error.message || 'AI 服务暂不可用'
          ElMessage.error(assistantMessage.localError)
        },
      },
      controller.signal,
    )
    if (token === streamToken && controller.signal.aborted) {
      markStopped(assistantMessage)
    }
  } catch (error) {
    if (token !== streamToken) {
      return
    }
    if (controller.signal.aborted) {
      markStopped(assistantMessage)
      return
    }
    // 接口建立前的失败（限流、越权、网络等）由 streamMessage 抛出
    const message = errorMessageOf(error, 'AI 服务暂不可用，请稍后重试')
    assistantMessage.localStatus = 'failed'
    assistantMessage.localError = message
    ElMessage.error(message)
  } finally {
    if (token === streamToken) {
      streaming.value = false
      streamController = null
      streamingMessage = null
    }
    scheduleScroll()
  }
}

/* ============================ 生命周期 ============================ */

onMounted(async () => {
  await loadConversations(true)
  const first = conversations.value[0]
  if (first) {
    await selectConversation(first)
  }
})

onBeforeUnmount(() => {
  cancelActiveStream()
  if (scrollFrame) {
    window.cancelAnimationFrame(scrollFrame)
    scrollFrame = 0
  }
})

onBeforeRouteLeave(() => {
  cancelActiveStream()
})
</script>

<template>
  <PageHeader
    eyebrow="AI ASSISTANT"
    title="AI 助手"
    sub="基于企业知识库的问答与故障排查建议，回答仅供参考。"
  >
    <template #actions>
      <span class="service-note">模型与知识库由服务端配置 · 建议仅供参考</span>
    </template>
  </PageHeader>

  <section class="assistant">
    <aside class="conv-panel">
      <header class="conv-head">
        <div class="conv-head-main">
          <strong>会话</strong>
          <span class="conv-total">共 {{ convTotal }} 个</span>
        </div>
        <el-button
          v-if="canChat"
          type="primary"
          size="small"
          :loading="creating"
          @click="createNewConversation"
        >
          <el-icon><Plus /></el-icon>
          新建
        </el-button>
      </header>

      <div ref="convBodyRef" class="conv-body" @scroll="onConvScroll">
        <el-skeleton v-if="convLoading && conversations.length === 0" :rows="5" animated />

        <div v-else-if="convError" class="conv-error">
          <p>{{ convError }}</p>
          <el-button size="small" @click="loadConversations(true)">重试</el-button>
        </div>

        <p v-else-if="conversations.length === 0" class="conv-empty">
          暂无会话，点击「新建」开始提问
        </p>

        <ul v-else class="conv-list">
          <li
            v-for="item in conversations"
            :key="item.id"
            class="conv-item"
            :class="{ 'is-active': item.id === activeId }"
            role="button"
            tabindex="0"
            @click="selectConversation(item)"
            @keydown.enter="selectConversation(item)"
          >
            <span class="conv-item-main">
              <span class="conv-item-title" :title="conversationTitle(item)">
                {{ conversationTitle(item) }}
              </span>
              <span class="conv-item-meta">
                <span>{{ conversationTime(item) }}</span>
                <span>{{ item.messageCount }} 条</span>
              </span>
            </span>
            <button
              class="conv-delete"
              type="button"
              title="删除会话"
              :disabled="deletingId === item.id"
              @click.stop="removeConversation(item)"
            >
              <el-icon :size="13"><Delete /></el-icon>
            </button>
          </li>
        </ul>

        <div v-if="conversations.length > 0 && convHasMore" class="conv-more">
          <el-button link type="primary" size="small" :loading="convLoadingMore" @click="loadConversations(false)">
            加载更多
          </el-button>
        </div>
      </div>
    </aside>

    <section class="chat-panel">
      <header class="chat-head">
        <div class="chat-head-main">
          <strong>{{ activeId === null ? '未选择会话' : activeTitle }}</strong>
          <span class="chat-head-meta">
            {{ activeId === null ? '选择或新建会话后开始提问' : `已显示 ${messages.length} 条消息` }}
          </span>
        </div>
        <span v-if="streaming" class="chat-streaming">
          <i class="pulse" />
          正在生成…
        </span>
      </header>

      <div ref="chatBodyRef" class="chat-body" @scroll="onChatScroll">
        <el-skeleton
          v-if="messageLoading && messages.length === 0"
          class="chat-skeleton"
          :rows="4"
          animated
        />

        <div v-else-if="messageError && messages.length === 0" class="chat-error">
          <el-alert :title="messageError" type="error" :closable="false" show-icon />
          <el-button size="small" @click="reloadActiveMessages">重试</el-button>
        </div>

        <template v-else>
          <div v-if="messageHasMore" class="chat-more">
            <el-button link type="primary" size="small" :loading="messageLoadingMore" @click="loadEarlier">
              加载更早消息
            </el-button>
          </div>

          <div v-if="messages.length === 0" class="chat-empty">
            <p class="chat-empty-title">
              {{ activeId === null ? '还没有选择会话' : '开始新的对话' }}
            </p>
            <p class="chat-empty-sub">
              我会结合企业知识库给出排查思路与操作建议；我给出的只是建议，不会自动执行任何操作。
            </p>
            <ul class="example-list">
              <li v-for="example in EXAMPLES" :key="example">
                <button type="button" class="example-item" @click="fillDraft(example)">
                  {{ example }}
                </button>
              </li>
            </ul>
            <el-button
              v-if="activeId === null && canChat"
              type="primary"
              :loading="creating"
              @click="createNewConversation"
            >
              新建会话
            </el-button>
          </div>

          <div v-else class="msg-list">
            <article
              v-for="msg in messages"
              :key="msg.id"
              class="msg"
              :class="[`is-${msg.role}`, { 'is-temp': msg.id < 0 }]"
            >
              <span class="msg-avatar">{{ msg.role === 'user' ? '我' : 'AI' }}</span>
              <div class="msg-main">
                <div class="msg-bubble" :class="{ 'is-markdown': msg.role === 'assistant' && msg.content }">
                  <MarkdownText
                    v-if="msg.role === 'assistant' && msg.content"
                    :content="msg.content"
                  />
                  <template v-else-if="msg.content">{{ msg.content }}</template>
                  <span
                    v-else-if="msg.localStatus === 'pending' || msg.localStatus === 'streaming'"
                    class="msg-typing"
                  >
                    思考中…
                  </span>
                  <p v-if="msg.localError" class="msg-error">{{ msg.localError }}</p>
                  <span v-if="msg.localStatus === 'stopped'" class="msg-flag">已停止</span>
                </div>

                <div v-if="msg.role === 'assistant'" class="msg-foot">
                  <span v-if="msg.modelName">{{ msg.modelName }}</span>
                  <span v-if="msg.latencyMs !== null">{{ formatDurationMs(msg.latencyMs) }}</span>
                  <span>{{ formatDateTime(msg.createdAt) }}</span>
                </div>

                <ul
                  v-if="msg.role === 'assistant' && msg.localCitations.length > 0"
                  class="citation-list"
                >
                  <li
                    v-for="(citation, index) in msg.localCitations"
                    :key="`${citation.documentId}-${citation.chunkIndex}-${index}`"
                    class="citation"
                  >
                    <span class="citation-title" :title="citation.documentTitle">
                      {{ citation.documentTitle }}
                    </span>
                    <span class="citation-meta">#{{ citation.chunkIndex }}</span>
                    <span v-if="citation.score !== undefined" class="citation-meta">
                      {{ formatScore(citation.score) }}
                    </span>
                  </li>
                </ul>

                <el-alert
                  v-if="msg.role === 'assistant' && msg.degraded"
                  class="msg-degraded"
                  type="warning"
                  :closable="false"
                  show-icon
                  title="本次回答为降级结果（知识库无命中或模型不可用），建议仅供参考"
                />
              </div>
            </article>
          </div>
        </template>
      </div>

      <footer class="chat-input">
        <el-input
          v-model="draft"
          type="textarea"
          :rows="3"
          resize="none"
          :maxlength="2000"
          show-word-limit
          :disabled="!canChat"
          :placeholder="canChat
            ? '描述你遇到的 IT 问题，Enter 发送，Shift + Enter 换行'
            : '当前账号无 AI 对话权限'"
          @keydown="onKeydown"
          @compositionstart="composing = true"
          @compositionend="composing = false"
        />
        <div class="chat-actions">
          <span class="chat-hint">回答由 AI 生成，仅供参考，请勿输入账号密码等敏感信息。</span>
          <el-button v-if="streaming" @click="stopStreaming">停止</el-button>
          <el-button type="primary" :disabled="!canSend" @click="handleSend">发送</el-button>
        </div>
      </footer>
    </section>
  </section>
</template>

<style scoped>
.service-note {
  color: var(--muted);
  font-size: 11px;
}

.assistant {
  display: grid;
  grid-template-columns: 264px minmax(0, 1fr);
  gap: 16px;
  height: calc(100vh - 252px);
  min-height: 540px;
}

.conv-panel,
.chat-panel {
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.conv-head,
.chat-head {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 12px 14px;
  border-bottom: 1px solid var(--line);
}

.conv-head-main {
  display: flex;
  align-items: baseline;
  gap: 7px;
}

.conv-head-main strong {
  font-size: 12px;
  font-weight: 650;
}

.conv-total {
  color: var(--muted);
  font-size: 10px;
}

.conv-body {
  flex: 1;
  min-height: 0;
  padding: 8px;
  overflow-y: auto;
}

.conv-error {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 14px 8px;
  color: var(--danger);
  font-size: 11px;
  text-align: center;
}

.conv-empty {
  padding: 22px 8px;
  color: var(--muted);
  font-size: 11px;
  text-align: center;
}

.conv-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.conv-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 9px;
  border-radius: 8px;
  cursor: pointer;
  outline: none;
}

.conv-item:hover,
.conv-item:focus-visible {
  background: var(--soft);
}

.conv-item.is-active {
  background: var(--brand-soft);
}

.conv-item-main {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
  flex: 1;
}

.conv-item-title {
  overflow: hidden;
  color: var(--ink);
  font-size: 12px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conv-item.is-active .conv-item-title {
  color: var(--brand-dark);
  font-weight: 600;
}

.conv-item-meta {
  display: flex;
  gap: 8px;
  color: var(--muted);
  font-size: 10px;
}

.conv-delete {
  display: grid;
  flex-shrink: 0;
  place-items: center;
  padding: 3px;
  background: transparent;
  border: 0;
  border-radius: 5px;
  color: var(--muted);
  cursor: pointer;
  opacity: 0;
  transition: opacity 0.15s ease;
}

.conv-item:hover .conv-delete,
.conv-delete:focus-visible {
  opacity: 1;
}

.conv-delete:hover {
  background: var(--danger-soft);
  color: var(--danger);
}

.conv-more {
  padding: 6px 0;
  text-align: center;
}

.chat-head-main {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.chat-head-main strong {
  overflow: hidden;
  font-size: 13px;
  font-weight: 650;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.chat-head-meta {
  color: var(--muted);
  font-size: 10px;
}

.chat-streaming {
  display: inline-flex;
  flex-shrink: 0;
  align-items: center;
  gap: 6px;
  color: var(--brand);
  font-size: 11px;
}

.pulse {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--brand);
  animation: pulse 1.1s ease-in-out infinite;
}

@keyframes pulse {
  0%,
  100% {
    opacity: 0.35;
    transform: scale(0.85);
  }

  50% {
    opacity: 1;
    transform: scale(1);
  }
}

.chat-body {
  flex: 1;
  min-height: 0;
  padding: 16px 18px;
  overflow-y: auto;
}

.chat-skeleton {
  padding: 4px;
}

.chat-error {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 20px 4px;
}

.chat-more {
  margin-bottom: 12px;
  text-align: center;
}

.chat-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  max-width: 560px;
  margin: 0 auto;
  padding: 44px 12px;
  text-align: center;
}

.chat-empty-title {
  font-size: 14px;
  font-weight: 650;
}

.chat-empty-sub {
  color: var(--muted);
  font-size: 11px;
  line-height: 1.7;
}

.example-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
  margin: 6px 0 0;
  padding: 0;
  list-style: none;
}

.example-item {
  width: 100%;
  padding: 9px 12px;
  background: var(--soft);
  border: 1px solid var(--line);
  border-radius: 8px;
  color: var(--ink);
  cursor: pointer;
  font-size: 12px;
  text-align: left;
  transition: border-color 0.15s ease, background 0.15s ease;
}

.example-item:hover {
  background: var(--brand-soft);
  border-color: var(--brand);
}

.msg-list {
  display: flex;
  flex-direction: column;
}

.msg {
  display: flex;
  gap: 10px;
  margin-bottom: 18px;
}

.msg.is-user {
  flex-direction: row-reverse;
}

.msg-avatar {
  display: grid;
  flex: 0 0 28px;
  place-items: center;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: var(--soft);
  color: var(--muted);
  font-size: 11px;
  font-weight: 650;
}

.msg.is-user .msg-avatar {
  background: var(--brand-soft);
  color: var(--brand-dark);
}

.msg-main {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  max-width: min(720px, 82%);
}

.msg.is-user .msg-main {
  align-items: flex-end;
}

.msg-bubble {
  padding: 10px 13px;
  background: var(--soft);
  border-radius: 10px;
  color: var(--ink);
  font-size: 13px;
  line-height: 1.72;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}

/* Markdown 由块级元素承载排版，不能再保留 pre-wrap 的原始换行 */
.msg-bubble.is-markdown {
  white-space: normal;
}

.msg.is-user .msg-bubble {
  background: var(--brand);
  color: #fff;
}

.msg-typing {
  color: var(--muted);
}

.msg-error {
  margin-top: 4px;
  color: var(--danger);
  font-size: 12px;
}

.msg-flag {
  display: inline-block;
  margin-top: 5px;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--panel);
  color: var(--muted);
  font-size: 10px;
}

.msg-foot {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  color: var(--muted);
  font-size: 10px;
}

.citation-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.citation {
  display: inline-flex;
  align-items: baseline;
  gap: 5px;
  max-width: 100%;
  padding: 2px 9px;
  background: var(--brand-soft);
  border-radius: 999px;
  font-size: 10px;
}

.citation-title {
  max-width: 220px;
  overflow: hidden;
  color: var(--brand-dark);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.citation-meta {
  flex-shrink: 0;
  color: var(--muted);
}

.msg-degraded {
  margin-top: 2px;
}

.msg-degraded :deep(.el-alert__title) {
  font-size: 11px;
  line-height: 1.6;
}

.chat-input {
  display: flex;
  flex-shrink: 0;
  flex-direction: column;
  gap: 8px;
  padding: 12px 14px;
  border-top: 1px solid var(--line);
}

.chat-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.chat-hint {
  flex: 1;
  min-width: 0;
  color: var(--muted);
  font-size: 10px;
}

@media (max-width: 1023px) {
  .assistant {
    grid-template-columns: minmax(0, 1fr);
    height: auto;
    min-height: 0;
  }

  .conv-panel {
    height: 210px;
  }

  .chat-panel {
    height: 620px;
  }

  .msg-main {
    max-width: 88%;
  }
}
</style>
