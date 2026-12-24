<script setup>
import { computed, ref, watch } from 'vue'
import { listVoyagePassengers, changePassenger, runOperationBatch } from '../../services/passengerOperations'
import { executeOperationBatch } from './operationBatch'

const props = defineProps({ voyageId: Number, stopId: Number })
const rows = ref([]), busy = ref(false), message = ref(''), error = ref(''), pending = ref(null)
let generation = 0
async function reload() {
  const ticket = ++generation
  if (!props.voyageId || !props.stopId) { rows.value = []; busy.value = false; return }
  busy.value = true
  try {
    const all = []
    let page = 0, pages = 1
    do {
      const result = await listVoyagePassengers(props.voyageId, props.stopId, page++)
      all.push(...(result.content ?? []))
      pages = result.totalPages ?? 1
    } while (page < pages && ticket === generation)
    if (ticket === generation) rows.value = all
  } catch (e) {
    if (ticket === generation) error.value = [error.value, e.response?.data?.detail ?? '여객 재조회 실패'].filter(Boolean).join(' · ')
  } finally { if (ticket === generation) busy.value = false }
}
watch(() => [props.voyageId, props.stopId], () => {
  rows.value = []; message.value = ''; error.value = ''; pending.value = null; void reload()
}, { immediate: true })
const board = computed(() => rows.value.filter(p => p.status === 'RESERVED' && String(p.boardingStopId) === String(props.stopId)))
const alight = computed(() => rows.value.filter(p => p.status === 'BOARDED' && String(p.alightingStopId) === String(props.stopId)))
const actionLabel = action => action === 'boarding' ? '승선' : '하선'
function askAll(action) {
  const list = action === 'boarding' ? board.value : alight.value
  if (busy.value || !list.length) return
  pending.value = { action, ids: list.map(p => p.passengerId), stop: props.stopId }
  message.value = ''; error.value = ''
}
async function process(action, id = null) {
  const list = action === 'boarding' ? board.value : alight.value
  const confirmation = pending.value
  if (busy.value || (id == null && (!confirmation || confirmation.action !== action || confirmation.stop !== props.stopId))) return
  const ids = id == null ? confirmation.ids : [id]
  if (!ids.length) return
  if (id != null && !window.confirm('여객 1명 ' + actionLabel(action) + ' 처리할까요?')) return
  const stop = props.stopId
  pending.value = null; busy.value = true; error.value = ''; message.value = ''
  try {
    if (id != null) {
      await changePassenger(id, stop, action)
      message.value = '여객 처리 완료'
    } else {
      const results = await executeOperationBatch(ids,
        chunk => runOperationBatch('passenger', action, stop, chunk, crypto.randomUUID()),
        progress => { message.value = progress.filter(r => r.status === 'DONE').length + ' / ' + ids.length + '명 처리 완료' })
      const done = results.filter(r => r.status === 'DONE').length
      const failed = results.filter(r => r.status !== 'DONE')
      message.value = done + ' / ' + ids.length + '명 처리 완료'
      if (failed.length) error.value = failed.map(r => '여객 ' + r.id + ' · ' + (r.message || r.status)).join(' / ')
    }
  } catch (e) { error.value = e.response?.data?.detail ?? '여객 처리 실패 · 상태를 다시 조회해 주세요.' }
  finally { if (stop === props.stopId) await reload() }
}
</script>
<template>
  <section class="admin-panel">
    <h2>여객 승하선</h2>
    <div class="admin-row-actions">
      <button type="button" class="admin-action" :disabled="busy || !board.length" @click="askAll('boarding')">전체 승선 ({{ board.length }})</button>
      <button type="button" class="admin-outline" :disabled="busy || !alight.length" @click="askAll('alighting')">전체 하선 ({{ alight.length }})</button>
    </div>
    <div v-if="pending" class="admin-row-actions" role="group" aria-label="전체 승하선 확인">
      <span>{{ pending.ids.length }}명 {{ actionLabel(pending.action) }} 처리할까요?</span>
      <button type="button" class="admin-action" :disabled="busy" @click="process(pending.action)">처리 확인</button>
      <button type="button" class="admin-outline" :disabled="busy" @click="pending = null">취소</button>
    </div>
    <p v-if="message" role="status">{{ message }}</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <div v-for="p in [...board, ...alight]" :key="p.passengerId" class="admin-row-actions">
      <span>{{ p.name }} · {{ p.reservationNumber }} · {{ p.status }}</span>
      <button type="button" class="admin-outline" :disabled="busy" @click="process(p.status === 'RESERVED' ? 'boarding' : 'alighting', p.passengerId)">
        {{ p.status === 'RESERVED' ? '승선' : '하선' }}
      </button>
    </div>
  </section>
</template>
