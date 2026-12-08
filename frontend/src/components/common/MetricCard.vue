<script setup lang="ts">
import { computed } from 'vue'

/** 指标卡：value 为 null 时统一显示 '—'；clickable 为 true 时响应点击与回车 */
const props = withDefaults(
  defineProps<{
    label: string
    value: string | number | null
    hint?: string
    tone?: 'default' | 'brand' | 'warning' | 'danger'
    clickable?: boolean
  }>(),
  {
    hint: '',
    tone: 'default',
    clickable: false,
  },
)

const emit = defineEmits<{ click: [] }>()

const displayValue = computed(() => (props.value === null || props.value === '' ? '—' : props.value))

function handleClick() {
  if (props.clickable) {
    emit('click')
  }
}
</script>

<template>
  <div
    class="metric-card"
    :class="[`tone-${tone}`, { clickable }]"
    :role="clickable ? 'button' : undefined"
    :tabindex="clickable ? 0 : undefined"
    @click="handleClick"
    @keydown.enter="handleClick"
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
