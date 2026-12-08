<script setup lang="ts">
import { computed, useAttrs } from 'vue'

/** 指标卡：value 为 null 时统一显示 '—'，父组件传入 click 监听时才呈现可点击态 */
defineOptions({ inheritAttrs: false })

const props = withDefaults(
  defineProps<{
    label: string
    value: string | number | null
    hint?: string
    tone?: 'default' | 'brand' | 'warning' | 'danger'
  }>(),
  {
    hint: '',
    tone: 'default',
  },
)

const emit = defineEmits<{ click: [] }>()

const attrs = useAttrs()
const clickable = computed(() => Boolean(attrs.onClick))

const displayValue = computed(() => (props.value === null || props.value === '' ? '—' : props.value))

function handleClick() {
  if (clickable.value) {
    emit('click')
  }
}
</script>

<template>
  <div
    class="metric-card"
    :class="[`tone-${tone}`, { clickable }]"
    @click="handleClick"
  >
    <p class="metric-label">{{ label }}</p>
    <p class="metric-value">{{ displayValue }}</p>
    <p v-if="hint" class="metric-hint">{{ hint }}</p>
  </div>
</template>

<style scoped>
.metric-card {
  padding: 16px 18px;
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  border-top: 2px solid var(--line);
}

.metric-card.clickable {
  cursor: pointer;
  transition: box-shadow 0.16s ease, transform 0.16s ease;
}

.metric-card.clickable:hover {
  box-shadow: 0 6px 18px rgba(26, 34, 42, 0.08);
  transform: translateY(-1px);
}

.tone-brand {
  border-top-color: var(--brand);
}

.tone-warning {
  border-top-color: var(--warning);
}

.tone-danger {
  border-top-color: var(--danger);
}

.metric-label {
  color: var(--muted);
  font-size: 11px;
  letter-spacing: 0.3px;
}

.metric-value {
  margin-top: 6px;
  font-size: 24px;
  font-weight: 650;
  letter-spacing: -0.6px;
  line-height: 1.2;
}

.metric-hint {
  margin-top: 4px;
  color: var(--muted);
  font-size: 11px;
}
</style>
