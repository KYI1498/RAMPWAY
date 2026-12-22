<script setup>
import UiDropdown from '../../components/ui/UiDropdown.vue'
import VoyageOperationsPanel from './VoyageOperationsPanel.vue'
import BoardingCallPanel from './BoardingCallPanel.vue'
import { nextTick } from 'vue'
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import { computed, defineAsyncComponent, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAdminAuthStore } from '../../stores/adminAuth'
import { VIcon } from 'vuetify/components'
import AdminLayout from './AdminLayout.vue'
import AdminLiveDashboard from './AdminLiveDashboard.vue'
import LivePlatePanel from './LivePlatePanel.vue'
import { resolveSceneDimensions, resolveScenePosition } from './vesselDeckModels.js'
import {
  approvePlacementPlan, createPlacementRevision, getPlacementPlan, validatePlacementPlan, operateVesselRamp,
  getVesselAdminSummary, getVesselVoyageDetail, createVesselPlacementJob, getVesselPlacementJobResult, getVesselPlacementJobStatus,
  getVesselPlacementInput, getVesselPlacementPlanDetail, getVesselPlacementPlans, getVesselPlacementScene,
  getVesselWhitelistSpace,
} from '../../services/adminVesselScene'
import { comparePlacementVehicleInputs } from './placementInputComparison.js'
import { watchPlacementScene } from './placementSceneLoader.js'
import { onboardScene, onboardSceneVehicles, resolveOnboardPositions } from './onboardScene.js'
import { isOperationalRampOpen } from './operationalRamp.js'
import { runExclusiveAction } from './placementActions.js'
import { placementLayoutCoordinates, placementRevisionRows } from './placementRevisionCoordinates.js'
import VesselCapacity from './VesselCapacity.vue'
import { createPlacementPlayback } from './placementPlayback.js'

const VesselDeckPreview = defineAsyncComponent(() => import('./VesselDeckPreview.vue'))
const deckPreview = ref(null)
const operationProgress = ref(null)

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
const needsCameraSchedule = computed(() => isLoadingPage.value || isBoarding.value || isCamera.value)

const nextTrip = trips[0]
const tripId = ref(nextTrip.id)
const trip = computed(() => trips.find(item => item.id === tripId.value) ?? nextTrip)
const signedIn = computed(() => adminAuth.hasRole('VESSEL_MANAGER'))
const liveStops = ref([])
const initialStopId = validId(route.query.stopId)
let preferredVoyageId = validId(route.query.voyageId)
const initialPlanDate = typeof route.query.date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(route.query.date)
  ? route.query.date : ''
