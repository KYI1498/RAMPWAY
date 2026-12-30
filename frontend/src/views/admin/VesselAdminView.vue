<script setup>
import { hasStoredPlacementCoordinates } from './placementReadiness.js'
import { preferredBoardingStop } from './boardingSelection.js'
import { bookedRouteStops, bookedStopOrder } from './bookedRouteStops.js'
import { koreaTime } from './operationDateTime.js'
import SceneOperationsOverlay from './SceneOperationsOverlay.vue'
import SceneOperationTimeline from './SceneOperationTimeline.vue'
// 1. 선박 운항 조회와 차량 배치 관리 화면
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAdminAuthStore } from '../../stores/adminAuth'
import {
  approvePlacementPlan,
  createPlacementRevision,
  createVesselPlacementJob,
  getPlacementPlan,
  getVesselAdminSummary,
  getVesselPlacementJobResult,
  getVesselPlacementGenerationProgress,
  getActiveVesselPlacementGeneration,
  getVesselPlacementPlanDetail,
  getVesselPlacementPlans,
  getVesselPlacementScene,
  getVesselVoyageDetail,
  getVesselWhitelistSpace,
  getVoyageOperations,
  getDemoResetAvailability,
  resetDemoVoyage,
  operateVesselRamp,
  shareFieldOperationContext,
  validatePlacementPlan,
} from '../../services/adminVesselScene'
import { resolveSceneVisualModel } from './sceneVisualModel.js'
import { buildSceneVehicles } from './sceneVehicles.js'
import { watchPlacementScene } from './placementSceneLoader.js'
import { calculateDeckBalance } from './balanceOffsets.js'
import MomentOffsetChart from './MomentOffsetChart.vue'
import { onboardScene, resolveOnboardPositions } from './onboardScene.js'
import { placementGenerationError, placementValidationReason } from './placementFeedback.js'
import { runExclusiveAction } from './placementActions.js'
import { mergePlacementRevisionRows } from './placementRevisionCoordinates.js'
import { resolveSceneDimensions } from './sceneDimensions.js'
import AdminLayout from './AdminLayout.vue'
import VoyageOperationsPanel from './VoyageOperationsPanel.vue'
import AdminLiveDashboard from './AdminLiveDashboard.vue'
import VesselSchedulePanel from './VesselSchedulePanel.vue'
import LivePlatePanel from './LivePlatePanel.vue'
import DemoHistoryReset from './DemoHistoryReset.vue'
import PassengerOperationsPanel from './PassengerOperationsPanel.vue'
import PlacementAreaSummary from './PlacementAreaSummary.vue'
import VesselCapacity from './VesselCapacity.vue'
import VesselManifestPanel from './VesselManifestPanel.vue'
import VesselUnloadingManifest from './VesselUnloadingManifest.vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import UiSearchBar from '../../components/ui/UiSearchBar.vue'

const VesselDeckPreview = defineAsyncComponent(() => import('./VesselDeckPreview.vue'))

// ---------------------------------------------------------------------------
// 라우터 · 스토어 · 목업 데이터
// ---------------------------------------------------------------------------
const route = useRoute()
const router = useRouter()
const adminAuth = useAdminAuthStore()

const MENU = [
  { id: 'dashboard', label: '선박 대시보드', icon: 'mdi-view-dashboard-outline' },
  { id: 'schedule', label: '운항 관리', icon: 'mdi-ferry' },
  { id: 'boarding', label: '승선 관리', icon: 'mdi-account-outline' },
  { id: 'loading', label: '차량 배치 관제', icon: 'mdi-car-outline' },
  { id: 'passengers', label: '여객 승하선', icon: 'mdi-account-group-outline' },
  { id: 'camera', label: '하선 관리', icon: 'mdi-cctv' },
]

const koreaDate = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
})

// ---------------------------------------------------------------------------
// 화면 모드 · 항차/기항지 조회 상태
// ---------------------------------------------------------------------------
// 선박 관리자에게 허용된 메뉴만 표시한다.
const visibleMenu = computed(() => MENU)
const active = computed(() => visibleMenu.value.find(item => item.id === route.query.section)
  ?? MENU.find(item => item.id === 'loading'))
const isDashboard = computed(() => active.value.id === 'dashboard')
const isLoadingPage = computed(() => active.value.id === 'loading')
const isSchedule = computed(() => active.value.id === 'schedule')
const isCamera = computed(() => active.value.id === 'camera')
const isBoarding = computed(() => active.value.id === 'boarding')
const isPassengers = computed(() => active.value.id === 'passengers')
const needsCameraSchedule = computed(() => (
  isLoadingPage.value || isBoarding.value || isCamera.value || isPassengers.value
))

const signedIn = computed(() => adminAuth.hasRole('VESSEL_MANAGER'))

const initialStopId = validId(route.query.stopId)
let preferredVoyageId = validId(route.query.voyageId)
const initialPlanDate = typeof route.query.date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(route.query.date)
  ? route.query.date
  : ''

const voyageDate = ref(initialPlanDate || (initialStopId ? '' : koreaDate.format(new Date())))
const liveVoyages = ref([])
const liveStops = ref([])
const departure = ref('')
const voyageId = ref(null)
const stopId = ref(null)
const fieldSyncError = ref('')
async function publishFieldSelection(stop) {
  try {
    const result = await shareFieldOperationContext(stop)
    fieldSyncError.value = ''
    return result
  } catch {
    fieldSyncError.value = '현장 화면에 조회 조건을 전달하지 못했습니다. 백엔드 연결과 관리자 권한을 확인해 주세요.'
    return null
  }
}
// 선박 배치 관제에서 선택한 기항지를 담당 현장 화면과 공유한다.
watch(() => [active.value.id, stopId.value], ([section, stop], _, cleanup) => {
  if (section !== 'loading' || !stop) return
  const timer = window.setTimeout(() => {
    void publishFieldSelection(stop)
  }, 250)
  cleanup(() => window.clearTimeout(timer))
}, { immediate: true })
const loadingVoyages = ref(false)
const loadingStops = ref(false)
const scheduleError = ref('')

const operationProgress = ref(null)
const deckPreview = ref(null)
const operationsPanel = ref(null)
// 차량 배치 관제는 운항 순서표 화면을 기본으로 사용한다.
const placementPanel = computed(() => 'proposal-3')
const sceneControlsVisible = computed(() => placementPanel.value === 'proposal-1')
const scenePlaybackSpeed = ref(4)
const sceneControlsActive = computed(() => sceneControlsVisible.value)
const timelineActive = computed(() => placementPanel.value === 'proposal-3'
  && signedIn.value && Boolean(voyageId.value && stopId.value && dimensions.value) && coordinateContractVerified.value)
const operationsSidebarActive = computed(() => placementPanel.value === 'proposal-2'
  && signedIn.value && Boolean(voyageId.value && stopId.value && dimensions.value) && coordinateContractVerified.value)
const operationalRampOpen = computed(() => Boolean(stopId.value && ['ARRIVED', 'BOARDING'].includes(currentSceneStop.value?.status)
      && liveScene.value?.rampState === 'OPEN'))

watch(voyageId, () => {
  operationProgress.value = null
})

// ---------------------------------------------------------------------------
// 배치안 · 작업 · 3D 씬 상태
// ---------------------------------------------------------------------------
const placementPlans = ref([])
const demoResetAvailable = ref(false)
const resettingDemo = ref(false)
watch([voyageId, signedIn], async ([id, authenticated], _, onCleanup) => {
  demoResetAvailable.value = false
  if (!id || !authenticated) return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  try {
    const result = await getDemoResetAvailability(id, controller.signal)
    if (!controller.signal.aborted) demoResetAvailable.value = result.enabled === true
  } catch {
    // 허용되지 않은 역할이나 연결 실패에서는 초기화 버튼을 표시하지 않는다.
  }
}, { immediate: true })

async function resetCurrentDemo() {
  const id = Number(voyageId.value)
  if (!id || !demoResetAvailable.value || resettingDemo.value || creatingPlacement.value || placementBusy.value) return
  if (!window.confirm('이 시연 항차의 배치안과 승하선 처리 기록을 초기화할까요? 예약과 결제는 유지되며 운항을 처음부터 다시 진행합니다.')) return
  resettingDemo.value = true
  liveError.value = ''
  let applied = false
  try {
    await resetDemoVoyage(id)
    applied = true
    if (Number(voyageId.value) !== id) return
    selectedPlanId.value = null
    placementPlans.value = []
    livePlanDetail.value = null
    operationProgress.value = null
    sceneLoader.invalidate()
    const first = [...liveStops.value].sort((a, b) => a.stopOrder - b.stopOrder)[0]
    const query = { ...route.query, voyageId: String(id) }
    delete query.planId
    if (first) query.stopId = String(first.id)
    await router.replace({ query })
    await nextTick()
    await refreshAfterOperation({ voyageId: id, preferredStop: first?.id })
    placementNotice.value = '시연 초기화가 완료되었습니다. 배치 생성을 눌러 시작하세요.'
  } catch (error) {
    liveError.value = applied
      ? '초기화는 완료되었습니다. 화면을 새로고침해 주세요.'
      : (error.response?.data?.detail ?? error.message ?? '초기화에 실패했습니다.')
  } finally {
    resettingDemo.value = false
  }
}
const selectedPlanId = ref(validId(route.query.planId))
const selectedPlanStopId = ref(stopId.value)
const plansLoadedStopId = ref(null)
const placementJob = ref(null)
const placementRunCounts = ref(null)
const placementRunError = ref('')
const placementRunNotice = ref('')
const creatingPlacement = ref(false)
const loadingPlacementResult = ref(false)
const placementRequestedAt = ref(null)
const placementGeneration = computed(() => {
  const job = placementJob.value
  if (!creatingPlacement.value && !['QUEUED', 'RUNNING'].includes(job?.status)) return null
  return {
    status: loadingPlacementResult.value ? 'RESULT_LOADING' : job?.status ?? 'REQUESTING',
    vehicleCount: job?.vehicleCount ?? null,
    requestedAt: job?.requestedAt ?? placementRequestedAt.value,
    paused: !creatingPlacement.value,
  }
})
const searchingPlacement = ref(false)

