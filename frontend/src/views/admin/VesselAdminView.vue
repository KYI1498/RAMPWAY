<script setup>
import BoardingCallPanel from './BoardingCallPanel.vue'
import BoardingCallWorkspace from './BoardingCallWorkspace.vue'
import { createBoardingPoller } from './boardingPoller.js'
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import { computed, defineAsyncComponent, onBeforeUnmount, ref, watch } from 'vue'
import { listBoardingNotifications } from '../../services/boardingCalls'
import { useRoute, useRouter } from 'vue-router'
import { useAdminAuthStore } from '../../stores/adminAuth'
import { VIcon } from 'vuetify/components'
import AdminLayout from './AdminLayout.vue'
import AdminLiveDashboard from './AdminLiveDashboard.vue'
import LivePlatePanel from './LivePlatePanel.vue'
import { resolveSceneDimensions, resolveScenePosition } from './vesselDeckModels.js'
import {
  approvePlacementPlan, createPlacementRevision, getPlacementPlan, validatePlacementPlan,
  getVesselAdminSummary, createVesselPlacementJob, getVesselPlacementJobResult, getVesselPlacementJobStatus,
  getVesselPlacementInput, getVesselPlacementPlanDetail, getVesselPlacementPlans, getVesselPlacementScene,
} from '../../services/adminVesselScene'
import { comparePlacementVehicleInputs } from './placementInputComparison.js'
import { watchPlacementScene, watchPlacementScenePolling } from './placementSceneLoader.js'
import { runExclusiveAction } from './placementActions.js'
import { placementRevisionRows } from './placementRevisionCoordinates.js'
import VesselCapacity from './VesselCapacity.vue'
import { previewVehicles } from './vesselLoadingPreviewData.js'

const VesselDeckPreview = defineAsyncComponent(() => import('./VesselDeckPreview.vue'))
const route = useRoute()
const router = useRouter()
const adminAuth = useAdminAuthStore()

const menu = [
  { id: 'dashboard', label: '선박 대시보드', icon: 'mdi-view-dashboard-outline' },
  { id: 'schedule', label: '운항 관리', icon: 'mdi-ferry' },
  { id: 'boarding', label: '승선 관리', icon: 'mdi-account-outline' },
  { id: 'loading', label: '차량 적재 관리', icon: 'mdi-car-outline' },
  { id: 'camera', label: '하선 관리', icon: 'mdi-cctv' },
]

const boardingAlerts = ref([])
const notifications = computed(() => boardingAlerts.value)

const trips = [
  { id: 'v2', time: '14:20', route: 'RW03 (인천 → 소이작)', ship: '대부고속페리호', approvalStatus: '승인 대기', status: '탑승 중', passengers: 72, passengerCapacity: 180, loaded: 24, waiting: 4, vehicleCapacity: 32 },
  { id: 'v1', time: '08:00', route: 'RW01 (인천 → 자월)', ship: '대부고속페리호', approvalStatus: '승인 완료', status: '운항 완료', passengers: 91, passengerCapacity: 180, loaded: 20, waiting: 0, vehicleCapacity: 32 },
  { id: 'v3', time: '16:30', route: 'RW04 (소이작 → 인천)', ship: '대부고속페리호', approvalStatus: '승인 대기', status: '출항 예정', passengers: 0, passengerCapacity: 180, loaded: 0, waiting: 2, vehicleCapacity: 32 },
]

const passengers = [
  { id: 'RW-20261214-0001', trip: 'v2', name: '김*현', count: 2, status: '탑승 완료', time: '10:02' },
  { id: 'RW-20261214-0002', trip: 'v2', name: '이*진', count: 4, status: '탑승 완료', time: '10:05' },
  { id: 'RW-20261214-0007', trip: 'v2', name: '박*수', count: 2, status: '탑승 대기', time: '—' },
]

const activity = [
  { time: '14:15', text: 'RW03 (인천 → 소이작) · 차량 적재 배치 확인 중' },
  { time: '14:02', text: 'RW03 (인천 → 소이작) · 여객 탑승 시작' },
]

const active = computed(() => menu.find(item => item.id === route.query.section) ?? menu.find(item => item.id === 'loading'))
const isDashboard = computed(() => active.value.id === 'dashboard')
const isLoadingPage = computed(() => active.value.id === 'loading')
const isSchedule = computed(() => active.value.id === 'schedule')
const isCamera = computed(() => active.value.id === 'camera')
const isBoarding = computed(() => active.value.id === 'boarding')

