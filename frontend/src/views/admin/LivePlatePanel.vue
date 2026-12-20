<script setup>
import { onBeforeUnmount, ref, watch } from 'vue'
import {
  cameraAction, cameraStreamUrl, getCameraResults, getPlateCrop, getPlateLogs,
} from '../../services/adminPlateLogs'

const cameraId = ref('1')
const stopId = ref('')
const results = ref([])
const logs = ref([])
const cameraError = ref('')
const logsError = ref('')
const imageError = ref('')
const streaming = ref(false)
const busy = ref(false)
const imageUrl = ref('')
let cameraTimer, logTimer, cameraController, logController, objectUrl
let imageRequest = 0

function clearImage() {
  imageRequest++
  if (objectUrl) URL.revokeObjectURL(objectUrl)
  objectUrl = null
  imageUrl.value = ''
  imageError.value = ''
}

async function pollCamera(signal) {
  try {
    const data = await getCameraResults(cameraId.value.trim(), signal)
    if (signal.aborted) return
    results.value = data.results ?? []
    cameraError.value = ''
  } catch (error) {
    if (!signal.aborted) cameraError.value = error.response?.data?.detail ?? '카메라 결과를 조회할 수 없습니다.'
  } finally {
    if (!signal.aborted) cameraTimer = setTimeout(() => pollCamera(signal), 2000)
  }
}

watch(cameraId, () => {
  cameraController?.abort()
  clearTimeout(cameraTimer)
  streaming.value = false
  results.value = []
  cameraError.value = ''
  cameraController = new AbortController()
  if (cameraId.value.trim()) void pollCamera(cameraController.signal)
}, { immediate: true })

async function pollLogs(stop, signal) {
  try {
    const page = await getPlateLogs(stop, signal)
    if (signal.aborted) return
    logs.value = page.content ?? []
    logsError.value = ''
  } catch (error) {
    if (!signal.aborted) logsError.value = error.response?.data?.detail ?? '저장된 인식 결과를 조회할 수 없습니다.'
  } finally {
    if (!signal.aborted) logTimer = setTimeout(() => pollLogs(stop, signal), 5000)
  }
}

watch(stopId, () => {
  logController?.abort()
  clearTimeout(logTimer)
  logs.value = []
  logsError.value = ''
  clearImage()
  const stop = Number(stopId.value)
  if (!Number.isSafeInteger(stop) || stop <= 0) return
  logController = new AbortController()
  void pollLogs(stop, logController.signal)
}, { immediate: true })

async function action(path) {
  busy.value = true
  try {
    await cameraAction(cameraId.value.trim(), path)
    if (path === 'on') streaming.value = true
    if (path === 'off') streaming.value = false
    cameraError.value = ''
  } catch (error) {
    cameraError.value = error.response?.data?.detail ?? '카메라 요청에 실패했습니다.'
  } finally {
    busy.value = false
  }
}

async function showCrop(id) {
  clearImage()
  const request = imageRequest
  try {
    const blob = await getPlateCrop(id)
    if (request !== imageRequest) return
    objectUrl = URL.createObjectURL(blob)
    imageUrl.value = objectUrl
  } catch {
    if (request === imageRequest) imageError.value = '저장된 번호판 이미지를 불러올 수 없습니다.'
  }
}

onBeforeUnmount(() => {
  cameraController?.abort()
  logController?.abort()
  clearTimeout(cameraTimer)
  clearTimeout(logTimer)
  clearImage()
})
</script>

<template>
  <div class="admin-primary admin-fill-panel">
    <section class="admin-panel">
      <h2>카메라 탐지</h2>
      <div class="admin-row-actions">
        <label>카메라 ID <input v-model="cameraId" /></label>
        <label>기항지 ID <input v-model="stopId" type="number" min="1" /></label>
      </div>
      <div class="admin-row-actions">
        <button
          v-for="[label, path] in [['카메라 켜기', 'on'], ['카메라 끄기', 'off'], ['인식 시작', 'recognition/start'], ['인식 중지', 'recognition/stop']]"
          :key="path"
          class="admin-outline"
          :disabled="busy || !cameraId.trim()"
          @click="action(path)"
        >
          {{ label }}
        </button>
      </div>
      <img
        v-if="streaming"
        :src="cameraStreamUrl(cameraId.trim())"
        alt="카메라 영상"
        style="width: 100%; max-height: 440px; object-fit: contain"
      />
      <p v-if="cameraError" role="alert">{{ cameraError }}</p>
    </section>
    <section class="admin-panel">
      <h2>최근 AI 인식 결과</h2>
      <p v-if="!results.length">인식 결과가 없습니다.</p>
      <div v-for="result in results" :key="result.session_id" class="admin-list-row">
        <strong>{{ result.plate || '번호 미확인' }}</strong>
        <span>{{ result.status }} · {{ result.confidence ?? '-' }} · {{ result.at }}</span>
        <span>DB {{ result.database?.status ?? '-' }}</span>
      </div>
    </section>
    <section class="admin-panel">
      <h2>저장된 인식 결과</h2>
      <p v-if="!Number(stopId)">기항지 ID를 입력해 주세요.</p>
      <p v-else-if="!logs.length && !logsError">저장된 결과가 없습니다.</p>
      <p v-if="logsError" role="alert">{{ logsError }}</p>
      <div v-for="log in logs" :key="log.id" class="admin-list-row">
        <span>{{ log.plateNumber }} · {{ log.cameraId }} · {{ log.recognizedAt }} · {{ log.status }}</span>
        <button v-if="log.hasCrop" class="admin-outline" @click="showCrop(log.id)">번호판 보기</button>
        <span v-else>이미지 없음</span>
      </div>
      <img v-if="imageUrl" :src="imageUrl" alt="저장된 번호판" width="180" />
      <p v-if="imageError" role="alert">{{ imageError }}</p>
    </section>
  </div>
</template>