const liveScene = ref(null)
const loadedSceneStopId = ref(null)
const livePlanDetail = ref(null)
const deckId = ref(null)
const loadingScene = ref(false)
const reloadScene = ref(0)

const whitelistSpace = ref(null)
const whitelistSpaceLoading = ref(false)
const whitelistSpaceError = ref('')

const liveError = ref('')
const placementNotice = ref('')
const placementBusy = ref(false)
const placementValidation = ref(null)
const placementActionFeedback = ref(null)

const deckEditing = ref(false)
const deckDirty = ref(false)
const roofVisible = ref(true)
const selectedId = ref('')

const keyword = ref('')
const appliedKeyword = ref('')
const filter = ref('')

let placementJobController
let vehicleRefreshRequest = 0

watch(() => [liveScene.value?.plan?.id, liveScene.value?.plan?.revision], () => {
  placementValidation.value = null
  placementActionFeedback.value = null
})

watch([stopId, signedIn], async ([stop, isSignedIn], _, cleanup) => {
  placementJobController?.abort()
  placementJob.value = null
  if (!stop || !isSignedIn) return
  const controller = new AbortController()
  cleanup(() => controller.abort())
  try {
    const job = await getActiveVesselPlacementGeneration(stop, controller.signal)
    if (controller.signal.aborted || String(stopId.value) !== String(stop)
      || !job?.id || creatingPlacement.value || placementJob.value) return
    placementJob.value = job
    void resumePlacementGeneration()
  } catch (error) {
    if (!controller.signal.aborted) {
      placementRunError.value = error.response?.data?.detail ?? '진행 중인 배치 작업을 조회하지 못했습니다.'
    }
  }
}, { immediate: true })

onBeforeUnmount(() => {
  placementJobController?.abort()
})

// ---------------------------------------------------------------------------
// 공통 헬퍼 & 파생 상태
// ---------------------------------------------------------------------------
function validId(value) {
  return typeof value === 'string' && /^[1-9]\d*$/.test(value) && Number.isSafeInteger(Number(value))
    ? Number(value)
    : null
}

const timeOf = row => {
  const date = new Date(row.scheduledDepartureAt ?? '')
  return Number.isFinite(date.getTime()) ? koreaTime(date) : '미정'
}

const departureOptions = computed(() => (
  [...new Set(liveVoyages.value.map(timeOf))].sort((a, b) => a.localeCompare(b))
))
const voyageOptions = computed(() => liveVoyages.value.filter(row => timeOf(row) === departure.value))

// 항차 ID는 선택값으로 유지하고 화면에는 선박 이름을 표시한다.
function voyageLabel(row) {
  if (!row) return '담당 항차 없음'
  return row.vesselName || '선박 이름 없음'
}

const historicalStop = computed(() => {
  const voyage = liveVoyages.value.find(row => Number(row.voyageId) === voyageId.value)
  const stop = liveStops.value.find(row => row.id === stopId.value)
  return ['COMPLETED', 'CANCELLED'].includes(voyage?.status)
    || ['DEPARTED', 'COMPLETED', 'CANCELLED'].includes(stop?.status)
})

const currentSceneStop = computed(() => liveStops.value.find(s => Number(s.id) === Number(stopId.value)))
const firstSceneStop = computed(() => liveStops.value.find(s => Number(s.stopOrder) === 1))
const intermediateWithoutPlan = computed(() =>
  Number(currentSceneStop.value?.stopOrder) > 1
  && String(plansLoadedStopId.value) === String(stopId.value)
  && !selectedPlanId.value && !historicalStop.value)
const canRequestIntermediateReplan = computed(() =>
  intermediateWithoutPlan.value && currentSceneStop.value?.status === 'BOARDING'
  && operationsPanel.value?.sceneControls?.action === 'generate'
  && operationsPanel.value?.sceneControls?.enabled === true
  && !creatingPlacement.value && !placementBusy.value && !deckDirty.value)
// 전체 노선과 별도로 DB의 유효 예약 도착 범위까지 모니터링에 표시한다.
const monitorStops = computed(() => bookedRouteStops(liveStops.value,
  Number(loadedSceneStopId.value) === Number(stopId.value) ? bookedStopOrder(liveScene.value) : null,
  stopId.value))
const routeTerminal = computed(() => liveStops.value.at(-1))
const bookedTerminal = computed(() => liveStops.value.find(stop =>
  Number(stop.stopOrder) === Number(bookedStopOrder(liveScene.value))))
const nextStop = computed(() => {
  const index = liveStops.value.findIndex(stop => Number(stop.id) === Number(stopId.value))
  return index < 0 ? null : (liveStops.value[index + 1] ?? null)
})

const deck = computed(() => liveScene.value?.decks?.find(item => item.id === deckId.value))
const dimensions = computed(() => resolveSceneDimensions(liveScene.value?.vessel, deck.value))

const coordinateContractVerified = computed(() => {
  const current = dimensions.value
  if (!current?.stern40) return true
  const transverse = current.layout.boundary.map(([x]) => x)
  const min = Math.min(...transverse)
  const max = Math.max(...transverse)
  const halfWidth = current.deckWidthMm / 2
  return current.deckWidthMm === 12800 && (
    (min === -halfWidth && max === halfWidth) || (min === 0 && max === current.deckWidthMm)
  )
})

const sceneMode = ref(['plan', 'onboard'].includes(route.query.sceneView) ? route.query.sceneView : 'auto')
watch(stopId, id => {
  sceneMode.value = String(route.query.stopId ?? '') === String(id ?? '')
    && ['plan', 'onboard'].includes(route.query.sceneView)
    ? route.query.sceneView
    : 'auto'
})

const onboardState = computed(() => onboardScene(liveScene.value?.vehicles ?? [], currentSceneStop.value?.stopOrder))
const canShowOnboard = computed(() => (
  ['ARRIVED', 'BOARDING'].includes(currentSceneStop.value?.status)
  && (onboardState.value.loaded.length > 0 || Number(currentSceneStop.value?.stopOrder) > 1)
))
const showingOnboard = computed(() => (
  canShowOnboard.value
  && (
    sceneMode.value === 'onboard'
    // 현재 기항지에서 내릴 차량이 남아 있으면 실제 선내 상태를 먼저 보여준다.
    || (sceneMode.value === 'auto' && (onboardState.value.loaded.some(v => v.onboardAction === 'UNLOAD_HERE')
      || !(liveScene.value?.plan?.id && String(loadedSceneStopId.value) === String(stopId.value))))
  )
))

const missingScenePositions = computed(() => {
  if (!liveScene.value || showingOnboard.value || !currentSceneStop.value) return 0
  return (liveScene.value.vehicles ?? []).filter(
    v => v.status === 'CHECKED_IN'
      && Number(v.boardingStopOrder) === Number(currentSceneStop.value.stopOrder)
      && !v.plannedPosition,
  ).length
})

const unverifiedOnboardCount = computed(() => (
  (liveScene.value?.vehicles ?? []).filter(
    v => v.status === 'LOADED' && (!v.onboardPositionVerified || !v.onboardPosition),
  ).length
))

const liveVehicles = computed(() => {
  const current = dimensions.value
  if (!current || !coordinateContractVerified.value) return []

  return buildSceneVehicles({
    dimensions: current,
    plan: livePlanDetail.value,
    scene: liveScene.value,
    currentStop: currentSceneStop.value,
    deckId: deckId.value,
    historical: historicalStop.value,
    showingOnboard: showingOnboard.value,
    canShowOnboard: canShowOnboard.value,
    sceneMode: sceneMode.value,
  })
})

const sceneVehicleCount = computed(() => liveVehicles.value.length)
const unmappedVisualVehicles = computed(() => (liveScene.value?.vehicles ?? [])
  .map(vehicle => ({ id: vehicle.id, modelId: vehicle.vehicleModelId,
    issue: resolveSceneVisualModel(vehicle.visualModelKey).issue }))
  .filter(vehicle => vehicle.issue))
const unmappedVisualModels = computed(() => {
  const groups = new Map()
  for (const vehicle of unmappedVisualVehicles.value) {
    const key = String(vehicle.modelId ?? 'unknown')
    const group = groups.get(key) ?? { id: key, issue: vehicle.issue, count: 0 }
    group.count++
    groups.set(key, group)
  }
  return [...groups.values()]
})

const selectedPlanCounts = computed(() => {
  const plan = livePlanDetail.value
  if (!plan || String(plan.id) !== String(selectedPlanId.value)) return null
  return {
    input: Array.isArray(plan.inputSnapshot?.vehicles) ? plan.inputSnapshot.vehicles.length : null,
    placed: Array.isArray(plan.placements) ? plan.placements.length : null,
    unplaced: Array.isArray(plan.unplacedVehicles) ? plan.unplacedVehicles.length : null,
  }
})

const selectedUnplacedVehicles = computed(() => {
  const plan = livePlanDetail.value
  if (!plan || String(plan.id) !== String(selectedPlanId.value) || !Array.isArray(plan.unplacedVehicles)) return []
  const vehicles = Array.isArray(plan.inputSnapshot?.vehicles) ? plan.inputSnapshot.vehicles : []
  return plan.unplacedVehicles.map(item => {
    const id = item.reservationVehicleId
    const vehicle = vehicles.find(row => String(row.reservationVehicleId ?? row.id) === String(id))
    return { ...item, plate: item.plateNumber ?? vehicle?.plateNumber ?? null }
  })
})

