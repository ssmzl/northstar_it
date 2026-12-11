<script setup lang="ts">
import { computed } from 'vue'

import { renderMarkdown } from '@/utils/markdown'

const props = defineProps<{ content: string }>()

/** 流式输出时 content 频繁变化，computed 保证只有内容真正变化才重新解析 */
const html = computed(() => renderMarkdown(props.content))
</script>

<template>
  <!-- 内容已由 markdown-it(html: false) + DOMPurify 白名单清洗，可安全使用 v-html -->
  <div class="markdown-text" v-html="html" />
</template>

<style scoped>
.markdown-text {
  font-size: inherit;
  line-height: inherit;
  overflow-wrap: anywhere;
  white-space: normal;
}

.markdown-text :deep(> :first-child) {
  margin-top: 0;
}

.markdown-text :deep(> :last-child) {
  margin-bottom: 0;
}

.markdown-text :deep(p) {
  margin: 0 0 8px;
}

.markdown-text :deep(h1),
.markdown-text :deep(h2),
.markdown-text :deep(h3),
.markdown-text :deep(h4),
.markdown-text :deep(h5),
.markdown-text :deep(h6) {
  margin: 12px 0 6px;
  font-weight: 650;
  line-height: 1.4;
}

.markdown-text :deep(h1) {
  font-size: 1.35em;
}

.markdown-text :deep(h2) {
  font-size: 1.2em;
}

.markdown-text :deep(h3) {
  font-size: 1.08em;
}

.markdown-text :deep(h4),
.markdown-text :deep(h5),
.markdown-text :deep(h6) {
  font-size: 1em;
}

.markdown-text :deep(strong) {
  font-weight: 650;
}

.markdown-text :deep(del),
.markdown-text :deep(s) {
  color: var(--muted);
}

.markdown-text :deep(ul),
.markdown-text :deep(ol) {
  margin: 0 0 8px;
  padding-left: 20px;
}

.markdown-text :deep(li) {
  margin: 2px 0;
}

.markdown-text :deep(li > p) {
  margin: 0;
}

.markdown-text :deep(blockquote) {
  margin: 0 0 8px;
  padding: 2px 0 2px 10px;
  border-left: 3px solid var(--brand);
  color: var(--muted);
}

.markdown-text :deep(code) {
  padding: 1px 5px;
  border-radius: 4px;
  background: rgba(32, 36, 43, 0.06);
  font-family: 'JetBrains Mono', 'SFMono-Regular', Consolas, 'Liberation Mono', monospace;
  font-size: 0.92em;
  word-break: break-word;
}

.markdown-text :deep(pre) {
  margin: 0 0 8px;
  padding: 10px 12px;
  overflow-x: auto;
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: 8px;
}

.markdown-text :deep(pre code) {
  padding: 0;
  background: transparent;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre;
}

.markdown-text :deep(table) {
  display: block;
  width: 100%;
  margin: 0 0 8px;
  overflow-x: auto;
  border-collapse: collapse;
  font-size: 0.95em;
}

.markdown-text :deep(th),
.markdown-text :deep(td) {
  padding: 4px 8px;
  border: 1px solid var(--line);
  text-align: left;
}

.markdown-text :deep(th) {
  background: var(--panel);
  font-weight: 600;
}

.markdown-text :deep(hr) {
  margin: 10px 0;
  border: 0;
  border-top: 1px solid var(--line);
}

.markdown-text :deep(a) {
  color: var(--brand);
  text-decoration: underline;
  word-break: break-all;
}
</style>
