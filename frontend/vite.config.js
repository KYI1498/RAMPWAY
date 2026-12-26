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
    build: {
      rollupOptions: {
        output: {
          // Three.js 코어는 3D 미리보기에서만 필요한 별도 청크로 분리한다.
          manualChunks(id) {
            if (id.includes('/three/build/three.core.js')) return 'three-core'
            if (id.includes('/three/build/three.module.js')) return 'three-renderer'
          },
        },
      },
    },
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
