<script setup>
// 1. 화면 · LivePlatePanel
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import PlateCropThumbnail from '../../components/domain/support/PlateCropThumbnail.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import LivePlateCrop from '../../components/domain/support/LivePlateCrop.vue'
import BoardingRecognitionActions from '../../components/domain/support/BoardingRecognitionActions.vue'
import {
  cameraAction,
  cameraStreamUrl,
  getCameraResults,
  getCameraStatus,
  lookupPlateReservations,
  getPlateLogs,
} from '../../services/adminPlateLogs'

const LIVE_PAGE_SIZE = 5
const RESERVATION_CACHE_TTL_MS = 30_000
const TRANSITIONING_STATES = new Set(['모델 준비 중', '종료 중'])
const CAMERA_ACTIONS = [
  ['카메라 켜기', 'on'],
  ['카메라 끄기', 'off'],
  ['인식 시작', 'recognition/start'],
  ['인식 중지', 'recognition/stop'],
]

const props = defineProps({
  mode: { type: String, default: 'field' },
  voyageStopId: { type: Number, default: null },
  voyageId: { type: Number, default: null },
  portId: { type: Number, default: null },
  entryTools: Boolean,
  operationDate: { type: String, default: '' },
})

const cameraConfig = computed(() => {
  if (props.entryTools) {
    return {
      id: '0',
      recognitionType: 'ENTRY',
      panelTitle: '예약 차량 탐지',
      resultTitle: '예약 차량 인식',
      label: '카메라 0 · 대기장 입구 · ENTRY',
    }
  }
  if (props.mode === 'boarding') {
    return {
      id: '1',
      recognitionType: 'LOADING',
      panelTitle: '승선 카메라',
      resultTitle: '승선 인식',
      label: '카메라 1 · 승선 라인 · LOADING',
    }
  }
  if (props.mode === 'unloading') {
    return {
      id: '2',
      recognitionType: 'UNLOADING',
      panelTitle: '하선 카메라',
      resultTitle: '하선 인식',
      label: '카메라 2 · 하선 라인 · UNLOADING',
    }
  }
  return {
    id: '1',
    recognitionType: undefined,
    panelTitle: '카메라 탐지',
    resultTitle: '최근 AI 인식 결과',
    label: null,
  }
})

const cameraId = ref(cameraConfig.value.id)
const stopId = computed(() => props.voyageStopId)
const recognitionType = computed(() => cameraConfig.value.recognitionType)

// --- 인식 결과 & 페이지네이션 ---
const results = ref([])
const currentResults = ref([])

const logs = ref([]), logPage = ref(0), logTotalPages = ref(0), logTotalElements = ref(0), logsError = ref("")
let logTimer, logController
const livePage = ref(0)

const getResultType = item => item.recognitionType ?? item.recognition_type
// 유형이 없는 AI 응답은 공용 카메라 결과로 표시하고 승하선 확정에는 사용하지 않는다.
const isVisibleForCamera = item =>
  !recognitionType.value || !getResultType(item) || getResultType(item) === recognitionType.value

const liveItems = computed(() => {
  const current = currentResults.value
    .filter(isVisibleForCamera)
    .map(item => ({ ...item, live: true }))
  const history = results.value
    .filter(isVisibleForCamera)
    .map(item => ({ ...item, live: false }))
  // 동일 번호판의 반복 판독은 최신 결과 한 건만 표시한다.
  const seen = new Set()
  return [...current, ...history].filter(item => {
    const plate = normalizePlate(item.plate)
    if (!plate) return true
    if (seen.has(plate)) return false
    seen.add(plate)
    return true
  })
})

const livePages = computed(() => Math.ceil(liveItems.value.length / LIVE_PAGE_SIZE))
const visibleItems = computed(() =>
  liveItems.value.slice(livePage.value * LIVE_PAGE_SIZE, (livePage.value + 1) * LIVE_PAGE_SIZE),
)

watch(livePages, pages => {
  livePage.value = Math.min(livePage.value, Math.max(0, pages - 1))
})

