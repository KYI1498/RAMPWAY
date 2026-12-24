<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { getPlateLogs } from '../../services/adminPlateLogs'
import {
  completeVehicleOperation,
  getVoyageOperations,
  getVehicleOperationEvents,
  markVehicleNoShow,
  transitionVoyage,
} from '../../services/adminVesselScene'
import {
  canProcessVehicle as canProcess,
  placementWorkflowGuide,
  scheduledPlacementControls,
  vehicleActions,
  voyageActions,
} from './voyageOperationActions.js'
import { runConfirmedVehicleOperation } from './operationalRamp.js'
import { operationSteps } from './operationSteps.js'
import { stepNavigation } from './operationStepNavigation.js'
import BoardingCallPanel from './BoardingCallPanel.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { runOperationBatch } from '../../services/passengerOperations'
import PassengerOperationsPanel from './PassengerOperationsPanel.vue'

// ---------------------------------------------------------------------------
// Props & Emits
// ---------------------------------------------------------------------------
const props = defineProps({
  voyageId: { type: Number, default: null },
  stopId: { type: Number, default: null },
  stops: { type: Array, default: () => [] },
  vehicles: { type: Array, default: () => [] },
  plan: { type: Object, default: null },
  sceneReady: { type: Boolean, default: false },
  planReady: { type: Boolean, default: false },
  placementBusy: { type: Boolean, default: false },
  placementDirty: { type: Boolean, default: false },
  placementFeedback: { type: Object, default: null },
  rampOpen: { type: Boolean, default: false },
  rampFinalized: { type: Boolean, default: false },
  onRamp: { type: Function, required: true },
  onUpdated: { type: Function, required: true },
  onVehicleUpdated: { type: Function, required: true },
  onReplan: { type: Function, default: null },
  onRevise: { type: Function, default: null },
  prepareBoarding: { type: Function, default: null },
  prepareUnload: { type: Function, default: null },
  closeForDeparture: { type: Function, default: null },
  resumeAfterDepartureFailure: { type: Function, default: null },
})

const emit = defineEmits(['progress', 'generate-placement', 'approve-plan'])

// ---------------------------------------------------------------------------
// 상태 및 상수
// ---------------------------------------------------------------------------
const pageSize = 5
const progress = ref(null)
const busy = ref(false)
const error = ref('')
const notice = ref('')
const boardingCallPanel = ref(null)

const historyVehicle = ref(null)
const historyPage = ref(null)
const historyError = ref('')
let historyRequest = 0

const vehiclePage = ref(0)
const restartRequested = ref(false)
const reviewedIndex = ref(null)

const keys = new Map()
let generation = 0
let recognitionTimer
let recognitionController

const EVENT_LABELS = {
  LOAD: '승선',
  UNLOAD: '하선',
  CHECK_IN: '접수',
  NO_SHOW: '미탑승',
  POSITION: '좌표 변경',
}

const eventLabel = type => EVENT_LABELS[type] ?? type

watch(progress, value => emit('progress', value), { immediate: true })

// ---------------------------------------------------------------------------
// 공통 헬퍼 & 운항 상태 조회
// ---------------------------------------------------------------------------
function describe(failure) {
  const response = failure?.response
  if (response?.status === 401) {
    return '관리자 로그인이 만료되었습니다. 선박 관리자 계정으로 다시 로그인해 주세요.'
  }
  if (response?.status === 403) {
    return '선박 관리자 권한과 담당 선박 배정을 확인해 주세요.'
  }
  const detail = response?.data?.detail ?? response?.data?.message ?? failure?.message ?? '요청 실패'
  return response
    ? `HTTP ${response.status}${response.data?.code ? ` · ${response.data.code}` : ''} · ${detail}`
    : detail
}

async function reload(id = props.voyageId) {
  if (!id) return
  const ticket = ++generation
  const result = await getVoyageOperations(id)
  if (ticket === generation && id === props.voyageId) {
    progress.value = result
  }
}

async function refresh() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await props.onUpdated({ voyageId: props.voyageId, preferredStop: null })
    await reload()
  } catch (failure) {
    error.value = describe(failure)
  } finally {
    busy.value = false
  }
}

async function finishUpdate(id, preferredStop, vehicleOnly = false) {
  try {
    if (vehicleOnly) await props.onVehicleUpdated({ voyageId: id })
    else await props.onUpdated({ voyageId: id, preferredStop })
    await reload(id)
    return true
  } catch (failure) {
    error.value = `처리는 완료됐지만 재조회에 실패했습니다. 다시 조회해 주세요. · ${describe(failure)}`
    return false
  }
}

watch(
  () => props.voyageId,
  async id => {
    generation++
    progress.value = null
    error.value = ''
    notice.value = ''
    if (!id) return
    try {
      await reload(id)
    } catch (failure) {
      error.value = describe(failure)
    }
  },
  { immediate: true },
)

watch(() => props.stopId, () => {
  error.value = ''
  notice.value = ''
  closeVehicleHistory()
})

// ---------------------------------------------------------------------------
// 차량 목록 · 순서 · 워크플로우 계산
// ---------------------------------------------------------------------------
const actions = computed(() => voyageActions(progress.value, props.stopId))

