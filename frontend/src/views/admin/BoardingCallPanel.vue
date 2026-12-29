<script setup>
// 1. 화면 · BoardingCallPanel
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { getBoardingCall, callBoarding, listBoardingAlerts, decideBoarding } from '../../services/boardingCalls'
import { createBoardingPoller } from './boardingPoller.js'
import { useAdminAuthStore } from '../../stores/adminAuth'
import { boardingAnnouncementText } from '../../services/ttsService'

const props = defineProps({
  stopId: { type: [Number, String], required: true },
  processVehicle: { type: Function, default: null },
})
const emit = defineEmits(['boarded', 'alerts'])
const field = useAdminAuthStore().role === 'FIELD_MANAGER'
const current = ref(null), busy = ref(false), error = ref(''), denied = ref(false)
const boardOpen = ref(false), processing = ref(false)
const boardDialog = ref(null)
let previous = '', lastActiveVehicleId = '', generation = 0
const labels = { CALLED: '최초 호출', REMINDER_1: '재안내 1차', REMINDER_2: '재안내 2차',
  REMINDER_3: '재안내 3차', ENTERED: '번호판 확인', NO_SHOW_ALERTED: '현장 확인 대기' }
const canDecide = computed(() => ['ENTERED', 'NO_SHOW_ALERTED'].includes(current.value?.phase))
const announcementText = computed(() => current.value
  ? boardingAnnouncementText(current.value.plateNumber, current.value.phase !== 'CALLED')
  : '승선 호출 대기 중입니다.')
function apply(call, initial = false) {
  const key = call ? [call.vehicleId, call.calledAt, call.phase].join(':') : ''
  if (call?.vehicleId != null) lastActiveVehicleId = String(call.vehicleId)
  previous = key
  current.value = call ?? null
  emit('alerts', canDecide.value ? [call.plateNumber + ' · 현장 확인 대기'] : [])
}
const poller = createBoardingPoller({
  request: async () => field
    ? (await listBoardingAlerts()).find(a => String(a.stopId) === String(props.stopId))?.current ?? null
    : (await getBoardingCall(props.stopId))?.current ?? null,
  interval: 2000,
  onData(data, initial) { denied.value = false; error.value = ''; apply(data, initial) },
  onError(e) { error.value = e.response?.data?.detail ?? '승선 호출 상태를 조회하지 못했습니다.' },
  onDenied() { denied.value = true; current.value = null; error.value = '담당 기항지를 확인해 주세요.' },
})
watch(() => props.stopId, () => {
  generation++; poller.stop(); previous = ''; lastActiveVehicleId = ''; current.value = null; denied.value = false
  poller.start()
}, { immediate: true })
// 선박 관리자 호출 차량은 기존 승선 처리 절차를 통해 실제 상태를 갱신한다.
async function processCurrent() {
  if (busy.value || processing.value || denied.value || !current.value || !props.processVehicle) return
  processing.value = true
  error.value = ''
  try {
    await props.processVehicle(current.value.vehicleId)
  } catch (e) {
    error.value = e.response?.data?.detail ?? e.message ?? '승선 처리에 실패했습니다.'
  } finally {
    processing.value = false
  }
}
watch(boardOpen, async open => {
  await nextTick()
  if (open && !boardDialog.value?.open) boardDialog.value?.showModal()
  else if (!open && boardDialog.value?.open) boardDialog.value.close()
})
// 차량 처리 성공 뒤 현재 호출(또는 직전 폴링으로 비워진 활성 호출)이 해당 차량이면 서버에 다음 순서를 요청한다.
async function afterVehicleCompleted(vehicleId) {
  const targetId = String(vehicleId)
  const matchesActive = current.value
    ? String(current.value.vehicleId) === targetId
    : lastActiveVehicleId === targetId
  if (field || busy.value || !matchesActive) return
  lastActiveVehicleId = ''
  await action('next')
}
defineExpose({
  afterVehicleCompleted,
  openBoard: () => { boardOpen.value = true },
  sceneCall: computed(() => ({
    current: current.value, busy: busy.value || processing.value || denied.value,
    canRecall: Boolean(current.value && !canDecide.value && !busy.value && !denied.value),
  })),
  requestNext: () => { if (!field && !current.value && !denied.value) return action('next') },
  requestRecall: () => { if (!field && current.value && !canDecide.value && !denied.value) return action('recall') },
  requestSkip: () => { if (!field && current.value && !canDecide.value && !denied.value) return action('skip') },
  processCurrent,
})
async function action(kind) {
  if (busy.value || denied.value) return
  const version = generation, vehicle = current.value?.vehicleId
  busy.value = true; error.value = ''
  try {
    if (kind === 'board' || kind === 'no-show') {
      const result = await decideBoarding(props.stopId, vehicle, kind === 'no-show')
      if (version !== generation) return
      if (result.status === 'REPLAN_FAILED') error.value = '미탑승 처리 후 재배치에 실패했습니다. 배치 화면에서 확인해 주세요.'
      emit('boarded')
      apply(null)
    } else {
      const state = await callBoarding(props.stopId, kind, kind === 'next' ? null : vehicle)
      if (version === generation) {
        if (!state.current) lastActiveVehicleId = ''
        apply(state.current)
      }
    }
  } catch (e) { if (version === generation) error.value = e.response?.data?.detail ?? '승선 호출 요청에 실패했습니다.' }
  finally { if (version === generation) busy.value = false }
}
onBeforeUnmount(() => { generation++; poller.stop(); emit('alerts', []) })
</script>