function unplacedReasonLabel(code) {
  return ({
    CHECK_IN_REQUIRED: '현장 접수 필요',
    VEHICLE_OFF_SITE: '차량 현장 복귀 필요',
    WEIGHT_REQUIRED: '계근값 필요',
    NOT_IN_PLAN: '배치되지 않음 · 상세 원인 확인 불가',
    NO_STATIC_POSE: '정적 배치 후보 없음 · 탐색 조건 기준',
    SEARCH_DIAGNOSTIC: '탐색 중 실패 관측',
    HEIGHT_LIMIT: '높이 제한',
    HEIGHT_ZONE_LENGTH_INFEASIBLE: '높이 구역에 필요한 길이 부족',
    WEIGHT_LIMIT: '중량 제한',
    GROUP_LIMIT: '차량 그룹 제한',
    NO_FEASIBLE_LANE: '배치 가능한 차선 후보 없음',
    PATH_REPLAY_FAILED: '이동 경로 재검증 실패',
  })[code] ?? code ?? '사유 확인 불가'
}

const balance = computed(() => {
  const current = dimensions.value
  const reference = current?.stern40 && current.layout.balance
  if (!reference) return null
  return calculateDeckBalance(liveVehicles.value.map(vehicle => ({
    actualWeightKg: vehicle.actualWeightKg,
    xMm: vehicle.scenePosition?.xMm,
    yMm: vehicle.scenePosition?.yMm,
  })), current, reference)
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
const showInitialSceneLoading = computed(() => loadingScene.value && !liveScene.value && !liveError.value)

function showSceneError(error) {
  if (error.response?.status === 401) {
    adminAuth.clearSession()
    void router.replace({ name: 'login', query: { returnTo: route.fullPath } })
  }
  liveError.value = error.response?.data?.detail
    ?? error.response?.data?.message
    ?? (error.response ? `조회 실패 · HTTP ${error.response.status}` : '백엔드에 연결할 수 없습니다.')
}

function placementFailure(error) {
  const response = error.response
  // 빈 배치안은 운영자가 다음에 처리할 작업을 바로 볼 수 있게 안내한다.
  const detail = response?.data?.code === 'NO_READY_VEHICLES'
    ? '저장된 차량 좌표가 없습니다. 체크인·계근 상태를 확인하고 배치를 다시 생성해 주세요.'
    : response?.data?.detail ?? response?.data?.message ?? error.message ?? '백엔드에 연결할 수 없습니다.'
  const code = response?.data?.code
  liveError.value = response
    ? `HTTP ${response.status}${code ? ` · ${code}` : ''} · ${detail}`
    : detail
}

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

// ---------------------------------------------------------------------------
// 조회 · 쿼리 동기화 · 씬 로더
// ---------------------------------------------------------------------------
function clearVoyageQuery(date) {
  const query = { ...route.query, date }
  for (const key of ['voyageId', 'stopId', 'planId', 'sceneView', 'preview']) delete query[key]
  if (
    Object.keys(query).some(key => query[key] !== route.query[key])
    || Object.keys(route.query).some(key => !(key in query))
  ) {
    void router.replace({ query })
  }
}

function resetVoyageSelection() {
  loadingVoyages.value = true
  liveVoyages.value = []
  liveStops.value = []
  departure.value = ''
  voyageId.value = null
  stopId.value = null
  selectedPlanId.value = null
  selectedPlanStopId.value = null
  placementPlans.value = []
  liveScene.value = null
  livePlanDetail.value = null
  loadedSceneStopId.value = null
  deckId.value = null
  selectedId.value = ''
  sceneMode.value = 'auto'
}

// 2. 운항 날짜 변경
function changeVoyageDate(event) {
  const date = event.target.value
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date) || date === voyageDate.value) return
  preferredVoyageId = null
  resetVoyageSelection()
  voyageDate.value = date
  clearVoyageQuery(date)
}

function changeDeparture(event) {
  departure.value = event?.target?.value ?? event
  voyageId.value = Number(voyageOptions.value[0]?.voyageId) || null
}

watch(() => route.query.date, date => {
  if (!isLoadingPage.value || typeof date !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(date) || date === voyageDate.value) {
    return
  }
  preferredVoyageId = validId(route.query.voyageId)
  resetVoyageSelection()
  voyageDate.value = date
})

watch([needsCameraSchedule, signedIn, voyageDate], async ([loading, authenticated, date], _, onCleanup) => {
  if (!loading || !authenticated) return
  const request = new AbortController()
  onCleanup(() => request.abort())
  loadingVoyages.value = true
  scheduleError.value = ''
  liveVoyages.value = []
  departure.value = ''
  voyageId.value = null
  stopId.value = null

  try {
    if (!date) {
      if (!initialStopId) return
      const scene = await getVesselPlacementScene(initialStopId, request.signal)
      const currentTrip = await getVesselVoyageDetail(scene.voyageId, request.signal)
      if (request.signal.aborted) return
      preferredVoyageId = Number(currentTrip.id)
      voyageDate.value = currentTrip.date || koreaDate.format(new Date())
      return
    }
    const first = await getVesselAdminSummary(date, 0, request.signal)
    if (first.date !== date) throw new Error('조회 날짜와 항차 응답 날짜가 일치하지 않습니다.')
    const rows = [...(first.voyages ?? [])]
    for (let page = 1; page < (first.totalPages ?? 0); page++) {
      const next = await getVesselAdminSummary(date, page, request.signal)
      if (next.date !== date) throw new Error('조회 날짜와 항차 응답 날짜가 일치하지 않습니다.')
      rows.push(...(next.voyages ?? []))
    }
    if (request.signal.aborted) return
    liveVoyages.value = rows
    if (!rows.length) {
      selectedPlanId.value = null
      selectedPlanStopId.value = null
      clearVoyageQuery(date)
      return
    }
    const linkedVoyage = preferredVoyageId == null
      ? null
      : rows.find(row => Number(row.voyageId) === preferredVoyageId)
    departure.value = linkedVoyage ? timeOf(linkedVoyage) : (departureOptions.value[0] ?? '')
    voyageId.value = linkedVoyage ? Number(linkedVoyage.voyageId) : (Number(voyageOptions.value[0]?.voyageId) || null)
  } catch (error) {
    if (!request.signal.aborted) {
      scheduleError.value = error.response?.data?.detail ?? error.message ?? '담당 항차를 불러오지 못했습니다.'
    }
  } finally {
    if (!request.signal.aborted) loadingVoyages.value = false
  }
}, { immediate: true })

watch([needsCameraSchedule, signedIn, voyageId], async ([loading, authenticated, id], _, onCleanup) => {
  liveStops.value = []
  stopId.value = null
  loadingStops.value = false
  if (!loading || !authenticated || !id) return
  const request = new AbortController()
  onCleanup(() => request.abort())
  loadingStops.value = true
  scheduleError.value = ''

  try {
    const currentTrip = await getVesselVoyageDetail(id, request.signal)
    if (request.signal.aborted) return
    liveStops.value = currentTrip.stops ?? []
    const requested = validId(route.query.stopId)
    // 실제 입항 기록을 반영한 운영 상태를 우선 사용한다.
    let currentStopId = null
    try {
      const progress = await getVoyageOperations(id, request.signal)
      if (Number(progress.voyageId) === Number(id)) currentStopId = progress.currentStop?.id ?? null
    } catch (error) {
      if (request.signal.aborted) return
      scheduleError.value = error.response?.data?.detail ?? '현재 입항 상태를 조회하지 못했습니다.'
    }
    if (request.signal.aborted) return
    const requestedStop = liveStops.value.find(item => Number(item.id) === requested)
    const operatingStop = liveStops.value.find(item => Number(item.id) === Number(currentStopId))
    stopId.value = requestedStop?.id ?? operatingStop?.id ?? preferredBoardingStop(liveStops.value)?.id ?? null
  } catch (error) {
    if (!request.signal.aborted) {
      scheduleError.value = error.response?.data?.detail ?? '항차의 기항지를 불러오지 못했습니다.'
    }
  } finally {
    if (!request.signal.aborted) loadingStops.value = false
  }
}, { immediate: true })

async function getSceneWithOnboardPositions(id, signal, planId) {
  const scene = await getVesselPlacementScene(id, signal, planId)
  
  try {
    return await resolveOnboardPositions(scene, id, signal, getVesselPlacementPlans, getVesselPlacementPlanDetail)
  } catch (error) {
    if (signal.aborted) throw error
    return {
      ...scene,
      vehicles: (scene.vehicles ?? []).map(v => (
        v.status === 'LOADED' && v.onboardPositionVerified == null
          ? { ...v, onboardPositionVerified: false }
          : v
      )),
    }
  }
}

const sceneLoader = watchPlacementScene({
  isLoadingPage,
  signedIn,
  stopId,
  selectedPlanId,
  selectedPlanStopId,
  plansLoadedStopId,
  reloadScene,
  liveScene,
  livePlanDetail,
  loadedSceneStopId,
  loadingScene,
  getScene: getSceneWithOnboardPositions,
  getPlan: getPlacementPlan,
  onReset() {
    placementValidation.value = null
    placementNotice.value = ''
    liveError.value = ''
    deckId.value = null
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
      ?? placementPlans.value.find(plan => ['DRAFT', 'APPROVED'].includes(plan.status))
      ?? null
    selectedPlanId.value = preferred?.id ?? null
    selectedPlanStopId.value = id
    plansLoadedStopId.value = id
  } catch (error) {
    if (!request.signal.aborted) showSceneError(error)
  }
}, { immediate: true })