const vehicleRows = computed(() => (
  props.sceneReady
    ? vehicleActions(progress.value, props.stopId, props.stops, props.vehicles, props.plan)
    : []
))

const orderedVehicleRows = computed(() => {
  const positions = new Map((props.plan?.placements ?? []).map(p => [String(p.reservationVehicleId), p]))
  const orderOf = row => {
    const position = positions.get(String(row.id))
    const value = row.action === 'load' ? position?.loadingOrder : position?.unloadingOrder
    return value == null ? Number.MAX_SAFE_INTEGER : Number(value)
  }
  return [...vehicleRows.value].sort((a, b) => orderOf(a) - orderOf(b) || Number(a.id) - Number(b.id))
})

function boardingOrder(id) {
  const placement = props.plan?.placements?.find(row => String(row.reservationVehicleId) === String(id))
  return placement?.loadingOrder ?? null
}

const unloadingPending = computed(() => vehicleRows.value.some(row => row.action === 'unload'))
const loadingPending = computed(() => vehicleRows.value.some(row => row.action === 'load'))

const currentAtStop = computed(() => (
  String(progress.value?.currentStop?.id) === String(props.stopId)
  && ['ARRIVED', 'BOARDING'].includes(progress.value?.currentStop?.status)
))

const canCloseRamp = computed(() => (
  currentAtStop.value
  && props.rampOpen
  && !unloadingPending.value
  && !loadingPending.value
  && (progress.value?.nextStop == null || props.plan?.status === 'APPROVED')
))

function canProcessVehicle(item) {
  return canProcess(item, props.rampOpen, vehicleRows.value)
}

const selectedStop = computed(() => props.stops.find(s => String(s.id) === String(props.stopId)))

const guide = computed(() => (
  placementWorkflowGuide(
    progress.value,
    props.stopId,
    props.stops,
    props.plan,
    vehicleRows.value,
    props.vehicles,
  )
))

// eslint-disable-next-line no-unused-vars
const scheduledControls = computed(() => (
  scheduledPlacementControls(
    progress.value,
    selectedStop.value,
    props.plan,
    props.sceneReady && props.planReady && !props.rampFinalized,
  )
))

const earlierCheckedIn = computed(() => (
  props.sceneReady && selectedStop.value
    ? props.vehicles.filter(
      v => v.status === 'CHECKED_IN' && Number(v.boardingStopOrder) < Number(selectedStop.value.stopOrder),
    )
    : []
))

const missingLoadedPositions = computed(() => (
  props.sceneReady && props.plan
    ? props.vehicles.filter(v => v.status === 'LOADED' && !v.plannedPosition)
    : []
))

const stopFlow = computed(() => {
  const current = progress.value?.currentStop
  if (!props.sceneReady || !current || String(current.id) !== String(props.stopId) || !selectedStop.value) {
    return null
  }
  const order = Number(selectedStop.value.stopOrder)
  const loaded = props.vehicles.filter(v => v.status === 'LOADED')
  const planForStop = props.plan && String(props.plan.voyageStopId) === String(props.stopId) ? props.plan : null
  const placedIds = new Set((planForStop?.placements ?? []).map(p => String(p.reservationVehicleId)))
  const missingIncoming = props.vehicles.some(
    v => v.status === 'CHECKED_IN' && Number(v.boardingStopOrder) === order && !placedIds.has(String(v.id)),
  )

  return {
    unloading: loaded.filter(v => Number(v.alightingStopOrder) === order).length,
    retained: loaded.filter(v => Number(v.alightingStopOrder) > order).length,
    incoming: props.vehicles.filter(v => v.status === 'CHECKED_IN' && Number(v.boardingStopOrder) === order).length,
    overdue: props.vehicles.some(v => v.status === 'CHECKED_IN' && Number(v.boardingStopOrder) < order),
    canGenerate: !props.rampFinalized && current.status === 'BOARDING'
      && (planForStop?.status !== 'APPROVED' || missingIncoming),
    missingIncoming,
  }
})

const closedWithPending = computed(() => (
  props.rampFinalized && currentAtStop.value
  && (stopFlow.value?.unloading > 0 || stopFlow.value?.incoming > 0)
))

const pendingBoarders = computed(() => (
  props.vehicles.filter(
    v => v.status === 'CHECKED_IN' && Number(v.boardingStopOrder) === Number(selectedStop.value?.stopOrder),
  )
))

const listedVehicles = computed(() => {
  const loadedRows = props.vehicles
    .filter(v => v.status === 'LOADED')
    .map(vehicle => ({ vehicle, incoming: false }))

  const incomingRows = [...pendingBoarders.value]
    .sort((a, b) => (
      (boardingOrder(a.id) ?? Number.MAX_SAFE_INTEGER) - (boardingOrder(b.id) ?? Number.MAX_SAFE_INTEGER)
      || String(a.plateNumber ?? a.id).localeCompare(String(b.plateNumber ?? b.id), 'ko', { numeric: true })
    ))
    .map(vehicle => ({ vehicle, incoming: true }))

  return [...loadedRows, ...incomingRows]
})

const vehiclePages = computed(() => Math.max(1, Math.ceil(listedVehicles.value.length / pageSize)))
const visibleVehicles = computed(() => (
  listedVehicles.value.slice(vehiclePage.value * pageSize, (vehiclePage.value + 1) * pageSize)
))