// --- 예약 조회 & 캐시 ---
const reservationStates = ref({})
const reservationCache = new Map()
const normalizePlate = plate => String(plate || '').replace(/[\s-]/g, '').toUpperCase()

const lookupKey = computed(() => {
  const stop = Number(stopId.value) || 0
  const plates = [
    ...new Set(
      visibleItems.value
        .filter(item => (item.live ? item.confirmed : item.status === 'candidate'))
        .map(item => normalizePlate(item.plate))
        .filter(Boolean),
    ),
  ]
  return JSON.stringify([stop, ...plates])
})

watch(
  lookupKey,
  (key, _, onCleanup) => {
    const [stop, ...plates] = JSON.parse(key)
    const controller = new AbortController()
    onCleanup(() => controller.abort())

    reservationStates.value = {}
    if (!stop) return

    for (const plate of plates) {
      const cacheKey = `${stop}:${plate}`
      const cached = reservationCache.get(cacheKey)
      if (cached && Date.now() - cached.at < RESERVATION_CACHE_TTL_MS) {
        reservationStates.value[plate] = { rows: cached.rows }
        continue
      }

      reservationStates.value[plate] = { loading: true }
      lookupPlateReservations(stop, plate, controller.signal, props.entryTools)
        .then(rows => {
          if (controller.signal.aborted) return
          reservationCache.set(cacheKey, { rows, at: Date.now() })
          reservationStates.value[plate] = { rows }
        })
        .catch(() => {
          if (!controller.signal.aborted) {
            reservationStates.value[plate] = { error: true }
          }
        })
    }
  },
  { immediate: true },
)

const getReservationState = item => reservationStates.value[normalizePlate(item.plate)]

// --- 영상 스트림 제어 ---
const cameraStatus = ref(null)
const cameraError = ref('')
const streaming = ref(false)
const streamElement = ref(null)
const streamState = ref('idle')
const streamVersion = ref(0)

const annotatedStream = computed(() => cameraStatus.value?.camera?.recognition === '판독 중')
const recognitionState = computed(() => cameraStatus.value?.camera?.recognition ?? '대기')
const cameraConnected = computed(
  () => streamState.value === 'connected' || Boolean(cameraStatus.value?.camera?.camera_ready),
)

function directCameraUrl(id) {
  const byId = import.meta.env[`VITE_CAMERA_${id}_URL`]
  if (byId) return byId
  if (import.meta.env.VITE_CAMERA_1_URL) return import.meta.env.VITE_CAMERA_1_URL
  const base = (import.meta.env.VITE_CAMERA_API_BASE_URL || '').replace(/\/+$/, '')
  return base ? `${base}/video` : ''
}

const streamUrl = computed(() => {
  const id = cameraId.value.trim()
  if (!streaming.value || !id) return ''
  const base = annotatedStream.value ? cameraStreamUrl(id) : directCameraUrl(id)
  if (!base) return ''
  const separator = base.includes('?') ? '&' : '?'
  return `${base}${separator}connection=${streamVersion.value}`
})

function disconnectStream() {
  streamElement.value?.removeAttribute('src')
  streaming.value = false
  streamState.value = 'idle'
}

function connectStream() {
  if (!cameraId.value.trim()) return
  streamElement.value?.removeAttribute('src')
  streaming.value = true
  streamState.value = 'connecting'
  streamVersion.value++
}

function handleStreamError() {
  if (!streaming.value) return
  if (annotatedStream.value) {
    // AI 영상이 끊기면 원본 카메라 영상으로 자동 전환한다.
    cameraStatus.value = null
    cameraError.value = 'AI 서버 연결이 끊어져 원본 영상으로 전환했습니다.'
    streamVersion.value++
    return
  }
  disconnectStream()
  streamState.value = 'error'
}

// --- 카메라 폴링 & 제어 ---
const busy = ref(false)
let cameraTimer
let cameraController

function resetCameraPolling() {
  cameraController?.abort()
  clearTimeout(cameraTimer)
  cameraController = new AbortController()
  return cameraController.signal
}

