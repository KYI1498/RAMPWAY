<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { getPlateLogs } from '../../services/adminPlateLogs'
import { completeVehicleOperation, getVoyageOperations, getVehicleOperationEvents, markVehicleNoShow, transitionVoyage } from '../../services/adminVesselScene'
import { canProcessVehicle as canProcess, placementWorkflowGuide, scheduledPlacementControls, vehicleActions, voyageActions } from './voyageOperationActions.js'
import { runConfirmedVehicleOperation } from './operationalRamp.js'
import { operationSteps } from './operationSteps.js'


const props = defineProps({
  voyageId: { type: Number, default: null },
  stopId: { type: Number, default: null },
  stops: { type: Array, default: () => [] },
  vehicles: { type: Array, default: () => [] },
  plan: { type: Object, default: null },
  sceneReady: { type: Boolean, default: false },
  planReady: { type: Boolean, default: false },
  rampOpen: { type: Boolean, default: false },
  rampFinalized: { type: Boolean, default: false },
  onRamp: { type: Function, required: true },
  onUpdated: { type: Function, required: true },
  onReplan: { type: Function, default: null },

  prepareUnload: { type: Function, default: null },
  closeForDeparture: { type: Function, default: null },
  resumeAfterDepartureFailure: { type: Function, default: null },
})
const emit = defineEmits(['progress', 'generate-placement', 'approve-plan'])

const progress = ref(null)
watch(progress, value => emit('progress', value), { immediate: true })
const busy = ref(false)
const error = ref('')
const notice = ref('')
const historyVehicle = ref(null)
const historyPage = ref(null)
const historyError = ref('')
const eventLabel = type => ({ LOAD: '승선', UNLOAD: '하선', CHECK_IN: '접수',
  NO_SHOW: '미탑승', POSITION: '좌표 변경' }[type] ?? type)
let historyRequest = 0
async function showVehicleHistory(vehicle, page = 0) {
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
async function resolveNoShow(vehicle) {
  if (busy.value || !currentAtStop.value || progress.value?.currentStop?.status !== 'BOARDING') return
  if (!window.confirm(`${vehicle.plateNumber || vehicle.id} 차량을 미탑승 처리할까요? 실제 승선하지 않은 차량만 처리하세요.`)) return
  busy.value = true
  error.value = ''
  try {
    await markVehicleNoShow(vehicle.id, props.stopId, crypto.randomUUID())
    notice.value = `${vehicle.plateNumber || vehicle.id} 미탑승 처리 완료`
    await finishUpdate(props.voyageId, null)
  } catch (failure) { error.value = describe(failure) }
  finally { busy.value = false }
}

const keys = new Map()
let generation = 0

async function reload(id = props.voyageId) {
  if (!id) return
  const ticket = ++generation
  const result = await getVoyageOperations(id)
  if (ticket === generation && id === props.voyageId) progress.value = result
}

watch(() => props.voyageId, async id => {
  generation++
  progress.value = null
  error.value = ''
  notice.value = ''
  if (!id) return
  try { await reload(id) } catch (failure) { error.value = describe(failure) }
}, { immediate: true })

function describe(failure) {
  const response = failure?.response
  if (response?.status === 401) return '관리자 로그인이 만료되었습니다. 선박 관리자 계정으로 다시 로그인해 주세요.'
  if (response?.status === 403) return '선박 관리자 권한과 담당 선박 배정을 확인해 주세요.'

  const detail = response?.data?.detail ?? response?.data?.message ?? failure?.message ?? '요청 실패'
  return response ? 'HTTP ' + response.status + (response.data?.code ? ' · ' + response.data.code : '') + ' · ' + detail : detail
}
const actions = computed(() => voyageActions(progress.value, props.stopId))
const vehicleRows = computed(() => props.sceneReady
  ? vehicleActions(progress.value, props.stopId, props.stops, props.vehicles, props.plan) : [])
const orderedVehicleRows = computed(() => {
  const positions = new Map((props.plan?.placements ?? []).map(p => [String(p.reservationVehicleId), p]))
  const order = row => {
    const position = positions.get(String(row.id))
    const value = row.action === 'load' ? position?.loadingOrder : position?.unloadingOrder
    return value == null ? Number.MAX_SAFE_INTEGER : Number(value)
  }
  return [...vehicleRows.value].sort((a, b) => order(a) - order(b) || Number(a.id) - Number(b.id))
})
function boardingOrder(id) {
  const placement = props.plan?.placements?.find(row => String(row.reservationVehicleId) === String(id))
  return placement?.loadingOrder ?? null
}
const unloadingPending = computed(() => vehicleRows.value.some(row => row.action === 'unload'))
const loadingPending = computed(() => vehicleRows.value.some(row => row.action === 'load'))
const currentAtStop = computed(() => String(progress.value?.currentStop?.id) === String(props.stopId)
  && ['ARRIVED', 'BOARDING'].includes(progress.value?.currentStop?.status))
const canCloseRamp = computed(() => currentAtStop.value && props.rampOpen && !unloadingPending.value
  && !loadingPending.value && (progress.value?.nextStop == null || props.plan?.status === 'APPROVED'))
function canProcessVehicle(item) {
  if (!canProcess(item, props.rampOpen, vehicleRows.value)) return false
  const first = orderedVehicleRows.value.find(row => row.action === item.action
    && canProcess(row, props.rampOpen, vehicleRows.value))
  return String(first?.id) === String(item.id)
}
async function changeRamp(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    await props.onRamp(action)
    notice.value = action === 'open' ? '램프 개방 완료' : '램프 폐쇄 완료'
    await reload()
  } catch (failure) { error.value = describe(failure) }
  finally { busy.value = false }
}
watch(() => props.stopId, () => { error.value = ''; notice.value = ''; closeVehicleHistory() })