const selectedHistoryVehicle = computed(() => (
  props.vehicles.find(v => String(v.id) === String(historyVehicle.value?.id))
))

const selectedHistoryAction = computed(() => (
  orderedVehicleRows.value.find(
    row => String(row.id) === String(historyVehicle.value?.id) && row.action === displayedWorkflow.value?.action,
  )
))

const nextProcessingVehicle = computed(() => (
  orderedVehicleRows.value.find(row => row.action === displayedWorkflow.value?.action && canProcessVehicle(row))
))

function canResolveNoShow(vehicle) {
  return currentAtStop.value
    && progress.value?.currentStop?.status === 'BOARDING'
    && pendingBoarders.value.some(item => String(item.id) === String(vehicle.id))
}

// ---------------------------------------------------------------------------
// 단계 내비게이션 & 표시 제어
// ---------------------------------------------------------------------------
const workflow = computed(() => {
  if (!props.sceneReady) return null
  const flow = operationSteps({
    progress: progress.value,
    stopId: props.stopId,
    stop: selectedStop.value,
    plan: props.plan,
    rows: vehicleRows.value,
    rampOpen: props.rampOpen,
    rampFinalized: props.rampFinalized,
  })
  if (closedWithPending.value && flow) {
    const first = Number(selectedStop.value?.stopOrder) === 1
    const index = stopFlow.value?.unloading ? (first ? 5 : 2) : (first ? 5 : 6)
    return {
      ...flow,
      index,
      action: 'blocked',
      hint: '램프 폐쇄 후 남은 차량을 확인하세요. 실제 미승선 차량은 미탑승 처리할 수 있습니다.',
    }
  }
  if (flow?.action === 'load' && stopFlow.value?.missingIncoming && stopFlow.value.canGenerate) {
    return {
      ...flow,
      index: Number(selectedStop.value.stopOrder) === 1 ? 0 : 4,
      action: 'generate',
      hint: '배치 좌표가 없는 신규 차량을 위해 재배치하세요.',
    }
  }
  return flow
})

const canRestartPlacement = computed(() => (
  !busy.value
  && !props.placementBusy
  && props.planReady
  && !props.rampFinalized
  && !unloadingPending.value
  && !stopFlow.value?.overdue
  && !props.placementDirty
  && (progress.value?.status === 'SCHEDULED' || currentAtStop.value)
))

const canRevise = computed(() => (
  canRestartPlacement.value
  && !props.rampOpen
  && props.plan?.status === 'APPROVED'
  && String(props.plan?.voyageStopId) === String(props.stopId)
))

function navigation(index) {
  return stepNavigation({
    flow: workflow.value,
    index,
    canRestart: canRestartPlacement.value,
    canRevise: canRevise.value,
  })
}

const displayedWorkflow = computed(() => {
  const flow = workflow.value
  if (!flow) return null
  if (restartRequested.value && canRestartPlacement.value) {
    return { ...flow, index: reviewedIndex.value ?? 0, action: 'generate', hint: '운항 제어에서 새 배치안을 생성하세요.' }
  }
  if (reviewedIndex.value != null && reviewedIndex.value < flow.index) {
    return {
      ...flow,
      index: reviewedIndex.value,
      action: 'review',
      hint: '완료 단계 조회 중입니다. 현재 단계로 돌아가기를 눌러 계속하세요.',
    }
  }
  return flow
})

function cancelRestart() {
  restartRequested.value = false
  reviewedIndex.value = null
}

watch(vehiclePages, pages => {
  vehiclePage.value = Math.min(vehiclePage.value, pages - 1)
})

watch(() => [props.stopId, displayedWorkflow.value?.action], () => {
  vehiclePage.value = 0
})

watch(() => [props.stopId, props.plan?.id, workflow.value?.index], cancelRestart)

async function selectStep(index) {
  if (busy.value || props.placementBusy) return
  const target = navigation(index)
  if (!target) return
  if (target.kind === 'current') {
    cancelRestart()
    return
  }
  if (target.kind === 'revise') {
    if (!window.confirm('기존 승인안을 유지하고 재검증할 새 초안을 만들까요?')) return
    busy.value = true
    try {
      await props.onRevise?.()
    } finally {
      busy.value = false
    }
    return
  }
  if (target.kind === 'review' && workflow.value?.steps[index] === '램프 개방' && props.rampOpen) {
    await refresh()
    return
  }
  reviewedIndex.value = index
  restartRequested.value = target.kind === 'generate'
}

function generateFromControl() {
  if (displayedWorkflow.value?.action !== 'generate' || busy.value || props.placementBusy) return
  if (restartRequested.value && !window.confirm('새 배치안을 생성할까요? 기존 승선 기록과 승인 이력은 유지됩니다.')) return
  emit('generate-placement')
}

const nextAction = action => (!busy.value && displayedWorkflow.value?.action === action ? 'next-operation' : '')

const nextVehicle = item => {
  if (busy.value || displayedWorkflow.value?.action !== item.action || !canProcessVehicle(item)) return ''
  const first = orderedVehicleRows.value.find(row => row.action === item.action && canProcessVehicle(row))
  return String(first?.id) === String(item.id) ? 'next-operation' : ''
}

