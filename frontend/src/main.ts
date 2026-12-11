import { createApp } from 'vue'
import { createPinia } from 'pinia'
import { ElLoading } from 'element-plus'

// 按需引入：组件及其样式由 unplugin-vue-components 注入到具体页面，
// 这里只保留运行时不会走模板解析的部分：CSS 变量/重置，以及脚本式 API 的样式。
import 'element-plus/theme-chalk/base.css'
import 'element-plus/theme-chalk/el-message.css'
import 'element-plus/theme-chalk/el-message-box.css'
import 'element-plus/theme-chalk/el-loading.css'
import '@/styles/tokens.css'
import '@/styles/main.css'

import App from '@/App.vue'
import router from '@/router'

const app = createApp(App)

// v-loading 是指令而非组件，需显式注册
app.directive('loading', ElLoading.directive)

app.use(createPinia()).use(router).mount('#app')
