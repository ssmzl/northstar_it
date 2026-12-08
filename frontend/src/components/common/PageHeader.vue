<script setup lang="ts">
/** 页面标题区：与现有页面 .page-head 视觉一致，右侧通过 actions 插槽放操作按钮 */
withDefaults(
  defineProps<{
    eyebrow?: string
    title: string
    sub?: string
  }>(),
  {
    eyebrow: '',
    sub: '',
  },
)
</script>

<template>
  <section class="page-head">
    <div class="page-head-main">
      <p v-if="eyebrow" class="eyebrow">{{ eyebrow }}</p>
      <h1>{{ title }}</h1>
      <p v-if="sub" class="sub">{{ sub }}</p>
    </div>
    <div class="page-head-actions">
      <slot name="actions" />
    </div>
  </section>
</template>

<style scoped>
.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 24px;
}

.page-head-main {
  min-width: 0;
}

.eyebrow {
  margin-bottom: 5px;
  color: #89929b;
  font-size: 10px;
  letter-spacing: 1.2px;
  text-transform: uppercase;
}

.page-head h1 {
  margin-bottom: 6px;
  font-size: 23px;
  font-weight: 650;
  letter-spacing: -0.5px;
}

.sub {
  color: var(--muted);
  font-size: 12px;
}

.page-head-actions {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  gap: 10px;
}
</style>