watch([isLoadingPage, signedIn, stopId], async ([loading, authenticated, id], _, onCleanup) => {
  whitelistSpace.value = null
  whitelistSpaceError.value = ''
  whitelistSpaceLoading.value = false
  if (!loading || !authenticated || !id) return

  const request = new AbortController()
  onCleanup(() => request.abort())
  whitelistSpaceLoading.value = true
  try {
    const response = await getVesselWhitelistSpace(id, request.signal)
    if (!request.signal.aborted && Number(stopId.value) === Number(id)) whitelistSpace.value = response
  } catch (error) {
    if (!request.signal.aborted && Number(stopId.value) === Number(id)) {
      whitelistSpaceError.value = error.response?.data?.message ?? '화이트리스트 면적 현황을 불러오지 못했습니다.'
    }
  } finally {
    if (!request.signal.aborted && Number(stopId.value) === Number(id)) whitelistSpaceLoading.value = false
  }
}, { immediate: true })

watch([stopId, selectedPlanId, plansLoadedStopId, sceneMode], ([stop, plan, loaded, view]) => {
  if (!isLoadingPage.value || !stop || String(stop) !== String(loaded)) return
  const query = { ...route.query, date: voyageDate.value, voyageId: String(voyageId.value), stopId: String(stop) }
  if (plan) query.planId = String(plan)
  else delete query.planId
  if (view !== 'auto') query.sceneView = view
  else delete query.sceneView

  if (
    String(route.query.sceneView ?? '') !== String(query.sceneView ?? '')
    || route.query.date !== query.date
    || String(route.query.voyageId ?? '') !== query.voyageId
    || String(route.query.stopId ?? '') !== query.stopId
    || String(route.query.planId ?? '') !== String(query.planId ?? '')
  ) {
    void router.replace({ query })
  }
})

watch(() => [route.query.stopId, route.query.planId, route.query.sceneView], ([stop, plan, view]) => {
  const id = validId(stop)
  if (!id || !liveStops.value.some(item => Number(item.id) === id)) return
  if (id !== stopId.value) stopId.value = id
  else if (['plan', 'onboard'].includes(view)) sceneMode.value = view
  else if (!view) sceneMode.value = 'auto'

  if (
    id === stopId.value
    && validId(plan)
    && validId(plan) !== selectedPlanId.value
    && placementPlans.value.some(item => Number(item.id) === validId(plan))
  ) {
    selectedPlanId.value = validId(plan)
  }
})


// ---------------------------------------------------------------------------
// 배치 생성 · 검증 · 확정 · 수정 액션
// ---------------------------------------------------------------------------
// 1. 완료된 작업의 DRAFT와 장면을 백엔드에서 다시 조회한다.
async function applyPlacementJob(jobId, stop, signal) {
  const result = await getVesselPlacementJobResult(jobId, signal)
  if (signal.aborted || stopId.value !== stop) return

  const draftCandidates = (result.candidates ?? []).filter(plan => plan.status === 'DRAFT')
  if (!draftCandidates.length) throw new Error('완료된 작업에서 DRAFT 배치안을 찾지 못했습니다.')

  sceneMode.value = 'plan'
  const candidate = draftCandidates[0]
  const preferred = candidate
  const sameSelection = Number(selectedPlanId.value) === Number(preferred.id)

  // 완료 응답에 포함된 배치안을 즉시 선택하고 목록과 장면을 병렬 조회한다.
  placementPlans.value = [preferred, ...placementPlans.value.filter(plan => plan.id !== preferred.id)]
  selectedPlanStopId.value = stop
  selectedPlanId.value = preferred.id
  plansLoadedStopId.value = stop
  if (sameSelection) reloadScene.value++

  // 안내는 선택값 변경과 실제 3D 장면 조회가 끝날 때까지 유지한다.
  await nextTick()
  const [loaded, plansResponse] = await Promise.all([
    sceneLoader.refresh(),
    getVesselPlacementPlans(stop, signal).catch(() => null),
  ])
  if (signal.aborted || stopId.value !== stop) return
  if (plansResponse) placementPlans.value = plansResponse.content ?? []
  if (!loaded || String(liveScene.value?.plan?.id) !== String(preferred.id)) {
    throw new Error('DRAFT 배치안의 3D 장면을 불러오지 못했습니다. 배치안을 다시 선택해 주세요.')
  }

  placementRunCounts.value = {
    input: placementJob.value?.vehicleCount ?? null,
    placed: candidate.placements?.length ?? null,
    unplaced: candidate.unplacedVehicles?.length ?? null,
  }
  placementNotice.value = `배치안 #${preferred.id} (DRAFT)을 불러왔어요. 확인 후 배치 확정을 눌러 주세요.`
}

// 2. 작업 상태를 조회하고 화면을 벗어나면 요청을 중단한다.
async function followPlacementJob(id, stop) {
  placementJobController?.abort()
  const controller = new AbortController()
  placementJobController = controller
  const { signal } = controller
  try {
    while (!signal.aborted && stopId.value === stop) {
      const job = await getVesselPlacementGenerationProgress(id, signal)
      if (signal.aborted || stopId.value !== stop) return
      placementJob.value = job
      if (job.status === 'SUCCEEDED') {
        loadingPlacementResult.value = true
        await applyPlacementJob(id, stop, signal)
        return
      }
      if (!['QUEUED', 'RUNNING'].includes(job.status)) {
        throw new Error(`배치 작업 상태 · ${job.status}${job.errorCode ? ' · ' + job.errorCode : ''}`)
      }
      await new Promise(resolve => setTimeout(resolve, 2000))
    }
  } catch (error) {
    if (!signal.aborted) {
      throw error
    }
  } finally {
    loadingPlacementResult.value = false
  }
}

// 3. 선택한 기항지의 배치 생성 API를 호출한다.
function executePlacementJob(modeOverride) {
  if (!stopId.value || historicalStop.value) return
  if (['QUEUED', 'RUNNING'].includes(placementJob.value?.status)) return resumePlacementGeneration()
  if (Array.isArray(liveScene.value?.vehicles) && liveScene.value.vehicles.length === 0) {
    placementRunError.value = '이 항차에 확정된 차량 예약이 없어 배치안을 생성할 수 없습니다. 운항일·항차와 차량 예약 상태를 확인해 주세요.'
    return
  }
  return runExclusiveAction(creatingPlacement, async () => {
    placementNotice.value = ''
    placementRunError.value = ''
    placementRunNotice.value = ''
    placementRunCounts.value = null
    placementJob.value = null
    placementRequestedAt.value = new Date().toISOString()

    try {
      const requestedStop = stopId.value
      const order = liveStops.value.find(stop => String(stop.id) === String(requestedStop))?.stopOrder
      const mode = modeOverride ?? (Number(order) > 1 ? 'REARRANGEMENT' : 'FINAL')
      const created = await createVesselPlacementJob(requestedStop, undefined, mode)
      if (stopId.value !== requestedStop) return
      const job = created.job ?? created
      const jobId = job.id
      if (!jobId) throw new Error('배치 작업 응답에 job id가 없습니다.')
      placementJob.value = {
        id: jobId, status: job.status, requestedAt: job.requestedAt,
        vehicleCount: job.vehicleCount ?? null,
      }
      await followPlacementJob(jobId, requestedStop)
    } catch (error) {
      placementRunError.value = placementGenerationError(error)
    }
  })
}

function resumePlacementGeneration() {
  const job = placementJob.value
  const stop = stopId.value
  if (!job?.id || creatingPlacement.value || !stop) return
  return runExclusiveAction(creatingPlacement, async () => {
    placementRunError.value = ''
    try {
      await followPlacementJob(job.id, stop)
    } catch (error) {
      placementRunError.value = placementGenerationError(error)
    }
  })
}

const runPlacement = () => executePlacementJob()
const runRearrangementPlacement = () => executePlacementJob('REARRANGEMENT')

async function replanCurrentStop(id) {
  await nextTick()
  if (String(stopId.value) !== String(id) || historicalStop.value || liveScene.value?.rampFinalized) return
  await runRearrangementPlacement()
}

// 4. 기항지에 저장된 배치안 목록을 조회한다.
function searchPlacement() {
  if (!stopId.value || deckEditing.value) return
  return runExclusiveAction(searchingPlacement, async () => {
    const requestedStop = stopId.value
    placementRunError.value = ''
    try {
      // 검색을 다시 눌러도 현장 화면이 이 기항지를 따라갈 수 있게 한다.
      await publishFieldSelection(requestedStop)
      const response = await getVesselPlacementPlans(requestedStop)
      if (stopId.value !== requestedStop) return
      // 사용자가 다시 검색하면 외부 변경도 반영하도록 장면 캐시를 폐기한다.
      sceneLoader.invalidate()
      placementPlans.value = response.content ?? []
      const plan = placementPlans.value.find(item => ['DRAFT', 'APPROVED'].includes(item.status)) ?? null
      selectedPlanStopId.value = requestedStop
      const samePlan = selectedPlanId.value === (plan?.id ?? null)
      selectedPlanId.value = plan?.id ?? null
      plansLoadedStopId.value = requestedStop
      sceneMode.value = 'plan'
      if (samePlan) reloadScene.value++
    } catch (error) {
      if (stopId.value === requestedStop) {
        placementRunError.value = error.response?.data?.detail ?? error.message ?? '배치안을 조회하지 못했습니다.'
      }
    }
  })
}

function placementRows(items, plan) {
  return mergePlacementRevisionRows(items, dimensions.value, deckId.value, plan?.placements ?? [])
}

