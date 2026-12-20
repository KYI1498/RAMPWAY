<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { listBoardingCalls, startBoardingCalls, recallBoarding, skipBoarding } from '../../services/boardingCalls'
import { TtsService } from '../../services/ttsService'

const props = defineProps({ stopId: { type: [Number, String], required: true } })
const emit = defineEmits(['alerts', 'boarded'])
const rows = ref([])
const muted = ref(true)
const error = ref('')
const busy = ref(false)
const tts = new TtsService({ socketUrl: import.meta.env.VITE_TTS_WEBSOCKET_URL || '', onError: message => { error.value = message } })
const active = computed(() => rows.value.find(row => ['CALLED','REMINDER_1','REMINDER_2','REMINDER_3'].includes(row.status)))
const labels = { CALLED: '최초 호출', REMINDER_1: '재호출 1회', REMINDER_2: '재호출 2회', REMINDER_3: '재호출 3회', BOARDED: '승선 완료', NO_SHOW_ALERTED: '미입장 알림', SKIPPED: '건너뜀' }
let timer, generation = 0, previous = new Map()

function apply(data, announce) {
  if (!Array.isArray(data)) return
  if (announce) {
    for (const row of data) {
      if (previous.get(row.id) === row.updatedAt) continue
      if (['CALLED','REMINDER_1','REMINDER_2','REMINDER_3'].includes(row.status)) {
        const plate = String(row.plateNumber).split('').join(' ')
        tts.enqueue(`승선 번호 ${row.loadingOrder}번, 차량번호 ${plate}, ${row.status === 'CALLED' ? '승선해 주세요' : '다시 안내합니다. 승선해 주세요'}.`)
      }
      if (row.status === 'BOARDED') emit('boarded')
    }
  }
  rows.value = data
  previous = new Map(data.map(row => [row.id, row.updatedAt]))
  emit('alerts', data.filter(row => row.status === 'NO_SHOW_ALERTED').map(row => `${row.plateNumber} 차량 미입장 · 승선 ${row.loadingOrder}번`))
}
async function poll(version, initial = false) {
  try {
    const data = await listBoardingCalls(props.stopId)
    if (version !== generation) return
    apply(data, !initial)
    error.value = ''
  } catch (e) {
    if (version === generation) error.value = e.response?.data?.detail ?? '승선 호출 상태를 조회하지 못했습니다. 서버 기능 설정을 확인해 주세요.'
  } finally {
    if (version === generation) timer = setTimeout(() => poll(version), 2000)
  }
}
watch(() => props.stopId, () => {
  generation++
  clearTimeout(timer)
  tts.stop()
  rows.value = []
  previous = new Map()
  void poll(generation, true)
}, { immediate: true })
function toggleMute() {
  muted.value = !muted.value
  tts.setMuted(muted.value)
}
async function action(kind, callId = active.value?.id) {
  if (busy.value) return
  busy.value = true
  const version = generation
  try {
    const data = kind === 'start' ? await startBoardingCalls(props.stopId)
      : kind === 'recall' ? await recallBoarding(props.stopId, callId)
      : await skipBoarding(props.stopId, callId)
    if (version === generation) { apply(data, true); error.value = '' }
  } catch (e) { error.value = e.response?.data?.detail ?? '호출 요청에 실패했습니다.' }
  finally { busy.value = false }
}
onBeforeUnmount(() => { generation++; clearTimeout(timer); tts.stop(); emit('alerts', []) })
</script>

<template>
  <section class="admin-panel boarding-call-panel">
    <h2>승선 호출 전광판</h2>
    <div class="boarding-display" aria-live="polite">
      <template v-if="active">
        <strong>{{ active.loadingOrder }}번</strong>
        <strong>{{ active.plateNumber }}</strong>
        <span>{{ labels[active.status] }}</span>
      </template>
      <span v-else>호출 대기</span>
    </div>
    <div class="admin-row-actions">
      <button class="admin-action" :disabled="busy || !!active" @click="action('start')">다음 차량 호출</button>
      <button class="admin-outline" :disabled="busy || !active" @click="action('recall')">수동 재호출</button>
      <button class="admin-outline" :disabled="busy || !active" @click="action('skip')">건너뛰기</button>
      <button class="admin-outline" :aria-pressed="!muted" @click="toggleMute">{{ muted ? '음성 켜기' : '음성 끄기' }}</button>
    </div>
    <p v-if="error" role="alert">{{ error }}</p>
    <details v-if="rows.length">
      <summary>호출 이력</summary>
      <p v-for="row in rows" :key="row.id">
        {{ row.loadingOrder }}번 · {{ row.plateNumber }} · {{ labels[row.status] }}
        <button v-if="row.status === 'NO_SHOW_ALERTED' && !active" class="admin-outline" :disabled="busy" @click="action('recall', row.id)">다시 호출</button>
      </p>
    </details>
  </section>
</template>

<style scoped src="../../styles/pages/admin/boarding-call.css"></style>
