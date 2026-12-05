<script setup lang="ts">
import { onMounted, ref } from 'vue'

import { fetchHealth, type HealthData } from '@/api/health'

const loading = ref(false)
const health = ref<HealthData | null>(null)
const errorMessage = ref('')

async function loadHealth() {
  loading.value = true
  errorMessage.value = ''
  try {
    health.value = await fetchHealth()
  } catch (error) {
    health.value = null
    errorMessage.value = error instanceof Error ? error.message : '无法连接后端服务'
  } finally {
    loading.value = false
  }
}

onMounted(loadHealth)
</script>

<template>
  <section class="page-head">
    <div>
      <p class="eyebrow">DASHBOARD</p>
      <h1>工作台</h1>
      <p class="sub">Phase 2 工程骨架：当前只验证前后端联通，业务页面在 Phase 5 实现。</p>
    </div>
    <el-button :loading="loading" @click="loadHealth">重新检测</el-button>
  </section>

  <section class="panel">
    <header class="panel-head">
      <h3>后端健康状态</h3>
      <span>GET /api/v1/health</span>
    </header>
    <div class="panel-body">
      <el-alert
        v-if="errorMessage"
        :title="errorMessage"
        type="error"
        :closable="false"
        show-icon
      />
      <el-descriptions v-else-if="health" :column="3" border>
        <el-descriptions-item label="服务">{{ health.service }}</el-descriptions-item>
        <el-descriptions-item label="状态">
          <el-tag type="success" size="small">{{ health.status }}</el-tag>
        </el-descriptions-item>
        <el-descriptions-item label="服务端时间">{{ health.serverTime }}</el-descriptions-item>
      </el-descriptions>
      <el-skeleton v-else :rows="2" animated />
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

.panel {
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 15px 17px;
  border-bottom: 1px solid var(--line);
}

.panel-head h3 {
  font-size: 12px;
  font-weight: 650;
}

.panel-head span {
  color: var(--muted);
  font-size: 10px;
}

.panel-body {
  padding: 16px 17px;
}
</style>