function applySavedPlan(detail) {
  if (!detail?.id || !liveScene.value) return
  sceneLoader.invalidate()
  const positions = new Map((detail.placements ?? []).map(row => [String(row.reservationVehicleId), row]))
  liveScene.value = {
    ...liveScene.value,
    plan: { ...liveScene.value.plan, ...detail },
    vehicles: (liveScene.value.vehicles ?? []).map(vehicle => {
      const position = positions.get(String(vehicle.id))
      return position
        ? {
          ...vehicle,
          plannedPosition: {
            deckId: position.vesselDeckId ?? position.deckId,
            xMm: position.xMm,
            yMm: position.yMm,
            rotationDeg: position.rotationDeg,
            loadingOrder: position.loadingOrder,
            unloadingOrder: position.unloadingOrder,
          },
        }
        : { ...vehicle, plannedPosition: null }
    }),
  }
  livePlanDetail.value = detail
  placementPlans.value = [detail, ...placementPlans.value.filter(item => Number(item.id) !== Number(detail.id))]
  if (String(selectedPlanId.value) !== String(detail.id)) {
    sceneLoader.acceptSavedPlan(detail.id)
    selectedPlanStopId.value = stopId.value
    selectedPlanId.value = detail.id
  }
}

// 5. 수정한 좌표를 백엔드에 저장한다.
async function savePlacement(items) {
  if (!stopId.value || !deckId.value || placementBusy.value) return
  placementBusy.value = true
  liveError.value = ''
  placementNotice.value = ''
  try {
    const plan = liveScene.value?.plan
    const rows = placementRows(items, plan)
    const canEditApprovedClosed = plan?.status === 'APPROVED'
      && liveScene.value?.rampState === 'CLOSED'
      && !liveScene.value?.rampFinalized
    if (!plan?.id || (plan.status !== 'DRAFT' && !canEditApprovedClosed)) {
      throw new Error('수정할 DRAFT를 먼저 선택해 주세요.')
    }
    const saved = await createPlacementRevision(plan.id, {
      revision: Number(plan.revision),
      placements: rows,
    })
    applySavedPlan(saved)
    placementNotice.value = '안전 검증을 통과한 새 배치 초안을 저장했어요.'
    placementValidation.value = null
  } catch (error) {
    placementFailure(error)
  } finally {
    placementBusy.value = false
  }
}

// 6. 저장된 배치안을 백엔드에서 검증한다.
async function validatePlacement() {
  placementRunError.value = ''
  const plan = liveScene.value?.plan
  if (!plan?.id || plan.status !== 'DRAFT' || placementBusy.value) {
    placementNotice.value = '먼저 배치 초안을 저장해 주세요.'
    return
  }
  if (!hasStoredPlacementCoordinates(livePlanDetail.value?.id === plan.id ? livePlanDetail.value : plan)) {
    placementActionFeedback.value = { error: true, message: '좌표가 있는 배치안을 먼저 생성해 주세요.' }
    return
  }
  placementBusy.value = true
  placementActionFeedback.value = null
  liveError.value = ''
  try {
    placementValidation.value = await validatePlacementPlan(plan.id, Number(plan.revision))
    placementNotice.value = placementValidation.value?.valid
      ? '배치 검증을 통과했어요.'
      : `배치 검증 실패 · ${placementValidationReason(placementValidation.value?.reason)}`
    placementActionFeedback.value = { error: !placementValidation.value?.valid, message: placementNotice.value }
  } catch (error) {
    placementValidation.value = null
    placementFailure(error)
    placementActionFeedback.value = { error: true, message: liveError.value }
    liveError.value = ''
  } finally {
    placementBusy.value = false
  }
}

async function reviseForReview() {
  const plan = livePlanDetail.value
  if (
    !plan?.id
    || plan.status !== 'APPROVED'
    || placementBusy.value
    || liveScene.value?.rampState !== 'CLOSED'
    || liveScene.value?.rampFinalized
    || deckDirty.value
  ) return

  placementBusy.value = true
  placementActionFeedback.value = null
  try {
    const placements = (plan.placements ?? []).map(row => ({
      reservationVehicleId: row.reservationVehicleId,
      deckId: row.vesselDeckId ?? row.deckId,
      xMm: row.xMm,
      yMm: row.yMm,
      rotationDeg: row.rotationDeg,
      isFixed: Boolean(row.isFixed),
      loadingOrder: row.loadingOrder,
      unloadingOrder: row.unloadingOrder,
    }))
    const draft = await createPlacementRevision(plan.id, { revision: Number(plan.revision), placements })
    applySavedPlan(draft)
    sceneMode.value = 'plan'
    placementValidation.value = null
    placementActionFeedback.value = { error: false, message: '새 초안을 만들었습니다. 배치 확정을 진행해 주세요.' }
  } catch (error) {
    placementFailure(error)
    placementActionFeedback.value = { error: true, message: liveError.value }
    liveError.value = ''
  } finally {
    placementBusy.value = false
  }
}

// 7. 검증된 배치안의 확정을 요청한다.
async function approvePlacement() {
  const plan = liveScene.value?.plan
  if (!plan?.id || plan.status !== 'DRAFT' || placementBusy.value) return
  // 좌표 없는 초안은 검증 API에 보내지 않는다. 최종 검증은 서버에서도 수행한다.
  if (!hasStoredPlacementCoordinates(livePlanDetail.value?.id === plan.id ? livePlanDetail.value : plan)) {
    placementActionFeedback.value = {
      error: true,
      message: '체크인·계근을 확인하고 현재 기항지 배치를 다시 생성해 주세요.',
    }
    return
  }
  placementBusy.value = true
  placementActionFeedback.value = null
  placementRunError.value = ''
  placementNotice.value = ''
  liveError.value = ''

  try {
    const revision = Number(plan.revision)
    placementActionFeedback.value = { error: false, message: '배치 안전 검증 중입니다.' }
    // 확정 API가 최신 입력 검증과 승인을 함께 수행한다. 별도 검증 요청을 중복하지 않는다.
    const current = liveScene.value?.plan
    if (current?.id !== plan.id || Number(current.revision) !== revision || current.status !== 'DRAFT') {
      throw new Error('선택한 계획이 변경되었습니다. 다시 확인해 주세요.')
    }
    const approved = await approvePlacementPlan(plan.id, revision)
    applySavedPlan(approved)
    sceneMode.value = 'plan'
    placementValidation.value = null
    placementNotice.value = ''
    placementActionFeedback.value = { error: false, message: '배치안을 확정했습니다.' }
  } catch (error) {
    placementFailure(error)
    placementActionFeedback.value = { error: true, message: liveError.value }
    liveError.value = ''
  } finally {
    placementBusy.value = false
  }
}

// ---------------------------------------------------------------------------
// 램프와 운항 동기화
// ---------------------------------------------------------------------------
function prepareUnload(id, forceAnimation = false) {
  const preview = deckPreview.value
  if (!preview?.holdForUnloading(id, forceAnimation)) return null
  return {
    complete: result => preview.playConfirmedUnloading(id, result?.transitEvent),
    cancel: () => preview.cancelHeldUnloading(id),
  }
}

function prepareBoarding(id, forceAnimation = false) {
  const preview = deckPreview.value
  if (!preview?.holdForBoarding(id, forceAnimation)) return null
  return {
    complete: () => preview.playConfirmedBoarding(id),
    cancel: () => preview.cancelHeldBoarding(id),
  }
}

async function executeTimelineAction() {
  if (['load', 'unload'].includes(operationsPanel.value?.sceneControls?.action)) {
    scenePlaybackSpeed.value = 4
    await nextTick()
  }
  await operationsPanel.value?.runSceneAction()
}

async function closeForDeparture() {
  if (!liveScene.value?.rampFinalized) {
    throw new Error('출항 전에 램프를 닫아 기항지 작업을 종료해 주세요.')
  }
  await deckPreview.value?.closeRampForDeparture()
}

function resumeAfterDepartureFailure() {
  deckPreview.value?.resumeOperationalRamp()
}

async function refreshAfterOperation({ voyageId: id, preferredStop }) {
  if (Number(voyageId.value) !== Number(id)) return
  const currentTrip = await getVesselVoyageDetail(id)
  if (Number(voyageId.value) !== Number(id)) return
  liveStops.value = currentTrip.stops ?? []
  if (preferredStop && liveStops.value.some(stop => Number(stop.id) === Number(preferredStop))) {
    stopId.value = Number(preferredStop)
  }
  await nextTick()
  if (!await sceneLoader.refresh()) throw new Error('배치 장면 재조회에 실패했습니다.')
}

async function refreshVehicleState({ voyageId: id }) {
  const stop = stopId.value
  const plan = selectedPlanId.value
  if (Number(voyageId.value) !== Number(id) || !stop || !liveScene.value) return

  // 차량 상태가 바뀌면 다른 배치안에 저장된 장면도 다시 조회해야 한다.
  sceneLoader.invalidate()
  const request = ++vehicleRefreshRequest
  const controller = new AbortController()
  const scene = await getSceneWithOnboardPositions(stop, controller.signal, plan)
  if (
    request !== vehicleRefreshRequest
    || String(stopId.value) !== String(stop)
    || String(selectedPlanId.value) !== String(plan)
    || Number(voyageId.value) !== Number(id)
  ) return

  if (String(scene.plan?.id ?? '') !== String(liveScene.value?.plan?.id ?? '')) {
    throw new Error('배치안이 변경되었습니다. 운항 상태를 다시 조회해 주세요.')
  }
  Object.assign(liveScene.value, {
    vehicles: scene.vehicles,
    lastBookedStopOrder: scene.lastBookedStopOrder,
    rampState: scene.rampState,
    rampFinalized: scene.rampFinalized,
  })
}

