/**
 * 展示格式化工具：空值统一显示为 '—'，避免页面出现 null / undefined。
 */
const EMPTY_TEXT = '—'

const FILE_SIZE_UNITS = ['B', 'KB', 'MB', 'GB', 'TB']

/** 文件大小：字节 → 可读单位 */
export function formatFileSize(bytes: number | null): string {
  if (bytes === null || Number.isNaN(bytes) || bytes < 0) {
    return EMPTY_TEXT
  }
  if (bytes < 1024) {
    return `${bytes} B`
  }
  let value = bytes
  let unitIndex = 0
  while (value >= 1024 && unitIndex < FILE_SIZE_UNITS.length - 1) {
    value /= 1024
    unitIndex += 1
  }
  return `${value.toFixed(1)} ${FILE_SIZE_UNITS[unitIndex]}`
}

/** 耗时：毫秒 → ms / s / min */
export function formatDurationMs(ms: number | null): string {
  if (ms === null || Number.isNaN(ms) || ms < 0) {
    return EMPTY_TEXT
  }
  if (ms < 1000) {
    return `${Math.round(ms)} ms`
  }
  if (ms < 60000) {
    return `${(ms / 1000).toFixed(1)} s`
  }
  return `${(ms / 60000).toFixed(1)} min`
}

/** 比率：入参为 0-1 的小数，按百分比展示 */
export function formatPercent(rate: number | null, digits = 1): string {
  if (rate === null || Number.isNaN(rate)) {
    return EMPTY_TEXT
  }
  return `${(rate * 100).toFixed(digits)}%`
}

/** JSON 美化：无法序列化时降级为字符串 */
export function formatJson(value: unknown, space = 2): string {
  try {
    const text = JSON.stringify(value, null, space)
    return text === undefined ? String(value) : text
  } catch {
    return String(value)
  }
}

/** 时间：后端已格式化为 'yyyy-MM-dd HH:mm:ss'，空值显示 '—' */
export function formatDateTime(v?: string | null): string {
  if (!v) {
    return EMPTY_TEXT
  }
  return v
}
