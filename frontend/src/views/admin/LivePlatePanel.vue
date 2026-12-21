<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import PlateCropThumbnail from '../../components/domain/support/PlateCropThumbnail.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import LivePlateCrop from '../../components/domain/support/LivePlateCrop.vue'
import {
  cameraAction, cameraStreamUrl, getCameraResults, getCameraStatus, getPlateCrop, getPlateLogs,
} from '../../services/adminPlateLogs'

const props = defineProps({
  mode: { type: String, default: 'field' },
  voyageStopId: { type: Number, default: null },
})
// 단일 카메라 AI 서버의 기본 ID는 1이며 다중 카메라는 환경변수로 지정한다.
const cameraId = ref(props.mode === 'boarding' ? (import.meta.env.VITE_BOARDING_CAMERA_ID || '1')
  : props.mode === 'unloading' ? (import.meta.env.VITE_UNLOADING_CAMERA_ID || '1') : '1')
const manualStopId = ref('')
const stopId = computed(() => props.voyageStopId ?? manualStopId.value)
const recognitionType = computed(() => props.mode === 'boarding' ? 'LOADING' : props.mode === 'unloading' ? 'UNLOADING' : undefined)
const results = ref([])
const currentResults = ref([])
const cameraStatus = ref(null)
const logs = ref([])
const logPage = ref(0)
const logTotalPages = ref(0)
const logTotalElements = ref(0)
const livePage = ref(0)
const livePageSize = 5
const resultType = item => item.recognitionType ?? item.recognition_type
// 유형이 없는 AI 응답은 공용 카메라 결과로 표시하고 승하선 확정에는 사용하지 않는다.
const visibleForCamera = item => !recognitionType.value || !resultType(item) || resultType(item) === recognitionType.value
const matchingResults = computed(() => results.value.filter(visibleForCamera))


const liveItems = computed(() => [
  ...currentResults.value.filter(visibleForCamera).map(item => ({ ...item, live: true })),
  ...matchingResults.value.map(item => ({ ...item, live: false })),
])
const livePages = computed(() => Math.ceil(liveItems.value.length / livePageSize))
const visibleItems = computed(() => liveItems.value.slice(livePage.value * livePageSize, (livePage.value + 1) * livePageSize))
watch(livePages, pages => { livePage.value = Math.min(livePage.value, Math.max(0, pages - 1)) })
const cameraError = ref('')
const logsError = ref('')
const imageError = ref('')
const streaming = ref(false)
const streamElement = ref(null)
const streamState = ref('idle')
const streamUrl = ref('')
const aiAddress = (import.meta.env.VITE_AI_API_BASE_URL || 'http://localhost:8001').replace(/\/+$/, '')
const cameraConnected = computed(() => Boolean(cameraStatus.value?.camera?.camera_ready))
const recognitionState = computed(() => cameraStatus.value?.camera?.recognition ?? '확인 중')
let streamVersion = 0
function disconnectStream() {
  streamElement.value?.removeAttribute('src')
  streamUrl.value = ''
  streaming.value = false
  streamState.value = 'idle'
}
function connectStream() {
  disconnectStream()
  if (!cameraId.value.trim()) return
  streaming.value = true
  streamState.value = 'connecting'
  streamUrl.value = cameraStreamUrl(cameraId.value.trim()) + '?connection=' + (++streamVersion)
}
function streamFailed() {
  if (!streaming.value) return
  disconnectStream()
  streamState.value = 'error'
}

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
    const requestedId = cameraId.value.trim()
    const [data, status] = await Promise.all([
      getCameraResults(requestedId, signal),
      getCameraStatus(requestedId, signal),
    ])
    if (signal.aborted) return
    if (String(data.cameraId ?? '') !== requestedId || String(status.cameraId ?? '') !== requestedId) {
      results.value = []
      currentResults.value = []
      cameraStatus.value = null
      cameraError.value = '요청한 카메라와 응답 카메라가 일치하지 않습니다.'
      return
    }
    results.value = data.results ?? []
    currentResults.value = data.current ?? []
    cameraStatus.value = status
    cameraError.value = ''
  } catch (error) {
    if (!signal.aborted) {
      cameraStatus.value = null
      cameraError.value = error.response?.data?.detail ?? '카메라 결과를 조회할 수 없습니다.'
    }
  } finally {
    if (!signal.aborted) cameraTimer = setTimeout(() => pollCamera(signal), 2000)
  }
}