const guide = computed(() => placementWorkflowGuide(progress.value, props.stopId, props.stops,
  props.plan, vehicleRows.value, props.vehicles))
const selectedStop = computed(() => props.stops.find(s => String(s.id) === String(props.stopId)))
const scheduledControls = computed(() => scheduledPlacementControls(progress.value, selectedStop.value,
  props.plan, props.sceneReady && props.planReady && !props.rampFinalized))
const earlierCheckedIn = computed(() => props.sceneReady && selectedStop.value
  ? props.vehicles.filter(v => v.status === 'CHECKED_IN'
    && Number(v.boardingStopOrder) < Number(selectedStop.value.stopOrder)) : [])
const missingLoadedPositions = computed(() => props.sceneReady && props.plan
  ? props.vehicles.filter(v => v.status === 'LOADED' && !v.plannedPosition) : [])
const stopFlow = computed(() => {
  const current = progress.value?.currentStop
  if (!props.sceneReady || !current || String(current.id) !== String(props.stopId) || !selectedStop.value) return null
  const order = Number(selectedStop.value.stopOrder)
  const loaded = props.vehicles.filter(v => v.status === 'LOADED')
  const planForStop = props.plan && String(props.plan.voyageStopId) === String(props.stopId) ? props.plan : null
  const placedIds = new Set((planForStop?.placements ?? []).map(p => String(p.reservationVehicleId)))
  const missingIncoming = props.vehicles.some(v => v.status === 'CHECKED_IN'
    && Number(v.boardingStopOrder) === order && !placedIds.has(String(v.id)))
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
// A closed ramp is terminal. Surface inconsistent pending vehicles instead of
// suggesting a replan or showing the boarding step as ready to execute.
const closedWithPending = computed(() => props.rampFinalized && currentAtStop.value
  && (stopFlow.value?.unloading > 0 || stopFlow.value?.incoming > 0))
const pendingBoarders = computed(() => props.vehicles.filter(v => v.status === 'CHECKED_IN'
  && Number(v.boardingStopOrder) === Number(selectedStop.value?.stopOrder)))
const workflow = computed(() => {
  if (!props.sceneReady) return null
  const flow = operationSteps({ progress: progress.value, stopId: props.stopId,
    stop: selectedStop.value, plan: props.plan, rows: vehicleRows.value,
    rampOpen: props.rampOpen, rampFinalized: props.rampFinalized })
  if (closedWithPending.value && flow) {
    const first = Number(selectedStop.value?.stopOrder) === 1
    const index = stopFlow.value?.unloading ? (first ? 5 : 2) : (first ? 5 : 6)
    return { ...flow, index, action: 'blocked', hint: '램프 폐쇄 후 남은 차량을 확인하세요. 실제 미승선 차량은 미탑승 처리할 수 있습니다.' }
  }
  if (flow?.action === 'load' && stopFlow.value?.missingIncoming && stopFlow.value.canGenerate)
    return { ...flow, index: Number(selectedStop.value.stopOrder) === 1 ? 0 : 4,
      action: 'generate', hint: '배치 좌표가 없는 신규 차량을 위해 재배치하세요.' }
  return flow
})
const nextAction = action => !busy.value && workflow.value?.action === action ? 'next-operation' : ''
const nextVehicle = item => {
  if (busy.value || workflow.value?.action !== item.action || !canProcessVehicle(item)) return ''
  const first = orderedVehicleRows.value.find(row => row.action === item.action && canProcessVehicle(row))
  return String(first?.id) === String(item.id) ? 'next-operation' : ''
}
const calledVehicle = ref(null)
const callCount = ref(0)
const boardOpen = ref(false)
const callNotice = ref('')
let announcementTimer
const callCandidates = computed(() => {
  if (!props.rampOpen || props.plan?.status !== 'APPROVED' || String(props.plan?.voyageStopId) !== String(props.stopId)) return []
  const positions = new Map((props.plan.placements ?? []).map(p => [String(p.reservationVehicleId), p.loadingOrder]))
  return props.vehicles.filter(v => v.status === 'CHECKED_IN' && String(v.boardingStopId) === String(props.stopId)
    && v.actualWeightKg != null && v.yardState !== 'TEMP_EXIT' && Number(positions.get(String(v.id))) > 0)
    .sort((a,b) => Number(positions.get(String(a.id))) - Number(positions.get(String(b.id))))
})
const callText = computed(() => {
  if (!calledVehicle.value) return '승선 호출 대기 중입니다.'
  const plate = calledVehicle.value.plateNumber || '번호판 미등록'
  return callCount.value > 1 ? `${plate} 차량은 다시 승선해 주세요.` : `${plate} 차량은 승선해 주세요.`
})
function speakCall() {
  if (!('speechSynthesis' in window) || !('SpeechSynthesisUtterance' in window)) {
    callNotice.value = '이 브라우저는 음성 안내를 지원하지 않습니다.'
    return
  }
  window.speechSynthesis.cancel()
  const speech = new SpeechSynthesisUtterance(callText.value)
  speech.lang = 'ko-KR'
  speech.onerror = () => { callNotice.value = '음성 재생을 확인해 주세요. 전광판 안내는 유지됩니다.' }
  window.speechSynthesis.speak(speech)
}
function announceNext() {
  const next = callCandidates.value[0]
  if (!next || calledVehicle.value) return
  calledVehicle.value = next
  callCount.value = 1
  callNotice.value = '브라우저 임시 호출입니다. 실제 호출 기록은 저장되지 않습니다.'
  speakCall()
}
function repeatCall() {
  if (!calledVehicle.value || callCount.value >= 3) return
  callCount.value++
  speakCall()
}
watch([calledVehicle, callCandidates], () => {
  if (calledVehicle.value && !callCandidates.value.some(v => String(v.id) === String(calledVehicle.value.id))) {
    calledVehicle.value = null
    callCount.value = 0
  }
})
watch([calledVehicle, callCount], () => {
  clearTimeout(announcementTimer)
  if (calledVehicle.value && callCount.value < 3) announcementTimer = setTimeout(repeatCall, 60000)
})
onBeforeUnmount(() => {
  clearTimeout(announcementTimer)
  if (calledVehicle.value && 'speechSynthesis' in window) window.speechSynthesis.cancel()
})

const stopName = id => props.stops.find(s => String(s.id) === String(id))?.portName ?? ('기항지 ' + id)
function actionEnabled(item) {
  if (busy.value || !props.sceneReady) return false
  if (item.action === 'START')
    return String(props.stopId) === String(item.stopId) && props.plan?.status === 'APPROVED'
      && String(props.plan?.voyageStopId) === String(item.stopId)
  if (item.action === 'OPEN_BOARDING') return !unloadingPending.value && props.rampOpen
  if (['DEPART', 'FINISH'].includes(item.action)) return vehicleRows.value.length === 0 && props.rampFinalized

  return true
}
async function finishUpdate(id, preferredStop) {
  try {
    await props.onUpdated({ voyageId: id, preferredStop })
    await reload(id)
  } catch (failure) {
    error.value = '처리는 완료됐지만 재조회에 실패했습니다. 다시 조회해 주세요. · ' + describe(failure)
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
    notice.value = item.label + ' 처리 완료'
    await finishUpdate(id, item.action === 'DEPART' ? progress.value?.nextStop?.id ?? null
      : item.action === 'ARRIVE' || item.action === 'START' ? item.stopId : null)
    // At intermediate stops, calculate only after unloading and opening boarding.
    if (item.action === 'OPEN_BOARDING' && Number(selectedStop.value?.stopOrder) > 1
      && String(props.stopId) === String(item.stopId)) {
      await props.onReplan?.(item.stopId)
    }

  } catch (failure) {
    if (item.action === 'DEPART') props.resumeAfterDepartureFailure?.()
    error.value = describe(failure)
  }
  finally { busy.value = false }
}
async function runVehicle(item, playback = null) {
  if (busy.value || !canProcessVehicle(item) || !props.sceneReady) return

  const id = props.voyageId
  const stop = props.stopId
  const operationKey = [id, stop, item.id, item.action].join(':')
  if (!keys.has(operationKey)) keys.set(operationKey, crypto.randomUUID())
  busy.value = true
  error.value = ''
  notice.value = ''
  const held = typeof playback === 'function' ? { complete: playback, cancel() {} }
    : item.action === 'unload' ? props.prepareUnload?.(item.id) : null

  try {
    await runConfirmedVehicleOperation({
      request: () => completeVehicleOperation(item.id, stop, item.action, keys.get(operationKey)),
      held,
      onConfirmed() {
        keys.delete(operationKey)
        notice.value = '차량 ' + item.id + ' · ' + (item.action === 'load' ? '승선 완료' : '하선 완료')
      },
      onPlaybackError() { error.value = '차량 처리는 완료됐지만 애니메이션을 재생하지 못했습니다.' },
      refresh: () => finishUpdate(id, null),
    })
    return true
  } catch (failure) { error.value = describe(failure); return false }
  finally { busy.value = false }
}

// 시연도 현재 기항지의 동일한 운영 API와 순서 검사를 사용한다.
async function processDemoVehicle(vehicleId, flow, playback) {
  const action = flow === 'BOARDING' ? 'load' : 'unload'
  const row = orderedVehicleRows.value.find(item => String(item.id) === String(vehicleId) && item.action === action)
  if (!row) return false
  return runVehicle(row, playback)
}
defineExpose({ processDemoVehicle })

let recognitionTimer
let recognitionController
watch(() => [props.rampOpen, props.stopId], ([open, stop]) => {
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
        if (handled.has(log.id) || log.status !== 'SUCCESS' || log.recognitionType !== 'UNLOADING'
          || String(log.voyageStopId) !== String(stop) || !(Date.parse(log.recognizedAt) >= openedAt)) continue
        const plate = normalize(log.correctedPlateNumber || log.plateNumber)
        const matches = props.vehicles.filter(v => plate && normalize(v.plateNumber) === plate
          && v.status === 'LOADED' && Number(v.alightingStopOrder) === Number(selectedStop.value?.stopOrder))
        if (matches.length !== 1) continue
        const row = vehicleRows.value.find(v => v.action === 'unload' && String(v.id) === String(matches[0].id))
        if (row?.enabled && await runVehicle(row)) handled.add(log.id)
      }
    } catch (failure) {
      if (!controller.signal.aborted) error.value = '하선 인식 결과 조회 실패 · ' + describe(failure)
    } finally {
      if (!controller.signal.aborted) recognitionTimer = setTimeout(check, 5000)
    }
  }
  void check()
}, { immediate: true })
onBeforeUnmount(() => { recognitionController?.abort(); clearTimeout(recognitionTimer) })


