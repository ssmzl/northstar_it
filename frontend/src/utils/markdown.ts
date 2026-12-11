import DOMPurify from 'dompurify'
import MarkdownIt from 'markdown-it'

/**
 * AI 输出（模型回答、检索片段）属于不可信内容：
 * 1. markdown-it 关闭 html 选项，原始 HTML 一律转义；链接协议默认只放行 http/https/mailto。
 * 2. 渲染结果再交给 DOMPurify 按白名单清洗，双重兜底防 XSS。
 */
const markdown = new MarkdownIt({
  html: false,
  linkify: true,
  breaks: true,
})

/** 外链统一新窗口打开并阻断 opener 引用 */
const defaultLinkOpen =
  markdown.renderer.rules.link_open
  ?? ((tokens, idx, options, _env, self) => self.renderToken(tokens, idx, options))

markdown.renderer.rules.link_open = (tokens, idx, options, env, self) => {
  const token = tokens[idx]
  const href = String(token.attrGet('href') ?? '')
  if (/^https?:\/\//i.test(href)) {
    token.attrSet('target', '_blank')
    token.attrSet('rel', 'noopener noreferrer')
  }
  return defaultLinkOpen(tokens, idx, options, env, self)
}

/** 只保留 markdown 常规排版标签，脚本、表单、样式等一律丢弃 */
const ALLOWED_TAGS = [
  'p', 'br', 'hr',
  'h1', 'h2', 'h3', 'h4', 'h5', 'h6',
  'strong', 'em', 'del', 's',
  'ul', 'ol', 'li',
  'blockquote',
  'code', 'pre',
  'a',
  'table', 'thead', 'tbody', 'tr', 'th', 'td',
]

const ALLOWED_ATTR = ['href', 'title', 'target', 'rel', 'start']

/** 把 Markdown 文本渲染为可安全插入 DOM 的 HTML 片段 */
export function renderMarkdown(source: string): string {
  if (!source) {
    return ''
  }
  const html = markdown.render(source)
  return DOMPurify.sanitize(html, {
    ALLOWED_TAGS,
    ALLOWED_ATTR,
    // 禁止 data:/javascript: 等协议，链接只允许常规跳转协议
    ALLOWED_URI_REGEXP: /^(?:https?|mailto):/i,
  })
}
