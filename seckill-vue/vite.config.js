import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'

// AI 客服后端快捷映射：与 .env.development 中的 VITE_ROBOT_BACKEND 对应
const ROBOT_TARGETS = {
  'spring-ai': 'http://localhost:8900',
  langchain: 'http://localhost:8901',
}

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const backendKey = (env.VITE_ROBOT_BACKEND || 'spring-ai').trim().toLowerCase()
  const robotTarget = env.VITE_ROBOT_TARGET?.trim() || ROBOT_TARGETS[backendKey] || ROBOT_TARGETS['spring-ai']

  return {
    plugins: [vue()],
    resolve: {
      alias: {
        '@': path.resolve(__dirname, 'src')
      }
    },
    server: {
      port: 3003,
      proxy: {
        '/api': {
          target: 'http://localhost:8025',
          changeOrigin: true,
          rewrite: (p) => p.replace(/^\/api/, '')
        },
        // 智能客服代理：由 .env.development 的 VITE_ROBOT_BACKEND 一键切换 spring-ai(8900) / langchain(8901)
        '/robot': {
          target: robotTarget,
          changeOrigin: true
        }
      }
    }
  }
})