const nextTrip = trips[0]
const tripId = ref(nextTrip.id)
const trip = computed(() => trips.find(item => item.id === tripId.value) ?? nextTrip)
const signedIn = computed(() => adminAuth.hasRole('VESSEL_MANAGER'))
const notificationAccessDenied = ref(false)
const notificationPoller = createBoardingPoller({
  request: listBoardingNotifications,
  interval: 5000,
  onData(data) { if (Array.isArray(data)) boardingAlerts.value = data },
  onDenied() { notificationAccessDenied.value = true; boardingAlerts.value = [] },
})
watch([signedIn, () => adminAuth.memberId], ([authenticated]) => {
  notificationPoller.stop()
  boardingAlerts.value = []
  notificationAccessDenied.value = false
  if (authenticated) notificationPoller.start()
}, { immediate: true })
onBeforeUnmount(() => notificationPoller.stop())
const liveStops = ref([])
const stopId = ref(validId(route.query.stopId))
const placementPlans = ref([])
const selectedPlanId = ref(validId(route.query.planId))
const placementJob = ref(null)
const placementRunCounts = ref(null)
const placementRunError = ref('')
const placementRunNotice = ref('')
const selectedPlanInputComparison = ref(null)
const creatingPlacement = ref(false)
const refreshingScene = ref(false)
const reloadPlanComparison = ref(0)
const liveScene = ref(null)
const loadedSceneStopId = ref(null)
const livePlanDetail = ref(null)
const deckId = ref(null)
const liveError = ref('')
const placementNotice = ref('')
const placementBusy = ref(false)
const placementValidation = ref(null)
const loadingScene = ref(false)
const reloadScene = ref(0)
const deckEditing = ref(false)
const deckMoments = ref(null)
// Keep the local-only preview explicit and shareable across reloads.
const showSampleDeck = computed({
  get: () => route.query.preview === 'sample',
  set: visible => {
    const query = { ...route.query }
    if (visible) query.preview = 'sample'
    else delete query.preview
    void router.replace({ query })
  },
})
// Local-only sample: never mixed into a plan or passed to a save API.
const sampleVehicles = previewVehicles.filter(vehicle => ['V-01', 'V-04', 'V-18'].includes(vehicle.id))
const selectedPlanStopId = ref(stopId.value)
const plansLoadedStopId = ref(null)
const deck = computed(() => liveScene.value?.decks?.find(item => item.id === deckId.value))
const selectedPlanSummary = computed(() => placementPlans.value.find(plan => Number(plan.id) === Number(selectedPlanId.value)))
const dimensions = computed(() => resolveSceneDimensions(liveScene.value?.vessel, deck.value))
const coordinateContractVerified = computed(() => {
  const current = dimensions.value
  if (!current?.stern40) return true
  const boundary = current.layout?.boundary ?? []
  const xs = boundary.map(point => point?.[0])
  const centered = xs.length === 4 && xs.every(Number.isFinite) &&
    Math.min(...xs) === -current.deckWidthMm / 2 && Math.max(...xs) === current.deckWidthMm / 2
  const portOrigin = current.layout?.v74?.profileId === 'STERN_40' &&
    current.layout?.v74?.coordinateContract === 'X_FROM_PORT_6400_Y_FROM_BOW' &&
    xs.length >= 3 && xs.every(Number.isFinite) &&
    Math.min(...xs) === 0 && Math.max(...xs) === current.deckWidthMm
  const zones = current.layout?.height_zones ?? []
  const parking = current.layout?.parking_boundary ?? []
  const casing = current.layout?.obstacles?.find(item => item.id === 'CENTER_CASING')
  const nativeContract = centered && current.deckLengthMm === 50200 && current.deckWidthMm === 12800 &&
    parking.length === 4 && parking[0]?.[0] === -5800 && parking[0]?.[1] === 6600 &&
    parking[2]?.[0] === 5800 && parking[2]?.[1] === 49600 &&
    zones.length === 2 && zones[0]?.z_max_mm === 30120 && zones[1]?.z_min_mm === 30120 &&
    zones[1]?.z_max_mm === 50200 && zones[1]?.max_height_mm === 3000 &&
    casing?.x_min_mm === -800 && casing?.x_max_mm === 800 &&
    casing?.exclusion_zone?.x_min_mm === -1400 && casing?.exclusion_zone?.x_max_mm === 1400
  return portOrigin || nativeContract
})
const liveVehicles = computed(() => {
  const current = dimensions.value
  if (!current || !coordinateContractVerified.value) return []
  return (liveScene.value?.vehicles ?? []).flatMap(vehicle => {
    const position = vehicle.plannedPosition
    if (!position || position.deckId !== deckId.value || position.xMm == null || position.yMm == null) return []
    const x = Number(position.xMm)
    const second = Number(position.yMm)
    if (!Number.isFinite(x) || !Number.isFinite(second)) return []
    const rawRotation = position.rotationDeg ?? position.rotation_deg
    const rotation = rawRotation == null ? 0 : Number(rawRotation)
    if (!Number.isFinite(rotation)) return []
    const measured = Number(vehicle.actualWeightKg ?? vehicle.actual_weight_kg)
    const actualWeightKg = Number.isFinite(measured) && measured > 0 ? measured : null
    const status = vehicle.status ?? vehicle.vehicleStatus ?? null
    if (['UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(status)) return []
    const planPlacement = (livePlanDetail.value?.placements ?? []).find(row =>
      String(row.reservationVehicleId) === String(vehicle.id),
    )
    return [{
      ...vehicle,
      id: String(vehicle.id),
      plate: vehicle.plateNumber,
      type: vehicle.vehicleType,
      actualWeightKg,
      status,
      loadingOrder: planPlacement?.loadingOrder ?? vehicle.loadingOrder ?? null,
      unloadingOrder: planPlacement?.unloadingOrder ?? vehicle.unloadingOrder ?? null,
      locked: status === 'LOADED' || Boolean(planPlacement?.isFixed),
      placement: {
        ...resolveScenePosition(current, x, second),
        // 백엔드 배치 정책은 회전 0도이므로 화면 표시값도 고정한다.
        rotationDeg: 0,
      },
      order: position.loadingOrder == null ? undefined : Number(position.loadingOrder),
    }]
  })
})
// Both placement status and the Three.js preview count the exact same deck-scoped scene rows.
const sceneVehicleCount = computed(() => liveVehicles.value.length)
const selectedPlanCounts = computed(() => {
  const plan = livePlanDetail.value
  if (!plan || String(plan.id) !== String(selectedPlanId.value)) return null
  const input = Array.isArray(plan.inputSnapshot?.vehicles) ? plan.inputSnapshot.vehicles.length : null
  const placed = Array.isArray(plan.placements) ? plan.placements.length : null
  const unplaced = Array.isArray(plan.unplacedVehicles) ? plan.unplacedVehicles.length : null
  return { input, placed, unplaced }
})
const selectedUnplacedVehicles = computed(() => {
  const plan = livePlanDetail.value
  if (!plan || String(plan.id) !== String(selectedPlanId.value) || !Array.isArray(plan.unplacedVehicles)) return []
  return plan.unplacedVehicles
})
const measuredSummary = computed(() => {
  const vehicles = liveVehicles.value
  const measured = vehicles.filter(vehicle => vehicle.actualWeightKg != null)
  return {
    count: sceneVehicleCount.value,
    measuredCount: measured.length,
    unknownCount: vehicles.length - measured.length,
    weightKg: measured.reduce((sum, vehicle) => sum + vehicle.actualWeightKg, 0),
  }
})
const formatDeckNumber = value => Number(value).toLocaleString('ko-KR', { maximumFractionDigits: 2 })

function validId(value) {
  return typeof value === 'string' && /^[1-9]\d*$/.test(value) && Number.isSafeInteger(Number(value)) ? Number(value) : null
}

function showSceneError(error) {
  if (error.response?.status === 401) {
    adminAuth.clearSession()
    void router.replace({ name: 'login', query: { returnTo: route.fullPath } })
  }
  liveError.value = error.response?.data?.detail ?? error.response?.data?.message
    ?? (error.response ? '조회 실패 · HTTP ' + error.response.status : '백엔드에 연결할 수 없습니다.')
}

async function waitForSelectedPlanScene(planId) {
  const deadline = Date.now() + 20000
  while (Date.now() < deadline) {
    if (Number(liveScene.value?.plan?.id) === Number(planId)) return
    await new Promise(resolve => window.setTimeout(resolve, 100))
  }
  throw new Error('배치 결과 화면 재조회가 완료되지 않았습니다.')
}

async function refreshPlacementJobStatus() {
  const id = placementJob.value?.id
  if (!id) return
  try {
    placementJob.value = await getVesselPlacementJobStatus(id)
  } catch (error) {
    placementRunError.value = error.response?.data?.detail ?? error.response?.data?.message
      ?? (error.response ? '작업 상태 조회 실패 · HTTP ' + error.response.status : '백엔드에 연결할 수 없습니다.')
  }
}

function refreshPlacementScene() {
  return runExclusiveAction(refreshingScene, () => sceneLoader.refresh())
}

function runPlacement(forceNew = false) {
  if (!stopId.value) return
  return runExclusiveAction(creatingPlacement, async () => {
    placementRunError.value = ''
    placementRunNotice.value = ''
    placementRunCounts.value = null
    placementJob.value = null
    try {
      const existingResponse = await getVesselPlacementPlans(stopId.value)
      const existingPlans = existingResponse.content ?? []
      const existingDraft = existingPlans.find(plan => plan.status === 'DRAFT')
      if (existingDraft) {
        const [currentInput, savedPlan] = await Promise.all([
          getVesselPlacementInput(stopId.value),
          getVesselPlacementPlanDetail(existingDraft.id),
        ])
        const comparison = comparePlacementVehicleInputs(
          currentInput,
          savedPlan.inputSnapshot,
          savedPlan.executionMode,
        )
        selectedPlanInputComparison.value = comparison
        placementPlans.value = existingPlans
        if (!comparison.available) {
          throw new Error('기존 DRAFT의 저장 입력과 현재 예약 차량 입력을 비교할 수 없어 새 작업을 만들지 않았습니다.')
        }
        if (!comparison.stale && !forceNew) {
          if (savedPlan.jobId) {
            try { placementJob.value = await getVesselPlacementJobStatus(savedPlan.jobId) } catch { /* Keep the DRAFT available if job history expired. */ }
          }
          selectedPlanId.value = existingDraft.id
          if (Number(selectedPlanId.value) === Number(existingDraft.id)) reloadScene.value++
          placementRunNotice.value = '현재 입력과 일치하는 기존 DRAFT를 선택했습니다. 중복 작업은 만들지 않았습니다.'
          await waitForSelectedPlanScene(existingDraft.id)
          placementRunCounts.value = {
            input: comparison.currentEligibleCount,
            placed: savedPlan.placements?.length ?? null,
            unplaced: savedPlan.unplacedVehicles?.length ?? null,
          }
          return
        }
        placementRunNotice.value = forceNew
          ? '기존 DRAFT를 보존하고 현재 입력으로 새 배치 작업을 요청합니다.'
          : '기존 DRAFT의 입력이 현재 예약 차량 입력과 달라 이전 계획으로 표시했습니다. 새 작업을 명시적으로 실행합니다.'
      }

      const created = await createVesselPlacementJob(stopId.value)
      const jobId = created.job?.id
      if (!jobId) throw new Error('배치 작업 응답에 job id가 없습니다.')
      placementJob.value = await getVesselPlacementJobStatus(jobId)
      if (placementJob.value.status !== 'SUCCEEDED') {
        throw new Error('배치 작업 상태: ' + (placementJob.value.status ?? '알 수 없음'))
      }

      const result = await getVesselPlacementJobResult(jobId)
      const draftCandidates = (result.candidates ?? []).filter(plan => plan.status === 'DRAFT')
      if (!draftCandidates.length) throw new Error('완료된 작업에서 DRAFT 배치안을 찾지 못했습니다.')
      const plansResponse = await getVesselPlacementPlans(stopId.value)
      placementPlans.value = plansResponse.content ?? []
      const candidateDetail = draftCandidates[0]
      const preferred = placementPlans.value.find(plan => plan.id === candidateDetail.id)
        ?? candidateDetail
      if (preferred.status !== 'DRAFT') throw new Error('작업 결과가 DRAFT 상태가 아닙니다.')
      const sameSelection = Number(selectedPlanId.value) === Number(preferred.id)
      selectedPlanId.value = preferred.id
      if (sameSelection) reloadScene.value++
      await waitForSelectedPlanScene(preferred.id)
      const inputCount = Array.isArray(placementJob.value.inputSnapshot?.vehicles)
        ? placementJob.value.inputSnapshot.vehicles.length : null
      placementRunCounts.value = {
        input: inputCount,
        placed: candidateDetail.placements?.length ?? null,
        unplaced: candidateDetail.unplacedVehicles?.length ?? null,
      }
    } catch (error) {
      placementRunError.value = error.response?.data?.detail ?? error.response?.data?.message
        ?? error.message ?? (error.response ? '배치 실행 실패 · HTTP ' + error.response.status : '백엔드에 연결할 수 없습니다.')
    }
  })
}

watch([isLoadingPage, signedIn], async ([loading, authenticated], _, onCleanup) => {
  if (!loading || !authenticated) return
  const request = new AbortController()
  onCleanup(() => request.abort())
  liveError.value = ''
  try {
    const summary = await getVesselAdminSummary(request.signal)
    if (request.signal.aborted) return
    liveStops.value = summary.stops ?? []
    if (!liveStops.value.some(item => item.voyageStopId === stopId.value)) {
      stopId.value = liveStops.value[0]?.voyageStopId ?? null
    }
  } catch (error) {
    if (!request.signal.aborted) showSceneError(error)
  }
}, { immediate: true })

const showInitialSceneLoading = computed(() => loadingScene.value && !liveScene.value && !liveError.value)

const sceneLoader = watchPlacementScene({
  isLoadingPage, signedIn, stopId, selectedPlanId, selectedPlanStopId, reloadScene,
  liveScene, livePlanDetail, loadedSceneStopId, loadingScene,
  getScene: getVesselPlacementScene, getPlan: getPlacementPlan,
  onReset() {
    placementValidation.value = null
    placementNotice.value = ''
    liveError.value = ''
  },
  onSuccess(data, sameStopRefresh) {
    liveError.value = ''
    deckId.value = data.decks?.find(item => item.id === deckId.value)?.id ?? data.decks?.[0]?.id ?? null
    if (!sameStopRefresh) selectedId.value = ''
  },
  onError: showSceneError,
})

watch([isLoadingPage, signedIn, stopId], async ([loading, authenticated, id], _, onCleanup) => {
  placementPlans.value = []
  plansLoadedStopId.value = null
  const requested = String(route.query.stopId ?? '') === String(id ?? '') ? validId(route.query.planId) : null
  selectedPlanId.value = requested
  selectedPlanStopId.value = requested ? id : null
  selectedPlanInputComparison.value = null
  placementJob.value = null
  placementRunCounts.value = null
  placementRunError.value = ''
  placementRunNotice.value = ''
  if (!loading || !authenticated || !id) return
  const request = new AbortController()
  onCleanup(() => request.abort())
  try {
    const response = await getVesselPlacementPlans(id, request.signal)
    if (request.signal.aborted) return
    placementPlans.value = response.content ?? []
    const preferred = placementPlans.value.find(plan => Number(plan.id) === requested)
      ?? placementPlans.value.find(plan => plan.status === 'APPROVED') ?? placementPlans.value[0]
    selectedPlanId.value = preferred?.id ?? null
    selectedPlanStopId.value = id
    plansLoadedStopId.value = id
  } catch (error) {
    if (!request.signal.aborted) showSceneError(error)
  }
}, { immediate: true })

watch([isLoadingPage, signedIn, stopId, selectedPlanId, reloadPlanComparison], async ([loading, authenticated, id, planId], _, onCleanup) => {
  selectedPlanInputComparison.value = null
  if (!loading || !authenticated || !id || !planId) return
  const summary = placementPlans.value.find(plan => Number(plan.id) === Number(planId))
  if (summary && summary.status !== 'DRAFT') return
  const request = new AbortController()
  onCleanup(() => request.abort())
  selectedPlanInputComparison.value = { loading: true, available: false }
  try {
    const [currentInput, savedPlan] = await Promise.all([
      getVesselPlacementInput(id, request.signal),
      getVesselPlacementPlanDetail(planId, request.signal),
    ])
    if (request.signal.aborted) return
    selectedPlanInputComparison.value = comparePlacementVehicleInputs(
      currentInput,
      savedPlan.inputSnapshot,
      savedPlan.executionMode,
    )
  } catch (error) {
    if (!request.signal.aborted) {
      selectedPlanInputComparison.value = {
        loading: false,
        available: false,
        reason: error.response ? 'INPUT_COMPARE_HTTP_' + error.response.status : 'INPUT_COMPARE_UNAVAILABLE',
      }
    }
  }
}, { immediate: true })

watch(selectedPlanId, () => {
  if (isLoadingPage.value && signedIn.value && stopId.value) reloadScene.value++
})
watch([stopId, selectedPlanId, plansLoadedStopId], ([stop, plan, loaded]) => {
  if (!isLoadingPage.value || !stop || String(stop) !== String(loaded)) return
  const query = { ...route.query, stopId: String(stop) }
  if (plan) query.planId = String(plan)
  else delete query.planId
  if (String(route.query.stopId ?? '') !== query.stopId || String(route.query.planId ?? '') !== String(query.planId ?? '')) {
    void router.replace({ query })
  }
})
watch(() => [route.query.stopId, route.query.planId], ([stop, plan]) => {
  const id = validId(stop)
  if (id && id !== stopId.value) stopId.value = id
  else if (id && validId(plan) && validId(plan) !== selectedPlanId.value) selectedPlanId.value = validId(plan)
})

watchPlacementScenePolling({ isLoadingPage, signedIn, stopId, deckEditing, loadingScene, reloadScene })

const keyword = ref('')
const appliedKeyword = ref('')
const filter = ref('')
const selectedId = ref('')

const rows = computed(() => {
  const list = passengers.filter(row => row.trip === trip.value.id)
  const term = appliedKeyword.value.trim().toLowerCase()
  return list.filter(row => (!filter.value || row.status === filter.value)
    && [row.id, row.name].some(value => value?.toLowerCase().includes(term)))
})

const metrics = [
  { label: '오늘 운항', value: trips.length + '편', section: 'schedule', icon: 'mdi-ferry', tone: 'blue' },
  { label: '다음 출항', value: nextTrip.time, section: 'schedule', icon: 'mdi-clock-outline', tone: 'blue' },
  { label: '탑승 여객', value: nextTrip.passengers + '명', section: 'boarding', icon: 'mdi-account-group-outline', tone: 'purple' },
  { label: '적재 차량', value: nextTrip.loaded + '대', section: 'loading', icon: 'mdi-car-outline', tone: 'green' },
]

watch([() => active.value.id, () => route.query.trip], ([, id]) => {
  tripId.value = trips.find(item => item.id === id)?.id ?? nextTrip.id
  selectedId.value = ''
}, { immediate: true })

function destination(section, id) {
  return {
    name: 'vessel-admin',
    query: { section, ...(id ? { trip: id } : {}) },
  }
}

function tone(status) {
  if (status.endsWith('완료')) return 'green'
  if (status.endsWith('대기')) return 'amber'
  return 'blue'
}

function selectDeckVehicle(id) {
  selectedId.value = id
}

function placementRows(items) {
  return placementRevisionRows(items, dimensions.value, deckId.value)
}

function placementFailure(error) {
  liveError.value = error.response?.data?.detail ?? error.response?.data?.message
    ?? (error.response ? `배치 요청 실패 · HTTP ${error.response.status}` : error.message || '백엔드에 연결할 수 없습니다.')
}

async function savePlacement(items) {
  if (!stopId.value || !deckId.value || placementBusy.value) return
  placementBusy.value = true
  liveError.value = ''
  placementNotice.value = ''
  try {
    const plan = liveScene.value?.plan
    const rows = placementRows(items)
    if (!plan?.id) {
      throw new Error('저장할 배치 계획이 선택되지 않았습니다.')
    }
    const forkApprovedPlan = plan.status === 'APPROVED'
    if (plan.status !== 'DRAFT' && !forkApprovedPlan) {
      throw new Error(`현재 계획은 ${plan.status} 상태라 수정할 수 없습니다. DRAFT 또는 승인된 계획을 선택해 주세요.`)
    }
    livePlanDetail.value = await createPlacementRevision(plan.id, {
      revision: Number(plan.revision),
      placements: rows,
    })
    placementPlans.value = [livePlanDetail.value, ...placementPlans.value.filter(
      entry => Number(entry.id) !== Number(livePlanDetail.value.id),
    )]
    selectedPlanId.value = livePlanDetail.value?.id ?? liveScene.value?.plan?.id ?? null
    selectedPlanStopId.value = stopId.value
    placementNotice.value = forkApprovedPlan
      ? '기존 승인 계획은 보존하고, 위치 검증을 통과한 새 DRAFT를 만들었어요.'
      : '안전 검증을 통과한 새 배치 초안을 저장했어요.'
    placementValidation.value = null
    reloadScene.value += 1
  } catch (error) {
    placementFailure(error)
  } finally {
    placementBusy.value = false
  }
}

async function validatePlacement() {
  const plan = liveScene.value?.plan
  if (!plan?.id || plan.status !== 'DRAFT' || placementBusy.value) {
    placementNotice.value = '먼저 배치 초안을 저장해 주세요.'
    return
  }
  placementBusy.value = true
  liveError.value = ''
  try {
    placementValidation.value = await validatePlacementPlan(plan.id, Number(plan.revision))
    placementNotice.value = placementValidation.value?.valid
      ? '배치 검증을 통과했어요.'
      : '배치 검증에서 오류를 확인했어요.'
  } catch (error) {
    placementValidation.value = null
    placementFailure(error)
  } finally {
    placementBusy.value = false
  }
}

async function approvePlacement() {
  const plan = liveScene.value?.plan
  if (!plan?.id || plan.status !== 'DRAFT' || placementValidation.value?.valid !== true || placementBusy.value) return
  placementBusy.value = true
  liveError.value = ''
  try {
    await approvePlacementPlan(plan.id, Number(plan.revision))
    placementNotice.value = '배치안을 확정했어요.'
    reloadScene.value += 1
  } catch (error) {
    placementFailure(error)
  } finally {
    placementBusy.value = false
  }
}
</script>

<template>
  <AdminLayout
    role="선박 관리자"
    :title="isDashboard ? '선박 관리자 대시보드' : active.label"
    :menu="menu"
    :active="active.id"
    :notifications="notifications"
    :destination="destination"
  >
    <template v-if="isLoadingPage">
      <div class="rw-loading-header">
        <div class="rw-loading-titles">
          <span class="rw-breadcrumb">선박 관리자 / 차량 적재 관리</span>
          <h2 class="rw-page-subtitle">차량 적재 관리</h2>
          <p class="rw-page-desc">차량 배치를 확인하고 수정할 수 있습니다.</p>
        </div>

      </div>

      <div class="admin-panel">
        <button type="button" class="admin-outline" :aria-pressed="showSampleDeck" @click="showSampleDeck = !showSampleDeck">
          {{ showSampleDeck ? '실제 배치 화면으로 돌아가기' : '가상 갑판과 샘플 차량 보기' }}
        </button>
        <p v-if="showSampleDeck" role="status">가상 갑판 · 샘플 차량 3대. {{ dimensions ? '선택한 갑판의 제원을 사용합니다.' : '기본 미리보기 제원을 사용합니다.' }} 실제 계획이나 DB에 저장되지 않습니다.</p>
      </div>
      <VesselDeckPreview v-if="showSampleDeck" :key="['local-sample', deckId, dimensions?.deckLengthMm, dimensions?.deckWidthMm].join(':')" :sample="true" :dimensions="dimensions" :vehicles="sampleVehicles" trip-id="local-sample" />
      <template v-if="!showSampleDeck">
      <p v-if="liveError" class="admin-panel" role="alert">{{ liveError }}</p>
      <p v-if="placementNotice" class="admin-panel" role="status">{{ placementNotice }}</p>
      <template v-if="signedIn">
        <div class="admin-panel admin-filters">
          <label>항차 · 기항지
            <select v-model="stopId" class="rw-select">
              <option v-if="!liveStops.length" :value="null">담당 기항지 없음</option>
              <option v-for="item in liveStops" :key="item.voyageStopId" :value="item.voyageStopId">
                {{ item.voyageNumber }} · {{ item.portName }}
              </option>
            </select>
          </label>
          <label v-if="liveScene?.decks?.length">갑판
            <select v-model="deckId" class="rw-select" @change="selectedId = ''">
              <option v-for="item in liveScene.decks" :key="item.id" :value="item.id">{{ item.deckName }}</option>
            </select>
          </label>
          <label v-if="placementPlans.length">배치안 미리보기
            <select v-model="selectedPlanId" class="rw-select">
              <option v-for="item in placementPlans" :key="item.id" :value="item.id">
                v{{ item.version }} · {{ item.status }}{{ item.status === 'DRAFT' ? ' (미승인)' : '' }}
              </option>
            </select>
          </label>
          <button type="button" class="admin-outline placement-task-button" :disabled="!stopId || refreshingScene" :aria-busy="refreshingScene" @click="refreshPlacementScene">
            <span class="placement-task-indicator" :class="{ active: refreshingScene }" aria-hidden="true"></span>
            배치 및 승하선 상태 다시 조회
          </button>
          <button type="button" class="admin-action placement-task-button" :disabled="!stopId || creatingPlacement" :aria-busy="creatingPlacement" @click="runPlacement()">
            <span class="placement-task-indicator" :class="{ active: creatingPlacement }" aria-hidden="true"></span>
            {{ selectedPlanInputComparison?.stale ? '현재 입력으로 새 배치 실행 · DRAFT 생성' : '실제 선적 배치 실행 · DRAFT 생성' }}
          </button>
          <button v-if="selectedPlanInputComparison?.available && !selectedPlanInputComparison.stale" type="button"
            class="admin-outline placement-task-button" :disabled="!stopId || creatingPlacement" @click="runPlacement(true)">
            동일 입력으로 새 배치 실행 · DRAFT 생성
          </button>
          <button type="button" class="admin-outline" :disabled="selectedPlanSummary?.status !== 'DRAFT' || creatingPlacement" @click="reloadPlanComparison++">현재 입력과 저장 스냅샷 비교</button>
        </div>
        <p v-if="placementRunError" class="admin-panel" role="alert">{{ placementRunError }}</p>
        <p v-if="placementRunNotice" class="admin-panel" role="status">{{ placementRunNotice }}</p>
        <p v-if="selectedPlanInputComparison?.loading" class="admin-panel" role="status">현재 예약 차량 입력과 계획의 저장 스냅샷 비교 중</p>
        <p v-else-if="selectedPlanInputComparison?.available" class="admin-panel" role="status">
          {{ selectedPlanInputComparison.stale ? '이전 DRAFT · 현재 입력이 저장 스냅샷과 다릅니다.' : '현재 입력과 저장 스냅샷이 일치합니다.' }}
          실행 모드 {{ selectedPlanInputComparison.executionMode }} ·
          현재 예약 차량 {{ selectedPlanInputComparison.currentRawCount }}대 ·
          현재 모드 대상 {{ selectedPlanInputComparison.currentEligibleCount }}대 ·
          저장 대상 {{ selectedPlanInputComparison.savedEligibleCount }}대 ·
          추가 {{ selectedPlanInputComparison.addedCount }}대 / 제외 {{ selectedPlanInputComparison.removedCount }}대 / 필드 변경 {{ selectedPlanInputComparison.changedCount }}대
        </p>
        <p v-else-if="selectedPlanId && selectedPlanInputComparison && !selectedPlanInputComparison.loading" class="admin-panel" role="alert">
          저장 스냅샷 비교 실패 · 현재 입력 확인 전에는 중복 배치를 실행하지 않습니다.
        </p>
        <p v-if="placementJob" class="admin-panel" role="status">
          작업 {{ placementJob.id }} · {{ placementJob.executionMode }} · {{ placementJob.status }}
          <button type="button" class="admin-outline" :disabled="creatingPlacement" @click="refreshPlacementJobStatus">작업 상태 다시 조회</button>
        </p>
        <p v-if="selectedPlanCounts" class="admin-panel" role="status">
          선택 계획 {{ livePlanDetail.id }} · {{ livePlanDetail.status }} ·
          입력 {{ selectedPlanCounts.input ?? '—' }}대 · 배치 {{ selectedPlanCounts.placed ?? '—' }}대 ·
          미배치 {{ selectedPlanCounts.unplaced ?? '—' }}대 · 2.5D 표시 {{ sceneVehicleCount }}대
        </p>
        <section v-if="selectedUnplacedVehicles.length" class="admin-panel" aria-label="미배치 차량 상세">
          <h2>미배치 차량 상세</h2>
          <div v-for="vehicle in selectedUnplacedVehicles" :key="vehicle.reservationVehicleId">
            예약 차량 ID {{ vehicle.reservationVehicleId }} · 저장 사유 {{ vehicle.reasonCode ?? '—' }}
            <pre v-if="vehicle.details != null">{{ JSON.stringify(vehicle.details, null, 2) }}</pre>
          </div>
        </section>
        <p v-if="notificationAccessDenied" class="admin-panel" role="status">승선 알림에 접근할 권한이 없습니다.</p>
        <p v-if="placementRunCounts" class="admin-panel" role="status">
          작업 입력 {{ placementRunCounts.input ?? '—' }}대 ·
          DRAFT 배치 {{ placementRunCounts.placed ?? '—' }}대 ·
          미배치 {{ placementRunCounts.unplaced ?? '—' }}대 ·
          2.5D 표시 {{ sceneVehicleCount }}대
        </p>
        <BoardingCallPanel v-if="stopId" :key="stopId" :stop-id="stopId" @boarded="reloadScene++" />
        <div class="scene-status">
          <span v-if="showInitialSceneLoading" role="status">선박 제원과 배치안 조회 중</span>
          <span v-else-if="liveScene && !dimensions">표시할 갑판 제원이나 경계 좌표가 없습니다.</span>
        </div>
        <p v-if="dimensions?.stern40 && !coordinateContractVerified" class="admin-panel" role="alert">
          갑판의 차량 좌표 기준이 확인되지 않아 실제 배치 차량 표시는 보류합니다. 갑판과 엔진 좌표 계약을 먼저 확인해 주세요.
        </p>
        <p v-if="dimensions" class="admin-panel">
          {{ liveScene.vessel.name }} · 배치 상태 {{ liveScene.plan?.status ?? '승인 배치안 없음' }}
          <template v-if="liveScene.plan?.status === 'DRAFT'"> · 미승인 시각화 미리보기</template><br />
          선체 {{ dimensions.lengthMm.toLocaleString('ko-KR') }} × {{ dimensions.widthMm.toLocaleString('ko-KR') }} mm<span v-if="dimensions.depthMm"> · 깊이 {{ dimensions.depthMm.toLocaleString('ko-KR') }} mm</span> ·
          갑판 {{ dimensions.deckLengthMm.toLocaleString('ko-KR') }} × {{ dimensions.deckWidthMm.toLocaleString('ko-KR') }} mm<br />
          <template v-if="deck.maxWeightKg != null">차량 중량 예산 {{ formatDeckNumber(deck.maxWeightKg) }} kg · </template>
          <template v-if="deck.usableVehicleAreaMm2 != null">예약 가능 면적 {{ formatDeckNumber(deck.usableVehicleAreaMm2 / 1e6) }} m²</template>
        </p>
        <p v-if="dimensions" class="admin-panel">
          표시 차량 {{ measuredSummary.count }}대 ·
          계근 확인 {{ measuredSummary.measuredCount }}대 ·
          계근 미확인 {{ measuredSummary.unknownCount }}대<br />
          확인된 실측 중량 합계 {{ formatDeckNumber(measuredSummary.weightKg) }} kg<br />
          차량 직사각형은 실제 제원의 80%, 점유 바닥은 실제 면적의 100%로 표시합니다.
          바닥 색상은 차량별 실측 중량을 나타내며 갑판 허용 하중 판정이 아닙니다.
        </p>
        <VesselDeckPreview
          v-if="dimensions"
          :key="[liveScene?.vessel?.id, stopId, deckId].join(':')"
          :dimensions="dimensions"
          :vehicles="liveVehicles"
          :trip-id="String(stopId)"
          :selected-id="selectedId"
          :plan="liveScene?.plan"
          :busy="placementBusy"
          :can-approve="placementValidation?.valid === true"
          :validation-result="placementValidation"
          @select="selectDeckVehicle"
          @editing-change="deckEditing = $event"
          @moments-change="deckMoments = $event"
          @save-placement="savePlacement"
          @validate-placement="validatePlacement"
          @approve-placement="approvePlacement"
        />
      </template>
      </template>
    </template>

    <AdminLiveDashboard v-else-if="isDashboard" kind="vessel" :destination="destination" />
    <template v-else-if="isBoarding || isCamera">
      <template v-if="signedIn">
        <BoardingCallWorkspace v-if="isBoarding" @boarded="reloadScene++" />
        <LivePlatePanel :key="isBoarding ? 'boarding' : 'unloading'"
          :mode="isBoarding ? 'boarding' : 'unloading'" :voyage-stop-id="stopId" />
      </template>
    </template>
    <template v-else-if="isSchedule">
      <div v-if="isDashboard" class="admin-metrics">
        <RouterLink v-for="metric in metrics" :key="metric.label" class="admin-panel admin-metric" :to="destination(metric.section, nextTrip.id)">
          <span class="admin-metric-icon" :class="metric.tone"><VIcon :icon="metric.icon" size="28" aria-hidden="true" /></span>
          <span>{{ metric.label }}<strong>{{ metric.value }}</strong></span>
        </RouterLink>
      </div>

      <div :class="isDashboard ? 'admin-primary' : 'admin-fill-panel admin-section-grid'">
        <section class="admin-panel">
          <div class="admin-panel-heading">
            <h2>배정 운항</h2>
          </div>
          <div class="admin-table-scroll">
            <table>
              <thead>
                <tr>
                  <th scope="col">출항 시각</th>
                  <th scope="col">항로</th>
                  <th scope="col">선박</th>
                  <th scope="col">운항 상태</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in trips" :key="item.id">
                  <td>{{ item.time }}</td>
                  <td>{{ item.route }}</td>
                  <td>{{ item.ship }}</td>
                  <td><span class="admin-pill" :class="tone(item.status)">{{ item.status }}</span></td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
        <section v-if="isDashboard" class="admin-panel">
          <h2>다음 운항</h2>
          <p class="admin-detail-highlight">{{ nextTrip.route }} · {{ nextTrip.time }}</p>
          <p>{{ nextTrip.ship }}</p>
          <VesselCapacity label="여객" :count="nextTrip.passengers" :capacity="nextTrip.passengerCapacity" unit="명" />
          <VesselCapacity label="차량" :count="nextTrip.loaded" :capacity="nextTrip.vehicleCapacity" unit="대" />
        </section>
      </div>

      <section v-if="isDashboard" class="admin-panel">
        <h2>최근 운항 현황</h2>
        <ul class="admin-list">
          <li v-for="item in activity" :key="item.time" class="admin-list-row">
            <span>{{ item.text }}</span>
            <time>{{ item.time }}</time>
          </li>
        </ul>
      </section>
    </template>

    <template v-else>
      <div class="admin-panel admin-filters">
        <UiSearchBar v-model="keyword" class="admin-search" placeholder="예약번호 또는 예약자명" @search="appliedKeyword = keyword" />
      </div>
      <section class="admin-panel">
        <h2>여객 탑승 명단</h2>
        <div class="admin-table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">예약번호</th>
                <th scope="col">예약자</th>
                <th scope="col">인원</th>
                <th scope="col">탑승 상태</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id">
                <td>{{ row.id }}</td>
                <td>{{ row.name }}</td>
                <td>{{ row.count }}명</td>
                <td><span class="admin-pill" :class="tone(row.status)">{{ row.status }}</span></td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>
  </AdminLayout>
</template>

<style scoped src="../../styles/pages/admin/vessel.css"></style>
