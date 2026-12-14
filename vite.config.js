import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  base: process.env.VITE_BASE_PATH || '/',
  server: {
    host: '127.0.0.1',
    port: 5174,
    strictPort: true,
    // 개발 화면의 상대 API 요청을 로컬 Spring Boot로 전달한다.
    proxy: {
      '/api': 'http://127.0.0.1:8090',
    },
  },
  preview: {
    host: '127.0.0.1',
    port: 5174,
    strictPort: true,
  },
})
