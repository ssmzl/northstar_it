<script setup lang="ts">
import { computed } from 'vue'

import { formatJson } from '@/utils/format'

/** JSON 展示块：用于工作流输入输出、引用来源等结构化数据 */
const props = withDefaults(
  defineProps<{
    value: unknown
    emptyText?: string
  }>(),
  {
    emptyText: '—',
  },
)

const isEmpty = computed(
  () => props.value === null || props.value === undefined || props.value === '',
)

const text = computed(() => (isEmpty.value ? '' : formatJson(props.value)))
</script>

<template>
  <pre v-if="!isEmpty" class="json-block">{{ text }}</pre>
  <p v-else class="json-empty">{{ emptyText }}</p>
</template>

<style scoped>
.json-block {
  max-height: 320px;
  margin: 0;
  padding: 12px 14px;
  overflow: auto;
  background: var(--soft);
  border: 1px solid var(--line);
  border-radius: 8px;
  color: var(--ink);
  font-family: 'JetBrains Mono', 'SFMono-Regular', Consolas, 'Liberation Mono', monospace;
  font-size: 11.5px;
  line-height: 1.55;
  white-space: pre-wrap;
  word-break: break-word;
}

.json-empty {
  color: var(--muted);
  font-size: 12px;
}
</style>