<template>
  <section class="admin-panel boarding-call-panel">
    <h2>승선 호출 전광판</h2>
    <div class="boarding-display" aria-live="polite">
      <template v-if="current">
        <strong>승선 순서 {{ current.loadingOrder }}번</strong>
        <strong>{{ current.plateNumber }}</strong>
        <span>{{ labels[current.phase] ?? current.phase }}</span>
        <p class="boarding-announcement">{{ announcementText }}</p>
      </template>
      <p v-else class="boarding-announcement">{{ announcementText }}</p>
    </div>
    <p v-if="current && !field" class="boarding-hint">
      현재 차량의 승선 완료 또는 현장 확인 후 다음 차량이 자동 호출됩니다.
    </p>
    <div class="admin-row-actions">
      <template v-if="!field">
        <button type="button" class="admin-action" :disabled="busy || denied || !!current" @click="action('next')">다음 차량 호출</button>
        <button type="button" class="admin-outline" :disabled="busy || !current || canDecide" @click="action('recall')">재안내</button>
        <button type="button" class="admin-outline" :disabled="busy || !current || canDecide" @click="action('skip')">건너뛰기</button>
        <button type="button" class="admin-action" :disabled="busy || processing || denied || !current" @click="processCurrent">승선 처리</button>
      </template>
      <template v-else>
        <button type="button" class="admin-action" :disabled="busy || !canDecide" @click="action('board')">승선 처리</button>
        <button type="button" class="admin-outline" :disabled="busy || current?.phase !== 'NO_SHOW_ALERTED'" @click="action('no-show')">미탑승 확정</button>
      </template>
      <button type="button" class="admin-outline" @click="boardOpen = true">전광판 보기</button>
      <!-- 고객용 전광판은 같은 기항지의 공개 호출 정보를 조회한다. -->
      <RouterLink class="admin-outline" :to="{ name: 'display-boarding', params: { stopId } }"
        target="_blank" rel="noopener">고객용 승선 안내</RouterLink>
    </div>
    <Teleport to="body">
    <dialog ref="boardDialog" class="call-board" aria-label="승선 안내 전광판" @close="boardOpen = false">
      <div class="board-top"><strong>RAMPWAY · 승선 안내</strong><button type="button" @click="boardOpen = false">닫기</button></div>
      <div class="board-plate">{{ current?.plateNumber ?? '대기 중' }}</div>
      <p>{{ announcementText }}</p>
    </dialog>
    </Teleport>
    <p v-if="error" role="alert">{{ error }}</p>
  </section>
</template>
<style scoped src="../../styles/pages/admin/boarding-call.css"></style>
