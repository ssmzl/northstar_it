<script setup lang="ts">
import { computed } from 'vue'

import {
  NOTIFICATION_TYPE_OPTIONS,
  PARSE_STATUS_OPTIONS,
  RUN_STATUS_OPTIONS,
  SLA_STATUS_OPTIONS,
  SUGGESTION_TYPE_OPTIONS,
  TICKET_PRIORITY_OPTIONS,
  TICKET_STATUS_OPTIONS,
  TICKET_TYPE_OPTIONS,
  USER_STATUS_OPTIONS,
  WORKFLOW_STATUS_OPTIONS,
  labelOf,
  type Option,
} from '@/constants/enums'

type EnumKind =
  | 'ticketStatus'
  | 'ticketPriority'
  | 'ticketType'
  | 'slaStatus'
  | 'parseStatus'
  | 'runStatus'
  | 'workflowStatus'
  | 'userStatus'
  | 'notificationType'
  | 'suggestionType'

const props = defineProps<{
  kind: EnumKind
  value: string | number | null | undefined
}>()

const DICTIONARIES: Record<EnumKind, Option[]> = {
  ticketStatus: TICKET_STATUS_OPTIONS,
  ticketPriority: TICKET_PRIORITY_OPTIONS,
  ticketType: TICKET_TYPE_OPTIONS,
  slaStatus: SLA_STATUS_OPTIONS,
  parseStatus: PARSE_STATUS_OPTIONS,
  runStatus: RUN_STATUS_OPTIONS,
  workflowStatus: WORKFLOW_STATUS_OPTIONS,
  userStatus: USER_STATUS_OPTIONS,
  notificationType: NOTIFICATION_TYPE_OPTIONS,
  suggestionType: SUGGESTION_TYPE_OPTIONS,
}

const options = computed(() => DICTIONARIES[props.kind])

const isEmpty = computed(
  () => props.value === null || props.value === undefined || props.value === '',
)

/** 命中的字典项；未知值返回 null，按原文展示且不加颜色 */
const matched = computed(() => options.value.find((item) => item.value === props.value) ?? null)

const label = computed(() => labelOf(options.value, props.value))
</script>

<template>
  <el-tag v-if="matched" :type="matched.tagType ?? 'primary'" size="small" disable-transitions>
    {{ label }}
  </el-tag>
  <span v-else-if="isEmpty" class="enum-empty">—</span>
  <span v-else class="enum-plain">{{ label }}</span>
</template>

<style scoped>
.enum-empty {
  color: var(--muted);
}

.enum-plain {
  color: var(--ink);
  font-size: 12px;
}
</style>
