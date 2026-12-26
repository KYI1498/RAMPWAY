<script setup>
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAdminAuthStore } from '../../stores/adminAuth'
import {
  approvePlacementPlan,
  createPlacementRevision,
  createVesselPlacementJob,
  getPlacementPlan,
  getVesselAdminSummary,
  getVesselPlacementInput,
  getVesselPlacementJobResult,
  getVesselPlacementGenerationProgress,
  getActiveVesselPlacementGeneration,
  getVesselPlacementPlanDetail,
  getVesselPlacementPlans,
  getVesselPlacementScene,
  getVesselVoyageDetail,
  getVesselWhitelistSpace,
  operateVesselRamp,
  validatePlacementPlan,
} from '../../services/adminVesselScene'
import { resolveSceneVisualModel } from './sceneVisualModel.js'
import { comparePlacementVehicleInputs } from './placementInputComparison.js'
import { watchPlacementScene } from './placementSceneLoader.js'
import { listVesselBoardingUpdates } from '../../services/boardingCalls'
import { createBoardingPoller } from './boardingPoller.js'
import { onboardScene, onboardSceneVehicles, resolveOnboardPositions } from './onboardScene.js'
import { isOperationalRampOpen } from './operationalRamp.js'
import { runExclusiveAction } from './placementActions.js'
import { mergePlacementRevisionRows, placementLayoutCoordinates } from './placementRevisionCoordinates.js'
import { createPlacementPlayback } from './placementPlayback.js'
import { resolveSceneDimensions, resolveScenePosition } from './vesselDeckModels.js'
import AdminLayout from './AdminLayout.vue'
import BoardingCallPanel from './BoardingCallPanel.vue'
import AdminLiveDashboard from './AdminLiveDashboard.vue'
import LivePlatePanel from './LivePlatePanel.vue'
import PassengerOperationsPanel from './PassengerOperationsPanel.vue'
import PlacementAreaSummary from './PlacementAreaSummary.vue'
import VesselCapacity from './VesselCapacity.vue'
import VoyageOperationsPanel from './VoyageOperationsPanel.vue'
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
  { id: 'demo', label: '시연용', icon: 'mdi-play-circle-outline' },
  { id: 'boarding', label: '승선 관리', icon: 'mdi-account-outline' },
  { id: 'loading', label: '차량 배치 관제', icon: 'mdi-car-outline' },
  { id: 'passengers', label: '여객 승하선', icon: 'mdi-account-group-outline' },
  { id: 'camera', label: '하선 관리', icon: 'mdi-cctv' },
]

const TRIPS = [
  {
    id: 'v2',
    time: '14:20',
    route: 'RW03 (인천 → 소이작)',
    ship: '대부고속페리호',
    approvalStatus: '승인 대기',
    status: '탑승 중',
    passengers: 72,
    passengerCapacity: 180,
    loaded: 24,
    waiting: 4,
    vehicleCapacity: 32,
  },
  {
    id: 'v1',
    time: '08:00',
    route: 'RW01 (인천 → 자월)',
    ship: '대부고속페리호',
    approvalStatus: '승인 완료',
    status: '운항 완료',
    passengers: 91,
    passengerCapacity: 180,
    loaded: 20,
    waiting: 0,
    vehicleCapacity: 32,
  },
  {
    id: 'v3',
    time: '16:30',
    route: 'RW04 (소이작 → 인천)',
    ship: '대부고속페리호',
    approvalStatus: '승인 대기',
    status: '출항 예정',
    passengers: 0,
    passengerCapacity: 180,
    loaded: 0,
    waiting: 2,
    vehicleCapacity: 32,
  },
]

const PASSENGERS = [
  { id: 'RW-20261214-0001', trip: 'v2', name: '김*현', count: 2, status: '탑승 완료', time: '10:02' },
  { id: 'RW-20261214-0002', trip: 'v2', name: '이*진', count: 4, status: '탑승 완료', time: '10:05' },
  { id: 'RW-20261214-0007', trip: 'v2', name: '박*수', count: 2, status: '탑승 대기', time: '—' },
]

const ACTIVITY = [
  { time: '14:15', text: 'RW03 (인천 → 소이작) · 차량 적재 배치 확인 중' },
  { time: '14:02', text: 'RW03 (인천 → 소이작) · 여객 탑승 시작' },
]

const nextTrip = TRIPS[0]

const metrics = [
  { label: '오늘 운항', value: `${TRIPS.length}편`, section: 'schedule', icon: 'mdi-ferry', tone: 'blue' },
  { label: '다음 출항', value: nextTrip.time, section: 'schedule', icon: 'mdi-clock-outline', tone: 'blue' },
  { label: '탑승 여객', value: `${nextTrip.passengers}명`, section: 'boarding', icon: 'mdi-account-group-outline', tone: 'purple' },
  { label: '적재 차량', value: `${nextTrip.loaded}대`, section: 'loading', icon: 'mdi-car-outline', tone: 'green' },
]

const koreaDate = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
})
const departureTime = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Seoul',
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
})

