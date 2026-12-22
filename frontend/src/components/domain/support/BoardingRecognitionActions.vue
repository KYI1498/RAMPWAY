<script setup>
import { ref, watch } from 'vue'
import { correctPlateLog, importPlateResult, matchPlateLog } from '../../../services/adminPlateLogs'

const props = defineProps({
  stop: { type: Number, default: 0 },
  session: { type: String, default: '' },
  plate: { type: String, default: '' },
  recognitionType: { type: String, default: 'LOADING' },
})
const log = ref(null)
const editing = ref(false)
const plate = ref('')
const reason = ref('')
const pending = ref(false)
const message = ref('')
const selected = ref(null)
watch(() => [props.stop, props.session], () => {
  log.value = null
  editing.value = false
  selected.value = null
  message.value = ''
})

async function run(action) {
  if (pending.value) return
  pending.value = true
  message.value = ''
  const context = props.stop + ':' + props.session
  try {
    const result = await action()
    if (context !== props.stop + ':' + props.session) return
    log.value = result
    selected.value = result.reservationVehicleId ?? null
  } catch (error) {
    if (context === props.stop + ':' + props.session) {
      message.value = error.response?.data?.message || '요청을 처리하지 못했습니다. 담당 기항지와 인식 기록을 확인해 주세요.'
    }
  } finally {
    pending.value = false
  }
}
function load() {
  return run(() => importPlateResult({ voyageStopId: props.stop, recognitionType: props.recognitionType, sessionId: props.session }))
}
async function openEditor() {
  if (!log.value) await load()
  if (log.value) edit()
}
function edit() {
  plate.value = log.value?.correctedPlateNumber || log.value?.plateNumber || props.plate
  reason.value = ''
  editing.value = true
}
async function saveCorrection() {
  if (!log.value || !plate.value.trim() || !reason.value.trim()) return
  await run(() => correctPlateLog(log.value.id, plate.value.trim(), reason.value.trim()))
  if (!message.value && log.value?.correctedPlateNumber === plate.value.trim()) {
    editing.value = false
    message.value = '인식 번호판을 저장했습니다. 예약을 다시 확인해 주세요.'
  }
}
async function saveMatch() {
  if (!log.value || !selected.value) return
  await run(() => matchPlateLog(log.value.id, selected.value))
  if (!message.value && log.value?.reservationVehicleId === selected.value) message.value = '예약 매칭을 저장했습니다.'
}
</script>

<template>
  <div class="boarding-recognition-actions">
    <p v-if="!stop">담당 운항 기항지 ID를 입력해 주세요.</p>
    <p v-else-if="!session">인식 기록이 저장되면 예약을 확인할 수 있습니다.</p>
    <button v-if="!log" type="button" class="admin-outline" :disabled="pending || !stop || !session" @click="openEditor">
      번호판 수정
    </button>
    <template v-else>
      <strong>예약 매칭</strong>
      <p>인식 번호판 {{ log.correctedPlateNumber || log.plateNumber || '없음' }}</p>
      <p v-if="!log.reservationMatches?.length">일치하는 담당 기항지 예약이 없습니다.</p>
      <label v-for="match in log.reservationMatches || []" :key="match.reservationVehicleId">
        <input v-model="selected" type="radio" :value="match.reservationVehicleId" />
        {{ match.reservationNumber }} · {{ match.plateNumber }} · {{ match.vehicleType }}
      </label>
      <button v-if="log.reservationMatches?.length" type="button" class="admin-outline"
        :disabled="pending || !selected || selected === log.reservationVehicleId" @click="saveMatch">예약 매칭 저장</button>
      <button v-if="!editing" type="button" class="admin-outline" :disabled="pending" @click="edit">번호판 수정</button>
      <form v-else @submit.prevent="saveCorrection">
        <label>수정 번호판 <input v-model.trim="plate" required maxlength="20" /></label>
        <label>수정 사유 <input v-model.trim="reason" required maxlength="500" /></label>
        <button class="admin-action" :disabled="pending">수정 저장</button>
        <button class="admin-outline" type="button" @click="editing = false">취소</button>
      </form>
    </template>
    <p v-if="message" role="status">{{ message }}</p>
  </div>
</template>

<style scoped>
.boarding-recognition-actions, form { display: grid; gap: 8px; }
.boarding-recognition-actions { margin-top: 8px; }
.boarding-recognition-actions label { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.boarding-recognition-actions input:not([type="radio"]) { border: 1px solid currentColor; border-radius: 6px; padding: 6px; min-width: 0; }
</style>
