<script setup>
import UiDropdown from '../../components/ui/UiDropdown.vue'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { scaleLinear } from 'd3-scale'
import { getAdminDashboard, getDashboardOccupancy, getDashboardVoyages } from '../../services/adminDashboard'
import { downloadAdminCsv } from '../../services/adminCsv'

const props = defineProps({ kind: { type: String, required: true }, destination: { type: Function, required: true } })
const summary = ref(null), voyages = ref([]), loading = ref(false), error = ref('')
const selectedVoyage = ref(null), category = ref('BOARDED_PASSENGERS'), occupancy = ref([]), detailError = ref('')
const detailLoading = ref(false), page = ref(0), totalPages = ref(0)
const koreaDate = value => new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit' }).format(value)
const selectedDate = ref(koreaDate(new Date()))
const dateNotice = ref('')
let fieldInitialized = false
function changeDate(date) {
  if (!date) return
  selectedDate.value = date
  dateNotice.value = ''
  page.value = 0
  selectedVoyage.value = null
  detailController?.abort()
  void load()
}
let controller, detailController, timer
const metrics = computed(() => {
  const c = summary.value?.counts ?? summary.value?.system
  if (props.kind === 'field' && c) return [
    ['담당 출항', c.departures, 'blue'], ['접수 대기', c.checkInPending, 'amber'],
    ['차량 확인 대기', c.vehicleVerificationPending, 'purple'], ['탑승 대기', c.awaitingBoarding, 'blue'],
    ['미승선', c.noShow, 'red'], ['탑승 완료', c.boarded, 'green'],
  ]
  if (props.kind === 'super' && c) return [
    ['활성 회원', c.activeMembers, 'blue'], ['운항 중', c.activeVoyages, 'green'],
    ['예정 운항', c.scheduledVoyages, 'amber'], ['활성 선박', c.activeVessels, 'blue'],
    ['선박 관리자', c.activeVesselManagers, 'purple'], ['현장 관리자', c.activeFieldManagers, 'purple'],
  ]
  if (props.kind === 'vessel' && summary.value) {
    const rows = summary.value.voyages ?? []
    const sum = key => rows.reduce((n, row) => n + Number(row[key] ?? 0), 0)
    return [['오늘 운항', summary.value.totalElements ?? rows.length, 'blue'], ['표시 승선 여객', sum('boardedPassengers'), 'green'],
      ['표시 대기 여객', sum('waitingPassengers'), 'amber'], ['표시 선적 차량', sum('loadedVehicles'), 'blue'],
      ['표시 대기 차량', sum('waitingVehicles'), 'purple']]
  }
  return []
})
const rows = computed(() => props.kind === 'field' ? summary.value?.stops ?? [] : props.kind === 'vessel' ? summary.value?.voyages ?? [] : voyages.value)
const chartRows = computed(() => {
  const eligible = props.kind === 'field' ? ['탑승 대기', '미승선', '탑승 완료']
    : props.kind === 'super' ? ['선박 관리자', '현장 관리자'] : ['표시 선적 차량', '표시 대기 차량']
  return metrics.value.filter(([label, value]) => eligible.includes(label) && Number.isFinite(value) && value > 0)
})
const colors = ['#2563eb', '#0d9488', '#d97706', '#7c3aed', '#dc2626', '#16a34a']
const barWidth = computed(() => scaleLinear().domain([0, Math.max(1, ...metrics.value.map(r => Number(r[1]) || 0))]).range([0, 100]).clamp(true))
const segments = computed(() => {
  const total = chartRows.value.reduce((n, row) => n + row[1], 0)
  let offset = 0
  return chartRows.value.map((row, i) => {
    const length = row[1] / total * 100
    const segment = { offset: -offset, length, color: colors[i % colors.length] }
    offset += length
    return segment
  })
})
const categories = [['BOARDED_PASSENGERS', '승선 여객'], ['WAITING_PASSENGERS', '대기 여객'], ['LOADED_VEHICLES', '선적 차량'], ['WAITING_VEHICLES', '대기 차량']]
function exportMetrics() {
  downloadAdminCsv('rampway-대시보드-현재집계', [['label', '항목'], ['value', '수량']],
    metrics.value.map(([label, value]) => ({ label, value })))
}
const formatTime = value => value ? new Intl.DateTimeFormat('ko-KR', { timeZone: 'Asia/Seoul', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }).format(new Date(value)) : '—'
async function load() {
  controller?.abort()
  const current = controller = new AbortController()
  loading.value = true
  try {
    const data = await getAdminDashboard(page.value, current.signal, props.kind === 'super' ? undefined : selectedDate.value)
    const list = props.kind === 'super' ? await getDashboardVoyages(undefined, page.value, current.signal) : null
    if (current.signal.aborted) return
    if (props.kind === 'field' && !fieldInitialized) {
      fieldInitialized = true
      if (!data.totalElements && data.nearestAssignedDate && data.nearestAssignedDate !== selectedDate.value) {
        selectedDate.value = data.nearestAssignedDate
        dateNotice.value = '오늘 담당 기항지가 없어 가장 가까운 담당 운항일을 표시합니다.'
        page.value = 0
        void load()
        return
      }
    }
    summary.value = data
    if (list) { voyages.value = list.content ?? []; totalPages.value = list.totalPages ?? 0 }
    error.value = ''
  } catch (e) {
    if (!current.signal.aborted) error.value = e.response?.data?.detail ?? '대시보드를 조회하지 못했습니다.'
  } finally { if (!current.signal.aborted) loading.value = false }
}
async function showOccupancy(row) {
  selectedVoyage.value = row
  if (props.kind !== 'vessel') return
  detailController?.abort()
  const current = detailController = new AbortController()
  detailLoading.value = true; detailError.value = ''; occupancy.value = []
  try {
    const data = await getDashboardOccupancy(row.voyageId, category.value, current.signal)
    if (!current.signal.aborted) occupancy.value = data.content ?? []
  } catch (e) {
    if (!current.signal.aborted) detailError.value = e.response?.data?.detail ?? '승선 현황을 조회하지 못했습니다.'
  } finally { if (!current.signal.aborted) detailLoading.value = false }
}
function changePage(delta) { page.value += delta; selectedVoyage.value = null; detailController?.abort(); void load() }
onMounted(() => { void load(); timer = setInterval(() => { if (!loading.value) void load() }, 30000) })
onBeforeUnmount(() => { controller?.abort(); detailController?.abort(); clearInterval(timer) })
</script>

