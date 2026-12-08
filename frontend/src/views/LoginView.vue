<script setup lang="ts">
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const form = reactive({
  username: '',
  password: '',
})

const loading = ref(false)
const errorMessage = ref('')

/** 只接受站内绝对路径，避免开放重定向 */
function resolveRedirect(): string {
  const redirect = route.query.redirect
  if (typeof redirect === 'string' && redirect.startsWith('/') && !redirect.startsWith('//')) {
    return redirect
  }
  return '/'
}

async function submit() {
  if (loading.value) {
    return
  }
  const username = form.username.trim()
  if (!username || !form.password) {
    errorMessage.value = '请输入用户名和密码'
    return
  }
  loading.value = true
  errorMessage.value = ''
  try {
    await auth.login(username, form.password)
    await router.replace(resolveRedirect())
  } catch (error) {
    errorMessage.value = error instanceof Error ? error.message : '登录失败，请稍后重试'
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <section class="brand-side">
      <div class="brand-top">
        <span class="brand-mark">N</span>
        <div>
          <strong>Northstar IT</strong>
          <small>企业 IT 智能服务台</small>
        </div>
      </div>

      <div class="brand-body">
        <p class="brand-eyebrow">IT SERVICE DESK</p>
        <h1>让 IT 服务响应更快、更可追溯</h1>
        <ul class="brand-points">
          <li>工单全流程：报修、权限申请、服务请求统一受理与流转</li>
          <li>知识库与 RAG 问答：检索有出处，回答可核查</li>
          <li>Agent 工作流：分类、诊断与处理建议留痕可审计</li>
        </ul>
      </div>

      <p class="brand-foot">内部系统，仅限授权员工使用</p>
    </section>

    <section class="form-side">
      <div class="login-card">
        <h2>登录</h2>
        <p class="login-sub">使用企业账号登录 Northstar IT 服务台</p>

        <el-alert
          v-if="errorMessage"
          class="login-alert"
          :title="errorMessage"
          type="error"
          :closable="false"
          show-icon
        />

        <form class="login-form" @submit.prevent="submit">
          <label class="field">
            <span class="field-label">用户名</span>
            <el-input
              v-model="form.username"
              size="large"
              placeholder="请输入用户名"
              autocomplete="username"
              :disabled="loading"
            />
          </label>

          <label class="field">
            <span class="field-label">密码</span>
            <el-input
              v-model="form.password"
              type="password"
              size="large"
              show-password
              placeholder="请输入密码"
              autocomplete="current-password"
              :disabled="loading"
            />
          </label>

          <el-button class="submit" type="primary" size="large" native-type="submit" :loading="loading">
            登录
          </el-button>
        </form>

        <p class="login-tip">演示账号见 README</p>
      </div>
    </section>
  </div>
</template>

<style scoped>
.login-page {
  display: grid;
  grid-template-columns: minmax(0, 1.05fr) minmax(0, 1fr);
  min-height: 100vh;
  background: var(--bg);
}

.brand-side {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 44px 52px;
  background: var(--brand-dark);
  color: #fff;
}

.brand-top {
  display: flex;
  align-items: center;
  gap: 11px;
}

.brand-mark {
  display: grid;
  place-items: center;
  width: 32px;
  height: 32px;
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.14);
  color: #fff;
  font-size: 16px;
  font-weight: 700;
}

.brand-top strong {
  display: block;
  font-size: 15px;
  letter-spacing: 0.2px;
}

.brand-top small {
  display: block;
  color: rgba(255, 255, 255, 0.62);
  font-size: 10px;
}

.brand-body {
  max-width: 430px;
}

.brand-eyebrow {
  margin-bottom: 12px;
  color: rgba(255, 255, 255, 0.5);
  font-size: 10px;
  letter-spacing: 1.6px;
}

.brand-body h1 {
  font-size: 28px;
  font-weight: 650;
  letter-spacing: -0.6px;
  line-height: 1.35;
}

.brand-points {
  margin: 22px 0 0;
  padding-left: 18px;
  color: rgba(255, 255, 255, 0.76);
  font-size: 12.5px;
  line-height: 1.9;
}

.brand-foot {
  color: rgba(255, 255, 255, 0.42);
  font-size: 11px;
}

.form-side {
  display: grid;
  place-items: center;
  padding: 40px 24px;
}

.login-card {
  width: 100%;
  max-width: 372px;
  padding: 30px 30px 26px;
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: var(--radius);
  box-shadow: 0 8px 28px rgba(26, 34, 42, 0.06);
}

.login-card h2 {
  font-size: 20px;
  font-weight: 650;
  letter-spacing: -0.3px;
}

.login-sub {
  margin-top: 5px;
  color: var(--muted);
  font-size: 12px;
}

.login-alert {
  margin-top: 16px;
}

.login-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 20px;
}

.field {
  display: block;
}

.field-label {
  display: block;
  margin-bottom: 6px;
  color: var(--muted);
  font-size: 11.5px;
}

.submit {
  width: 100%;
  margin-top: 4px;
}

.login-tip {
  margin-top: 16px;
  color: var(--muted);
  font-size: 11px;
  text-align: center;
}

@media (max-width: 860px) {
  .login-page {
    grid-template-columns: minmax(0, 1fr);
  }

  .brand-side {
    display: none;
  }
}
</style>
