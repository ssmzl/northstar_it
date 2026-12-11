import { fileURLToPath, URL } from 'node:url'

import vue from '@vitejs/plugin-vue'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'
import Components from 'unplugin-vue-components/vite'
import { defineConfig, loadEnv } from 'vite'

// .env 统一放在仓库根目录，与 Compose / Java / Python 共用同一份端口配置
const envDir = fileURLToPath(new URL('..', import.meta.url))

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, envDir, '')

  return {
    envDir,
    plugins: [
      vue(),
      // Element Plus 按需引入：组件与组件样式注入到使用它的页面组件中，
      // 从而随路由 chunk 一起加载。项目自有组件仍保持显式 import。
      Components({
        dirs: [],
        directives: false,
        dts: 'src/components.d.ts',
        resolvers: [ElementPlusResolver({ importStyle: 'css' })],
      }),
    ],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    server: {
      port: Number(env.FRONTEND_PORT || 5173),
      proxy: {
        // 开发期由 Vite 代理到 Java，避免额外配置 CORS
        '/api': {
          target: env.JAVA_BASE_URL || 'http://localhost:8080',
          changeOrigin: true,
        },
      },
    },
  }
})