const stopName = id => props.stops.find(s => String(s.id) === String(id))?.portName ?? `기항지 ${id}`

function actionEnabled(item) {
  if (busy.value || !props.sceneReady) return false
  if (item.action === 'START') {
    return String(props.stopId) === String(item.stopId)
      && props.plan?.status === 'APPROVED'
      && String(props.plan?.voyageStopId) === String(item.stopId)
  }
  if (item.action === 'OPEN_BOARDING') return !unloadingPending.value && props.rampOpen
  if (['DEPART', 'FINISH'].includes(item.action)) {
    if (item.action === 'FINISH') {
      return vehicleRows.value.length === 0 && props.rampFinalized
    }
    return vehicleRows.value.length === 0
      && props.rampFinalized
      && Array.isArray(progress.value?.pendingVehicles)
      && progress.value.pendingVehicles.length === 0
  }
  return true
}

// ---------------------------------------------------------------------------
// 램프 · 항차 · 차량 처리 액션
// ---------------------------------------------------------------------------
async function changeRamp(action) {
  const requiredStep = action === 'open' ? 'ramp-open' : 'ramp-close'
  if (busy.value || displayedWorkflow.value?.action !== requiredStep) return
  if (action === 'close' && !canCloseRamp.value) return
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    await props.onRamp(action)
    notice.value = action === 'open' ? '램프 개방 완료' : '램프 폐쇄 완료'
    await reload()
  } catch (failure) {
    error.value = describe(failure)
  } finally {
    busy.value = false
  }
}

async function runVoyage(item) {
  if (!actionEnabled(item)) return
  const id = props.voyageId
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    if (item.action === 'DEPART') await props.closeForDeparture?.()
    progress.value = await transitionVoyage(id, item.stopId, item.action)
    notice.value = `${item.label} 처리 완료`
    await finishUpdate(
      id,
      item.action === 'DEPART'
        ? progress.value?.nextStop?.id ?? null
        : (item.action === 'ARRIVE' || item.action === 'START' ? item.stopId : null),
    )
    // 중간 기항지 승선 개방 직후 잔류 차량 기준 재배치를 이어간다.
    if (
      item.action === 'OPEN_BOARDING'
      && Number(selectedStop.value?.stopOrder) > 1
      && String(props.stopId) === String(item.stopId)
    ) {
      await props.onReplan?.(item.stopId)
    }
  } catch (failure) {
    if (item.action === 'DEPART') props.resumeAfterDepartureFailure?.()
    error.value = describe(failure)
  } finally {
    busy.value = false
  }
}

function nextHistoryIds(id, action) {
  const ids = orderedVehicleRows.value.filter(row => row.action === action).map(row => row.id)
  const index = ids.findIndex(value => String(value) === String(id))
  return index < 0 ? [] : [...ids.slice(index + 1), ...ids.slice(0, index)]
}

async function advanceHistory(processedId, ids) {
  if (String(historyVehicle.value?.id) !== String(processedId)) return
  const next = ids
    .map(id => props.vehicles.find(v => String(v.id) === String(id)))
    .find(v => v && vehicleRows.value.some(row => String(row.id) === String(v.id)))

  if (next) {
    const index = listedVehicles.value.findIndex(row => String(row.vehicle.id) === String(next.id))
    if (index >= 0) vehiclePage.value = Math.floor(index / pageSize)
    await showVehicleHistory(next)
  } else {
    await showVehicleHistory(historyVehicle.value)
  }
}

async function runVehicle(item, playback = null) {
  if (busy.value || !canProcessVehicle(item) || !props.sceneReady) return
  const id = props.voyageId
  const stop = props.stopId
  const nextIds = nextHistoryIds(item.id, item.action)
  const operationKey = [id, stop, item.id, item.action].join(':')
  if (!keys.has(operationKey)) keys.set(operationKey, crypto.randomUUID())

  busy.value = true
  error.value = ''
  notice.value = ''
  const held = typeof playback === 'function'
    ? { complete: playback, cancel() {} }
    : item.action === 'unload'
      ? props.prepareUnload?.(item.id)
      : props.prepareBoarding?.(item.id)

  try {
    let refreshed = false
    await runConfirmedVehicleOperation({
      request: () => completeVehicleOperation(item.id, stop, item.action, keys.get(operationKey)),
      held,
      onConfirmed() {
        keys.delete(operationKey)
        notice.value = `차량 ${item.id} · ${item.action === 'load' ? '승선 완료' : '하선 완료'}`
      },
      onPlaybackError() {
        error.value = '차량 처리는 완료됐지만 애니메이션을 재생하지 못했습니다.'
      },
      refresh: async () => {
        refreshed = await finishUpdate(id, null, true)
      },
    })
    if (item.action === 'load') await boardingCallPanel.value?.afterVehicleCompleted(item.id)
    if (refreshed) await advanceHistory(item.id, nextIds)
    return true
  } catch (failure) {
    error.value = describe(failure)
    return false
  } finally {
    busy.value = false
  }
}

