<script setup>
import { ref, watch } from 'vue'
import { adminRequest, adminError } from '../../services/adminData'

const props = defineProps({
  voyageId: { type: Number, default: null },
  stopId: { type: Number, default: null },
  kind: { type: String, required: true },
})
const emit = defineEmits(['reset'])
const enabled = ref(false)
const busy = ref(false)
const message = ref('')
const labels = {
  ENTRY: '예약 번호판 인식', LOADING: '승선 번호판 인식', UNLOADING: '하선 번호판 인식',
  BOARDING: '승선 처리', ALIGHTING: '하선 처리', PLACEMENT: '항차 배치안 연결',
}
watch(() => [props.voyageId, props.stopId, props.kind], async ([id, stop, kind], _, onCleanup) => {
  enabled.value = false
  message.value = ''
  if (!id || !stop) return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  try {
    const result = await adminRequest('get', '/voyages/' + id + '/demo-history-reset', {
      params: { stopId: stop, kind }, signal: controller.signal,
    })
    if (!controller.signal.aborted) enabled.value = result.enabled === true
  } catch { /* 허용되지 않은 항차와 역할에는 버튼을 표시하지 않는다. */ }
}, { immediate: true })

async function reset() {
  if (!enabled.value || busy.value) return
  const scope = props.kind === 'PLACEMENT' ? '선택 항차 전체' : '선택 기항지'
  if (!window.confirm(scope + '의 ' + labels[props.kind] + ' 기록을 초기화할까요? 예약과 결제는 유지됩니다.')) return
  const id = props.voyageId
  const stopId = props.stopId
  const kind = props.kind
  busy.value = true
  message.value = ''
  try {
    await adminRequest('post', '/voyages/' + id + '/demo-history-reset', {
      data: { stopId, kind, confirmation: 'RESET_DEMO_HISTORY' },
    })
    message.value = labels[kind] + ' 초기화가 완료됐습니다.'
    emit('reset', { voyageId: id, stopId, kind })
  } catch (error) {
    message.value = adminError(error)
  } finally { busy.value = false }
}
</script>

<template>
  <div v-if="enabled" class="demo-history-actions">
    <button type="button" class="admin-outline" :disabled="busy" @click="reset">
      {{ busy ? '초기화 중' : labels[kind] + ' 초기화' }}
    </button>
    <span v-if="message" role="status">{{ message }}</span>
  </div>
</template>

<style scoped>
.demo-history-actions { display: flex; flex-wrap: wrap; align-items: center; gap: .6rem; margin: .5rem 0; }
.demo-history-actions span { font-size: .9rem; }
</style>