async function refresh() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try { await props.onUpdated({ voyageId: props.voyageId, preferredStop: null }); await reload() }
  catch (failure) { error.value = describe(failure) }
  finally { busy.value = false }
}
</script>

<template>
  <section v-if="voyageId" class="admin-panel vessel-detail-section operations-layout" aria-label="실제 운항 처리">
    <h2>실제 운항 처리</h2>
    <nav v-if="workflow" class="operation-steps" aria-label="현재 기항지 운항 단계">
      <ol>
        <li v-for="(step, index) in workflow.steps" :key="step"
          :aria-current="index === workflow.index ? 'step' : undefined"
          :class="{ done: index < workflow.index }">
          <span class="step-number">{{ index < workflow.index ? '✓' : index + 1 }}</span>{{ step }}
        </li>
      </ol>
      <p role="status"><strong>다음 작업</strong> · {{ workflow.hint }}</p>
    </nav>
    <div class="operations-columns">
    <div class="operations-overview">
      <div class="panel-heading">운항 제어</div>

    <p v-if="guide" class="workflow-note" role="status">
      <strong>{{ guide.current }}</strong> · 다음 {{ guide.nextAction }}
    </p>
    <p v-if="plan && String(plan.voyageStopId) === String(stopId)" role="status">
      현재 배치 상태 · {{ plan.status }}
    </p>
    <div v-if="scheduledControls" class="admin-row-actions">
      <button type="button" class="admin-action" :class="nextAction('generate')"
        :disabled="busy || !scheduledControls.canGenerate" @click="emit('generate-placement')">배치 생성</button>
      <button v-if="scheduledControls.planStatus === 'DRAFT'" type="button" class="admin-action"
        :disabled="busy || !scheduledControls.canApprove" :class="nextAction('approve')"
        @click="emit('approve-plan')">배치 확정</button>
      <small v-if="scheduledControls.planStatus === 'DRAFT'">기존 초안이 있습니다. 내용을 확인한 뒤 배치를 확정해 주세요.</small>
      <small v-else-if="scheduledControls.planStatus === 'APPROVED'">배치가 확정되었습니다. 운항 시작을 진행할 수 있습니다.</small>
      <small v-else-if="scheduledControls.planStatus">기존 배치 상태를 확인해 주세요.</small>
    </div>

    <div v-if="stopFlow?.canGenerate && !stopFlow.missingIncoming && !stopFlow.unloading && !stopFlow.overdue" class="admin-row-actions">
      <button type="button" class="admin-action" :class="nextAction('generate')" :disabled="busy"
        @click="emit('generate-placement')">{{ stopFlow.missingIncoming && plan?.status === 'APPROVED' ? '현재 기항지 재배치' : '현재 기항지 배치 생성' }}</button>
    </div>

    <div v-if="currentAtStop" class="call-controls">
      <strong>기항지 승하선</strong>
      <span>{{ rampFinalized ? '램프 폐쇄 완료' : rampOpen ? '램프 개방 중' : '램프 닫힘' }}</span>
      <div class="admin-row-actions">
        <button v-if="!rampOpen && !rampFinalized" type="button" class="admin-action"
          :disabled="busy || !sceneReady || (progress?.currentStop?.status === 'BOARDING' && plan?.status !== 'APPROVED')"
          :class="nextAction('ramp-open')" @click="changeRamp('open')">램프 개방</button>
        <button v-if="rampOpen && !rampFinalized" type="button" class="admin-outline"
          :disabled="busy || !canCloseRamp" :class="nextAction('ramp-close')" @click="changeRamp('close')">램프 폐쇄</button>
        <button v-if="plan?.status === 'DRAFT' && String(plan.voyageStopId) === String(stopId)"
          type="button" class="admin-action" :disabled="busy || unloadingPending"
          :class="nextAction('approve')" @click="emit('approve-plan')">배치 확정</button>
      </div>
      <small v-if="unloadingPending">하선 대상 차량을 먼저 처리해 주세요.</small>
      <small v-else-if="!rampOpen && !rampFinalized">차량 이동 전에 램프를 개방해 주세요.</small>
    </div>
    <p v-if="closedWithPending" class="workflow-note" role="alert">
      램프가 이미 폐쇄되어 현재 기항지의 배치 생성과 승하선이 종료되었습니다.
      대기 차량 {{ stopFlow?.incoming }}대, 하선 대상 {{ stopFlow?.unloading }}대가 남아 있습니다.
      실제 미승선 차량만 아래에서 미탑승 처리해 주세요.
    </p>
    <div v-if="closedWithPending && pendingBoarders.length" class="call-controls">
      <strong>출항을 막고 있는 차량</strong>
      <div v-for="vehicle in pendingBoarders" :key="vehicle.id" class="admin-row-actions">
        <span>{{ vehicle.plateNumber || '번호판 미등록' }} · 실제 승선 미완료</span>
        <button type="button" class="admin-outline" :disabled="busy" @click="resolveNoShow(vehicle)">미탑승 처리</button>
      </div>
      <small>실제로 승선한 차량이라면 미탑승 처리하지 말고 승선 기록을 확인해 주세요.</small>
    </div>
    <p v-else-if="stopFlow?.missingIncoming && !stopFlow.unloading && !stopFlow.overdue && stopFlow.canGenerate" role="status">
      신규 승선 대기 차량 중 현재 배치안에 좌표가 없는 차량이 있습니다. 현재 기항지 재배치를 실행해 주세요.
    </p>
    <div v-if="stopFlow && rampOpen && plan?.status === 'APPROVED'" class="call-controls">
      <strong>승선 호출</strong>
      <span>{{ callText }}</span>
      <div class="admin-row-actions">
        <button type="button" class="admin-action" :disabled="busy || !!calledVehicle || !callCandidates.length" @click="announceNext">승선 호출하기</button>
        <button type="button" class="admin-outline" :disabled="!calledVehicle || callCount >= 3" @click="repeatCall">재안내</button>
        <button type="button" class="admin-outline" @click="boardOpen = true">전광판 보기</button>
      </div>
      <small v-if="callNotice">{{ callNotice }}</small>
      <dialog :open="boardOpen" class="call-board" aria-label="승선 안내 전광판">
        <div class="board-top"><strong>RAMPWAY · 승선 안내</strong><button type="button" @click="boardOpen = false">닫기</button></div>
        <div class="board-plate">{{ calledVehicle?.plateNumber || '대기 중' }}</div>
        <p>{{ callText }}</p>
      </dialog>
    </div>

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
      <button v-for="item in actions" :key="item.action" type="button" class="admin-action"
        :disabled="!actionEnabled(item)" :class="actionEnabled(item) ? nextAction(item.action) : ''" @click="runVoyage(item)">
        {{ item.label }} · {{ stopName(item.stopId) }}
      </button>
      <button v-for="item in orderedVehicleRows" :key="item.action + item.id" type="button" class="admin-outline"
        :disabled="busy || !canProcessVehicle(item)" :class="nextVehicle(item)" @click="runVehicle(item)">
        {{ vehicles.find(v => String(v.id) === String(item.id))?.plateNumber || '번호판 미등록' }} {{ item.action === 'load' ? '승선 완료' : '하선 처리' }}
      </button>
      <button type="button" class="admin-outline" :disabled="busy" @click="refresh">운항 상태 다시 조회</button>
    </div>
    <div v-if="!rampFinalized && currentAtStop && progress?.currentStop?.status === 'BOARDING' && pendingBoarders.length" class="call-controls">
      <strong>수동 미탑승 처리</strong>
      <div v-for="vehicle in pendingBoarders" :key="vehicle.id" class="admin-row-actions">
        <span>{{ vehicle.plateNumber || '번호판 미등록' }}</span>
        <button type="button" class="admin-outline" :disabled="busy" @click="resolveNoShow(vehicle)">미탑승 처리</button>
      </div>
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
      <strong>선적 차량</strong>
      <ul>
        <li v-for="v in vehicles.filter(v => v.status === 'LOADED')" :key="v.id">
          {{ v.plateNumber || '번호판 미등록' }} · {{ Number(v.alightingStopOrder) === Number(selectedStop?.stopOrder) ? '하선 예정' : '잔류 승선' }}
          <button type="button" class="admin-outline" @click="showVehicleHistory(v)">이력</button>
        </li>
        <li v-for="v in vehicles.filter(v => v.status === 'CHECKED_IN' && Number(v.boardingStopOrder) === Number(selectedStop?.stopOrder))"
          :key="'incoming-' + v.id">{{ v.plateNumber || '번호판 미등록' }} · 신규 승선 대기
          · {{ boardingOrder(v.id) == null ? '승선 순서 미확정' : `승선 순서 ${boardingOrder(v.id)}번` }}
          <button type="button" class="admin-outline" @click="showVehicleHistory(v)">이력</button>
          <button v-if="!closedWithPending && currentAtStop && progress?.currentStop?.status === 'BOARDING'" type="button"
            class="admin-outline" :disabled="busy" @click="resolveNoShow(v)">미탑승 처리</button></li>
      </ul>
      <div v-if="stopFlow.missingIncoming" class="call-controls">
        <p v-if="rampFinalized" role="status">램프가 최종 폐쇄되어 이 기항지의 재배치를 실행할 수 없습니다.</p>
        <p v-else-if="stopFlow.unloading || stopFlow.overdue" role="status">하선 및 이전 기항지 차량 처리를 먼저 완료해 주세요.</p>
        <p v-else-if="!stopFlow.canGenerate" role="status">승선 개방 후 재배치할 수 있습니다.</p>
        <p v-else role="status">좌표가 없는 신규 차량을 포함해 현재 기항지 배치안을 다시 생성합니다.</p>
        <button type="button" class="admin-action" :class="nextAction('generate')"
          :disabled="busy || !stopFlow.canGenerate || !!stopFlow.unloading || stopFlow.overdue"
          @click="emit('generate-placement')">현재 기항지 재배치</button>
      </div>
      <div v-if="historyVehicle" class="call-controls" aria-live="polite">
        <strong>{{ historyVehicle.plateNumber }} 처리 이력</strong>
        <p v-if="historyError" role="alert">{{ historyError }}</p>
        <p v-else-if="!historyPage">이력 조회 중</p>
        <p v-else-if="!historyPage.content?.length">저장된 처리 이력이 없습니다.</p>
        <ul v-else>
          <li v-for="event in historyPage.content" :key="event.eventId">
            {{ eventLabel(event.eventType) }} · 기항지 {{ event.voyageStopId }} · {{ event.occurredAt }}
          </li>
        </ul>
        <div class="admin-row-actions">
          <button v-if="historyPage && historyPage.page > 0" type="button" class="admin-outline" @click="showVehicleHistory(historyVehicle, historyPage.page - 1)">이전</button>
          <button v-if="historyPage && historyPage.page + 1 < historyPage.totalPages" type="button" class="admin-outline" @click="showVehicleHistory(historyVehicle, historyPage.page + 1)">다음</button>
          <button type="button" class="admin-outline" @click="closeVehicleHistory">닫기</button>
        </div>
      </div>
    </section>
    </div>
    </div>
  </section>
