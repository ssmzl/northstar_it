<script setup lang="ts">
import zhCn from 'element-plus/es/locale/lang/zh-cn'
</script>

<template>
  <!-- 按需引入后不再有 app.use(ElementPlus, { locale })，用 ConfigProvider 提供中文语言包 -->
  <el-config-provider :locale="zhCn">
    <router-view />
  </el-config-provider>
</template>