async function runVehicleBatch(action) {
  const items = orderedVehicleRows.value.filter(row => row.action === action && (row.enabled ?? canProcessVehicle(row)))
  if (busy.value || !props.rampOpen || !items.length) return
  if (action === 'load' && unloadingPending.value) return
  if (!window.confirm(`${items.length}대 차량을 ${action === 'load' ? '승선' : '하선'} 처리할까요?`)) return

  busy.value = true
  error.value = ''
  notice.value = ''
  let done = 0
  try {
    for (let i = 0; i < items.length; i += 100) {
      const result = await runOperationBatch(
        'vehicle',
        action.toUpperCase(),
        props.stopId,
        items.slice(i, i + 100).map(row => row.id),
        crypto.randomUUID(),
      )
      done += result.results.filter(r => r.status === 'DONE').length
      const failure = result.results.find(r => r.status === 'FAILED')
      if (failure) {
        error.value = `차량 ${failure.id} 처리 실패 · ${failure.message}`
        break
      }
    }
    notice.value = `${done}대 처리 완료`
  } catch (failure) {
    error.value = describe(failure)
  } finally {
    try {
      await finishUpdate(props.voyageId, null, true)
    } catch (failure) {
      error.value = describe(failure)
    }
    busy.value = false
  }
}

async function resolveNoShow(vehicle) {
  if (busy.value || !canResolveNoShow(vehicle)) return
  if (!window.confirm(`${vehicle.plateNumber || vehicle.id} 차량을 미탑승 처리할까요? 실제 승선하지 않은 차량만 처리하세요.`)) return
  busy.value = true
  error.value = ''
  const nextIds = nextHistoryIds(vehicle.id, 'load')
  try {
    await markVehicleNoShow(vehicle.id, props.stopId, crypto.randomUUID())
    notice.value = `${vehicle.plateNumber || vehicle.id} 미탑승 처리 완료`
    const refreshed = await finishUpdate(props.voyageId, null, true)
    if (refreshed) {
      await boardingCallPanel.value?.afterVehicleCompleted(vehicle.id)
      await advanceHistory(vehicle.id, nextIds)
    }
  } catch (failure) {
    error.value = describe(failure)
  } finally {
    busy.value = false
  }
}

async function showVehicleHistory(vehicle, page = 0) {
  if (!vehicle) return
  const request = ++historyRequest
  historyVehicle.value = vehicle
  historyPage.value = null
  historyError.value = ''
  try {
    const result = await getVehicleOperationEvents(vehicle.id, page)
    if (request === historyRequest) historyPage.value = result
  } catch (failure) {
    if (request === historyRequest) historyError.value = describe(failure)
  }
}

function closeVehicleHistory() {
  historyRequest++
  historyVehicle.value = null
  historyPage.value = null
  historyError.value = ''
}

// 시연도 실제 운영과 동일한 API 및 순서 검사를 사용한다.
async function processDemoVehicle(vehicleId, flow, playback) {
  const action = flow === 'BOARDING' ? 'load' : 'unload'
  const row = orderedVehicleRows.value.find(item => String(item.id) === String(vehicleId) && item.action === action)
  if (!row) return false
  return runVehicle(row, playback)
}

defineExpose({ processDemoVehicle })

// ---------------------------------------------------------------------------
// 하선 번호판 인식 폴링
// ---------------------------------------------------------------------------
watch(
  () => [props.rampOpen, props.stopId],
  ([open, stop]) => {
    recognitionController?.abort()
    clearTimeout(recognitionTimer)
    if (!open || !stop) return

    const controller = new AbortController()
    recognitionController = controller
    const openedAt = Date.now()
    const handled = new Set()
    const normalize = value => String(value ?? '').replace(/[\s-]/g, '').toUpperCase()

    async function check() {
      try {
        if (!props.sceneReady || busy.value) return
        const page = await getPlateLogs(stop, controller.signal, 0, 20, 'UNLOADING')
        if (controller.signal.aborted) return
        for (const log of [...(page.content ?? [])].reverse()) {
          if (controller.signal.aborted || busy.value) break
          if (
            handled.has(log.id)
            || log.status !== 'SUCCESS'
            || log.recognitionType !== 'UNLOADING'
            || String(log.voyageStopId) !== String(stop)
            || !(Date.parse(log.recognizedAt) >= openedAt)
          ) continue

          const plate = normalize(log.correctedPlateNumber || log.plateNumber)
          const matches = props.vehicles.filter(
            v => plate
              && normalize(v.plateNumber) === plate
              && v.status === 'LOADED'
              && Number(v.alightingStopOrder) === Number(selectedStop.value?.stopOrder),
          )
          if (matches.length !== 1) continue

          const row = vehicleRows.value.find(v => v.action === 'unload' && String(v.id) === String(matches[0].id))
          if ((row?.enabled ?? canProcessVehicle(row)) && await runVehicle(row)) {
            handled.add(log.id)
          }
        }
      } catch (failure) {
        if (!controller.signal.aborted) {
          error.value = `하선 인식 결과 조회 실패 · ${describe(failure)}`
        }
      } finally {
        if (!controller.signal.aborted) recognitionTimer = setTimeout(check, 5000)
      }
    }

    void check()
  },
  { immediate: true },
)

onBeforeUnmount(() => {
  recognitionController?.abort()
  clearTimeout(recognitionTimer)
})
</script>

