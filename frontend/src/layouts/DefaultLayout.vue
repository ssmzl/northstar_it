<script setup lang="ts">
import { computed } from 'vue'
import { useRoute } from 'vue-router'

const route = useRoute()
const currentTitle = computed(() => (route.meta.title as string | undefined) ?? '工作台')
</script>

<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="brand">
        <span class="brand-mark">N</span>
        <div class="brand-text">
          <strong>Northstar IT</strong>
          <small>企业 IT 智能服务台</small>
        </div>
      </div>
      <el-menu :default-active="route.path" router class="nav-menu">
        <el-menu-item index="/">工作台</el-menu-item>
      </el-menu>
    </aside>

    <div class="main">
      <header class="topbar">
        <span class="crumb">Northstar / <b>{{ currentTitle }}</b></span>
      </header>
      <main class="content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<style scoped>
.app-shell {
  display: grid;
  grid-template-columns: 238px minmax(0, 1fr);
  min-height: 100vh;
}

.sidebar {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding: 20px 14px;
  background: #fbfbfa;
  border-right: 1px solid var(--line);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 9px;
}

.brand-mark {
  display: grid;
  place-items: center;
  width: 29px;
  height: 29px;
  border-radius: 8px;
  background: var(--brand-dark);
  color: #fff;
  font-weight: 700;
  font-size: 15px;
}

.brand-text strong {
  display: block;
  font-size: 14px;
  letter-spacing: 0.2px;
}

.brand-text small {
  display: block;
  color: var(--muted);
  font-size: 10px;
}

.nav-menu {
  border-right: 0;
  background: transparent;
}

.main {
  min-width: 0;
}

.topbar {
  display: flex;
  align-items: center;
  height: 58px;
  padding: 0 34px;
  background: var(--panel);
  border-bottom: 1px solid var(--line);
}

.crumb {
  color: var(--muted);
  font-size: 12px;
}

.crumb b {
  color: var(--ink);
}

.content {
  max-width: 1440px;
  margin: 0 auto;
  padding: 30px 36px 50px;
}
</style>