watch(cameraId, () => {
  cameraController?.abort()
  clearTimeout(cameraTimer)
  disconnectStream()
  results.value = []
  currentResults.value = []
  livePage.value = 0
  cameraStatus.value = null
  cameraError.value = ''
  cameraController = new AbortController()
  if (cameraId.value.trim()) void pollCamera(cameraController.signal)
}, { immediate: true })

async function pollLogs(stop, signal) {
  try {
    const page = await getPlateLogs(stop, signal, logPage.value, 5, recognitionType.value)
    if (signal.aborted) return
    logs.value = page.content ?? []
    logTotalPages.value = page.totalPages ?? 0
    logTotalElements.value = page.totalElements ?? 0
    logsError.value = ''
  } catch (error) {
    if (!signal.aborted) logsError.value = error.response?.data?.detail ?? '저장된 인식 결과를 조회할 수 없습니다.'
  } finally {
    if (!signal.aborted) logTimer = setTimeout(() => pollLogs(stop, signal), 5000)
  }
}

watch(stopId, () => { logPage.value = 0 })
watch([stopId, logPage, recognitionType], () => {
  logController?.abort()
  clearTimeout(logTimer)
  logs.value = []
  logTotalPages.value = 0
  logTotalElements.value = 0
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
    if (path === 'on') connectStream()
    if (path === 'off') disconnectStream()
    cameraError.value = ''
  } catch (error) {
    if (path === 'on') { disconnectStream(); streamState.value = 'error' }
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
  disconnectStream()
  cameraController?.abort()
  logController?.abort()
  clearTimeout(cameraTimer)
  clearTimeout(logTimer)
  clearImage()
})
</script>

