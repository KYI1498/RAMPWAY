<script setup>
// 1. 화면 · PassengerOperationsPanel
import { ref, watch } from 'vue'
import { listVoyagePassengers } from '../../services/passengerOperations'
import PaginationBar from '../../components/ui/PaginationBar.vue'

const props = defineProps({ voyageId: Number, stopId: Number })
const rows = ref([])
const page = ref(0)
const totalPages = ref(0)
const total = ref(0)
const busy = ref(false)
const error = ref('')
const size = 10
let generation = 0

async function reload(target = page.value) {
  const ticket = ++generation
  if (!props.voyageId || !props.stopId) { rows.value = []; busy.value = false; return }
  busy.value = true
  error.value = ''
  try {
    const result = await listVoyagePassengers(props.voyageId, props.stopId, target, size)
    if (ticket !== generation) return
    rows.value = result.content ?? []
    page.value = target
    totalPages.value = result.totalPages ?? 0
    total.value = result.totalElements ?? 0
  } catch (failure) {
    if (ticket === generation) error.value = failure.response?.data?.detail ?? '여객 상태를 조회하지 못했습니다.'
  } finally {
    if (ticket === generation) busy.value = false
  }
}

watch(() => [props.voyageId, props.stopId], () => {
  rows.value = []; page.value = 0; totalPages.value = 0; total.value = 0
  void reload(0)
}, { immediate: true })

const statusLabel = status => ({ RESERVED: '승선 대기', BOARDED: '승선 완료', ALIGHTED: '하선 완료' })[status] ?? status
</script>

<template>
  <section class="admin-panel">
    <div class="admin-panel-heading">
      <h2>여객 승하선 현황</h2>
      <button type="button" class="admin-outline" :disabled="busy" @click="reload(page)">상태 새로고침</button>
    </div>
    <p>기항지 운영에 따라 유효한 예약 여객을 자동 처리합니다. · 총 {{ total }}명</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <div class="admin-table-scroll">
      <table>
        <thead><tr><th scope="col">예약번호</th><th scope="col">이름</th><th scope="col">상태</th></tr></thead>
        <tbody>
          <tr v-for="person in rows" :key="person.passengerId">
            <td>{{ person.reservationNumber }}</td><td>{{ person.name }}</td><td>{{ statusLabel(person.status) }}</td>
          </tr>
          <tr v-if="!rows.length"><td colspan="3">{{ busy ? '조회 중입니다.' : '조회된 여객이 없습니다.' }}</td></tr>
        </tbody>
      </table>
    </div>
    <PaginationBar v-if="totalPages > 1 && !busy" :page="page" :total-pages="totalPages"
      :first="page === 0" :last="page + 1 >= totalPages" @change-page="reload" />
  </section>
</template>