// ---------------------------------------------------------------------------
// 화면 모드 · 항차/기항지 조회 상태
// ---------------------------------------------------------------------------
const active = computed(() => MENU.find(item => item.id === route.query.section) ?? MENU.find(item => item.id === 'loading'))
const isDashboard = computed(() => active.value.id === 'dashboard')
const isDemoPage = computed(() => active.value.id === 'demo')
const isLoadingPage = computed(() => active.value.id === 'loading' || isDemoPage.value)
const isSchedule = computed(() => active.value.id === 'schedule')
const isCamera = computed(() => active.value.id === 'camera')
const isBoarding = computed(() => active.value.id === 'boarding')
const isPassengers = computed(() => active.value.id === 'passengers')
const needsCameraSchedule = computed(() => (
  isLoadingPage.value || isBoarding.value || isCamera.value || isPassengers.value
))

const tripId = ref(nextTrip.id)
const trip = computed(() => TRIPS.find(item => item.id === tripId.value) ?? nextTrip)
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
const loadingVoyages = ref(false)
const loadingStops = ref(false)
const scheduleError = ref('')

const operationProgress = ref(null)
const deckPreview = ref(null)
const operationsPanel = ref(null)
const operationalRampOpen = computed(() => isDemoPage.value
  ? isOperationalRampOpen(operationProgress.value, stopId.value)
  : Boolean(stopId.value && ['ARRIVED', 'BOARDING'].includes(currentSceneStop.value?.status)
      && liveScene.value?.rampState === 'OPEN'))

watch(voyageId, () => {
  operationProgress.value = null
})

// ---------------------------------------------------------------------------
// 배치안 · 작업 · 3D 씬 상태
// ---------------------------------------------------------------------------
const placementPlans = ref([])
const selectedPlanId = ref(validId(route.query.planId))
const selectedPlanStopId = ref(stopId.value)
const plansLoadedStopId = ref(null)
const placementJob = ref(null)
const placementRunCounts = ref(null)
const placementRunError = ref('')
const placementRunNotice = ref('')
const selectedPlanInputComparison = ref(null)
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
const reloadPlanComparison = ref(0)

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

const showDemoScene = ref(false)
const skipDemoAnimations = ref(false)
const demoScene = ref(null)
const demoRevision = ref(0)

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
  return Number.isFinite(date.getTime()) ? departureTime.format(date) : '미정'
}

const departureOptions = computed(() => (
  [...new Set(liveVoyages.value.map(timeOf))].sort((a, b) => a.localeCompare(b))
))
const voyageOptions = computed(() => liveVoyages.value.filter(row => timeOf(row) === departure.value))

const historicalStop = computed(() => {
  const voyage = liveVoyages.value.find(row => Number(row.voyageId) === voyageId.value)
  const stop = liveStops.value.find(row => row.id === stopId.value)
  return ['COMPLETED', 'CANCELLED'].includes(voyage?.status)
    || ['DEPARTED', 'COMPLETED', 'CANCELLED'].includes(stop?.status)
})

const currentSceneStop = computed(() => liveStops.value.find(s => Number(s.id) === Number(stopId.value)))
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
    || (sceneMode.value === 'auto' && !(liveScene.value?.plan?.id && String(loadedSceneStopId.value) === String(stopId.value)))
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

  const plan = livePlanDetail.value
  const placements = new Map((plan?.placements ?? []).map(row => [String(row.reservationVehicleId), row]))
  const savedVehicles = new Map((plan?.inputSnapshot?.vehicles ?? []).map(row => [String(row.id), row]))

  const vehicles = historicalStop.value && plan
    ? [...placements].map(([id, row]) => ({
      ...savedVehicles.get(id),
      ...row,
      id,
      status: savedVehicles.get(id)?.status ?? null,
      actualWeightKg: savedVehicles.get(id)?.actualWeightKg ?? row.weightKg,
      plannedPosition: { ...row, deckId: row.vesselDeckId },
    }))
    : showingOnboard.value
      ? onboardSceneVehicles(liveScene.value?.vehicles ?? [], currentSceneStop.value?.stopOrder)
      : (liveScene.value?.vehicles ?? [])

  const visibleVehicles = [...vehicles]
  if (sceneMode.value === 'auto' && canShowOnboard.value && !showingOnboard.value && !historicalStop.value) {
    const present = new Set(visibleVehicles.filter(v => v.plannedPosition).map(v => String(v.id)))
    for (const vehicle of onboardSceneVehicles(liveScene.value?.vehicles ?? [], currentSceneStop.value?.stopOrder)) {
      if (!present.has(String(vehicle.id))) {
        visibleVehicles.push({ ...vehicle, useOnboardPosition: true })
      }
    }
  }

  return visibleVehicles.flatMap(vehicle => {
    const useOnboardPosition = showingOnboard.value || vehicle.useOnboardPosition === true
    const position = useOnboardPosition ? vehicle.onboardPosition : vehicle.plannedPosition
    if (!position || Number(position.deckId) !== Number(deckId.value) || position.xMm == null || position.yMm == null) {
      return []
    }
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

    const planPlacement = useOnboardPosition ? null : placements.get(String(vehicle.id))
    const visual = resolveSceneVisualModel(vehicle.visualModelKey)
    return [{
      ...vehicle,
      id: String(vehicle.id),
      plate: vehicle.plateNumber,
      type: vehicle.vehicleType,
      visualModelKey: vehicle.visualModelKey ?? null,
      modelKey: visual.modelKey,
      visualModelIssue: visual.issue,
      actualWeightKg,
      status,
      scenePosition: position,
      loadingOrder: planPlacement?.loadingOrder ?? position.loadingOrder ?? vehicle.loadingOrder ?? null,
      unloadingOrder: planPlacement?.unloadingOrder ?? position.unloadingOrder ?? vehicle.unloadingOrder ?? null,
      locked: useOnboardPosition || historicalStop.value || status === 'LOADED' || Boolean(planPlacement?.isFixed),
      placement: {
        ...resolveScenePosition(current, ...placementLayoutCoordinates(current, x, second)),
        rotationDeg: 0,
      },
      order: position.loadingOrder == null ? undefined : Number(position.loadingOrder),
    }]
  })
})