async function pollCamera(signal) {
  const requestedId = cameraId.value.trim()
  try {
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
    if (!signal.aborted) {
      const delay = TRANSITIONING_STATES.has(recognitionState.value) ? 250 : 2000
      cameraTimer = setTimeout(() => pollCamera(signal), delay)
    }
  }
}

watch(
  cameraId,
  id => {
    const signal = resetCameraPolling()
    disconnectStream()
    results.value = []
    currentResults.value = []
    livePage.value = 0
    cameraStatus.value = null
    cameraError.value = ''
    if (id.trim()) void pollCamera(signal)
  },
  { immediate: true },
)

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
  const stop = Number(stopId.value)
  if (!Number.isSafeInteger(stop) || stop <= 0) return
  logController = new AbortController()
  void pollLogs(stop, logController.signal)
}, { immediate: true })


async function runCameraAction(path) {
  busy.value = true
  const requestedId = cameraId.value.trim()
  try {
    // AI 서버가 꺼져 있어도 카메라 켜기/끄기 버튼으로 원본 영상은 바로 제어할 수 있게 한다.
    if (path === 'on') connectStream()
    if (path === 'off') disconnectStream()

    const body = path === 'recognition/start' && props.portId && props.voyageId && props.voyageStopId
      ? {
          port_id: Number(props.portId),
          voyage_id: Number(props.voyageId),
          voyage_stop_id: Number(props.voyageStopId),
        }
      : undefined
    const status = await cameraAction(requestedId, path, body)
    if (cameraId.value.trim() !== requestedId) return

    // 명령 이전 상태를 조회하던 응답이 최신 상태를 덮어쓰지 않게 한다.
    const signal = resetCameraPolling()
    cameraStatus.value = status
    cameraError.value = ''
    void pollCamera(signal)
  } catch (error) {
    if (path === 'on') {
      cameraError.value = error.response?.data?.detail ?? 'AI 서버에 연결되지 않아 원본 영상만 표시 중입니다.'
    } else if (path !== 'off') {
      cameraError.value = error.response?.data?.detail ?? '카메라 요청에 실패했습니다.'
    }
  } finally {
    busy.value = false
  }
}

onBeforeUnmount(() => {
  disconnectStream()
  logController?.abort()
  clearTimeout(logTimer)
  cameraController?.abort()
  clearTimeout(cameraTimer)
})
</script>