async function operateCurrentRamp(action) {
  const stop = stopId.value
  const voyage = voyageId.value
  const result = await operateVesselRamp(stop, action)
  if (stopId.value !== stop || voyageId.value !== voyage) return
  if (liveScene.value) Object.assign(liveScene.value, result)
  await refreshAfterOperation({ voyageId: voyage, preferredStop: null })
}

function selectDeckVehicle(id) {
  selectedId.value = id
}

</script>

<template>
  <AdminLayout
    role="선박 관리자"
    :title="isDashboard ? '선박 관리자 대시보드' : active.label"
    :menu="visibleMenu"
    :active="active.id"
    :destination="destination"
  >
    <template v-if="isLoadingPage">
      <p v-if="fieldSyncError" class="admin-panel" role="alert">{{ fieldSyncError }}</p>
      <p v-if="liveError" class="admin-panel" role="alert">{{ liveError }}</p>
      <p v-if="placementNotice" class="admin-panel" role="status">{{ placementNotice }}</p>

      <template v-if="signedIn">
        <div class="admin-panel vessel-query-panel">
          <div class="admin-panel-heading">
            <h2>운항 조회 조건</h2>
            <button
              v-if="demoResetAvailable"
              type="button"
              class="admin-outline demo-reset-button"
              :disabled="resettingDemo || creatingPlacement || placementBusy || searchingPlacement"
              :aria-busy="resettingDemo"
              @click="resetCurrentDemo"
            >
              {{ resettingDemo ? '초기화 중' : '시연 배치·운항 초기화' }}
            </button>
          </div>
          <DemoHistoryReset v-if="voyageId && stopId" :voyage-id="Number(voyageId)"
            :stop-id="Number(stopId)" kind="PLACEMENT"
            @reset="refreshAfterOperation({ voyageId: Number(voyageId), preferredStop: stopId })" />
          <div class="admin-filters vessel-query-filters">
            <label>
              날짜
              <input
                type="date"
                class="rw-select"
                :value="voyageDate"
                :disabled="creatingPlacement"
                @change="changeVoyageDate"
              >
            </label>
            <label>
              운항시간 (한국 시간)
              <UiDropdown
                :model-value="departure"
                :disabled="creatingPlacement || loadingVoyages || !departureOptions.length"
                :label="departure || (loadingVoyages ? '조회 중' : '운항시간 없음')"
                :options="departureOptions.map(value => ({ value, label: value }))"
                @update:model-value="changeDeparture"
              />
            </label>
            <label>
              항차
              <UiDropdown
                v-model="voyageId"
                :disabled="creatingPlacement || loadingVoyages || !voyageOptions.length"
                :label="voyageLabel(voyageOptions.find(item => Number(item.voyageId) === Number(voyageId)))"
                :options="voyageOptions.map(item => ({ value: Number(item.voyageId), label: voyageLabel(item) }))"
              />
            </label>
            <label>
              기항지
              <UiDropdown
                v-model="stopId"
                :disabled="creatingPlacement || loadingStops || !liveStops.length"
                :label="liveStops.find(item => item.id === stopId)?.portName ?? '기항지 없음'"
                :options="liveStops.map(item => ({ value: item.id, label: `${item.stopOrder} · ${item.portName}` }))"
              />
            </label>
            <div class="plan-search-group">
              <label>
                배치안
                <UiDropdown
                  v-model="selectedPlanId"
                  :disabled="!placementPlans.length || creatingPlacement"
                  :label="selectedPlanId ? '#' + selectedPlanId : '저장된 배치안 없음'"
                  :options="placementPlans.map(plan => ({ value: plan.id, label: '#' + plan.id + ' · ' + plan.status }))"
                />
              </label>
              <button
                type="button"
                class="admin-action placement-task-button"
                :disabled="!stopId || searchingPlacement || creatingPlacement || deckEditing"
                :aria-busy="searchingPlacement"
                @click="searchPlacement()"
              >
                {{ searchingPlacement ? '조회 중' : '검색하기' }}
              </button>
            </div>
            <button
              v-if="stopId && !historicalStop && ((!sceneControlsVisible && !timelineActive) || !dimensions || !coordinateContractVerified)"
              type="button"
              class="admin-action placement-task-button"
              :disabled="creatingPlacement || searchingPlacement || deckEditing || liveScene?.rampFinalized"
              @click="runPlacement()"
            >
              {{ creatingPlacement ? '배치 생성 중' : '배치 알고리즘 실행' }}
            </button>
            <button
              v-if="stopId && !historicalStop && !sceneControlsVisible && !timelineActive && Number(currentSceneStop?.stopOrder) > 1"
              type="button"
              class="admin-action placement-task-button"
              :disabled="creatingPlacement || searchingPlacement || deckEditing || liveScene?.rampFinalized"
              @click="runRearrangementPlacement()"
            >
              {{ creatingPlacement ? '재배치 중' : '잔류 기준 재배치' }}
            </button>
          </div>
        </div>

        <section v-if="intermediateWithoutPlan" class="admin-panel" role="status">
          <template v-if="currentSceneStop?.status === 'SCHEDULED'">
            <strong>{{ currentSceneStop.portName }} · 저장된 배치안 없음</strong>
            <p>첫 기항지에서 배치 생성·확정 후 운항을 시작하세요. 중간 기항지는 도착, 하선 처리, 승선 개방 후 재배치할 수 있습니다.</p>
            <button
              v-if="firstSceneStop"
              type="button"
              class="admin-action placement-task-button"
              :disabled="creatingPlacement || deckEditing"
              @click="stopId = firstSceneStop.id"
            >첫 기항지로 이동</button>
          </template>
          <template v-else>
            <strong>{{ currentSceneStop?.portName }} · 저장된 배치안 없음</strong>
            <p>현재 기항지의 하선 처리와 승선 개방을 마치면 잔류 차량 기준으로 재배치할 수 있습니다.</p>
            <button
              type="button"
              class="admin-action placement-task-button"
              :disabled="!canRequestIntermediateReplan"
              @click="runRearrangementPlacement()"
            >잔류 기준 재배치</button>
          </template>
        </section>

        <PlacementAreaSummary
          v-if="signedIn && stopId"
          :stop-id="Number(stopId)"
          :revision="reloadScene"
        />

        <!-- 운영 운항 제어와 고객 승선 호출은 운영 메뉴에서만 연결한다. -->
        <VoyageOperationsPanel
          v-if="signedIn && voyageId && stopId && !operationsSidebarActive"
          v-show="(!sceneControlsActive && !timelineActive) || !dimensions || !coordinateContractVerified"
          ref="operationsPanel"
          :voyage-id="Number(voyageId)"
          :stop-id="Number(stopId)"
          :stops="liveStops"
          :vehicles="liveScene?.vehicles ?? []"
          :plan="livePlanDetail ?? liveScene?.plan ?? null"
          :scene-ready="String(loadedSceneStopId) === String(stopId) && !!liveScene"
          :plan-ready="String(plansLoadedStopId) === String(stopId)"
          :placement-busy="placementBusy || creatingPlacement"
          :placement-dirty="deckDirty"
          :placement-feedback="placementActionFeedback"
          :ramp-open="liveScene?.rampState === 'OPEN'"
          :ramp-finalized="liveScene?.rampFinalized === true"
          :on-ramp="operateCurrentRamp"
          :on-updated="refreshAfterOperation"
          :on-vehicle-updated="refreshVehicleState"
          :on-replan="replanCurrentStop"
          :on-revise="reviseForReview"
          :prepare-boarding="prepareBoarding"
          :prepare-unload="prepareUnload"
          :close-for-departure="closeForDeparture"
          :resume-after-departure-failure="resumeAfterDepartureFailure"
          @progress="operationProgress = $event"
          @generate-placement="runPlacement"
          @approve-plan="approvePlacement"
        />
        <p
          v-if="signedIn && voyageDate && !loadingVoyages && !scheduleError && !liveVoyages.length"
          class="admin-panel"
          role="status"
        >
          운항 없음 · 차량 0대
        </p>
        <p v-if="scheduleError" class="admin-panel" role="alert">{{ scheduleError }}</p>
        <p v-if="placementRunError" role="alert">
          {{
            placementRunError.includes('Placement plans for a departed or closed stop')
              ? '종료된 기항지의 배치안은 변경할 수 없습니다.'
              : placementRunError
          }}
        </p>
        <p
          v-if="stopId && plansLoadedStopId === stopId && !selectedPlanId && !creatingPlacement && !placementRunError"
          class="admin-panel"
          role="status"
        >
          이 기항지에 저장된 배치안이 없습니다.
        </p>
        <p v-if="placementRunNotice" class="admin-panel" role="status">{{ placementRunNotice }}</p>
        <p v-if="placementGeneration?.paused" class="admin-panel" role="status">
          배치 작업 상태 조회가 중단되었습니다.
          <button type="button" class="auth-outline" @click="resumePlacementGeneration">상태 다시 조회</button>
        </p>
        <div v-if="showInitialSceneLoading || (liveScene && !dimensions) || (placementGeneration && (!dimensions || !coordinateContractVerified))" class="scene-status">
          <span v-if="placementGeneration && (!dimensions || !coordinateContractVerified)" role="status">
            배치 생성 중 · {{ placementGeneration.vehicleCount == null ? '차량 수 확인 중' : placementGeneration.vehicleCount + '대' }}
          </span>
          <span v-else-if="showInitialSceneLoading" role="status">선박 제원과 배치안 조회 중</span>
          <span v-else-if="liveScene && !dimensions">표시할 갑판 제원이나 경계 좌표가 없습니다.</span>
        </div>

        <details v-if="unmappedVisualVehicles.length" class="admin-panel">
          <summary>외형 미등록 차량 {{ unmappedVisualVehicles.length }}대 · 제원 박스로 표시</summary>
          <ul>
            <li v-for="model in unmappedVisualModels" :key="model.id">
              모델 {{ model.id }} · {{ model.count }}대 · {{ model.issue }}
            </li>
          </ul>
        </details>
        <p v-if="!coordinateContractVerified" class="admin-panel" role="alert">
          갑판 좌표 기준을 확인할 수 없어 실제 배치 표시와 편집을 중지했습니다.
        </p>
        <p
          v-if="missingScenePositions && String(loadedSceneStopId) === String(stopId)"
          class="admin-panel"
          role="status"
        >
          신규 승선 대기 {{ missingScenePositions }}대는 현재 배치 좌표가 없어 모델에 표시되지 않습니다.
          현재 기항지 배치를 생성하거나 재배치해 주세요.
        </p>
        <p
          v-if="unverifiedOnboardCount && String(loadedSceneStopId) === String(stopId)"
          class="admin-panel"
          role="status"
        >
          선적 차량 {{ unverifiedOnboardCount }}대의 실제 좌표를 승인 기록과 대조할 수 없어 모델에서 제외했습니다.
        </p>

        <section v-if="liveStops.length" class="admin-panel route-monitor">
          <h3>운항 중 모니터링 · 기항 순서</h3>
          <p v-if="bookedTerminal && routeTerminal && bookedTerminal.id !== routeTerminal.id" class="vessel-detail-note">
            예약 도착 범위는 {{ bookedTerminal.portName }}까지이며, 실제 운항 종점은 {{ routeTerminal.portName }}입니다.
          </p>
          <ol>
            <li v-for="stop in monitorStops" :key="stop.id" :class="{ current: Number(stop.id) === Number(stopId) }">
              {{ stop.stopOrder }}. {{ stop.portName }}
              <small v-if="Number(stop.id) === Number(stopId)">선택 기항지</small>
              <small v-else>{{ ({ SCHEDULED: '예정', ARRIVED: '도착', BOARDING: '승선 중', DEPARTED: '출항', COMPLETED: '완료' })[stop.status] ?? stop.status }}</small>
            </li>
          </ol>
        </section>
        <VesselDeckPreview
          :port-name="currentSceneStop?.portName ?? ''"
          v-if="dimensions && coordinateContractVerified"
          ref="deckPreview"
          v-model:roof-visible="roofVisible"
          :key="[active.id, liveScene?.vessel?.id, stopId, deckId, showingOnboard].join(':')"
          :operational-ramp-open="Boolean(operationalRampOpen)"
          :ramp-state="liveScene?.rampState ?? 'CLOSED'"
          :ramp-finalized="liveScene?.rampFinalized === true"
          :operate-ramp="action => operateVesselRamp(stopId, action)"
          :dimensions="dimensions"
          :vehicles="liveVehicles"
          :trip-id="String(stopId)"
          :selected-id="selectedId"
          :plan="showingOnboard ? null : liveScene?.plan"
          :route-proof="showingOnboard ? null : liveScene?.plan?.routeProof"
          :read-only="showingOnboard"
          :boarding-stop-order="showingOnboard ? null : (Number(currentSceneStop?.stopOrder) || null)"
          :unloading-stop-order="['ARRIVED', 'BOARDING'].includes(currentSceneStop?.status) ? Number(currentSceneStop.stopOrder) : null"
          :busy="placementBusy || creatingPlacement"
          :generation="placementGeneration"
          :generation-modal="sceneControlsVisible || timelineActive"
          :sidebar-layout="operationsSidebarActive"
          :can-approve="placementValidation?.valid === true"
          :validation-result="placementValidation"
          :placement-feedback="placementActionFeedback"
          :playback-speed="sceneControlsActive || timelineActive ? scenePlaybackSpeed : 1"
          @ramp-changed="liveScene && Object.assign(liveScene, $event)"
          @select="selectDeckVehicle"
          @editing-change="deckEditing = $event"
          @dirty-change="deckDirty = $event"
          @save-placement="savePlacement"
          @validate-placement="validatePlacement"
          @approve-placement="approvePlacement"
        >
          <template v-if="timelineActive" #operations-timeline>
            <SceneOperationTimeline :controls="operationsPanel?.sceneControls" :stop-id="stopId" v-model:speed="scenePlaybackSpeed"
              @execute="executeTimelineAction" @call="operationsPanel?.requestSceneCall()"
              @recall="operationsPanel?.recallSceneCall()" @skip="operationsPanel?.skipSceneCall()"
              @process-call="operationsPanel?.processSceneCall()" />
          </template>
          <template v-if="operationsSidebarActive" #operations-sidebar>
            <VoyageOperationsPanel
              ref="operationsPanel"
              :voyage-id="Number(voyageId)" :stop-id="Number(stopId)"
              :stops="liveStops" :vehicles="liveScene?.vehicles ?? []"
              :plan="livePlanDetail ?? liveScene?.plan ?? null"
              :scene-ready="String(loadedSceneStopId) === String(stopId) && !!liveScene"
              :plan-ready="String(plansLoadedStopId) === String(stopId)"
              :placement-busy="placementBusy || creatingPlacement" :placement-dirty="deckDirty"
              :placement-feedback="placementActionFeedback"
              :ramp-open="liveScene?.rampState === 'OPEN'" :ramp-finalized="liveScene?.rampFinalized === true"
              :on-ramp="operateCurrentRamp" :on-updated="refreshAfterOperation"
              :on-vehicle-updated="refreshVehicleState" :on-replan="replanCurrentStop" :on-revise="reviseForReview"
              :prepare-boarding="prepareBoarding"
              :prepare-unload="prepareUnload" :close-for-departure="closeForDeparture"
              :resume-after-departure-failure="resumeAfterDepartureFailure"
              @progress="operationProgress = $event" @generate-placement="runPlacement" @approve-plan="approvePlacement"
            />
          </template>
          <template v-if="sceneControlsActive && signedIn && voyageId && stopId" #operations-toolbar>
            <SceneOperationsOverlay
              :controls="operationsPanel?.sceneControls"
              :plan-status="String(loadedSceneStopId) === String(stopId) ? liveScene?.plan?.status ?? '' : ''"
              :can-generate="Boolean(liveScene && !historicalStop && !creatingPlacement && !placementBusy && !liveScene.rampFinalized && !deckDirty)"
              :can-edit="Boolean(!showingOnboard && !historicalStop && !placementBusy && !creatingPlacement
                && liveScene?.rampState === 'CLOSED' && !liveScene?.rampFinalized
                && ['DRAFT', 'APPROVED'].includes(liveScene?.plan?.status))"
              :can-approve="Boolean(!historicalStop && !placementBusy && !creatingPlacement && !deckDirty
                && liveScene?.plan?.status === 'DRAFT'
                && hasStoredPlacementCoordinates(livePlanDetail?.id === liveScene?.plan?.id ? livePlanDetail : liveScene?.plan))"
              :editing="deckEditing" :dirty="deckDirty" :busy="placementBusy || creatingPlacement"
              v-model:speed="scenePlaybackSpeed"
              @generate="runPlacement()" @edit="deckPreview?.startManualEdit()"
              @save="deckPreview?.saveManualPlacement()" @approve="approvePlacement()"
              @execute="operationsPanel?.runSceneAction()" @call="operationsPanel?.requestSceneCall()"
              @vehicle="operationsPanel?.runIndividualVehicle($event)"
              @recall="operationsPanel?.recallSceneCall()" @skip="operationsPanel?.skipSceneCall()"
              @process-call="operationsPanel?.processSceneCall()"
            />
          </template>
        </VesselDeckPreview>

        <section v-if="!showingOnboard && selectedUnplacedVehicles.length" class="admin-panel" aria-label="미배치 차량 사유">
          <h3>미배치 차량과 사유</h3>
          <p class="vessel-detail-note">미배치 차량은 좌표가 없어 3D 모델에 표시되지 않습니다.</p>
          <ul>
            <li v-for="item in selectedUnplacedVehicles" :key="item.reservationVehicleId">
              {{ item.plate || ('차량 ID ' + item.reservationVehicleId) }}
              · {{ unplacedReasonLabel(item.reasonCode) }}
              <pre v-if="item.details && Object.keys(item.details).length">{{ JSON.stringify(item.details, null, 2) }}</pre>
            </li>
          </ul>
        </section>

        <details class="admin-panel vessel-detail-section">
          <summary>선박·갑판 및 중량 상세</summary>
          <template v-if="dimensions">
            <div class="vessel-spec-groups">
            <section class="vessel-spec-group">
              <h3>선박 제원</h3>
              <dl class="vessel-spec-grid">
              <div><dt>선박</dt><dd>{{ liveScene.vessel.name }}</dd></div>
              <div><dt>배치 상태</dt><dd>{{ liveScene.plan?.status ?? '승인 배치안 없음' }}</dd></div>
              <div><dt>선체</dt><dd>{{ formatDeckNumber(dimensions.lengthMm) }} × {{ formatDeckNumber(dimensions.widthMm) }} mm</dd></div>
              <div><dt>선체 깊이</dt><dd>{{ liveScene.vessel.depthMm == null ? '미등록' : `${formatDeckNumber(liveScene.vessel.depthMm)} mm` }}</dd></div>
              </dl>
            </section>
            <section class="vessel-spec-group">
              <h3>갑판 제원</h3>
              <dl class="vessel-spec-grid">
              <div><dt>갑판</dt><dd>{{ formatDeckNumber(dimensions.deckLengthMm) }} × {{ formatDeckNumber(dimensions.deckWidthMm) }} mm</dd></div>
              <div v-if="deck.maxWeightKg != null"><dt>차량 중량 예산</dt><dd>{{ formatDeckNumber(deck.maxWeightKg) }} kg</dd></div>
              <div v-if="deck.usableVehicleAreaMm2 != null"><dt>예약 가능 면적</dt><dd>{{ formatDeckNumber(deck.usableVehicleAreaMm2 / 1e6) }} m²</dd></div>
              </dl>
            </section>
            <section class="vessel-spec-group">
              <h3>차량 중량</h3>
              <dl class="vessel-spec-grid">
              <div><dt>표시 차량</dt><dd>{{ measuredSummary.count }}대</dd></div>
              <div><dt>계근 확인 / 미확인</dt><dd>{{ measuredSummary.measuredCount }}대 / {{ measuredSummary.unknownCount }}대</dd></div>
              <div><dt>실측 중량 합계</dt><dd>{{ formatDeckNumber(measuredSummary.weightKg) }} kg</dd></div>
              </dl>
            </section>
            </div>
            <p class="vessel-detail-note">
              차량 외형은 실제 제원의 80%, 점유 바닥은 100%로 표시합니다. 바닥 색상은 차량별 실측 중량을 나타냅니다.
            </p>
          </template>
          <div v-if="balance && balance.count === measuredSummary.measuredCount && balance.totalWeightKg === measuredSummary.weightKg" class="moment-offset-summary">
            <p class="vessel-detail-note">
            모멘트 계산 기준 · 주차 구역 중앙 X {{ formatDeckNumber(balance.reference.reference_x_mm) }} mm ·
            Z {{ formatDeckNumber(balance.reference.reference_z_mm) }} mm
            </p>
            <div class="moment-offset-grid">
              <MomentOffsetChart
                axis="횡방향"
                negative-direction="좌현"
                positive-direction="우현"
                :offset-m="balance.transverseOffsetM"
                :moment-kg-m="balance.transverseKgM"
                :min-m="balance.physicalRange.transverse.minM"
                :max-m="balance.physicalRange.transverse.maxM"
                :reference-text="`기준선 X 0 mm · 갑판 중앙 · ${balance.count}대 / 실측 ${formatDeckNumber(balance.totalWeightKg)} kg`"
              />
              <MomentOffsetChart
                axis="종방향"
                negative-direction="선수"
                positive-direction="선미"
                reference-label="주차 구역 중앙"
                :offset-m="balance.longitudinalOffsetM"
                :moment-kg-m="balance.longitudinalKgM"
                :min-m="balance.physicalRange.longitudinal.minM"
                :max-m="balance.physicalRange.longitudinal.maxM"
                :auxiliary-offset-m="(dimensions.deckLengthMm / 2 - balance.reference.reference_z_mm) / 1000"
                auxiliary-label="갑판 중앙"
                :auxiliary-coordinate-text="`Z ${formatDeckNumber(dimensions.deckLengthMm / 2)} mm`"
                reverse-axis
                :reference-text="`주차 구역 중앙 Z ${formatDeckNumber(balance.reference.reference_z_mm)} mm · ${balance.count}대 / 실측 ${formatDeckNumber(balance.totalWeightKg)} kg`"
              />
            </div>
            <p class="vessel-detail-note">X는 좌현에서 우현으로 증가하며 API X=갑판 폭의 절반이 갑판 중앙입니다. Z는 선수에서 선미로 증가합니다. 갑판 중앙 눈금은 갑판 길이의 절반으로 계산한 기하학적 중앙이며 균형 목표나 안전 기준이 아닙니다. 그래프 양 끝은 layout_data 갑판 경계에 따른 갑판의 물리적 범위이며 안전 허용치를 뜻하지 않습니다.</p>
          </div>
          <p v-if="selectedPlanCounts" class="vessel-detail-note">
            선택 배치안 집계 · 입력 {{ selectedPlanCounts.input ?? '—' }}대 ·
            배치 {{ selectedPlanCounts.placed ?? '—' }}대 · 미배치 {{ selectedPlanCounts.unplaced ?? '—' }}대
          </p>
          <p v-if="selectedUnplacedVehicles.length" class="vessel-detail-note">
            미배치 차량 · {{ selectedUnplacedVehicles.map(v => v.plateNumber || v.reservationVehicleId || v.id).join(', ') }}
          </p>
          <p v-if="nextStop" class="vessel-detail-note">
            다음 기항지 · {{ nextStop.stopOrder }} · {{ nextStop.portName }}
          </p>
        </details>
      </template>
    </template>

    <AdminLiveDashboard v-else-if="isDashboard" kind="vessel" :destination="destination" />

    <VesselSchedulePanel v-else-if="isSchedule" :destination="destination" />

    <template v-else-if="isPassengers">
      <template v-if="signedIn">
        <div class="admin-panel admin-filters">
          <label>
            운항일
            <input type="date" class="rw-select" v-model="voyageDate">
          </label>
          <label>
            운항시간 (한국 시간)
            <UiDropdown :model-value="departure" :disabled="loadingVoyages || !departureOptions.length"
              :label="departure || '운항시간 없음'" :options="departureOptions.map(value => ({ value, label: value }))"
              @update:model-value="changeDeparture" />
          </label>
          <label>
            항차
            <UiDropdown
              v-model="voyageId"
              :disabled="loadingVoyages || !voyageOptions.length"
              :label="voyageLabel(voyageOptions.find(item => Number(item.voyageId) === Number(voyageId)))"
              :options="voyageOptions.map(item => ({ value: Number(item.voyageId), label: voyageLabel(item) }))"
            />
          </label>
          <label>
            기항지
            <UiDropdown
              v-model="stopId"
              :disabled="loadingStops || !liveStops.length"
              :label="liveStops.find(item => item.id === stopId)?.portName ?? '기항지 없음'"
              :options="liveStops.map(item => ({ value: item.id, label: `${item.stopOrder} · ${item.portName}` }))"
            />
          </label>
          <p v-if="scheduleError" role="alert">{{ scheduleError }}</p>
        </div>
        <VesselManifestPanel v-if="stopId" :stop-id="stopId" />
        <PassengerOperationsPanel
          v-if="voyageId && stopId"
          :voyage-id="Number(voyageId)"
          :stop-id="Number(stopId)"
        />
      </template>
    </template>

    <template v-else-if="isBoarding || isCamera">
      <template v-if="signedIn">
        <div class="admin-panel admin-filters">
          <label>
            운항일
            <input type="date" class="rw-select" v-model="voyageDate">
          </label>
          <label>
            운항시간 (한국 시간)
            <UiDropdown :model-value="departure" :disabled="loadingVoyages || !departureOptions.length"
              :label="departure || '운항시간 없음'" :options="departureOptions.map(value => ({ value, label: value }))"
              @update:model-value="changeDeparture" />
          </label>
          <label>
            항차
            <UiDropdown
              v-model="voyageId"
              :disabled="creatingPlacement || loadingVoyages || !voyageOptions.length"
              :label="voyageLabel(voyageOptions.find(item => Number(item.voyageId) === Number(voyageId)))"
              :options="voyageOptions.map(item => ({ value: Number(item.voyageId), label: voyageLabel(item) }))"
            />
          </label>
          <label>
            기항지
            <UiDropdown
              v-model="stopId"
              :disabled="creatingPlacement || loadingStops || !liveStops.length"
              :label="liveStops.find(item => item.id === stopId)?.portName ?? '기항지 없음'"
              :options="liveStops.map(item => ({ value: item.id, label: `${item.stopOrder} · ${item.portName}` }))"
            />
          </label>
          <p v-if="scheduleError" role="alert">{{ scheduleError }}</p>
        </div>
        <VesselManifestPanel v-if="isBoarding && stopId" :stop-id="stopId" />
        <VesselUnloadingManifest v-if="isCamera && voyageId && stopId"
          :voyage-id="Number(voyageId)" :stop-id="Number(stopId)" />
        <LivePlatePanel
          :key="isBoarding ? 'boarding' : 'unloading'"
          :mode="isBoarding ? 'boarding' : 'unloading'"
          :voyage-stop-id="stopId"
          :voyage-id="Number(voyageId) || null"
          :port-id="Number(currentSceneStop?.portId) || null"
          @demo-reset="refreshAfterOperation({ voyageId: Number(voyageId), preferredStop: stopId })"
        />
      </template>
    </template>

    <p v-else class="admin-panel" role="status">메뉴를 선택해 주세요.</p>
  </AdminLayout>
</template>

<style scoped src="../../styles/pages/admin/vessel.css"></style>
<style scoped src="../../styles/pages/admin/vessel-admin-view.css"></style>

<style scoped>
.route-monitor ol {
  display: flex;
  flex-wrap: wrap;
  gap: .6rem;
  list-style: none;
  padding: 0;
}
.route-monitor li { border: 1px solid #b9cde1; border-radius: .6rem; padding: .5rem .8rem; }
.route-monitor li.current { background: #1767e8; color: white; }
.route-monitor small { margin-left: .35rem; }
.placement-panel-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin: 0 0 18px;
  padding-bottom: 10px;
  border-bottom: 1px solid #c3d2e2;
}
.placement-panel-tabs button {
  border: 1px solid #b5c9df;
  background: white;
  color: #184575;
  border-radius: 8px;
  padding: 9px 15px;
  font-weight: 700;
  cursor: pointer;
}
.placement-panel-tabs button.active {
  background: #1767e8;
  border-color: #1767e8;
  color: white;
}
</style>