</template>
<style scoped>
.operation-steps { margin-top: 16px; padding: 14px 16px; border: 1px solid #cbd5e1; border-radius: 10px; }
.operation-steps ol { display: flex; flex-wrap: wrap; gap: 8px; margin: 0; padding: 0; list-style: none; }
.operation-steps li { display: inline-flex; align-items: center; gap: 6px; padding: 6px 9px; border: 1px solid #cbd5e1; border-radius: 7px; font-size: 13px; }
.step-number { display: grid; place-items: center; min-width: 21px; height: 21px; border-radius: 50%; background: #e2e8f0; color: #334155; font-weight: 700; }
.operation-steps li.done .step-number { background: #d1fae5; color: #065f46; }
.operation-steps li[aria-current='step'] { border-color: #2563eb; color: #1d4ed8; background: #dbeafe; font-weight: 700; }
.operation-steps li[aria-current='step'] .step-number { background: #2563eb; color: white; }
.operation-steps p { margin: 10px 0 0; font-size: 14px; }
.operations-columns .next-operation:not(:disabled) { outline: 2px solid #3b82f6; outline-offset: 2px; animation: next-operation-pulse 1.8s ease-in-out infinite; }
@keyframes next-operation-pulse { 50% { box-shadow: 0 0 0 5px #3b82f633; } }
@media (prefers-reduced-motion: reduce) { .operations-columns .next-operation:not(:disabled) { animation: none; } }

.workflow-steps { display: flex; flex-wrap: wrap; gap: 4px 14px; padding: 0; margin: 8px 0; list-style: none; font-size: 0.85rem; }
.workflow-steps li:not(:last-child)::after { content: ' →'; }
.workflow-steps li[aria-current='step'] { font-weight: 700; text-decoration: underline; text-underline-offset: 3px; }
.workflow-note { font-size: 0.85rem; }
.stop-flow-summary { display: flex; align-items: flex-start; flex-direction: column; gap: 8px; padding: 14px 0; }
.stop-flow-summary p { margin: 0; font-size: 0.9rem; }
 .onboard-details { margin: 10px 0; }
.call-controls { display: flex; flex-direction: column; align-items: flex-start; gap: 8px; margin: 12px 0; }
.call-board { position: fixed; inset: 15% 10% auto; width: 80%; max-width: none; z-index: 100; border: 3px solid #334155; border-radius: 14px; background: #101c2b; color: #fff; padding: 24px; box-shadow: 0 8px 40px #0006; }
.board-top { display: flex; justify-content: space-between; align-items: center; }
.board-top button { color: white; border: 1px solid #64748b; border-radius: 6px; padding: 6px 12px; }
.board-plate { text-align: center; font-size: clamp(32px, 6vw, 90px); color: #facc15; font-weight: 800; padding: 24px; }
.call-board p { text-align: center; font-size: clamp(18px, 2.5vw, 36px); }
 .operations-columns {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  align-items: start;
  border-top: 1px solid #cbd5e1;
  margin-top: 16px;
  padding-top: 18px;
  font-size: 15px;
  line-height: 1.55;
}
.operations-layout > h2 { margin: 0; font-size: 20px; line-height: 1.35; font-weight: 700; }
.operations-columns :is(p, ul) { margin-block: 0; }
.operations-overview, .operations-actions { display: flex; flex-direction: column; align-items: stretch; gap: 12px; }
.panel-heading { font-size: 16px; font-weight: 700; line-height: 1.55; }
.operations-columns .stop-flow-summary { align-items: stretch; }
.vehicle-counts { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px; }
.vehicle-counts > div { display: flex; flex-direction: column; gap: 3px; padding: 10px 12px; border: 1px solid #cbd5e1; border-radius: 8px; }
.vehicle-counts span { font-size: 13px; }
.vehicle-counts b { font-size: 18px; }
.operations-columns :is(strong, summary) { font-size: 16px; font-weight: 700; }
.operations-columns .admin-row-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.operations-columns :is(.admin-action, .admin-outline) { min-height: 40px; padding: 8px 14px; font-size: 14px; line-height: 1.3; }
.operations-columns .stop-flow-summary { gap: 8px; padding: 0; }
.operations-columns .onboard-details { margin: 0; border-top: 1px solid #cbd5e1; padding-top: 12px; }
.operations-columns .onboard-details .admin-row-actions { margin-top: 10px; }
.operations-columns .workflow-note { font-size: 15px; }
.operations-overview { padding-right: 24px; min-width: 0; }
.operations-actions { border-left: 1px solid #cbd5e1; padding-left: 24px; min-width: 0; }
.onboard-details ul { max-height: 180px; overflow-y: auto; padding: 0; margin: 8px 0; list-style: none; }
.onboard-details li { margin: 0; padding: 6px 0; border-bottom: 1px solid #dbe3ed; }
@media (max-width: 800px) {
  .operations-columns { grid-template-columns: minmax(0, 1fr); }
  .operations-overview { padding-right: 0; }
  .operations-actions { border-left: 0; border-top: 1px solid #cbd5e1; padding: 16px 0 0; margin-top: 12px; }
}
@media (max-width: 480px) {
  .vehicle-counts { grid-template-columns: 1fr; }
}

</style>
