import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const proxy = {
    '/api': env.RAMPWAY_API_PROXY_TARGET || 'http://127.0.0.1:8091',
  }

  return {
    plugins: [vue()],
    base: env.VITE_BASE_PATH || '/',
    server: {
      host: '127.0.0.1',
      port: 5174,
      strictPort: true,
      proxy,
    },
    preview: {
      host: '127.0.0.1',
      port: 5174,
      strictPort: true,
      proxy,
    },
  }
})
