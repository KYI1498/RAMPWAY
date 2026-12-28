// Edge 또는 Chrome의 화면 크기를 바꿔 공개 화면의 가로 넘침을 점검한다.
import { spawn } from 'node:child_process'
import { mkdtemp, rm, access, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'

const chrome = process.env.CHROME_PATH || 'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe'
await access(chrome)
const profile = await mkdtemp(join(tmpdir(), 'rampway-responsive-'))
const port = 5197
const debugPort = 9237
const base = `http://127.0.0.1:${port}`
const routes = (process.env.AUDIT_ROUTES || [
  '/', '/login', '/login/find-id', '/login/find-password', '/signup',
  '/booking', '/booking/lookup', '/faq', '/inquiries', '/resources', '/notices',
  '/terms', '/privacy', '/privacy/consent', '/privacy/marketing',
  '/voyages/timetable', '/voyages/guide', '/voyages/fares', '/voyages/details',
  '/islands/jawol', '/display', '/display/boarding/641', '/display/port/1',
  '/display/vessel/3', '/voyages/125/tracking', '/my/boarding/1', '/my/boarding/1/deck',
  '/admin', '/admin/field', '/admin/vessel', '/admin/super', '/mypage',
].join(',')).split(',')
const sizes = [[360, 800], [768, 1024], [1366, 768], [1920, 1080]]
const server = spawn(process.execPath, [resolve('node_modules/vite/bin/vite.js'), '--host', '127.0.0.1', '--port', String(port), '--strictPort'], { stdio: 'ignore' })
const browser = spawn(chrome, ['--headless=new', '--no-sandbox', '--disable-gpu', '--no-first-run',
  '--no-default-browser-check', `--remote-debugging-port=${debugPort}`, `--user-data-dir=${profile}`, 'about:blank'], { stdio: 'ignore' })
const delay = ms => new Promise(resolveDelay => setTimeout(resolveDelay, ms))
let socket
try {
  let target
  for (let attempt = 0; attempt < 100; attempt++) {
    try {
      const pages = await (await fetch(`http://127.0.0.1:${debugPort}/json/list`)).json()
      const page = pages.find(item => item.type === 'page')
      if (page && (await fetch(base)).ok) { target = page; break }
    } catch { /* 서버 시작 대기 */ }
    await delay(200)
  }
  if (!target) throw new Error('Chrome 또는 Vite를 시작하지 못했습니다.')
  socket = new WebSocket(target.webSocketDebuggerUrl)
  await new Promise((resolveOpen, reject) => { socket.onopen = resolveOpen; socket.onerror = reject })
  let sequence = 0
  const pending = new Map()
  socket.onmessage = event => {
    const message = JSON.parse(event.data)
    if (!message.id || !pending.has(message.id)) return
    const { resolveCall, reject } = pending.get(message.id)
    pending.delete(message.id)
    if (message.error) reject(new Error(message.error.message))
    else resolveCall(message.result)
  }
  function call(method, params = {}) {
    const id = ++sequence
    return new Promise((resolveCall, reject) => {
      pending.set(id, { resolveCall, reject })
      socket.send(JSON.stringify({ id, method, params }))
    })
  }
  for (const [width, height] of sizes) {
    await call('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: false })
    for (const route of routes) {
      await call('Page.navigate', { url: base + route })
      // 첫 번들 로딩이 끝나기 전에 빈 화면을 측정하지 않는다.
      for (let attempt = 0; attempt < 40; attempt++) {
        await delay(250)
        try {
          const ready = await call('Runtime.evaluate', {
            returnByValue: true,
            expression: `location.origin === '${base}' && !!document.querySelector('#app > *')`,
          })
          if (ready.result.value) break
        } catch { /* 페이지 전환 중에는 다시 확인한다. */ }
      }
      await delay(250)
      const result = await call('Runtime.evaluate', { returnByValue: true, expression: `(() => {
        const root = document.documentElement
        const overflow = [...document.querySelectorAll('body *')].filter(el => {
          const r = el.getBoundingClientRect()
          if (!r.width || !r.height || r.right <= innerWidth + 2 || r.left < -2) return false
          for (let p = el.parentElement; p && p !== document.body; p = p.parentElement) {
            if (['auto', 'scroll', 'hidden', 'clip'].includes(getComputedStyle(p).overflowX)) return false
          }
          return true
        }).slice(0, 5).map(el => el.tagName.toLowerCase() + '.' + [...el.classList].slice(0, 2).join('.'))
        const clipped = [...document.querySelectorAll('header h1, header h2, .header-inner, .admin-header, .page-heading h1')]
          .filter(el => el.clientWidth > 0 && el.scrollWidth > el.clientWidth + 2)
          .map(el => el.tagName.toLowerCase() + '.' + [...el.classList].slice(0, 2).join('.'))
        return { path: location.pathname, width: root.scrollWidth, viewport: innerWidth,
          mounted: !!document.querySelector('#app > *'), overflow, clipped }
      })()` })
      console.log(JSON.stringify({ requested: route, size: width, ...result.result.value }))
      if (process.env.AUDIT_SCREENSHOTS && route === '/') {
        const shot = await call('Page.captureScreenshot', { format: 'png' })
        await writeFile(join(process.env.AUDIT_SCREENSHOTS, `rampway-home-${width}.png`), Buffer.from(shot.data, 'base64'))
      }
    }
  }
} finally {
  socket?.close()
  browser.kill()
  server.kill()
  await delay(1000)
  await rm(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 300 }).catch(() => {})
}