const sceneVehicleCount = computed(() => liveVehicles.value.length)
const unmappedVisualVehicles = computed(() => (liveScene.value?.vehicles ?? [])
  .map(vehicle => ({ id: vehicle.id, modelId: vehicle.vehicleModelId,
    issue: resolveSceneVisualModel(vehicle.visualModelKey).issue }))
  .filter(vehicle => vehicle.issue))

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

const failureVehicles = computed(() => {
  const job = placementJob.value
  if (job?.status !== 'FAILED' || !Array.isArray(job.failureDetails?.vehicleDiagnostics)) return []
  return job.failureDetails.vehicleDiagnostics.map(item => ({
    ...item,
    plate: liveScene.value?.vehicles?.find(v => String(v.id) === String(item.reservationVehicleId))?.plateNumber,
  }))
})

const balance = computed(() => {
  const reference = dimensions.value?.stern40 && dimensions.value.layout.balance
  if (!reference || ![reference.reference_x_mm, reference.reference_z_mm].every(Number.isFinite) || !liveVehicles.value.length) {
    return null
  }
  let transverse = 0
  let longitudinal = 0
  for (const vehicle of liveVehicles.value) {
    const weight = Number(vehicle.actualWeightKg)
    if (!Number.isFinite(weight) || weight <= 0) return null
    transverse += (weight * (Number(vehicle.scenePosition.xMm) - reference.reference_x_mm)) / 1000
    longitudinal += (weight * (Number(vehicle.scenePosition.yMm) - reference.reference_z_mm)) / 1000
  }
  return { transverse, longitudinal, reference }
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

const rows = computed(() => {
  const list = PASSENGERS.filter(row => row.trip === trip.value.id)
  const term = appliedKeyword.value.trim().toLowerCase()
  return list.filter(
    row => (!filter.value || row.status === filter.value)
      && [row.id, row.name].some(value => value?.toLowerCase().includes(term)),
  )
})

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
  const detail = response?.data?.detail ?? response?.data?.message ?? error.message ?? '백엔드에 연결할 수 없습니다.'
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
  showDemoScene.value = false
  demoScene.value = null
  sceneMode.value = 'auto'
}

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
    stopId.value = liveStops.value.find(item => Number(item.id) === requested)?.id ?? liveStops.value[0]?.id ?? null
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

const boardingNotifications = ref([])
const boardingNotificationError = ref('')
let lastBoardingUpdate = null
const updateLabels = {
  BOARDED: '현장 탑승 확인 완료',
  REPLAN_DRAFT: '미탑승 확인 · 재배치안 생성',
  REPLAN_FAILED: '미탑승 확인 · 재배치 실패',
}
const boardingUpdatesPoller = createBoardingPoller({
  request: listVesselBoardingUpdates,
  interval: 3000,
  onData(rows) {
    const updates = Array.isArray(rows) ? rows : []
    boardingNotifications.value = updates.map(row => ({
      id: [row.stopId, row.vehicleId, row.occurredAt].join(':'),
      title: updateLabels[row.status] ?? row.status,
      detail: row.plateNumber + ' · 기항지 ' + row.stopId,
      time: row.occurredAt, timeLabel: '확인 시각',
      to: { name: 'vessel-admin', query: { section: 'loading', stopId: String(row.stopId),
        ...(row.placementPlanId ? { planId: String(row.placementPlanId) } : {}) } },
    }))
    boardingNotificationError.value = ''
    const newest = boardingNotifications.value[0]?.id ?? ''
    if (lastBoardingUpdate !== null && newest !== lastBoardingUpdate && updates.some(row => String(row.stopId) === String(stopId.value))) {
      void sceneLoader.refresh()
    }
    lastBoardingUpdate = newest
  },
  onError() { boardingNotificationError.value = '현장 확인 알림을 불러오지 못했습니다.' },
  onDenied() { boardingNotificationError.value = '현장 확인 알림을 조회할 수 없습니다.' },
})
watch(signedIn, active => {
  if (active) boardingUpdatesPoller.start()
  else { boardingUpdatesPoller.stop(); boardingNotifications.value = []; lastBoardingUpdate = null }
}, { immediate: true })
onBeforeUnmount(() => boardingUpdatesPoller.stop())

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
      ?? placementPlans.value.find(plan => ['DRAFT', 'APPROVED'].includes(plan.status))
      ?? null
    selectedPlanId.value = preferred?.id ?? null
    selectedPlanStopId.value = id
    plansLoadedStopId.value = id
  } catch (error) {
    if (!request.signal.aborted) showSceneError(error)
  }
}, { immediate: true })

