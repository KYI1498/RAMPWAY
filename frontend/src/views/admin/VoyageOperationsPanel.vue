<script setup>
import { computed, ref, watch } from 'vue'
import { completeVehicleOperation, getVoyageOperations, transitionVoyage } from '../../services/adminVesselScene'
import { placementWorkflowGuide, placementWorkflowSteps, vehicleActions, voyageActions } from './voyageOperationActions.js'
import { runConfirmedVehicleOperation } from './operationalRamp.js'

const props = defineProps({
  voyageId: { type: Number, default: null },
  stopId: { type: Number, default: null },
  stops: { type: Array, default: () => [] },
  vehicles: { type: Array, default: () => [] },
  plan: { type: Object, default: null },
  sceneReady: { type: Boolean, default: false },
  onUpdated: { type: Function, required: true },
  prepareUnload: { type: Function, default: null },
  closeForDeparture: { type: Function, default: null },
  resumeAfterDepartureFailure: { type: Function, default: null },
})
const emit = defineEmits(['progress'])
const progress = ref(null)
watch(progress, value => emit('progress', value), { immediate: true })
const busy = ref(false)
const error = ref('')
const notice = ref('')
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
  const detail = response?.data?.detail ?? response?.data?.message ?? failure?.message ?? '요청 실패'
  return response ? 'HTTP ' + response.status + (response.data?.code ? ' · ' + response.data.code : '') + ' · ' + detail : detail
}
const actions = computed(() => voyageActions(progress.value, props.stopId))
const vehicleRows = computed(() => props.sceneReady
  ? vehicleActions(progress.value, props.stopId, props.stops, props.vehicles, props.plan) : [])
const guide = computed(() => placementWorkflowGuide(progress.value, props.stopId, props.stops,
  props.plan, vehicleRows.value, props.vehicles))
const selectedStop = computed(() => props.stops.find(s => String(s.id) === String(props.stopId)))
const earlierCheckedIn = computed(() => props.sceneReady && selectedStop.value
  ? props.vehicles.filter(v => v.status === 'CHECKED_IN'
    && Number(v.boardingStopOrder) < Number(selectedStop.value.stopOrder)) : [])
const missingLoadedPositions = computed(() => props.sceneReady && props.plan
  ? props.vehicles.filter(v => v.status === 'LOADED' && !v.plannedPosition) : [])
const stopName = id => props.stops.find(s => String(s.id) === String(id))?.portName ?? ('기항지 ' + id)
function actionEnabled(item) {
  if (busy.value || !props.sceneReady) return false
  if (item.action === 'START')
    return String(props.stopId) === String(item.stopId) && props.plan?.status === 'APPROVED'
      && String(props.plan?.voyageStopId) === String(item.stopId)
  if (['DEPART', 'FINISH'].includes(item.action)) return vehicleRows.value.length === 0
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
    await finishUpdate(id, item.action === 'ARRIVE' || item.action === 'START' ? item.stopId : null)
  } catch (failure) {
    if (item.action === 'DEPART') props.resumeAfterDepartureFailure?.()
    error.value = describe(failure)
  }
  finally { busy.value = false }
}
async function runVehicle(item) {
  if (busy.value || !item.enabled || !props.sceneReady) return
  const id = props.voyageId
  const stop = props.stopId
  const operationKey = [id, stop, item.id, item.action].join(':')
  if (!keys.has(operationKey)) keys.set(operationKey, crypto.randomUUID())
  busy.value = true
  error.value = ''
  notice.value = ''
  const held = item.action === 'unload' ? props.prepareUnload?.(item.id) : null
  try {
    await runConfirmedVehicleOperation({
      request: () => completeVehicleOperation(item.id, stop, item.action, keys.get(operationKey)),
      held,
      onConfirmed() {
        keys.delete(operationKey)
        notice.value = '차량 ' + item.id + ' · ' + (item.action === 'load' ? '승선 완료' : '하선 완료')
      },
      onPlaybackError() { error.value = '하선은 완료됐지만 애니메이션을 재생하지 못했습니다.' },
      refresh: () => finishUpdate(id, null),
    })
  } catch (failure) { error.value = describe(failure) }
  finally { busy.value = false }
}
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
  <section v-if="voyageId" class="admin-panel vessel-detail-section" aria-label="실제 운항 처리">
    <h2>실제 운항 처리</h2>
    <ol class="workflow-steps" aria-label="배치 및 운항 처리 순서">
      <li v-for="(step, index) in placementWorkflowSteps" :key="step"
        :aria-current="guide?.index === index ? 'step' : undefined">{{ step }}</li>
    </ol>
    <p v-if="guide" role="status">
      <strong>현재 단계</strong> {{ guide.current }} · <strong>다음 동작</strong> {{ guide.nextAction }}
    </p>
    <p class="workflow-note">배치 확정 직후 다음 기항지 배치를 생성하지 마세요. 승선 완료 → 출항 → 다음 기항지 도착 → 하선 처리를 먼저 진행해 주세요.</p>
    <p v-if="progress" role="status">
      {{ progress.status }} · 현재 {{ progress.currentStop ? stopName(progress.currentStop.id) : '없음' }}
      · 다음 {{ progress.nextStop ? stopName(progress.nextStop.id) : '없음' }}
    </p>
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
        :disabled="!actionEnabled(item)" @click="runVoyage(item)">
        {{ item.label }} · {{ stopName(item.stopId) }}
      </button>
      <button v-for="item in vehicleRows" :key="item.action + item.id" type="button" class="admin-outline"
        :disabled="busy || !item.enabled" @click="runVehicle(item)">
        차량 {{ item.id }} {{ item.action === 'load' ? '승선 완료' : '하선 처리' }}
      </button>
      <button type="button" class="admin-outline" :disabled="busy" @click="refresh">운항 상태 다시 조회</button>
    </div>
    <p v-if="vehicleRows.some(item => item.action === 'load' && !item.enabled)">
      현재 기항지의 승인 계획과 차량 계근 상태를 확인해 주세요.
    </p>
  </section>
</template>
<style scoped>
.workflow-steps { display: flex; flex-wrap: wrap; gap: 4px 14px; padding: 0; margin: 8px 0; list-style: none; font-size: 0.85rem; }
.workflow-steps li:not(:last-child)::after { content: ' →'; }
.workflow-steps li[aria-current='step'] { font-weight: 700; text-decoration: underline; text-underline-offset: 3px; }
.workflow-note { font-size: 0.85rem; }
</style>