const koreaDate = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit' })
const departureTime = new Intl.DateTimeFormat('en-GB', { timeZone: 'Asia/Seoul', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' })
const voyageDate = ref(initialPlanDate || (initialStopId ? '' : koreaDate.format(new Date())))
const liveVoyages = ref([])
const departure = ref('')
const voyageId = ref(null)
watch(voyageId, () => { operationProgress.value = null })
const operationalRampOpen = computed(() => isOperationalRampOpen(operationProgress.value, stopId.value))
function prepareUnload(id) {
  const preview = deckPreview.value
  if (!preview?.holdForUnloading(id)) return null
  return {
    complete: () => preview.playConfirmedUnloading(id),
    cancel: () => preview.cancelHeldUnloading(id),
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
const stopId = ref(null)
const loadingVoyages = ref(false)
const loadingStops = ref(false)
const scheduleError = ref('')
const timeOf = row => {
  const date = new Date(row.scheduledDepartureAt ?? '')
  return Number.isFinite(date.getTime()) ? departureTime.format(date) : '미정'
}
const departureOptions = computed(() => [...new Set(liveVoyages.value.map(timeOf))]
  .sort((a, b) => a.localeCompare(b)))
const voyageOptions = computed(() => liveVoyages.value.filter(row => timeOf(row) === departure.value))
const historicalStop = computed(() => {
  const voyage = liveVoyages.value.find(row => Number(row.voyageId) === voyageId.value)
  const stop = liveStops.value.find(row => row.id === stopId.value)
  return ['COMPLETED', 'CANCELLED'].includes(voyage?.status)
    || ['DEPARTED', 'COMPLETED', 'CANCELLED'].includes(stop?.status)
})
const placementPlans = ref([])
const selectedPlanId = ref(validId(route.query.planId))
const placementJob = ref(null)
const placementRunCounts = ref(null)
const placementRunError = ref('')
const placementRunNotice = ref('')
const selectedPlanInputComparison = ref(null)
const creatingPlacement = ref(false)
const searchingPlacement = ref(false)
const refreshingScene = ref(false)
const reloadPlanComparison = ref(0)
const liveScene = ref(null)
const whitelistSpace = ref(null)
const whitelistSpaceLoading = ref(false)
const whitelistSpaceError = ref('')
const loadedSceneStopId = ref(null)
const livePlanDetail = ref(null)
const deckId = ref(null)
const liveError = ref('')
const placementNotice = ref('')
const placementBusy = ref(false)
const placementValidation = ref(null)
const loadingScene = ref(false)
watch(() => [liveScene.value?.plan?.id, liveScene.value?.plan?.revision], () => { placementValidation.value = null })
const reloadScene = ref(0)
const deckEditing = ref(false)
const showDemoScene = ref(false)
const demoScene = ref(null)
const demoRevision = ref(0)
const operationsPanel = ref(null)
function processDemoVehicle(id, flow, playback) {
  return operationsPanel.value?.processDemoVehicle(id, flow, playback) ?? false
}

const formatSquareMeters = areaMm2 => new Intl.NumberFormat('ko-KR', {
  minimumFractionDigits: 2, maximumFractionDigits: 2,
}).format(Number(areaMm2 ?? 0) / 1_000_000)
const formatPolicyPercent = value => `${Number(value ?? 0).toFixed(2)}%`
const formatReleaseTime = value => value
  ? new Intl.DateTimeFormat('ko-KR', { dateStyle: 'short', timeStyle: 'short' }).format(new Date(value))
  : '—'
const whitelistUsageBarWidth = computed(() => Math.min(100, Math.max(0,
  Number(whitelistSpace.value?.usedOfAllocationPercent ?? 0))))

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
const selectedPlanStopId = ref(stopId.value)
const plansLoadedStopId = ref(null)
const deck = computed(() => liveScene.value?.decks?.find(item => item.id === deckId.value))
const selectedPlanSummary = computed(() => placementPlans.value.find(plan => Number(plan.id) === Number(selectedPlanId.value)))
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
const nextStop = computed(() => {
  const index = liveStops.value.findIndex(stop => Number(stop.id) === Number(stopId.value))
  return index < 0 ? null : (liveStops.value[index + 1] ?? null)
})
const roofVisible = ref(true)
const sceneMode = ref(['plan', 'onboard'].includes(route.query.sceneView) ? route.query.sceneView : 'auto')
watch(stopId, id => {
  sceneMode.value = String(route.query.stopId ?? '') === String(id ?? '')
    && ['plan', 'onboard'].includes(route.query.sceneView) ? route.query.sceneView : 'auto'
})
const currentSceneStop = computed(() => liveStops.value.find(s => Number(s.id) === Number(stopId.value)))
const onboardState = computed(() => onboardScene(liveScene.value?.vehicles ?? [], currentSceneStop.value?.stopOrder))
const canShowOnboard = computed(() => ['ARRIVED', 'BOARDING'].includes(currentSceneStop.value?.status)
  && (onboardState.value.loaded.length > 0 || Number(currentSceneStop.value?.stopOrder) > 1))
const showingOnboard = computed(() => canShowOnboard.value && (sceneMode.value === 'onboard'
  || (sceneMode.value === 'auto' && !(liveScene.value?.plan?.id
    && String(loadedSceneStopId.value) === String(stopId.value)))))
const missingScenePositions = computed(() => {
  if (!liveScene.value || showingOnboard.value || !currentSceneStop.value) return 0
  return (liveScene.value.vehicles ?? []).filter(v => v.status === 'CHECKED_IN'
    && Number(v.boardingStopOrder) === Number(currentSceneStop.value.stopOrder)
    && !v.plannedPosition).length
})
const unverifiedOnboardCount = computed(() => (liveScene.value?.vehicles ?? []).filter(v =>
  v.status === 'LOADED' && (!v.onboardPositionVerified || !v.onboardPosition)).length)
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
  // In the automatic view, keep verified vehicles awaiting unloading visible even
  // when the current stop's plan contains only retained and newly boarding cars.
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
    if (!position || Number(position.deckId) !== Number(deckId.value) || position.xMm == null || position.yMm == null) return []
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
    return [{
      ...vehicle,
      id: String(vehicle.id),
      plate: vehicle.plateNumber,
      type: vehicle.vehicleType,
      modelKey: vehicle.displayModelKey ?? current.layout?.v74?.modelKeys?.[String(vehicle.vehicleModelId)] ?? vehicle.modelKey,
      actualWeightKg,
      status,
      scenePosition: position,
      loadingOrder: planPlacement?.loadingOrder ?? position.loadingOrder ?? vehicle.loadingOrder ?? null,
      unloadingOrder: planPlacement?.unloadingOrder ?? position.unloadingOrder ?? vehicle.unloadingOrder ?? null,
      locked: useOnboardPosition || historicalStop.value || status === 'LOADED' || Boolean(planPlacement?.isFixed),
      placement: {
        ...resolveScenePosition(current, ...placementLayoutCoordinates(current, x, second)),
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
const balance = computed(() => {
  const reference = dimensions.value?.stern40 && dimensions.value.layout.balance
  if (!reference || ![reference.reference_x_mm, reference.reference_z_mm].every(Number.isFinite)
    || !liveVehicles.value.length) return null
  let transverse = 0
  let longitudinal = 0
  for (const vehicle of liveVehicles.value) {
    const weight = Number(vehicle.actualWeightKg)
    if (!Number.isFinite(weight) || weight <= 0) return null
    transverse += weight * (Number(vehicle.scenePosition.xMm) - reference.reference_x_mm) / 1000
    longitudinal += weight * (Number(vehicle.scenePosition.yMm) - reference.reference_z_mm) / 1000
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

let placementJobController
onBeforeUnmount(() => placementJobController?.abort())
watch(stopId, () => {
  placementJobController?.abort()
  placementJob.value = null
})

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
  selectedPlanId.value = preferred.id
  if (sameSelection) reloadScene.value++
  placementRunCounts.value = {
    input: Array.isArray(placementJob.value?.inputSnapshot?.vehicles) ? placementJob.value.inputSnapshot.vehicles.length : null,
    placed: candidate.placements?.length ?? null,
    unplaced: candidate.unplacedVehicles?.length ?? null,
  }
}

async function followPlacementJob(id, stop) {
  placementJobController?.abort()
  const controller = new AbortController()
  placementJobController = controller
  const { signal } = controller
  const deadline = Date.now() + 300000
  try {
    while (!signal.aborted && stopId.value === stop) {
      const job = await getVesselPlacementJobStatus(id, signal)
      if (signal.aborted || stopId.value !== stop) return
      placementJob.value = job
      if (job.status === 'SUCCEEDED') {
        await applyPlacementJob(id, stop, signal)
        return
      }
      if (!['QUEUED', 'RUNNING'].includes(job.status)) throw new Error('배치 작업 상태 · ' + job.status)
      if (Date.now() >= deadline) throw new Error('상태 조회 시간이 초과되었습니다. 작업 상태를 다시 조회해 주세요.')
      await new Promise(resolve => setTimeout(resolve, 2000))
    }
  } catch (error) {
    if (!signal.aborted) placementRunError.value = error.response?.data?.detail ?? error.message ?? '배치 작업 조회 실패'
  }
}

async function refreshPlacementJobStatus() {
  if (placementJob.value?.id && stopId.value) await followPlacementJob(placementJob.value.id, stopId.value)
}

function refreshPlacementScene() {
  return runExclusiveAction(refreshingScene, () => sceneLoader.refresh())
}

function runPlacement() {
  if (!stopId.value || historicalStop.value) return
  return runExclusiveAction(creatingPlacement, async () => {
    placementNotice.value = ''
    placementRunError.value = ''
    placementRunNotice.value = ''
    placementRunCounts.value = null
    placementJob.value = null
    try {
      const requestedStop = stopId.value
      const created = await createVesselPlacementJob(requestedStop)
      if (stopId.value !== requestedStop) return
      const jobId = created.job?.id
      if (!jobId) throw new Error('배치 작업 응답에 job id가 없습니다.')
      await followPlacementJob(jobId, requestedStop)
    } catch (error) {
      const code = error.response?.data?.code
      placementRunError.value = code === 'NO_VALID_PLAN_FOUND'
        ? '현재 조건에서 배치 가능한 해를 찾지 못했습니다. 차량과 갑판 조건을 확인해 주세요.'
        : code?.includes('STERN40') || code === 'SYNTHETIC_VESSEL_MARKER_REQUIRED'
        ? `선박·갑판 제원을 배치 계약과 대조해 주세요. 오류 코드: ${code}`
        : error.response?.data?.detail ?? error.response?.data?.message
          ?? error.message ?? (error.response ? '배치 실행 실패 · HTTP ' + error.response.status : '백엔드에 연결할 수 없습니다.')
    }
  })
}

function clearVoyageQuery(date) {
  const query = { ...route.query, date }
  for (const key of ['voyageId', 'stopId', 'planId', 'sceneView', 'preview']) delete query[key]
  if (Object.keys(query).some(key => query[key] !== route.query[key])
      || Object.keys(route.query).some(key => !(key in query))) {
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

// Handle browser history and links that change the date without remounting.
watch(() => route.query.date, date => {
  if (!isLoadingPage.value || typeof date !== 'string'
      || !/^\d{4}-\d{2}-\d{2}$/.test(date) || date === voyageDate.value) return
  preferredVoyageId = validId(route.query.voyageId)
  resetVoyageSelection()
  voyageDate.value = date
})

async function replanCurrentStop(id) {
  await nextTick()
  if (String(stopId.value) !== String(id) || historicalStop.value || liveScene.value?.rampFinalized) return
  await runPlacement()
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
      if (stopId.value === requestedStop) placementRunError.value = error.response?.data?.detail
        ?? error.message ?? '배치안을 조회하지 못했습니다.'
    }
  })
}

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
      const trip = await getVesselVoyageDetail(scene.voyageId, request.signal)
      if (request.signal.aborted) return
      preferredVoyageId = Number(trip.id)
      voyageDate.value = trip.date || koreaDate.format(new Date())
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
    const linkedVoyage = preferredVoyageId == null ? null
      : rows.find(row => Number(row.voyageId) === preferredVoyageId)
    departure.value = linkedVoyage ? timeOf(linkedVoyage) : (departureOptions.value[0] ?? '')
    voyageId.value = linkedVoyage ? Number(linkedVoyage.voyageId) : Number(voyageOptions.value[0]?.voyageId) || null
  } catch (error) {
    if (!request.signal.aborted) {
      scheduleError.value = error.response?.data?.detail ?? error.message ?? '담당 항차를 불러오지 못했습니다.'
    }
  } finally {
    if (!request.signal.aborted) loadingVoyages.value = false
  }
}, { immediate: true })

function changeDeparture(event) {
  departure.value = event?.target?.value ?? event
  voyageId.value = Number(voyageOptions.value[0]?.voyageId) || null
}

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
    const trip = await getVesselVoyageDetail(id, request.signal)
    if (request.signal.aborted) return
    liveStops.value = trip.stops ?? []
    const requested = validId(route.query.stopId)
    stopId.value = liveStops.value.find(item => Number(item.id) === requested)?.id
      ?? liveStops.value[0]?.id ?? null
  } catch (error) {
    if (!request.signal.aborted) {
      scheduleError.value = error.response?.data?.detail ?? '항차의 기항지를 불러오지 못했습니다.'
    }
  } finally {
    if (!request.signal.aborted) loadingStops.value = false
  }
}, { immediate: true })

const showInitialSceneLoading = computed(() => loadingScene.value && !liveScene.value && !liveError.value)

async function getSceneWithOnboardPositions(id, signal, planId) {
  const scene = await getVesselPlacementScene(id, signal, planId)
  try {
    return await resolveOnboardPositions(scene, id, signal, getVesselPlacementPlans, getVesselPlacementPlanDetail)
  } catch (error) {
    if (signal.aborted) throw error
    // Keep the scene visible and explicitly mark unresolved onboard positions.
    return { ...scene, vehicles: (scene.vehicles ?? []).map(v =>
      v.status === 'LOADED' && v.onboardPositionVerified == null
        ? { ...v, onboardPositionVerified: false } : v) }
  }
}

const sceneLoader = watchPlacementScene({
  isLoadingPage, signedIn, stopId, selectedPlanId, selectedPlanStopId, reloadScene,
  liveScene, livePlanDetail, loadedSceneStopId, loadingScene,
  getScene: getSceneWithOnboardPositions, getPlan: getPlacementPlan,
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
      ?? placementPlans.value.find(plan => ['DRAFT', 'APPROVED'].includes(plan.status)) ?? null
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
        reason: error.response ? 'INPUT_COMPARE_HTTP_' + error.response.status : 'INPUT_COMPARE_UNAVAILABLE',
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
  if (String(route.query.sceneView ?? '') !== String(query.sceneView ?? '') || route.query.date !== query.date || String(route.query.voyageId ?? '') !== query.voyageId
      || String(route.query.stopId ?? '') !== query.stopId || String(route.query.planId ?? '') !== String(query.planId ?? '')) {
    void router.replace({ query })
  }
})
watch(() => [route.query.stopId, route.query.planId, route.query.sceneView], ([stop, plan, view]) => {
  const id = validId(stop)
  if (!id || !liveStops.value.some(item => Number(item.id) === id)) return
  if (id !== stopId.value) stopId.value = id
  else if (['plan', 'onboard'].includes(view)) sceneMode.value = view
  else if (!view) sceneMode.value = 'auto'
  if (id === stopId.value && validId(plan) && validId(plan) !== selectedPlanId.value
      && placementPlans.value.some(item => Number(item.id) === validId(plan))) selectedPlanId.value = validId(plan)
})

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
  const response = error.response
  const detail = response?.data?.detail ?? response?.data?.message ?? error.message ?? '백엔드에 연결할 수 없습니다.'
  const code = response?.data?.code
  liveError.value = response ? 'HTTP ' + response.status + (code ? ' · ' + code : '') + ' · ' + detail : detail
}

function applySavedPlan(detail) {
  if (!detail?.id || !liveScene.value) return
  const positions = new Map((detail.placements ?? []).map(row => [String(row.reservationVehicleId), row]))
  liveScene.value = {
    ...liveScene.value,
    plan: { ...liveScene.value.plan, ...detail },
    vehicles: (liveScene.value.vehicles ?? []).map(vehicle => {
      const position = positions.get(String(vehicle.id))
      return position ? { ...vehicle, plannedPosition: {
        deckId: position.vesselDeckId ?? position.deckId,
        xMm: position.xMm, yMm: position.yMm, rotationDeg: position.rotationDeg,
        loadingOrder: position.loadingOrder, unloadingOrder: position.unloadingOrder,
      } } : vehicle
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

async function refreshAfterOperation({ voyageId: id, preferredStop }) {
  if (Number(voyageId.value) !== Number(id)) return
  const trip = await getVesselVoyageDetail(id)
  if (Number(voyageId.value) !== Number(id)) return
  liveStops.value = trip.stops ?? []
  if (preferredStop && liveStops.value.some(stop => Number(stop.id) === Number(preferredStop))) {
    stopId.value = Number(preferredStop)
  }
  await nextTick()
  if (!await sceneLoader.refresh()) throw new Error('배치 장면 재조회에 실패했습니다.')
}

async function operateCurrentRamp(action) {
  const stop = stopId.value
  const voyage = voyageId.value
  const result = await operateVesselRamp(stop, action)
  if (stopId.value !== stop || voyageId.value !== voyage) return
  if (liveScene.value) Object.assign(liveScene.value, result)
  await refreshAfterOperation({ voyageId: voyage, preferredStop: null })
}

async function savePlacement(items) {
  if (!stopId.value || !deckId.value || placementBusy.value) return
  placementBusy.value = true
  liveError.value = ''
  placementNotice.value = ''
  try {
    const plan = liveScene.value?.plan
    const rows = placementRows(items)
    if (!plan?.id || (plan.status !== 'DRAFT' && !(plan.status === 'APPROVED' && liveScene.value?.rampState === 'CLOSED' && !liveScene.value?.rampFinalized))) {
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
  liveError.value = ''
  try {
    placementValidation.value = await validatePlacementPlan(plan.id, Number(plan.revision))
    placementNotice.value = placementValidation.value?.valid
      ? '배치 검증을 통과했어요.'
      : '배치 검증 실패 · ' + (placementValidation.value?.reason ?? '상세 사유를 확인할 수 없습니다.')
  } catch (error) {
    placementValidation.value = null
    placementFailure(error)
  } finally {
    placementBusy.value = false
  }
}

async function approvePlacement() {
  const plan = liveScene.value?.plan
  if (!plan?.id || plan.status !== 'DRAFT' || placementBusy.value) return
  placementBusy.value = true
  placementRunError.value = ''
  placementNotice.value = ''
  liveError.value = ''
  try {
    const revision = Number(plan.revision)
    const current = liveScene.value?.plan
    if (current?.id !== plan.id || Number(current.revision) !== revision || current.status !== 'DRAFT') {
      throw new Error('선택한 계획이 변경되었습니다. 다시 확인해 주세요.')
    }
    const approved = await approvePlacementPlan(plan.id, revision)
    applySavedPlan(approved)
    sceneMode.value = 'plan'
    placementValidation.value = null
    placementNotice.value = '배치 확정 완료 · APPROVED. 운항 시작 후 차량별 승선 완료를 눌러 주세요.'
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
    :destination="destination"
  >
    <template v-if="isLoadingPage">
      <p v-if="liveError" class="admin-panel" role="alert">{{ liveError }}</p>
      <p v-if="placementNotice" class="admin-panel" role="status">{{ placementNotice }}</p>
      <template v-if="signedIn">
        <div v-if="!showDemoScene" class="admin-panel vessel-query-panel">
          <div class="admin-panel-heading"><h2>운항 조회 조건</h2></div>
          <div class="admin-filters vessel-query-filters">

          <label>날짜
            <input type="date" class="rw-select" :value="voyageDate" :disabled="creatingPlacement"
              @change="changeVoyageDate">
          </label>
          <label>운항시간 (한국 시간)
            <UiDropdown :model-value="departure" :disabled="creatingPlacement || loadingVoyages || !departureOptions.length"
              :label="departure || (loadingVoyages ? '조회 중' : '운항시간 없음')"
              :options="departureOptions.map(value => ({ value, label: value }))" @update:model-value="changeDeparture" />
          </label>
          <label>항차
            <UiDropdown v-model="voyageId" :disabled="creatingPlacement || loadingVoyages || !voyageOptions.length"
              :label="voyageOptions.find(item => Number(item.voyageId) === Number(voyageId))?.voyageNumber ?? '담당 항차 없음'"
              :options="voyageOptions.map(item => ({ value: Number(item.voyageId), label: item.voyageNumber + ' · ' + item.vesselName }))" />
          </label>
          <label>기항지
            <UiDropdown v-model="stopId" :disabled="creatingPlacement || loadingStops || !liveStops.length"
              :label="liveStops.find(item => item.id === stopId)?.portName ?? '기항지 없음'"
              :options="liveStops.map(item => ({ value: item.id, label: item.stopOrder + ' · ' + item.portName }))" />
          </label>
          <button type="button" class="admin-action placement-task-button"
            :disabled="!stopId || searchingPlacement || creatingPlacement || deckEditing" :aria-busy="searchingPlacement" @click="searchPlacement()">
            {{ searchingPlacement ? '조회 중' : '검색하기' }}
          </button>
          </div>
        </div>
        <section v-if="!showDemoScene && signedIn && stopId" class="admin-panel whitelist-allocation-panel"
          aria-label="기항지 출항 구간 화이트리스트 면적 현황">
          <div class="admin-panel-heading"><h2>기항지 출항 구간 화이트리스트 면적 현황</h2></div>
          <p class="whitelist-allocation-note">
            예약 정책의 논리적 우대량이며, 실제 WHITELIST 배정과 승선 차량을 사용량에 포함하고 일반 배정은 중복 산정하지 않습니다. 갑판의 고정 물리 구역이 아닙니다.
          </p>
          <p v-if="whitelistSpaceLoading" class="whitelist-allocation-state" role="status">면적 현황 조회 중</p>
          <p v-else-if="whitelistSpaceError" class="whitelist-allocation-state" role="alert">{{ whitelistSpaceError }}</p>
          <p v-else-if="whitelistSpace && !whitelistSpace.hasOutboundSegment" class="whitelist-allocation-state">
            {{ whitelistSpace.portName }} 기항지에서 출항하는 구간이 없습니다.
          </p>
          <template v-else-if="whitelistSpace">
            <dl class="whitelist-allocation-values">
              <div><dt>전체 적재 가능 면적</dt><dd>{{ formatSquareMeters(whitelistSpace.totalUsableAreaMm2) }}㎡</dd></div>
              <div><dt>화이트리스트 확보량</dt><dd>{{ formatSquareMeters(whitelistSpace.allocatedAreaMm2) }}㎡ · {{ formatPolicyPercent(whitelistSpace.allocatedRatioPercent) }}</dd></div>
              <div><dt>우대 공간 사용량</dt><dd>{{ formatSquareMeters(whitelistSpace.usedAreaMm2) }}㎡ · 확보량의 {{ formatPolicyPercent(whitelistSpace.usedOfAllocationPercent) }}</dd></div>
              <div><dt>잔여 보호량</dt><dd>{{ formatSquareMeters(whitelistSpace.protectedRemainingAreaMm2) }}㎡ · 확보량의 {{ formatPolicyPercent(whitelistSpace.protectedRemainingPercent) }}</dd></div>
            </dl>
            <div class="whitelist-allocation-meter" role="img"
              :aria-label="`우대 공간 확보량 대비 사용량 ${formatPolicyPercent(whitelistSpace.usedOfAllocationPercent)}`">
              <span :style="{ width: `${whitelistUsageBarWidth}%` }"></span>
            </div>
            <p v-if="whitelistSpace.released" class="whitelist-allocation-release" role="status">
              미사용 화이트리스트 면적이 일반 공간에 해제됨 · {{ formatSquareMeters(whitelistSpace.releasedUnusedAreaMm2) }}㎡ · 확보량의 {{ formatPolicyPercent(whitelistSpace.releasedUnusedPercent) }} · {{ formatReleaseTime(whitelistSpace.releasedAt) }}
            </p>
            <p v-else class="whitelist-allocation-release">미사용 확보량은 화이트리스트 우대 예약을 위해 보호 중입니다.</p>
          </template>
        </section>
        <VoyageOperationsPanel ref="operationsPanel" v-if="!showDemoScene && voyageId"
          :voyage-id="Number(voyageId)" :stop-id="stopId == null ? null : Number(stopId)"
          :stops="liveStops" :vehicles="liveScene?.vehicles ?? []" :plan="livePlanDetail"
          :scene-ready="!loadingScene && String(loadedSceneStopId) === String(stopId) && !!liveScene"
          :plan-ready="plansLoadedStopId === stopId && (!selectedPlanId || String(livePlanDetail?.id) === String(selectedPlanId))"
          :ramp-open="operationalRampOpen && liveScene?.rampState === 'OPEN'"
          :ramp-finalized="liveScene?.rampFinalized === true"
          :on-ramp="operateCurrentRamp"
          :on-updated="refreshAfterOperation"
          :on-replan="replanCurrentStop"
          :prepare-unload="prepareUnload"
          :close-for-departure="closeForDeparture"
          :resume-after-departure-failure="resumeAfterDepartureFailure"
          @generate-placement="runPlacement()"
          @approve-plan="approvePlacement"
          @progress="operationProgress = $event" />
        <p v-if="!showDemoScene && signedIn && voyageDate && !loadingVoyages && !scheduleError && !liveVoyages.length"
          class="admin-panel" role="status">운항 없음 · 차량 0대</p>
        <p v-if="!showDemoScene && scheduleError" class="admin-panel" role="alert">{{ scheduleError }}</p>
        <p v-if="!showDemoScene && placementRunError" role="alert">{{ placementRunError.includes('Placement plans for a departed or closed stop')
          ? '종료된 기항지의 배치안은 변경할 수 없습니다.' : placementRunError }}</p>
        <p v-if="!showDemoScene && stopId && plansLoadedStopId === stopId && !selectedPlanId && !creatingPlacement && !placementRunError"
          class="admin-panel" role="status">이 기항지에 저장된 배치안이 없습니다.</p>
        <p v-if="!showDemoScene && placementRunNotice" class="admin-panel" role="status">{{ placementRunNotice }}</p>
        <div v-if="!showDemoScene && (showInitialSceneLoading || (liveScene && !dimensions))" class="scene-status">
          <span v-if="showInitialSceneLoading" role="status">선박 제원과 배치안 조회 중</span>
          <span v-else-if="liveScene && !dimensions">표시할 갑판 제원이나 경계 좌표가 없습니다.</span>
        </div>
        <p v-if="!showDemoScene && !coordinateContractVerified" class="admin-panel" role="alert">
          갑판 좌표 기준을 확인할 수 없어 실제 배치 표시와 편집을 중지했습니다.
        </p>
        <p v-if="!showDemoScene && missingScenePositions && String(loadedSceneStopId) === String(stopId)"
          class="admin-panel" role="status">신규 승선 대기 {{ missingScenePositions }}대는 현재 배치 좌표가 없어 모델에 표시되지 않습니다. 현재 기항지 배치를 생성하거나 재배치해 주세요.</p>
        <p v-if="!showDemoScene && unverifiedOnboardCount && String(loadedSceneStopId) === String(stopId)"
          class="admin-panel" role="status">선적 차량 {{ unverifiedOnboardCount }}대의 실제 좌표를 승인 기록과 대조할 수 없어 모델에서 제외했습니다.</p>
        <VesselDeckPreview
          v-model:roof-visible="roofVisible"
          ref="deckPreview"
          :process-demo-vehicle="processDemoVehicle"
          :operational-ramp-open="Boolean(operationalRampOpen)"
          :ramp-state="liveScene?.rampState ?? 'CLOSED'"
          :ramp-finalized="liveScene?.rampFinalized === true"
          :operate-ramp="action => operateVesselRamp(stopId, action)"
          @ramp-changed="liveScene && Object.assign(liveScene, $event)"
          v-if="!showDemoScene && dimensions && coordinateContractVerified"
          :key="[liveScene?.vessel?.id, stopId, deckId, showingOnboard].join(':')"
          :dimensions="dimensions"
          :vehicles="liveVehicles"
          :trip-id="String(stopId)"
          :selected-id="selectedId"
          :plan="showingOnboard ? null : liveScene?.plan"
          :read-only="showingOnboard"
          :unloading-stop-order="['ARRIVED', 'BOARDING'].includes(currentSceneStop?.status) ? Number(currentSceneStop.stopOrder) : null"
          :busy="placementBusy"
          :can-approve="placementValidation?.valid === true"
          :validation-result="placementValidation"
          @select="selectDeckVehicle"
          @editing-change="deckEditing = $event"
          @request-demo="openDemoScene()"
          @save-placement="savePlacement"
          @approve-placement="approvePlacement"
        />
        <VesselDeckPreview
          v-model:roof-visible="roofVisible"
          v-if="showDemoScene && demoScene"
          :key="demoRevision"
          :dimensions="demoScene.dimensions"
          :vehicles="demoScene.vehicles"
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
              <div><dt>선체 깊이</dt><dd>{{ liveScene.vessel.depthMm == null ? '미등록' : formatDeckNumber(liveScene.vessel.depthMm) + ' mm' }}</dd></div>
              <div><dt>갑판</dt><dd>{{ formatDeckNumber(dimensions.deckLengthMm) }} × {{ formatDeckNumber(dimensions.deckWidthMm) }} mm</dd></div>
              <div v-if="deck.maxWeightKg != null"><dt>차량 중량 예산</dt><dd>{{ formatDeckNumber(deck.maxWeightKg) }} kg</dd></div>
              <div v-if="deck.usableVehicleAreaMm2 != null"><dt>예약 가능 면적</dt><dd>{{ formatDeckNumber(deck.usableVehicleAreaMm2 / 1e6) }} m²</dd></div>
              <div><dt>표시 차량</dt><dd>{{ measuredSummary.count }}대</dd></div>
              <div><dt>계근 확인 / 미확인</dt><dd>{{ measuredSummary.measuredCount }}대 / {{ measuredSummary.unknownCount }}대</dd></div>
              <div><dt>실측 중량 합계</dt><dd>{{ formatDeckNumber(measuredSummary.weightKg) }} kg</dd></div>
            </dl>
            <p class="vessel-detail-note">차량 외형은 실제 제원의 80%, 점유 바닥은 100%로 표시합니다. 바닥 색상은 차량별 실측 중량을 나타냅니다.</p>
          </template>
          <p v-if="balance" class="vessel-detail-note">
            참고 모멘트 · 기준점 X {{ formatDeckNumber(balance.reference.reference_x_mm) }} mm · Z {{ formatDeckNumber(balance.reference.reference_z_mm) }} mm<br />
            횡방향 {{ formatDeckNumber(balance.transverse) }} kg·m · 종방향 {{ formatDeckNumber(balance.longitudinal) }} kg·m
          </p>
        </details>
      </template>
    </template>

    <AdminLiveDashboard v-else-if="isDashboard" kind="vessel" :destination="destination" />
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

    <template v-else-if="isBoarding || isCamera">
      <template v-if="signedIn">
        <div class="admin-panel admin-filters">
          <label>운항일 <input type="date" class="rw-select" v-model="voyageDate"></label>
          <label>항차
            <UiDropdown v-model="voyageId" :disabled="creatingPlacement || loadingVoyages || !voyageOptions.length"
              :label="voyageOptions.find(item => Number(item.voyageId) === Number(voyageId))?.voyageNumber ?? '담당 항차 없음'"
              :options="voyageOptions.map(item => ({ value: Number(item.voyageId), label: item.voyageNumber + ' · ' + item.vesselName }))" />
          </label>
          <label>기항지
            <UiDropdown v-model="stopId" :disabled="creatingPlacement || loadingStops || !liveStops.length"
              :label="liveStops.find(item => item.id === stopId)?.portName ?? '기항지 없음'"
              :options="liveStops.map(item => ({ value: item.id, label: item.stopOrder + ' · ' + item.portName }))" />
          </label>
          <p v-if="scheduleError" role="alert">{{ scheduleError }}</p>
        </div>
        <BoardingCallPanel v-if="isBoarding && stopId" :stop-id="stopId" />
        <LivePlatePanel :key="isBoarding ? 'boarding' : 'unloading'" :mode="isBoarding ? 'boarding' : 'unloading'"
          :voyage-stop-id="stopId" />
      </template>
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