watch([isLoadingPage, signedIn, stopId, showDemoScene], async ([loading, authenticated, id, demo], _, onCleanup) => {
  whitelistSpace.value = null
  whitelistSpaceError.value = ''
  whitelistSpaceLoading.value = false
  if (!loading || !authenticated || !id || demo) return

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

watch([isLoadingPage, signedIn, stopId, selectedPlanId, reloadPlanComparison], async ([loading, authenticated, id, planId], _, onCleanup) => {
  selectedPlanInputComparison.value = null
  if (!loading || !authenticated || !id || !planId) return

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
        reason: error.response ? `INPUT_COMPARE_HTTP_${error.response.status}` : 'INPUT_COMPARE_UNAVAILABLE',
      }
    }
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

watch([() => active.value.id, () => route.query.trip], ([, id]) => {
  tripId.value = TRIPS.find(item => item.id === id)?.id ?? nextTrip.id
  selectedId.value = ''
}, { immediate: true })

// ---------------------------------------------------------------------------
// 배치 생성 · 검증 · 확정 · 수정 액션
// ---------------------------------------------------------------------------
async function applyPlacementJob(jobId, stop, signal) {
  const result = await getVesselPlacementJobResult(jobId, signal)
  if (signal.aborted || stopId.value !== stop) return

  const draftCandidates = (result.candidates ?? []).filter(plan => plan.status === 'DRAFT')
  if (!draftCandidates.length) throw new Error('완료된 작업에서 DRAFT 배치안을 찾지 못했습니다.')

  const plansResponse = await getVesselPlacementPlans(stop, signal)
  if (signal.aborted || stopId.value !== stop) return

  placementPlans.value = plansResponse.content ?? []
  sceneMode.value = 'plan'
  const candidate = draftCandidates[0]
  const preferred = placementPlans.value.find(plan => plan.id === candidate.id) ?? candidate
  const sameSelection = Number(selectedPlanId.value) === Number(preferred.id)

  selectedPlanStopId.value = stop
  selectedPlanId.value = preferred.id
  plansLoadedStopId.value = stop
  if (sameSelection) reloadScene.value++

  // 안내는 선택값 변경과 실제 3D 장면 조회가 끝날 때까지 유지한다.
  await nextTick()
  const loaded = await sceneLoader.refresh()
  if (signal.aborted || stopId.value !== stop) return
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
      const code = error.response?.data?.code
      placementRunError.value = code === 'NO_VALID_PLAN_FOUND'
        ? (error.response?.data?.detail ?? '현재 조건에서 배치 가능한 해를 찾지 못했습니다. 차량과 갑판 조건을 확인해 주세요.')
        : code === 'INCOMPLETE_MANIFEST'
          ? '백엔드에서 완전한 확정 차량 목록을 받지 못해 배치 생성을 중단했습니다. 운항일·항차의 예약 및 차량 상태를 확인해 주세요.'
        : (code?.includes('STERN40') || code === 'SYNTHETIC_VESSEL_MARKER_REQUIRED')
          ? `선박·갑판 제원을 배치 계약과 대조해 주세요. 오류 코드: ${code}`
          : (
            error.response?.data?.detail
            ?? error.response?.data?.message
            ?? error.message
            ?? (error.response ? `배치 실행 실패 · HTTP ${error.response.status}` : '백엔드에 연결할 수 없습니다.')
          )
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
      placementRunError.value = error.response?.data?.detail ?? error.message ?? '배치 작업 조회 실패'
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

function searchPlacement() {
  if (!stopId.value || deckEditing.value) return
  return runExclusiveAction(searchingPlacement, async () => {
    const requestedStop = stopId.value
    placementRunError.value = ''
    try {
      const response = await getVesselPlacementPlans(requestedStop)
      if (stopId.value !== requestedStop) return
      placementPlans.value = response.content ?? []
      const plan = placementPlans.value.find(item => ['DRAFT', 'APPROVED'].includes(item.status)) ?? null
      selectedPlanStopId.value = requestedStop
      const samePlan = selectedPlanId.value === (plan?.id ?? null)
      selectedPlanId.value = plan?.id ?? null
      plansLoadedStopId.value = requestedStop
      sceneMode.value = 'plan'
      if (samePlan) reloadScene.value++
      reloadPlanComparison.value++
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

async function validatePlacement() {
  placementRunError.value = ''
  const plan = liveScene.value?.plan
  if (!plan?.id || plan.status !== 'DRAFT' || placementBusy.value) {
    placementNotice.value = '먼저 배치 초안을 저장해 주세요.'
    return
  }
  placementBusy.value = true
  placementActionFeedback.value = null
  liveError.value = ''
  try {
    placementValidation.value = await validatePlacementPlan(plan.id, Number(plan.revision))
    placementNotice.value = placementValidation.value?.valid
      ? '배치 검증을 통과했어요.'
      : `배치 검증 실패 · ${placementValidation.value?.reason ?? '상세 사유를 확인할 수 없습니다.'}`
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

async function approvePlacement() {
  const plan = liveScene.value?.plan
  if (!plan?.id || plan.status !== 'DRAFT' || placementBusy.value) return
  placementBusy.value = true
  placementActionFeedback.value = null
  placementRunError.value = ''
  placementNotice.value = ''
  liveError.value = ''

  try {
    const revision = Number(plan.revision)
    placementActionFeedback.value = { error: false, message: '배치 안전 검증 중입니다.' }
    const validation = await validatePlacementPlan(plan.id, revision)
    if (validation?.valid !== true) {
      placementActionFeedback.value = {
        error: true,
        message: `배치 검증 실패 · ${validation?.reason ?? '검증 결과를 확인해 주세요.'}`,
      }
      return
    }
    const current = liveScene.value?.plan
    if (current?.id !== plan.id || Number(current.revision) !== revision || current.status !== 'DRAFT') {
      throw new Error('선택한 계획이 변경되었습니다. 다시 확인해 주세요.')
    }
    const approved = await approvePlacementPlan(plan.id, revision)
    applySavedPlan(approved)
    sceneMode.value = 'plan'
    placementValidation.value = null
    placementNotice.value = ''
    placementActionFeedback.value = { error: false, message: placementNotice.value }
  } catch (error) {
    placementFailure(error)
    placementActionFeedback.value = { error: true, message: liveError.value }
    liveError.value = ''
  } finally {
    placementBusy.value = false
  }
}

// ---------------------------------------------------------------------------
// 램프 · 운항 동기화 · 시연 핸들러
// ---------------------------------------------------------------------------
function prepareUnload(id) {
  const preview = deckPreview.value
  if (!preview?.holdForUnloading(id)) return null
  return {
    complete: () => preview.playConfirmedUnloading(id),
    cancel: () => preview.cancelHeldUnloading(id),
  }
}

function prepareBoarding(id) {
  const preview = deckPreview.value
  if (!preview?.holdForBoarding(id)) return null
  return {
    complete: () => preview.playConfirmedBoarding(id),
    cancel: () => preview.cancelHeldBoarding(id),
  }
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

const rampActionBusy = ref(false)
async function requestRampAction(action) {
  if (rampActionBusy.value || !stopId.value) return
  rampActionBusy.value = true
  try {
    await operateCurrentRamp(action)
    placementNotice.value = '램프 상태를 갱신했습니다.'
  } catch (error) {
    placementNotice.value = error.response?.data?.detail ?? '램프 상태를 변경하지 못했습니다.'
  } finally {
    rampActionBusy.value = false
  }
}

function selectDeckVehicle(id) {
  selectedId.value = id
}

function processDemoVehicle(id, flow, playback) {
  return operationsPanel.value?.processDemoVehicle(id, flow, playback) ?? false
}

function openDemoScene() {
  const result = createPlacementPlayback({
    dimensions: dimensions.value,
    vehicles: liveVehicles.value,
    plan: livePlanDetail.value,
    scenePlan: liveScene.value?.plan,
    selectedPlanId: selectedPlanId.value,
  })
  if (result.error) {
    placementNotice.value = result.error
    return
  }
  placementNotice.value = ''
  demoScene.value = result.scene
  demoRevision.value++
  showDemoScene.value = true
}
watch(() => active.value.id, () => {
  showDemoScene.value = false
  demoScene.value = null
  skipDemoAnimations.value = false
})
</script>

<template>
  <AdminLayout
    role="선박 관리자"
    :title="isDashboard ? '선박 관리자 대시보드' : active.label"
    :menu="MENU"
    :active="active.id"
  :notifications="boardingNotifications"
  :notification-error="boardingNotificationError"
  notification-source="현장 승선 확인"
    :destination="destination"
  >
    <template v-if="isLoadingPage">
      <p v-if="liveError" class="admin-panel" role="alert">{{ liveError }}</p>
      <p v-if="placementNotice" class="admin-panel" role="status">{{ placementNotice }}</p>

      <template v-if="signedIn">
        <p v-if="isDemoPage" class="admin-panel" role="status">
          시연용 화면입니다. 3D 샘플 시연은 운영 데이터를 변경하지 않습니다.
          아래 운항 처리 패널의 운영 버튼은 실제 데이터에 반영됩니다.
        </p>
        <div v-if="isDemoPage" class="admin-panel demo-animation-setting">
          <span id="demo-skip-label">애니메이션 생략</span>
          <button type="button" role="switch" aria-labelledby="demo-skip-label"
            :aria-checked="skipDemoAnimations" :class="['demo-switch', { 'is-on': skipDemoAnimations }]"
            @click="skipDemoAnimations = !skipDemoAnimations">
            <span />
          </button>
          <small>{{ skipDemoAnimations ? '이동·램프 애니메이션을 생략합니다.' : '이동·램프 애니메이션을 재생합니다.' }}</small>
        </div>
        <div v-if="!showDemoScene" class="admin-panel vessel-query-panel">
          <div class="admin-panel-heading">
            <h2>운항 조회 조건</h2>
          </div>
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
                :label="voyageOptions.find(item => Number(item.voyageId) === Number(voyageId))?.voyageNumber ?? '담당 항차 없음'"
                :options="voyageOptions.map(item => ({ value: Number(item.voyageId), label: `${item.voyageNumber} · ${item.vesselName}` }))"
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
            <button
              v-if="!isDemoPage && stopId && !historicalStop"
              type="button"
              class="admin-action placement-task-button"
              :disabled="creatingPlacement || searchingPlacement || deckEditing || liveScene?.rampFinalized"
              @click="runPlacement()"
            >
              {{ creatingPlacement ? '배치 생성 중' : '배치 알고리즘 실행' }}
            </button>
            <button
              v-if="isDemoPage"
              type="button"
              class="admin-outline placement-task-button"
              :disabled="!dimensions || !selectedPlanId || loadingScene"
              @click="openDemoScene"
            >3D 샘플 시연</button>
            <button
              v-if="stopId && !historicalStop && Number(currentSceneStop?.stopOrder) > 1"
              type="button"
              class="admin-action placement-task-button"
              :disabled="creatingPlacement || searchingPlacement || deckEditing || liveScene?.rampFinalized"
              @click="runRearrangementPlacement()"
            >
              {{ creatingPlacement ? '재배치 중' : '잔류 기준 재배치' }}
            </button>
          </div>
        </div>

        <PlacementAreaSummary
          v-if="!showDemoScene && signedIn && stopId"
          :stop-id="Number(stopId)"
          :revision="reloadScene"
        />

        <section v-if="!isDemoPage && stopId && !showDemoScene && liveScene && !historicalStop" class="admin-panel">
          <h3>램프 상태 · {{ liveScene.rampState }}</h3>
          <div class="admin-row-actions">
            <button type="button" class="admin-outline"
              :disabled="rampActionBusy || liveScene.rampFinalized || liveScene.rampState !== 'CLOSED' || liveScene.plan?.status !== 'APPROVED'"
              @click="requestRampAction('open')">램프 개방</button>
            <button type="button" class="admin-outline"
              :disabled="rampActionBusy || liveScene.rampFinalized || liveScene.rampState !== 'OPEN'"
              @click="requestRampAction('close')">램프 폐쇄</button>
          </div>
        </section>
        <BoardingCallPanel
          v-if="!isDemoPage && !showDemoScene && stopId && liveScene?.rampState === 'OPEN'
            && currentSceneStop?.status === 'BOARDING' && liveScene?.plan?.status === 'APPROVED'"
          :key="stopId" :stop-id="stopId" @boarded="sceneLoader.refresh()"
        />

        <VoyageOperationsPanel
          ref="operationsPanel"
          v-if="isDemoPage && !showDemoScene && voyageId"
          :voyage-id="Number(voyageId)"
          :stop-id="stopId == null ? null : Number(stopId)"
          :stops="liveStops"
          :vehicles="liveScene?.vehicles ?? []"
          :plan="livePlanDetail"
          :scene-ready="!loadingScene && String(loadedSceneStopId) === String(stopId) && !!liveScene"
          :placement-busy="placementBusy || creatingPlacement"
          :placement-dirty="deckDirty"
          :placement-feedback="placementActionFeedback"
          :plan-ready="plansLoadedStopId === stopId && (!selectedPlanId || String(livePlanDetail?.id) === String(selectedPlanId))"
          :ramp-open="operationalRampOpen && liveScene?.rampState === 'OPEN'"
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
          @generate-placement="runPlacement()"
          @approve-plan="approvePlacement"
          @progress="operationProgress = $event"
        />

        <p
          v-if="!showDemoScene && signedIn && voyageDate && !loadingVoyages && !scheduleError && !liveVoyages.length"
          class="admin-panel"
          role="status"
        >
          운항 없음 · 차량 0대
        </p>
        <p v-if="!showDemoScene && scheduleError" class="admin-panel" role="alert">{{ scheduleError }}</p>
        <p v-if="!showDemoScene && placementRunError" role="alert">
          {{
            placementRunError.includes('Placement plans for a departed or closed stop')
              ? '종료된 기항지의 배치안은 변경할 수 없습니다.'
              : placementRunError
          }}
        </p>
        <section v-if="!showDemoScene && failureVehicles.length" class="admin-panel" role="status">
          <h3>배치 탐색 진단</h3>
          <ul>
            <li v-for="item in failureVehicles" :key="item.reservationVehicleId">
              {{ item.plate || ('차량 ID ' + item.reservationVehicleId) }} · {{ unplacedReasonLabel(item.reasonCode) }}
              <span v-if="item.heightMm != null"> · {{ item.heightMm }} / {{ item.limitMm }} mm</span>
              <span v-if="item.weightKg != null"> · {{ item.weightKg }} / {{ item.limitKg }} kg</span>
              <span v-if="item.detail"> · {{ item.detail }}</span>
            </li>
          </ul>
        </section>
        <p
          v-if="!showDemoScene && stopId && plansLoadedStopId === stopId && !selectedPlanId && !creatingPlacement && !placementRunError"
          class="admin-panel"
          role="status"
        >
          이 기항지에 저장된 배치안이 없습니다.
        </p>
        <p v-if="!showDemoScene && placementRunNotice" class="admin-panel" role="status">{{ placementRunNotice }}</p>
        <p v-if="!showDemoScene && placementGeneration?.paused" class="admin-panel" role="status">
          배치 작업 상태 조회가 중단되었습니다.
          <button type="button" class="auth-outline" @click="resumePlacementGeneration">상태 다시 조회</button>
        </p>
        <p v-if="!showDemoScene && placementGeneration && (!dimensions || !coordinateContractVerified)" class="admin-panel" role="status">
          배치 생성 중 · {{ placementGeneration.vehicleCount == null ? '차량 수 확인 중' : placementGeneration.vehicleCount + '대' }}
        </p>

        <div v-if="!showDemoScene && (showInitialSceneLoading || (liveScene && !dimensions))" class="scene-status">
          <span v-if="showInitialSceneLoading" role="status">선박 제원과 배치안 조회 중</span>
          <span v-else-if="liveScene && !dimensions">표시할 갑판 제원이나 경계 좌표가 없습니다.</span>
        </div>

        <p v-if="!showDemoScene && unmappedVisualVehicles.length" class="admin-panel" role="status">
          외형 키 미매핑 · 기타 장비로 표시
          <span v-for="vehicle in unmappedVisualVehicles" :key="vehicle.id">
            · 예약 차량 {{ vehicle.id }} (모델 {{ vehicle.modelId ?? '없음' }} · {{ vehicle.issue }})
          </span>
        </p>
        <p v-if="!showDemoScene && !coordinateContractVerified" class="admin-panel" role="alert">
          갑판 좌표 기준을 확인할 수 없어 실제 배치 표시와 편집을 중지했습니다.
        </p>
        <p
          v-if="!showDemoScene && missingScenePositions && String(loadedSceneStopId) === String(stopId)"
          class="admin-panel"
          role="status"
        >
          신규 승선 대기 {{ missingScenePositions }}대는 현재 배치 좌표가 없어 모델에 표시되지 않습니다.
          현재 기항지 배치를 생성하거나 재배치해 주세요.
        </p>
        <p
          v-if="!showDemoScene && unverifiedOnboardCount && String(loadedSceneStopId) === String(stopId)"
          class="admin-panel"
          role="status"
        >
          선적 차량 {{ unverifiedOnboardCount }}대의 실제 좌표를 승인 기록과 대조할 수 없어 모델에서 제외했습니다.
        </p>

        <VesselDeckPreview
          v-if="!showDemoScene && dimensions && coordinateContractVerified"
          ref="deckPreview"
          v-model:roof-visible="roofVisible"
          :key="[active.id, liveScene?.vessel?.id, stopId, deckId, showingOnboard].join(':')"
          :allow-demo="false"
          :skip-animations="isDemoPage && skipDemoAnimations"
          :process-demo-vehicle="processDemoVehicle"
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
          :unloading-stop-order="['ARRIVED', 'BOARDING'].includes(currentSceneStop?.status) ? Number(currentSceneStop.stopOrder) : null"
          :busy="placementBusy || creatingPlacement"
          :generation="placementGeneration"
          :can-approve="placementValidation?.valid === true"
          :validation-result="placementValidation"
          :placement-feedback="placementActionFeedback"
          @ramp-changed="liveScene && Object.assign(liveScene, $event)"
          @select="selectDeckVehicle"
          @editing-change="deckEditing = $event"
          @dirty-change="deckDirty = $event"
          @request-demo="openDemoScene()"
          @save-placement="savePlacement"
          @validate-placement="validatePlacement"
          @approve-placement="approvePlacement"
        />

        <section v-if="!showDemoScene && !showingOnboard && selectedUnplacedVehicles.length" class="admin-panel" aria-label="미배치 차량 사유">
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

        <VesselDeckPreview
          v-if="showDemoScene && demoScene"
          v-model:roof-visible="roofVisible"
          :key="demoRevision"
          :dimensions="demoScene.dimensions"
          :vehicles="demoScene.vehicles"
          :skip-animations="skipDemoAnimations"
          trip-id="local-demo"
          sample
          @exit-demo="showDemoScene = false"
        />

        <details v-if="!showDemoScene" class="admin-panel vessel-detail-section">
          <summary>선박·갑판 및 중량 상세</summary>
          <template v-if="dimensions">
            <dl class="vessel-spec-grid">
              <div><dt>선박</dt><dd>{{ liveScene.vessel.name }}</dd></div>
              <div><dt>배치 상태</dt><dd>{{ liveScene.plan?.status ?? '승인 배치안 없음' }}</dd></div>
              <div><dt>선체</dt><dd>{{ formatDeckNumber(dimensions.lengthMm) }} × {{ formatDeckNumber(dimensions.widthMm) }} mm</dd></div>
              <div><dt>선체 깊이</dt><dd>{{ liveScene.vessel.depthMm == null ? '미등록' : `${formatDeckNumber(liveScene.vessel.depthMm)} mm` }}</dd></div>
              <div><dt>갑판</dt><dd>{{ formatDeckNumber(dimensions.deckLengthMm) }} × {{ formatDeckNumber(dimensions.deckWidthMm) }} mm</dd></div>
              <div v-if="deck.maxWeightKg != null"><dt>차량 중량 예산</dt><dd>{{ formatDeckNumber(deck.maxWeightKg) }} kg</dd></div>
              <div v-if="deck.usableVehicleAreaMm2 != null"><dt>예약 가능 면적</dt><dd>{{ formatDeckNumber(deck.usableVehicleAreaMm2 / 1e6) }} m²</dd></div>
              <div><dt>표시 차량</dt><dd>{{ measuredSummary.count }}대</dd></div>
              <div><dt>계근 확인 / 미확인</dt><dd>{{ measuredSummary.measuredCount }}대 / {{ measuredSummary.unknownCount }}대</dd></div>
              <div><dt>실측 중량 합계</dt><dd>{{ formatDeckNumber(measuredSummary.weightKg) }} kg</dd></div>
            </dl>
            <p class="vessel-detail-note">
              차량 외형은 실제 제원의 80%, 점유 바닥은 100%로 표시합니다. 바닥 색상은 차량별 실측 중량을 나타냅니다.
            </p>
          </template>
          <p v-if="balance" class="vessel-detail-note">
            참고 모멘트 · 기준점 X {{ formatDeckNumber(balance.reference.reference_x_mm) }} mm ·
            Z {{ formatDeckNumber(balance.reference.reference_z_mm) }} mm<br>
            횡방향 {{ formatDeckNumber(balance.transverse) }} kg·m · 종방향 {{ formatDeckNumber(balance.longitudinal) }} kg·m
          </p>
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

    <template v-else-if="isSchedule">
      <div class="admin-metrics">
        <RouterLink
          v-for="metric in metrics"
          :key="metric.label"
          class="admin-panel admin-metric"
          :to="destination(metric.section, nextTrip.id)"
        >
          <span>{{ metric.label }}<strong>{{ metric.value }}</strong></span>
        </RouterLink>
      </div>

      <div class="admin-fill-panel admin-section-grid">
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
                <tr v-for="item in TRIPS" :key="item.id">
                  <td>{{ item.time }}</td>
                  <td>{{ item.route }}</td>
                  <td>{{ item.ship }}</td>
                  <td><span class="admin-pill" :class="tone(item.status)">{{ item.status }}</span></td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <section class="admin-panel">
          <h2>다음 운항</h2>
          <p class="admin-detail-highlight">{{ nextTrip.route }} · {{ nextTrip.time }}</p>
          <p>{{ nextTrip.ship }}</p>
          <VesselCapacity label="여객" :count="nextTrip.passengers" :capacity="nextTrip.passengerCapacity" unit="명" />
          <VesselCapacity label="차량" :count="nextTrip.loaded" :capacity="nextTrip.vehicleCapacity" unit="대" />
        </section>
      </div>

      <section class="admin-panel">
        <h2>최근 운항 현황</h2>
        <ul class="admin-list">
          <li v-for="item in ACTIVITY" :key="item.time" class="admin-list-row">
            <span>{{ item.text }}</span>
            <time>{{ item.time }}</time>
          </li>
        </ul>
      </section>
    </template>

    <template v-else-if="isPassengers">
      <template v-if="signedIn">
        <div class="admin-panel admin-filters">
          <label>
            운항일
            <input type="date" class="rw-select" v-model="voyageDate">
          </label>
          <label>
            항차
            <UiDropdown
              v-model="voyageId"
              :disabled="loadingVoyages || !voyageOptions.length"
              :label="voyageOptions.find(item => Number(item.voyageId) === Number(voyageId))?.voyageNumber ?? '담당 항차 없음'"
              :options="voyageOptions.map(item => ({ value: Number(item.voyageId), label: `${item.voyageNumber} · ${item.vesselName}` }))"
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
            항차
            <UiDropdown
              v-model="voyageId"
              :disabled="creatingPlacement || loadingVoyages || !voyageOptions.length"
              :label="voyageOptions.find(item => Number(item.voyageId) === Number(voyageId))?.voyageNumber ?? '담당 항차 없음'"
              :options="voyageOptions.map(item => ({ value: Number(item.voyageId), label: `${item.voyageNumber} · ${item.vesselName}` }))"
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
        <LivePlatePanel
          :key="isBoarding ? 'boarding' : 'unloading'"
          :mode="isBoarding ? 'boarding' : 'unloading'"
          :voyage-stop-id="stopId"
          :voyage-id="Number(voyageId) || null"
          :port-id="Number(currentSceneStop?.portId) || null"
        />
      </template>
    </template>

    <template v-else>
      <div class="admin-panel admin-filters">
        <UiSearchBar
          v-model="keyword"
          class="admin-search"
          placeholder="예약번호 또는 예약자명"
          @search="appliedKeyword = keyword"
        />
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
<style scoped src="../../styles/pages/admin/vessel-admin-view.css"></style>
