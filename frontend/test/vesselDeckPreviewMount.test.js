import test from 'node:test'
import assert from 'node:assert/strict'
import { createSSRApp } from 'vue'
import { renderToString } from '@vue/server-renderer'
import { createPinia } from 'pinia'
import { createServer } from 'vite'
import vue from '@vitejs/plugin-vue'

test('placement preview initializes its scene host with live-mode props', async () => {
  const previousWindow = globalThis.window
  const previousStorage = globalThis.localStorage
  globalThis.window = globalThis
  globalThis.localStorage = { getItem: () => null, setItem() {} }
  const vite = await createServer({
    configFile: false,
    server: { middlewareMode: true },
    appType: 'custom',
    optimizeDeps: { noDiscovery: true, include: [] },
    ssr: { noExternal: ['vuetify'] },
    plugins: [{
      name: 'test-vuetify-icon',
      enforce: 'pre',
      resolveId(id) { if (id === 'vuetify/components') return '\0test-v-icon' },
      load(id) { if (id === '\0test-v-icon') return 'export const VIcon = { render() { return null } }' },
    }, vue()],
  })
  try {
    const { default: preview } = await vite.ssrLoadModule('/src/views/admin/VesselDeckPreview.vue')
    const app = createSSRApp(preview, { vehicles: [], tripId: '621', allowDemo: false })
    app.use(createPinia())
    const html = await renderToString(app)
    assert.match(html, /rw-canvas-host/)
    assert.match(html, /차량 표시/)
  } finally {
    await vite.close()
    if (previousWindow === undefined) delete globalThis.window
    else globalThis.window = previousWindow
    if (previousStorage === undefined) delete globalThis.localStorage
    else globalThis.localStorage = previousStorage
  }
})