<template>
  <div class="admin-primary admin-fill-panel camera-results-layout">
    <section class="admin-panel">
      <h2>{{ cameraConfig.panelTitle }}</h2>
      <p class="camera-connection-label">
        {{ cameraConfig.label ?? `카메라 ${cameraId}` }} · 영상 {{ cameraConnected ? '연결됨' : '연결 대기' }} · 번호판 인식 {{ recognitionState }}
      </p>

      <div class="admin-row-actions">
        <button
          v-for="[label, path] in CAMERA_ACTIONS"
          :key="path"
          class="admin-outline"
          :disabled="busy || !cameraId.trim()"
          @click="runCameraAction(path)"
        >
          {{ label }}
        </button>
      </div>

      <div class="camera-fhd-frame">
        <img
          v-if="streaming"
          :key="streamVersion"
          ref="streamElement"
          :src="streamUrl"
          alt="카메라 영상"
          @load="streamState = 'connected'"
          @error="handleStreamError"
        />
        <p v-else>
          {{ streamState === 'error' ? '영상 연결에 실패했습니다.' : '카메라를 연결하면 영상이 표시됩니다.' }}
        </p>
      </div>

      <div
        v-if="streamState === 'error' || (streaming && !cameraConnected && cameraStatus?.camera?.camera_error)"
        class="admin-row-actions"
      >
        <span role="alert">카메라 주소와 AI 서버 연결을 확인해 주세요.</span>
        <button type="button" class="admin-outline" :disabled="busy" @click="runCameraAction('on')">
          영상 재연결
        </button>
      </div>

      <p v-if="cameraError" role="alert">{{ cameraError }}</p>

      <p v-if="cameraStatus" role="status">
        번호판 인식 상태 {{ cameraStatus.camera?.recognition ?? '확인 중' }} ·
        처리 프레임 {{ cameraStatus.camera?.processed_frames ?? 0 }} ·
        탐지 모델 {{ cameraStatus.models?.detectorLoaded ? '준비됨' : '대기' }} ·
        일반 OCR {{ cameraStatus.models?.ocrLoaded ? '준비됨' : '대기' }}
      </p>
      <p v-if="cameraStatus?.camera?.error || cameraStatus?.camera?.camera_error" role="alert">
        {{ cameraStatus.camera.error || cameraStatus.camera.camera_error }}
      </p>
    </section>

    <section class="admin-panel recognition-panel">
      <h2>{{ cameraConfig.resultTitle }}</h2>
      <p v-if="!liveItems.length">인식 결과가 없습니다.</p>

      <div
        v-for="(item, index) in visibleItems"
        :key="(item.live ? `track-${item.track_id}` : `session-${item.session_id}`) || index"
        class="plate-log-card"
      >
        <LivePlateCrop
          v-if="Number(stopId) && (item.live ? item.crop_available : item.session_id)"
          :stop="stopId"
          :camera="cameraId.trim()"
          :track="item.live ? Number(item.track_id) : undefined"
          :session="item.live ? undefined : item.session_id"
          :version="item.live ? item.crop_version : undefined"
        />
        <div v-else class="plate-crop-thumbnail">
          {{ !Number(stopId) ? '기항지 검색 필요' : '이미지 없음' }}
        </div>

        <div class="plate-log-info">
          <strong>{{ item.plate || '번호 판독 중' }}</strong>
          <span v-if="item.live">현재 판독 중 · {{ item.confirmed ? '확인됨' : '확인 전' }}</span>
          <span v-else>
            {{ item.status === 'candidate' ? '판독 후보' : item.status === 'manual_review' ? '수동 검토' : item.status }} · {{ item.at }}
          </span>
          <span v-if="entryTools && item.status === 'manual_review'">수동 검토가 필요합니다.</span>
          <span v-if="!getResultType(item)">카메라 {{ cameraId }}</span>
          <span v-if="item.confidence != null">OCR 신뢰도 {{ (Number(item.confidence) * 100).toFixed(1) }}%</span>

          <template v-if="getReservationState(item)">
            <span v-if="getReservationState(item).loading">예약 조회 중</span>
            <span v-else-if="getReservationState(item).error">예약 조회 실패</span>
            <span v-else-if="!getReservationState(item).rows.length">
              {{ entryTools ? '예약 미확인 · 현장 등록 대상' : '미예약 차량 · 담당 범위' }}
            </span>
            <span v-else-if="entryTools">
              {{ getReservationState(item).rows.length === 1 ? '예약 차량 일치' : '예약 여러 건 · 수동 검토' }}
            </span>
            <span
              v-for="row in getReservationState(item).rows || []"
              :key="row.reservationVehicleId || row.voyageId"
            >
              {{ row.bookingChannel === 'ONSITE' ? '현장 등록' : '예약' }} {{ row.reservationNumber }} ·
              {{ row.vehicleType }} · {{ row.vesselName }} · {{ row.voyageNumber }} · {{ row.operationDate }} ·
              {{ row.boardingPortName }} → {{ row.alightingPortName }} · {{ row.reservationStatus }}
            </span>
            <RouterLink v-if="entryTools && getReservationState(item).rows?.length === 0"
              class="admin-outline" :to="{ name: 'field-admin', query: { section: 'onsite', stopId, voyageId, plate: item.plate, date: operationDate } }">
              현장 등록하기
            </RouterLink>
          </template>

          <BoardingRecognitionActions
            v-if="entryTools"
            :stop="Number(stopId) || 0"
            recognition-type="ENTRY"
            :session="item.session_id || item.sessionId || ''"
            :plate="item.plate || ''"
          />
        </div>
      </div>

      <PaginationBar
        v-if="livePages > 0"
        :page="livePage"
        :total-pages="livePages"
        :first="livePage === 0"
        :last="livePage >= livePages - 1"
        @change-page="livePage = $event"
      />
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

    </section>
  </div>
</template>

<style scoped src="../../styles/pages/admin/camera.css"></style>
