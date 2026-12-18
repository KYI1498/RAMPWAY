<script setup>
import { computed, onMounted, onUnmounted, ref } from 'vue'

// AI 서버와 Spring 서버의 주소는 서로 다를 수 있습니다.
const origin = (import.meta.env.VITE_AI_API_BASE_URL || 'http://127.0.0.1:8001').replace(/\/+$/, '')
const cameraPath = `${origin}/api/cameras/1`
const state = ref(null)
const data = ref({ current: [], results: [] })
const error = ref('')
const busy = ref(false)
const streamKey = ref(0)
let timer
let disposed = false
const ready = computed(() => Boolean(state.value?.camera?.camera_ready))
const recognition = computed(() => state.value?.camera?.recognition || '확인 중')
const running = computed(() => ['모델 준비 중', '판독 중', '종료 중'].includes(recognition.value))
const score = value => typeof value === 'number' ? `${(100 * value).toFixed(2)}%` : '없음'

async function read(path, options) {
  const response = await fetch(cameraPath + path, options)
  if (!response.ok) {
    const body = await response.json().catch(() => ({}))
    throw new Error(typeof body.detail === 'string' ? body.detail : `요청 실패 (${response.status})`)
  }
  return response.json()
}

async function refresh() {
  try {
    const [status, results] = await Promise.all([read('/status'), read('/results')])
    if (disposed) return
    state.value = status
    data.value = results
    error.value = status.camera?.camera_error || status.camera?.error || ''
  } catch (e) {
    if (!disposed) error.value = `AI 서버 연결 확인: ${e.message}`
  }
}

async function command(path) {
  busy.value = true
  try {
    await read(path, { method: 'POST' })
    if (path === '/on') streamKey.value++
    await refresh()
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

onMounted(() => { refresh(); timer = setInterval(refresh, 1500) })
onUnmounted(() => { disposed = true; clearInterval(timer) })
</script>

<template>
  <section class="admin-panel camera-panel">
    <div class="admin-panel-heading"><h2>번호판 인식 연결 시험</h2></div>
    <p>카메라: {{ ready ? '연결됨' : '연결 안 됨' }} · 인식: {{ recognition }}</p>
    <p>시험 화면입니다. 결과는 서버 메모리에만 보관되며 예약 조회나 DB 저장과 연결되지 않습니다.</p>
    <p v-if="error" role="alert" class="camera-error">{{ error }}</p>
    <img v-if="ready" :key="streamKey" :src="`${cameraPath}/stream`" alt="카메라 실시간 영상" class="camera-video" />
    <p v-else>카메라 연결을 누르면 영상을 불러옵니다.</p>
    <div class="camera-actions">
      <button class="admin-action" type="button" :disabled="busy || ready" @click="command('/on')">카메라 연결</button>
      <button class="admin-outline" type="button" :disabled="busy || !ready" @click="command('/off')">연결 종료</button>
      <button class="admin-action" type="button" :disabled="busy || !ready || running" @click="command('/recognition/start')">인식 시작</button>
      <button class="admin-outline" type="button" :disabled="busy || !running" @click="command('/recognition/stop')">인식 중지</button>
    </div>
    <p>연결 종료는 AI 서버의 영상 수신을 멈추며 라즈베리파이 전원은 끄지 않습니다.</p>
    <h3>현재 판독</h3>
    <p v-if="!data.current.length">현재 탐지된 번호판이 없습니다.</p>
    <ul v-else class="plate-list">
      <li v-for="plate in data.current" :key="plate.track_id" class="plate-item">
        <img v-if="plate.crop_available" :src="`${cameraPath}/tracks/${plate.track_id}/crop?v=${plate.crop_version}`" alt="현재 탐지된 번호판 확대 이미지" class="plate-crop" />
        <div><strong>{{ plate.plate || '판독 중' }}</strong><br />탐지 {{ score(plate.detection_confidence) }} · OCR {{ score(plate.confidence) }} · {{ plate.confirmed ? '확정 조건 충족' : '관측 중' }}</div>
      </li>
    </ul>
    <p v-if="data.current.length" class="plate-note">이미지는 현재 탐지된 화면이며, 표시된 번호는 같은 추적에서 판독한 결과입니다.</p>
    <h3>추적 종료 결과</h3>
    <p v-if="!data.results.length">종료된 추적이 없습니다.</p>
    <ul v-else class="camera-results"><li v-for="plate in data.results" :key="plate.track_id">{{ plate.plate || '판독 없음' }} · OCR {{ score(plate.confidence) }} · 재판독 {{ plate.retries }}회 · {{ plate.status === 'confirmed' ? '확정' : '수동 검토' }}</li></ul>
  </section>
</template>

<style scoped>
.camera-panel p { margin: 8px 0; }
.camera-video { display: block; max-width: 100%; max-height: 58vh; background: #111; }
.camera-actions { display: flex; flex-wrap: wrap; gap: 8px; margin: 14px 0; }
.camera-error { color: #c73636; }
.camera-results { max-height: 240px; overflow-y: auto; }
.plate-list { display: flex; flex-wrap: wrap; gap: 12px; list-style: none; margin: 0; padding: 0; }
.plate-item { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; padding: 10px; border: 1px solid #d8e2f0; border-radius: 8px; }
.plate-crop { width: 220px; max-width: 100%; height: 70px; object-fit: contain; background: #f2f5fa; }
.plate-note { color: #52647b; font-size: 0.85rem; }
.camera-panel h3 { margin: 18px 0 8px; }
</style>