<template>
  <section
    v-if="voyageId"
    class="admin-panel vessel-detail-section operations-layout"
    aria-label="실제 운항 처리"
  >
    <h2>실제 운항 처리</h2>

    <nav v-if="workflow" class="operation-steps" aria-label="현재 기항지 운항 단계">
      <ol>
        <li
          v-for="(step, index) in workflow.steps"
          :key="step"
          :aria-current="index === displayedWorkflow.index ? 'step' : undefined"
          :class="{ done: index < displayedWorkflow.index }"
        >
          <button
            type="button"
            :disabled="
              busy
              || placementBusy
              || !navigation(index)
              || (index === displayedWorkflow.index && displayedWorkflow.action !== 'review')
            "
            @click="selectStep(index)"
          >
            <span class="step-number">{{ index < displayedWorkflow.index ? '✓' : index + 1 }}</span>
            {{ step }}
          </button>
        </li>
      </ol>
      <p role="status"><strong>다음 작업</strong> · {{ displayedWorkflow.hint }}</p>
    </nav>

    <div class="operations-columns">
      <div class="operations-overview">
        <div class="panel-heading">운항 제어</div>

        <p v-if="guide && reviewedIndex == null" class="workflow-note" role="status">
          <strong>{{ guide.current }}</strong> · 다음 {{ guide.nextAction }}
        </p>
        <p v-if="plan && String(plan.voyageStopId) === String(stopId)" role="status">
          현재 배치 상태 · {{ plan.status }}
        </p>
        <p v-if="placementFeedback" :role="placementFeedback.error ? 'alert' : 'status'" class="workflow-note">
          {{ placementFeedback.message }}
        </p>

        <div class="admin-row-actions" aria-label="배치 및 램프 제어">
          <button
            type="button"
            class="admin-action"
            :class="nextAction('generate')"
            :disabled="busy || placementBusy || displayedWorkflow?.action !== 'generate'"
            @click="generateFromControl"
          >
            배치 생성
          </button>
          <button
            type="button"
            class="admin-action"
            :class="nextAction('approve')"
            :disabled="
              busy
              || placementBusy
              || placementDirty
              || displayedWorkflow?.action !== 'approve'
              || plan?.status !== 'DRAFT'
            "
            @click="emit('approve-plan')"
          >
            배치 확정
          </button>
          <button
            type="button"
            class="admin-outline"
            :class="nextAction('ramp-open')"
            :disabled="busy || placementBusy || displayedWorkflow?.action !== 'ramp-open' || rampFinalized"
            @click="changeRamp('open')"
          >
            램프 개방
          </button>
          <button
            type="button"
            class="admin-outline"
            :class="nextAction('ramp-close')"
            :disabled="busy || placementBusy || displayedWorkflow?.action !== 'ramp-close' || !canCloseRamp"
            @click="changeRamp('close')"
          >
            램프 폐쇄
          </button>
          <button
            v-if="displayedWorkflow?.action === 'review' || restartRequested"
            type="button"
            class="admin-outline"
            @click="cancelRestart"
          >
            현재 단계로 돌아가기
          </button>
        </div>

        <div v-if="currentAtStop" class="call-controls">
          <strong>기항지 승하선</strong>
          <span>{{ rampFinalized ? '램프 폐쇄 완료' : rampOpen ? '램프 개방 중' : '램프 닫힘' }}</span>
        </div>

        <p v-if="closedWithPending" class="workflow-note" role="alert">
          램프가 이미 폐쇄되어 현재 기항지의 배치 생성과 승하선이 종료되었습니다.
          대기 차량 {{ stopFlow?.incoming }}대, 하선 대상 {{ stopFlow?.unloading }}대가 남아 있습니다.
          실제 미승선 차량만 아래에서 미탑승 처리해 주세요.
        </p>
        <p v-if="closedWithPending && pendingBoarders.length" role="status">
          선적 차량에서 이력을 열어 미탑승 여부를 확인해 주세요.
        </p>
        <p
          v-else-if="stopFlow?.missingIncoming && !stopFlow.unloading && !stopFlow.overdue && stopFlow.canGenerate"
          role="status"
        >
          신규 승선 대기 차량 중 현재 배치안에 좌표가 없는 차량이 있습니다. 현재 기항지 재배치를 실행해 주세요.
        </p>

        <BoardingCallPanel
          ref="boardingCallPanel"
          v-if="currentAtStop && rampOpen && progress?.currentStop?.status === 'BOARDING' && plan?.status === 'APPROVED'"
          :stop-id="stopId"
          @boarded="refresh"
        />

        <p v-if="earlierCheckedIn.length" role="status">
          이전 기항지 차량 {{ earlierCheckedIn.map(v => v.id).join(', ') }}은 아직 CHECKED_IN입니다.
          계획 승인 후 해당 기항지에서 승선 완료를 처리해야 잔류 차량으로 반영됩니다.
        </p>
        <p v-if="missingLoadedPositions.length" role="alert">
          승선 중인 차량 {{ missingLoadedPositions.map(v => v.id).join(', ') }}의 좌표가 선택 계획에 없습니다.
          최신 입력으로 배치안을 다시 확인해 주세요.
        </p>
        <p v-if="error" role="alert">{{ error }}</p>
        <p v-if="notice" role="status">{{ notice }}</p>

        <div class="admin-row-actions">
          <button
            v-if="currentAtStop && rampOpen && ['load', 'unload'].includes(displayedWorkflow?.action)"
            type="button"
            class="admin-outline"
            :disabled="busy || !vehicleRows.some(r => r.action === displayedWorkflow.action && (r.enabled ?? canProcessVehicle(r)))"
            @click="runVehicleBatch(displayedWorkflow.action)"
          >
            전체 {{ displayedWorkflow.action === 'load' ? '승선' : '하선' }} 처리
          </button>
          <button
            v-for="item in actions"
            :key="item.action"
            type="button"
            class="admin-action"
            :disabled="displayedWorkflow?.action !== item.action || !actionEnabled(item)"
            :class="actionEnabled(item) ? nextAction(item.action) : ''"
            @click="runVoyage(item)"
          >
            {{ item.label }} · {{ stopName(item.stopId) }}
          </button>
          <button
            v-if="nextProcessingVehicle"
            type="button"
            class="admin-outline"
            :disabled="busy"
            :class="nextVehicle(nextProcessingVehicle)"
            @click="showVehicleHistory(vehicles.find(v => String(v.id) === String(nextProcessingVehicle.id)))"
          >
            다음 차량 {{ nextProcessingVehicle.action === 'load' ? '승선' : '하선' }} 처리
          </button>
        </div>

        <p v-if="vehicleRows.some(item => item.action === 'load' && !item.enabled)">
          현재 기항지의 승인 계획과 차량 계근 상태를 확인해 주세요.
        </p>
      </div>

      <div class="operations-actions">
        <div v-if="stopFlow" class="stop-flow-summary">
          <strong class="panel-heading">{{ selectedStop.portName }} 차량 현황</strong>
          <div class="vehicle-counts">
            <div><span>하선 대기</span><b>{{ stopFlow.unloading }}대</b></div>
            <div><span>잔류 승선</span><b>{{ stopFlow.retained }}대</b></div>
            <div><span>신규 승선 대기</span><b>{{ stopFlow.incoming }}대</b></div>
          </div>
          <p v-if="stopFlow.unloading">차량별 하선 처리를 먼저 완료해 주세요.</p>
          <p v-else-if="stopFlow.overdue">이전 기항지의 미처리 승선 차량을 확인해 주세요.</p>
          <p v-else-if="selectedStop.status === 'ARRIVED'">승선 개방 후 현재 기항지 배치를 생성해 주세요.</p>
        </div>

        <section v-if="stopFlow" class="onboard-details">
          <strong>선적 차량 · 이력 관리</strong>
          <ul>
            <li v-for="{ vehicle: v, incoming } in visibleVehicles" :key="v.id" class="vehicle-history-row">
              <span>
                {{ v.plateNumber || '번호판 미등록' }} ·
                {{
                  incoming
                    ? '신규 승선 대기'
                    : (Number(v.alightingStopOrder) === Number(selectedStop?.stopOrder) ? '하선 예정' : '잔류 승선')
                }}
                <template v-if="incoming">
                  · {{ boardingOrder(v.id) == null ? '승선 순서 미확정' : `승선 순서 ${boardingOrder(v.id)}번` }}
                </template>
              </span>
              <button type="button" class="admin-outline" @click="showVehicleHistory(v)">이력·처리</button>
            </li>
          </ul>

          <PaginationBar
            v-if="vehiclePages > 1"
            :page="vehiclePage"
            :total-pages="vehiclePages"
            :first="vehiclePage === 0"
            :last="vehiclePage + 1 >= vehiclePages"
            @change-page="vehiclePage = $event"
          />

          <p v-if="stopFlow.missingIncoming && stopFlow.canGenerate" role="status">
            좌표가 없는 신규 차량은 운항 제어에서 현재 기항지 배치를 생성해 주세요.
          </p>

          <div v-if="historyVehicle" class="call-controls" aria-live="polite">
            <strong>{{ historyVehicle.plateNumber }} 처리 이력</strong>
            <div class="admin-row-actions">
              <button
                v-if="selectedHistoryAction && canProcessVehicle(selectedHistoryAction)"
                type="button"
                class="admin-outline"
                :disabled="busy"
                @click="runVehicle(selectedHistoryAction)"
              >
                {{ selectedHistoryAction.action === 'load' ? '승선 완료' : '하선 처리' }}
              </button>
              <button
                v-if="selectedHistoryVehicle && canResolveNoShow(selectedHistoryVehicle)"
                type="button"
                class="admin-outline"
                :disabled="busy"
                @click="resolveNoShow(selectedHistoryVehicle)"
              >
                미탑승 처리
              </button>
            </div>

            <div class="history-content">
              <p v-if="historyError" role="alert">{{ historyError }}</p>
              <p v-else-if="!historyPage">이력 조회 중</p>
              <p v-else-if="!historyPage.content?.length">저장된 처리 이력이 없습니다.</p>
              <ul v-else>
                <li v-for="event in historyPage.content" :key="event.eventId">
                  {{ eventLabel(event.eventType) }} · 기항지 {{ event.voyageStopId }} · {{ event.occurredAt }}
                </li>
              </ul>
            </div>

            <PaginationBar
              v-if="historyPage?.totalPages > 1"
              :page="historyPage.page"
              :total-pages="historyPage.totalPages"
              :first="historyPage.page === 0"
              :last="historyPage.page + 1 >= historyPage.totalPages"
              @change-page="showVehicleHistory(historyVehicle, $event)"
            />

            <div class="admin-row-actions">
              <button type="button" class="admin-outline" @click="closeVehicleHistory">닫기</button>
            </div>
          </div>
        </section>
      </div>
    </div>
  </section>
  <PassengerOperationsPanel v-if="currentAtStop && voyageId && stopId" :voyage-id="Number(voyageId)" :stop-id="Number(stopId)" />