<template>
  <div class="admin-primary admin-fill-panel camera-results-layout">
    <section class="admin-panel">
      <h2>{{ mode === 'boarding' ? '승선 카메라' : mode === 'unloading' ? '하선 카메라' : '카메라 탐지' }}</h2>
      <p class="camera-connection-label">카메라 {{ cameraId }} · 영상 {{ cameraConnected ? '연결됨' : '연결 대기' }} · 번호판 인식 {{ recognitionState }}</p>
      <details class="camera-settings">
        <summary>연결 설정</summary>
        <p>AI API · {{ aiAddress }}</p>
        <div class="camera-settings-fields">
          <label>카메라 ID <input v-model.lazy="cameraId" /></label>
          <label v-if="!voyageStopId && mode === 'field'">운항 기항지 ID <input v-model="manualStopId" type="number" min="1" /></label>
        </div>
      </details>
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
      <div class="camera-fhd-frame">
        <img v-if="streaming" :key="streamVersion" ref="streamElement" :src="streamUrl" alt="카메라 영상" @load="streamState = 'connected'" @error="streamFailed" />
        <p v-else>{{ streamState === 'error' ? '영상 연결에 실패했습니다.' : '카메라를 연결하면 영상이 표시됩니다.' }}</p>
      </div>
      <div v-if="streamState === 'error' || (streaming && !cameraConnected && cameraStatus?.camera?.camera_error)" class="admin-row-actions">
        <span role="alert">카메라 주소와 AI 서버 연결을 확인해 주세요.</span>
        <button type="button" class="admin-outline" :disabled="busy" @click="action('on')">영상 재연결</button>
      </div>
      <p v-if="cameraError" role="alert">{{ cameraError }}</p>
      <p v-if="recognitionType" class="camera-connection-label">같은 카메라 ID를 사용하면 영상과 제어가 공유됩니다. 용도가 없는 결과는 공용 카메라 결과로 표시합니다.</p>
      <p v-if="cameraStatus" role="status">
        번호판 인식 상태 {{ cameraStatus.camera?.recognition ?? '확인 중' }} ·
        처리 프레임 {{ cameraStatus.camera?.processed_frames ?? 0 }} ·
        탐지 모델 {{ cameraStatus.models?.detectorLoaded ? '준비됨' : '대기' }} ·
        일반 OCR {{ cameraStatus.models?.ocrLoaded ? '준비됨' : '대기' }} ·
        재판독 모델 {{ cameraStatus.models?.retryOcrLoaded ? '준비됨' : '필요 시 로딩' }}
      </p>
      <p v-if="cameraStatus?.camera?.error || cameraStatus?.camera?.camera_error" role="alert">
        {{ cameraStatus.camera.error || cameraStatus.camera.camera_error }}
      </p>
    </section>
    <section class="admin-panel">
      <h2>{{ recognitionType ? '용도별 실시간 인식' : '최근 AI 인식 결과' }}</h2>
      <p v-if="!liveItems.length">{{ recognitionType ? '해당 용도로 구분된 실시간 결과가 없습니다. 저장된 인식 결과를 확인해 주세요.' : '인식 결과가 없습니다.' }}</p>
      <div v-for="(item, index) in visibleItems" :key="(item.live ? 'track-' + item.track_id : 'session-' + item.session_id) || index" class="plate-log-card">
        <LivePlateCrop v-if="Number(stopId) && (item.live ? item.crop_available : item.session_id)" :stop="stopId" :camera="cameraId.trim()" :track="item.live ? Number(item.track_id) : undefined" :session="item.live ? undefined : item.session_id" />
        <div v-else class="plate-crop-thumbnail">{{ !Number(stopId) ? '기항지 선택 필요' : '이미지 없음' }}</div>
        <div class="plate-log-info">
          <strong>{{ item.plate || '번호 판독 중' }}</strong>
          <span v-if="item.live">현재 판독 중 · {{ item.confirmed ? '확인됨' : '확인 전' }}</span>
          <span v-else>{{ item.status === 'candidate' ? '판독 후보' : item.status === 'manual_review' ? '수동 검토' : item.status }} · {{ item.at }}</span>
          <span v-if="recognitionType && !resultType(item)">공용 카메라 · 용도 미지정</span>
          <span v-if="item.confidence != null">OCR 신뢰도 {{ (Number(item.confidence) * 100).toFixed(1) }}%</span>
          <span v-if="!item.live">DB {{ item.database?.status === 'NOT_CONFIGURED' ? '미설정' : item.database?.status ?? '—' }}</span>
        </div>
      </div>
      <PaginationBar v-if="livePages > 1" :page="livePage" :total-pages="livePages" :first="livePage === 0" :last="livePage >= livePages - 1" @change-page="livePage = $event" />
    </section>
    <section class="admin-panel">
      <h2>저장된 인식 결과</h2>
      <p v-if="!Number(stopId)">운항 기항지가 선택되면 저장된 결과를 표시합니다.</p>
      <p v-else-if="!logs.length && !logsError">저장된 결과가 없습니다.</p>
      <p v-if="logsError" role="alert">{{ logsError }}</p>
      <div v-for="log in logs" :key="log.id" class="plate-log-card">
        <PlateCropThumbnail v-if="log.hasCrop" :id="Number(log.id)" />
        <div v-else class="plate-crop-thumbnail">이미지 없음</div>
        <div class="plate-log-info">
          <strong>{{ log.correctedPlateNumber || log.plateNumber || '번호 미확인' }}</strong>
          <span>카메라 {{ log.cameraId || '—' }} · {{ log.recognizedAt }}</span>
          <span>{{ log.status }} · 신뢰도 {{ log.ocrConfidence == null ? '—' : (Number(log.ocrConfidence) * 100).toFixed(1) + '%' }}</span>
        </div>
      </div>
      <PaginationBar v-if="logTotalPages > 1" :page="logPage" :total-pages="logTotalPages" :first="logPage === 0" :last="logPage >= logTotalPages - 1" @change-page="logPage = $event" />
      <p v-if="logTotalElements">총 {{ logTotalElements }}건</p>
      <img v-if="imageUrl" :src="imageUrl" alt="저장된 번호판" width="180" />
      <p v-if="imageError" role="alert">{{ imageError }}</p>
    </section>
  </div>
</template>

<style scoped src="../../styles/pages/admin/camera.css"></style>

