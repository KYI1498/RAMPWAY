<script setup>
// 1. 한국 날짜와 담당 선박의 기항지 조건으로 운항 현황을 조회한다.
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { getVesselSchedule } from '../../services/adminVesselScene'

const today = () => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date())
const date = ref(today()), port = ref(''), appliedPort = ref(''), page = ref(0)
const data = ref(null), loading = ref(false), error = ref(''), updated = ref(null)
let controller, timer
const statusNames = {
  SCHEDULED: '운항 예정', BOARDING: '승선 중', SAILING: '운항 중',
  DELAYED: '지연', COMPLETED: '운항 완료', CANCELLED: '취소',
}
const metrics = computed(() => [
  ['운항 선박', data.value?.totals.vessels, '척'],
  ['예약 여객', data.value?.totals.passengers, '명'],
  ['예약 차량', data.value?.totals.vehicles, '대'],
  ['운항 중 선박', data.value?.totals.sailingVessels, '척'],
])
const clock = value => value ? new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul', hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
}).format(value) : '—'

// 2. 이전 요청을 취소해 조건 변경 후 오래된 응답이 표시되지 않게 한다.
async function load(quiet = false) {
  controller?.abort()
  const request = controller = new AbortController()
  if (!quiet) loading.value = true
  error.value = ''
  try {
    const result = await getVesselSchedule(date.value, appliedPort.value, page.value, request.signal)
    if (request.signal.aborted) return
    data.value = result
    updated.value = new Date()
  } catch (failure) {
    if (!request.signal.aborted) {
      error.value = failure.response?.data?.message ?? '운항 현황을 불러오지 못했습니다.'
      if (!quiet) data.value = null
    }
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
}
function search() {
  appliedPort.value = port.value
  page.value = 0
  void load()
}
function changePage(value) { page.value = value; void load() }
watch(date, () => { port.value = ''; appliedPort.value = ''; page.value = 0; data.value = null; if (date.value) void load() })
onMounted(() => {
  void load()
  // 3. 화면을 열어 둔 동안 10초마다 상태와 집계를 갱신한다.
  timer = window.setInterval(() => { if (date.value && !loading.value && !controller?.signal.aborted) void load(true) }, 10000)
})
onBeforeUnmount(() => { controller?.abort(); clearInterval(timer) })
</script>

<template>
  <section class="vessel-schedule-panel">
    <section class="admin-panel">
      <div class="admin-panel-heading"><h2>운항 관리</h2></div>
      <form class="schedule-filters" @submit.prevent="search">
        <label>운항 날짜 <input v-model="date" class="rw-select" type="date" required></label>
        <label>기항지
          <select v-model="port" class="rw-select">
            <option value="">전체 기항지</option>
            <option v-for="item in data?.ports ?? []" :key="item.id" :value="String(item.id)">{{ item.name }}</option>
          </select>
        </label>
        <button class="admin-outline" type="submit" :disabled="loading">검색하기</button>
      </form>
    </section>
    <p v-if="error" class="admin-panel" role="alert">{{ error }} <button class="admin-outline" @click="load()">다시 조회</button></p>
    <p v-if="loading" class="admin-panel" role="status">운항 현황을 조회하고 있습니다.</p>
    <template v-if="data">
      <div class="admin-metrics">
        <div v-for="[label, value, unit] in metrics" :key="label" class="admin-panel admin-metric">
          <span>{{ label }}<strong>{{ Number(value ?? 0).toLocaleString('ko-KR') }}{{ unit }}</strong></span>
        </div>
      </div>
      <section class="admin-panel">
        <div class="admin-panel-heading">
          <h2>실시간 운항 현황</h2>
          <small>조회일 {{ data.date }} · 최근 갱신 {{ clock(updated) }} · 10초 갱신</small>
        </div>
        <div class="admin-table-scroll">
          <table>
            <thead><tr><th>선박</th><th>항차</th><th>노선</th><th>현재 구간</th><th>상태</th><th>예약 여객</th><th>예약 차량</th><th>조회</th></tr></thead>
            <tbody>
              <tr v-for="row in data.rows" :key="row.voyageId">
                <td>{{ row.vesselName }}</td><td>{{ row.voyageNumber }}</td><td>{{ row.route || '—' }}</td>
                <td>{{ row.segment }}</td><td>{{ statusNames[row.status] ?? row.status }}</td>
                <td>{{ row.passengers.toLocaleString('ko-KR') }}명</td><td>{{ row.vehicles.toLocaleString('ko-KR') }}대</td>
                <td><RouterLink class="admin-row-button" :to="{ name: 'vessel-admin', query: { section: 'loading', date, voyageId: row.voyageId } }">배치 보기</RouterLink></td>
              </tr>
              <tr v-if="!data.rows.length"><td colspan="8">조건에 맞는 담당 운항이 없습니다.</td></tr>
            </tbody>
          </table>
        </div>
        <PaginationBar v-if="data.totalPages > 1" :page="page" :total-pages="data.totalPages"
          :first="page === 0 || loading" :last="page + 1 >= data.totalPages || loading" @change-page="changePage" />
      </section>
    </template>
  </section>
</template>

<style scoped src="../../styles/pages/admin/vessel-schedule-panel.css"></style>