</template>

<style scoped>
.operations-layout > h2 {
  margin: 0;
  font-size: 20px;
  line-height: 1.35;
  font-weight: 700;
}

.operation-steps {
  margin-top: 16px;
  padding: 14px 16px;
  border: 1px solid #cbd5e1;
  border-radius: 10px;
}

.operation-steps ol {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin: 0;
  padding: 0;
  list-style: none;
}

.operation-steps li {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 9px;
  border: 1px solid #cbd5e1;
  border-radius: 7px;
  font-size: 13px;
}

.operation-steps li button {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: inherit;
  font: inherit;
}

.operation-steps li button:enabled {
  cursor: pointer;
  text-decoration: underline;
  text-underline-offset: 3px;
}

.operation-steps li button:disabled {
  cursor: default;
}

.step-number {
  display: grid;
  place-items: center;
  min-width: 21px;
  height: 21px;
  border-radius: 50%;
  background: #e2e8f0;
  color: #334155;
  font-weight: 700;
}

.operation-steps li.done .step-number {
  background: #d1fae5;
  color: #065f46;
}

.operation-steps li[aria-current='step'] {
  border-color: #2563eb;
  color: #1d4ed8;
  background: #dbeafe;
  font-weight: 700;
}

.operation-steps li[aria-current='step'] .step-number {
  background: #2563eb;
  color: #ffffff;
}

