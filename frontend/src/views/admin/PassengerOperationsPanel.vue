<script setup>
import { computed, ref, watch } from 'vue'
import { listVoyagePassengers, changePassenger, runOperationBatch } from '../../services/passengerOperations'

const props = defineProps({ voyageId: Number, stopId: Number })
const rows = ref([]), busy = ref(false), message = ref(''), error = ref('')
let generation = 0
async function reload() {
  const ticket = ++generation
  if (!props.voyageId || !props.stopId) { rows.value = []; return }
  busy.value = true
  try {
    const all = []
    let page = 0, pages = 1
    do {
      const result = await listVoyagePassengers(props.voyageId, props.stopId, page++)
      all.push(...(result.content ?? []))
      pages = result.totalPages ?? 1
    } while (page < pages && ticket === generation)
    if (ticket === generation) { rows.value = all; error.value = '' }
  } catch (e) { if (ticket === generation) error.value = e.response?.data?.detail ?? '여객 조회 실패' }
  finally { if (ticket === generation) busy.value = false }
}
watch(() => [props.voyageId, props.stopId], () => { rows.value = []; message.value = ''; void reload() }, { immediate: true })
const board = computed(() => rows.value.filter(p => p.status === 'RESERVED' && String(p.boardingStopId) === String(props.stopId)))
const alight = computed(() => rows.value.filter(p => p.status === 'BOARDED' && String(p.alightingStopId) === String(props.stopId)))
async function process(action, id = null) {
  const list = action === 'boarding' ? board.value : alight.value
  const ids = id == null ? list.map(p => p.passengerId) : [id]
  if (busy.value || !ids.length || !window.confirm(ids.length + '명 여객을 ' + (action === 'boarding' ? '승선' : '하선') + ' 처리할까요?')) return
  const stop = props.stopId
  busy.value = true; error.value = ''; message.value = ''
  try {
    if (id != null) await changePassenger(id, stop, action)
    else {
      let done = 0, failed = 0
      for (let i = 0; i < ids.length; i += 100) {
        const result = await runOperationBatch('passenger', action, stop, ids.slice(i, i + 100), crypto.randomUUID())
        done += result.results.filter(r => r.status === 'DONE').length
        failed += result.results.filter(r => r.status !== 'DONE').length
      }
      message.value = done + '명 처리 완료 · 실패 ' + failed + '명'
    }
    if (id != null) message.value = '여객 처리 완료'
  } catch (e) { error.value = e.response?.data?.detail ?? '여객 처리 실패' }
  finally { await reload() }
}
</script>
<template>
  <section class="admin-panel">
    <h2>여객 승하선</h2>
    <div class="admin-row-actions">
      <button class="admin-action" :disabled="busy || !board.length" @click="process('boarding')">전체 승선 ({{ board.length }})</button>
      <button class="admin-outline" :disabled="busy || !alight.length" @click="process('alighting')">전체 하선 ({{ alight.length }})</button>
    </div>
    <p v-if="message" role="status">{{ message }}</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <div v-for="p in [...board, ...alight]" :key="p.passengerId" class="admin-row-actions">
      <span>{{ p.name }} · {{ p.reservationNumber }} · {{ p.status }}</span>
      <button class="admin-outline" :disabled="busy" @click="process(p.status === 'RESERVED' ? 'boarding' : 'alighting', p.passengerId)">
        {{ p.status === 'RESERVED' ? '승선' : '하선' }}
      </button>
    </div>
  </section>
</template>
