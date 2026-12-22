<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { getBoardingCall, callBoarding, listBoardingAlerts, decideBoarding } from '../../services/boardingCalls'
import { createBoardingPoller } from './boardingPoller.js'
import { useAdminAuthStore } from '../../stores/adminAuth'
import { TtsService } from '../../services/ttsService'

const props = defineProps({ stopId: { type: [Number, String], required: true } })
const emit = defineEmits(['boarded', 'alerts'])
const field = useAdminAuthStore().role === 'FIELD_MANAGER'
const current = ref(null), busy = ref(false), error = ref(''), denied = ref(false)
const boardOpen = ref(false), muted = ref(true)
const voice = new TtsService({ onError: message => { error.value = message } })
voice.setMuted(true)
let previous = '', generation = 0
const labels = { CALLED: '최초 호출', REMINDER_1: '재안내 1차', REMINDER_2: '재안내 2차',
  REMINDER_3: '재안내 3차', ENTERED: '번호판 확인', NO_SHOW_ALERTED: '현장 확인 대기' }
const canDecide = computed(() => ['ENTERED', 'NO_SHOW_ALERTED'].includes(current.value?.phase))
function apply(call, initial = false) {
  const key = call ? [call.vehicleId, call.calledAt, call.phase].join(':') : ''
  if (call && key !== previous && (!initial || !field) && ['CALLED','REMINDER_1','REMINDER_2','REMINDER_3'].includes(call.phase)) {
    voice.enqueuePlate(call.plateNumber, call.phase !== 'CALLED')
  }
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
  generation++; poller.stop(); voice.stop(); previous = ''; current.value = null; denied.value = false
  poller.start()
}, { immediate: true })
function toggleVoice() {
  muted.value = !muted.value
  voice.setMuted(muted.value)
  if (!muted.value && current.value && ['CALLED','REMINDER_1','REMINDER_2','REMINDER_3'].includes(current.value.phase))
    voice.enqueuePlate(current.value.plateNumber, current.value.phase !== 'CALLED')
}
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
      if (version === generation) apply(state.current)
    }
  } catch (e) { if (version === generation) error.value = e.response?.data?.detail ?? '승선 호출 요청에 실패했습니다.' }
  finally { if (version === generation) busy.value = false }
}
onBeforeUnmount(() => { generation++; poller.stop(); voice.stop(); emit('alerts', []) })
</script>

<template>
  <section class="admin-panel boarding-call-panel">
    <h2>승선 호출 전광판</h2>
    <div class="boarding-display" aria-live="polite">
      <template v-if="current">
        <strong>승선 순서 {{ current.loadingOrder }}번</strong>
        <strong>{{ current.plateNumber }}</strong>
        <span>{{ labels[current.phase] ?? current.phase }}</span>
      </template>
      <span v-else>호출 대기</span>
    </div>
    <div class="admin-row-actions">
      <template v-if="!field">
        <button type="button" class="admin-action" :disabled="busy || denied || !!current" @click="action('next')">다음 차량 호출</button>
        <button type="button" class="admin-outline" :disabled="busy || !current || canDecide" @click="action('recall')">재안내</button>
        <button type="button" class="admin-outline" :disabled="busy || !current || canDecide" @click="action('skip')">건너뛰기</button>
      </template>
      <template v-else>
        <button type="button" class="admin-action" :disabled="busy || !canDecide" @click="action('board')">탑승 확인</button>
        <button type="button" class="admin-outline" :disabled="busy || current?.phase !== 'NO_SHOW_ALERTED'" @click="action('no-show')">미탑승 확정</button>
      </template>
      <button type="button" class="admin-outline" @click="boardOpen = true">전광판 보기</button>
      <button type="button" class="admin-outline" :aria-pressed="!muted" @click="toggleVoice">{{ muted ? '음성 켜기' : '음성 끄기' }}</button>
    </div>
    <dialog :open="boardOpen" class="call-board" aria-label="승선 안내 전광판">
      <div class="board-top"><strong>RAMPWAY · 승선 안내</strong><button type="button" @click="boardOpen = false">닫기</button></div>
      <div class="board-plate">{{ current?.plateNumber ?? '대기 중' }}</div>
      <p>{{ current ? labels[current.phase] : '승선 호출 대기 중입니다.' }}</p>
    </dialog>
    <p v-if="error" role="alert">{{ error }}</p>
  </section>
</template>
<style scoped src="../../styles/pages/admin/boarding-call.css"></style>