.operation-steps p {
  margin: 10px 0 0;
  font-size: 14px;
}

.operations-columns {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  align-items: start;
  margin-top: 16px;
  padding-top: 18px;
  border-top: 1px solid #cbd5e1;
  font-size: 15px;
  line-height: 1.55;
}

.operations-columns :is(p, ul) {
  margin-block: 0;
}

.operations-columns :is(strong, summary) {
  font-size: 16px;
  font-weight: 700;
}

.operations-columns .admin-row-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.operations-columns :is(.admin-action, .admin-outline) {
  min-height: 40px;
  padding: 8px 14px;
  font-size: 14px;
  line-height: 1.3;
}

.operations-columns .next-operation:not(:disabled) {
  outline: 2px solid #3b82f6;
  outline-offset: 2px;
  animation: next-operation-pulse 1.8s ease-in-out infinite;
}

@keyframes next-operation-pulse {
  50% { box-shadow: 0 0 0 5px #3b82f633; }
}

@media (prefers-reduced-motion: reduce) {
  .operations-columns .next-operation:not(:disabled) { animation: none; }
}

.operations-overview {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 12px;
  padding-right: 24px;
  min-width: 0;
}

.operations-actions {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 12px;
  border-left: 1px solid #cbd5e1;
  padding-left: 24px;
  min-width: 0;
}

.panel-heading {
  font-size: 16px;
  font-weight: 700;
  line-height: 1.55;
}

.workflow-note {
  font-size: 15px;
}

.call-controls {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
  margin: 12px 0;
}

.stop-flow-summary {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 8px;
  padding: 0;
}

.stop-flow-summary p {
  margin: 0;
  font-size: 0.9rem;
}

.vehicle-counts {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.vehicle-counts > div {
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 10px 12px;
  border: 1px solid #cbd5e1;
  border-radius: 8px;
}

.vehicle-counts span {
  font-size: 13px;
}

.vehicle-counts b {
  font-size: 18px;
}

.onboard-details {
  margin: 0;
  border-top: 1px solid #cbd5e1;
  padding-top: 12px;
}

.onboard-details ul {
  padding: 0;
  margin: 8px 0;
  list-style: none;
}

.onboard-details li {
  margin: 0;
  padding: 6px 0;
  border-bottom: 1px solid #dbe3ed;
}

.onboard-details .admin-row-actions {
  margin-top: 10px;
}

.onboard-details .history-content {
  width: 100%;
  min-height: 76px;
}

.onboard-details .call-controls ul {
  max-height: 110px;
  overflow-y: auto;
}

.vehicle-history-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vehicle-history-row span {
  min-width: 0;
  overflow-wrap: anywhere;
}

.operations-columns .vehicle-history-row .admin-outline,
.operations-columns .vehicle-pagination .admin-outline {
  min-height: 30px;
  padding: 4px 9px;
  flex-shrink: 0;
}

@media (max-width: 800px) {
  .operations-columns { grid-template-columns: minmax(0, 1fr); }
  .operations-overview { padding-right: 0; }
  .operations-actions {
    border-left: 0;
    border-top: 1px solid #cbd5e1;
    padding: 16px 0 0;
    margin-top: 12px;
  }
}

@media (max-width: 480px) {
  .vehicle-counts { grid-template-columns: 1fr; }
}

</style>
