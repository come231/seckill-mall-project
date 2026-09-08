import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import path from 'path'
//本地vite开发代理
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, 'src')
    }
  },
  server: {
    port: 3003,
    proxy: {
      //开发环境
      '/api': {
        target: 'http://localhost:8000',
        //正常直接转发到网关地址http://localhost:8000
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, '')
      },
      // 智能客服(独立服务 8900):同源转发,规避 CORS(不加 rewrite,/robot 原样透传)
      '/robot': {
        target: 'http://localhost:8900',
        changeOrigin: true
      }
    }
  }
})