<template>
  <div class="admin-live-dashboard">
    <div class="admin-dashboard-toolbar">
      <span>{{ summary?.date ? `${summary.date} · 한국 시간` : '전체 운영 현황' }}</span>
      <div class="admin-row-actions admin-dashboard-actions">
        <label v-if="kind === 'vessel' || kind === 'field'" class="admin-dashboard-date">조회 날짜
          <input type="date" class="rw-select" :value="selectedDate" @change="changeDate($event.target.value)" />
        </label>
        <button v-if="kind === 'field' && summary?.nearestAssignedDate && summary.nearestAssignedDate !== selectedDate" type="button" class="admin-outline"
          @click="changeDate(summary.nearestAssignedDate)">가장 가까운 담당 운항일</button>
        <button v-if="kind === 'vessel' && summary?.nextDeparture?.scheduledDepartureAt" type="button" class="admin-outline"
          @click="changeDate(koreaDate(new Date(summary.nextDeparture.scheduledDepartureAt)))">다음 출항일 보기</button>
        <button class="admin-outline" type="button" :disabled="loading" @click="load">새로고침</button>
        <button class="admin-outline" type="button" :disabled="!metrics.length || loading" @click="exportMetrics">CSV 다운로드</button>
      </div>
    </div>
    <p v-if="dateNotice" role="status">{{ dateNotice }}</p>
    <p v-if="error" class="admin-panel" role="alert">{{ error }} <button class="admin-outline" @click="load">다시 조회</button></p>
    <p v-if="loading && !summary" class="admin-panel" role="status">대시보드 조회 중입니다.</p>
    <template v-if="summary">
      <p v-if="kind === 'field' && !rows.length" role="status">선택 날짜에 담당 기항지가 없습니다. 담당 배정과 출항 날짜를 확인해 주세요.</p>
      <p v-if="kind === 'vessel' && !rows.length" role="status">선택 날짜에 담당 선박 운항이 없습니다. 조회 날짜 또는 다음 출항일을 선택해 주세요.</p>
      <div class="admin-metrics">
        <div v-for="[label, value, tone] in metrics" :key="label" class="admin-panel admin-metric">
          <span class="admin-metric-icon" :class="tone" aria-hidden="true">●</span>
          <span>{{ label }}<strong>{{ Number(value ?? 0).toLocaleString('ko-KR') }}</strong></span>
        </div>
      </div>
      <div class="admin-secondary">
        <section class="admin-panel">
          <h2>{{ kind === 'vessel' ? '승선 현황' : '상태별 분포' }}</h2>
          <div v-if="segments.length" class="admin-chart-row">
            <svg class="admin-donut" viewBox="0 0 42 42" role="img" aria-label="지표별 건수 분포">
              <circle v-for="segment in segments" :key="segment.color" cx="21" cy="21" r="15.9155" fill="none" :stroke="segment.color" stroke-width="7" pathLength="100" :stroke-dasharray="`${segment.length} ${100 - segment.length}`" :stroke-dashoffset="segment.offset" transform="rotate(-90 21 21)" />
            </svg>
            <div class="admin-chart-legend">
              <div v-for="([label, value], i) in chartRows" :key="label"><i :style="{ background: colors[i % colors.length] }" />{{ label }} <strong>{{ value.toLocaleString('ko-KR') }}</strong></div>
            </div>
          </div>
          <p v-else>표시할 집계가 없습니다.</p>
        </section>
        <section class="admin-panel">
          <h2>지표별 건수</h2>
          <div v-for="[label, value] in metrics" :key="label" class="admin-chart-bar">
            <span>{{ label }}</span><div><i :style="{ width: `${barWidth(value ?? 0)}%` }" /></div><strong>{{ value ?? 0 }}</strong>
          </div>
        </section>
      </div>
      <section class="admin-panel">
        <h2>{{ kind === 'field' ? '담당 기항지 현황' : '운항 현황' }}</h2>
        <div class="admin-table-scroll">
          <table>
            <thead><tr><th>항차</th><th>{{ kind === 'field' ? '기항지' : '선박' }}</th><th>{{ kind === 'field' ? '출항 예정' : '상태' }}</th><th>상세</th></tr></thead>
            <tbody>
              <tr v-for="row in rows" :key="row.voyageStopId ?? row.voyageId">
                <td>{{ row.voyageNumber }}</td><td>{{ row.portName ?? row.vesselName }}</td>
                <td>{{ kind === 'field' ? formatTime(row.scheduledDepartureAt) : row.status }}</td>
                <td><button class="admin-outline" @click="showOccupancy(row)">보기</button></td>
              </tr>
              <tr v-if="!rows.length"><td colspan="4">조회된 운항이 없습니다.</td></tr>
            </tbody>
          </table>
        </div>
        <div v-if="(kind === 'super' ? totalPages : summary.totalPages) > 1" class="admin-row-actions">
          <button class="admin-outline" :disabled="page === 0" @click="changePage(-1)">이전</button>
          <span>{{ page + 1 }} / {{ kind === 'super' ? totalPages : summary.totalPages }}</span>
          <button class="admin-outline" :disabled="page + 1 >= (kind === 'super' ? totalPages : summary.totalPages)" @click="changePage(1)">다음</button>
        </div>
      </section>
      <section v-if="selectedVoyage" class="admin-panel">
        <div class="admin-panel-heading"><h2>{{ selectedVoyage.voyageNumber }} 상세</h2><button class="admin-outline" @click="selectedVoyage = null; detailController?.abort()">닫기</button></div>
        <template v-if="kind === 'vessel'">
          <div class="admin-filter-dropdown">조회 구분
            <UiDropdown v-model="category" :label="categories.find(([key]) => key === category)?.[1] ?? ''"
              :options="categories.map(([value, label]) => ({ value, label }))" @update:model-value="showOccupancy(selectedVoyage)" />
          </div>
          <p v-if="detailLoading">조회 중입니다.</p><p v-else-if="detailError" role="alert">{{ detailError }}</p>
          <div v-else class="admin-table-scroll"><table><thead><tr><th>예약번호</th><th>이름 또는 차량번호</th><th>상태</th></tr></thead>
            <tbody><tr v-for="item in occupancy" :key="item.id"><td>{{ item.reservationNumber }}</td><td>{{ item.nameOrPlateNumber }}</td><td>{{ item.status }}</td></tr>
              <tr v-if="!occupancy.length"><td colspan="3">조회된 내역이 없습니다.</td></tr></tbody></table></div>
        </template>
        <dl v-else class="admin-detail-fields">
          <div v-for="[label, value] in (kind === 'field'
            ? [['기항지', selectedVoyage.portName], ['상태', selectedVoyage.stopStatus], ['접수 대기', selectedVoyage.reserved], ['탑승 대기', selectedVoyage.awaitingBoarding], ['미승선', selectedVoyage.noShow]]
            : [['선박', selectedVoyage.vesselName], ['상태', selectedVoyage.status], ['출항 예정', formatTime(selectedVoyage.scheduledDepartureAt)], ['현재 기항지 ID', selectedVoyage.currentStop?.voyageStopId ?? '—']])" :key="label">
            <dt>{{ label }}</dt><dd>{{ value }}</dd>
          </div>
        </dl>
      </section>
    </template>
  </div>
</template>
