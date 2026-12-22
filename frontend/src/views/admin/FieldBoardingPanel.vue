<script setup>
import { computed, ref, watch } from 'vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import {
  getFieldBoardingStops,
  getFieldBoardingVehicles,
  markFieldVehicleLoaded,
  markFieldVehicleNoShow,
} from '../../services/fieldBoarding'

const props = defineProps({ preferredStop: [String, Number] })
const date = ref(today())
const stops = ref([])
const departure = ref('')
const voyageId = ref('')
const stopId = ref('')
const vehicles = ref([])
const page = ref(0)
const totalPages = ref(0)
const total = ref(0)
const keyword = ref('')
const statusFilter = ref('')
const loadingStops = ref(false)
const loadingVehicles = ref(false)
const busyVehicleId = ref(null)
const error = ref('')
const notice = ref('')
let stopRequest = 0
let vehicleRequest = 0
const size = 10

function today() {
  const now = new Date()
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
}

function departureLabel(value) {
  if (!value) return ''
  return new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul', hour: '2-digit', minute: '2-digit', hour12: false,
  }).format(new Date(value))
}
const departureOptions = computed(() => [...new Set(stops.value.map(item => departureLabel(item.scheduledDepartureAt)).filter(Boolean))])
const voyageOptions = computed(() => {
  const unique = new Map()
  for (const stop of stops.value) {
    if (departure.value && departureLabel(stop.scheduledDepartureAt) !== departure.value) continue
    unique.set(String(stop.voyageId), stop)
  }
  return [...unique.values()].map(stop => ({
    value: String(stop.voyageId), label: stop.voyageNumber,
  }))
})
const currentStops = computed(() => stops.value.filter(item => String(item.voyageId) === String(voyageId.value)))
const stopOptions = computed(() => currentStops.value.map(stop => ({
  value: String(stop.voyageStopId), label: `${stop.portName} · ${stop.stopStatus}`,
})))
const visibleVehicles = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  return vehicles.value.filter(vehicle => {
    if (statusFilter.value && vehicle.status !== statusFilter.value) return false
    return !term || [vehicle.plateNumber, vehicle.reservationNumber]
      .some(value => String(value ?? '').toLowerCase().includes(term))
  })
})
const selectedVoyage = computed(() => voyageOptions.value.find(item => item.value === String(voyageId.value)))
const selectedStop = computed(() => currentStops.value.find(item => String(item.voyageStopId) === String(stopId.value)))

function requestError(failure, fallback) {
  if (failure.response?.data?.code === 'INVALID_PARAMETERS') {
    return '차량 조회 조건을 백엔드가 처리하지 못했습니다. 백엔드를 최신 코드로 재시작한 뒤 다시 조회해 주세요.'
  }
  return failure.response?.data?.detail ?? fallback
}

async function loadStops() {
  const ticket = ++stopRequest
  loadingStops.value = true
  error.value = ''
  try {
    const result = await getFieldBoardingStops(date.value)
    if (ticket !== stopRequest) return
    stops.value = result.stops ?? []
    const preferred = stops.value.find(item => String(item.voyageStopId) === String(props.preferredStop))
    const next = preferred ?? stops.value.find(item => String(item.voyageId) === String(voyageId.value)) ?? stops.value[0]
    departure.value = next ? departureLabel(next.scheduledDepartureAt) : ''
    voyageId.value = next ? String(next.voyageId) : ''
    stopId.value = preferred?.voyageStopId != null ? String(preferred.voyageStopId) : next ? String(next.voyageStopId) : ''
    if (!stops.value.length && result.nearestAssignedDate && result.nearestAssignedDate !== date.value) {
      date.value = result.nearestAssignedDate
      return loadStops()
    }
  } catch (failure) {
    if (ticket === stopRequest) error.value = requestError(failure, '담당 운항과 기항지를 불러오지 못했습니다.')
  } finally {
    if (ticket === stopRequest) loadingStops.value = false
  }
}

async function loadVehicles(targetPage = 0) {
  const ticket = ++vehicleRequest
  if (!voyageId.value || !stopId.value) {
    vehicles.value = []
    total.value = 0
    totalPages.value = 0
    return
  }
  loadingVehicles.value = true
  error.value = ''
  try {
    const result = await getFieldBoardingVehicles(voyageId.value, stopId.value, targetPage, size)
    if (ticket !== vehicleRequest) return
    vehicles.value = result.content ?? []
    page.value = result.page ?? targetPage
    totalPages.value = result.totalPages ?? 0
    total.value = result.totalElements ?? 0
  } catch (failure) {
    if (ticket === vehicleRequest) error.value = requestError(failure, '승선 차량 현황을 불러오지 못했습니다.')
  } finally {
    if (ticket === vehicleRequest) loadingVehicles.value = false
  }
}

function requestKey() {
  return globalThis.crypto?.randomUUID?.() ?? `field-${Date.now()}-${Math.random().toString(16).slice(2)}`
}

async function updateVehicle(vehicle, action) {
  if (busyVehicleId.value != null) return
  busyVehicleId.value = vehicle.reservationVehicleId
  error.value = ''
  notice.value = ''
  try {
    if (action === 'load') {
      await markFieldVehicleLoaded(vehicle.reservationVehicleId, Number(stopId.value), requestKey())
      notice.value = `${vehicle.plateNumber} 차량을 승선 처리했습니다.`
    } else {
      await markFieldVehicleNoShow(vehicle.reservationVehicleId, Number(stopId.value), requestKey())
      notice.value = `${vehicle.plateNumber} 차량을 미탑승 처리했습니다.`
    }
    await loadVehicles(page.value)
  } catch (failure) {
    error.value = failure.response?.data?.detail ?? '차량 상태를 변경하지 못했습니다. 운항 상태를 새로 조회해 주세요.'
  } finally {
    busyVehicleId.value = null
  }
}

watch(date, () => { void loadStops() })
watch(departure, value => {
  if (!voyageOptions.value.some(item => item.value === String(voyageId.value))) {
    voyageId.value = voyageOptions.value[0]?.value ?? ''
  }
})
watch(voyageId, value => {
  if (!currentStops.value.some(item => String(item.voyageStopId) === String(stopId.value))) {
    stopId.value = String(currentStops.value.find(item => String(item.voyageId) === String(value))?.voyageStopId ?? '')
  }
})
watch(stopId, () => { page.value = 0; void loadVehicles(0) })

void loadStops()
</script>

<template>
  <section class="admin-panel field-boarding-panel">
    <div class="admin-panel-heading">
      <div>
        <h2>승선 차량 현황</h2>
        <p>차량 상태를 직접 처리하면 적재 관리 현황에도 서버 기준으로 반영됩니다.</p>
      </div>
      <button type="button" class="admin-outline" :disabled="loadingStops || loadingVehicles" @click="loadVehicles(page)">
        {{ loadingVehicles ? '조회 중' : '상태 새로고침' }}
      </button>
    </div>

    <div class="admin-filters field-boarding-filters">
      <label>운항일<input v-model="date" class="rw-select" type="date" :disabled="loadingStops"></label>
      <label>운항시간
        <UiDropdown v-model="departure" :disabled="loadingStops || !departureOptions.length"
          :label="departure || '운항시간 없음'" :options="departureOptions.map(value => ({ value, label: value }))" />
      </label>
      <label>항차
        <UiDropdown v-model="voyageId" :disabled="loadingStops || !voyageOptions.length"
          :label="selectedVoyage?.label ?? (loadingStops ? '조회 중' : '담당 항차 없음')" :options="voyageOptions" />
      </label>
      <label>기항지
        <UiDropdown v-model="stopId" :disabled="loadingStops || !stopOptions.length"
          :label="selectedStop?.portName ?? '기항지 없음'" :options="stopOptions" />
      </label>
      <label>차량 검색<input v-model="keyword" class="rw-select" type="search" placeholder="차량번호 또는 예약번호"></label>
      <label>상태
        <UiDropdown v-model="statusFilter" :label="({ '': '전체 상태', CHECKED_IN: '접수 완료', LOADED: '승선 완료', NO_SHOW: '미탑승', RESERVED: '접수 대기' })[statusFilter]"
          :options="[
            { value: '', label: '전체 상태' },
            { value: 'RESERVED', label: '접수 대기' },
            { value: 'CHECKED_IN', label: '접수 완료' },
            { value: 'LOADED', label: '승선 완료' },
            { value: 'NO_SHOW', label: '미탑승' },
          ]" />
      </label>
    </div>

    <p v-if="error" class="field-boarding-message is-error" role="alert">{{ error }}</p>
    <p v-if="notice" class="field-boarding-message" role="status">{{ notice }}</p>
    <p class="field-boarding-count">전체 {{ total }}대</p>
    <div class="admin-table-scroll field-boarding-table-scroll">
      <table>
        <thead><tr><th scope="col">차량번호</th><th scope="col">예약번호</th><th scope="col">계근</th><th scope="col">승선 순서</th><th scope="col">상태</th><th scope="col">수동 처리</th></tr></thead>
        <tbody>
          <tr v-for="vehicle in visibleVehicles" :key="vehicle.reservationVehicleId">
            <td>{{ vehicle.plateNumber || '번호 미확인' }}</td>
            <td>{{ vehicle.reservationNumber }}</td>
            <td>{{ vehicle.actualWeightKg == null ? '미완료' : `${vehicle.actualWeightKg} kg` }}</td>
            <td>{{ vehicle.loadingOrder ?? '미정' }}</td>
            <td>{{ ({ RESERVED: '접수 대기', CHECKED_IN: '승선 대기', LOADED: '승선 완료', NO_SHOW: '미탑승', UNLOADED: '하선 완료' })[vehicle.status] ?? vehicle.status }}</td>
            <td>
              <div class="field-boarding-actions">
                <button type="button" class="admin-action" :disabled="vehicle.status !== 'CHECKED_IN' || busyVehicleId != null || loadingVehicles"
                  @click="updateVehicle(vehicle, 'load')">{{ busyVehicleId === vehicle.reservationVehicleId ? '처리 중' : '탑승 처리' }}</button>
                <button type="button" class="admin-outline" :disabled="vehicle.status !== 'CHECKED_IN' || busyVehicleId != null || loadingVehicles"
                  @click="updateVehicle(vehicle, 'no-show')">미탑승 처리</button>
              </div>
            </td>
          </tr>
          <tr v-if="!visibleVehicles.length"><td colspan="6">{{ loadingVehicles ? '차량 현황을 불러오는 중입니다.' : '조건에 맞는 승선 차량이 없습니다.' }}</td></tr>
        </tbody>
      </table>
    </div>
    <PaginationBar v-if="totalPages > 1 && !loadingVehicles" :page="page" :total-pages="totalPages"
      :first="page === 0" :last="page + 1 >= totalPages" @change-page="loadVehicles" />
  </section>
</template>

<style scoped>
.field-boarding-panel { display: grid; gap: 16px; }
.field-boarding-panel p { margin: 4px 0 0; }
.field-boarding-filters { align-items: end; }
.field-boarding-filters label { min-width: 150px; }
.field-boarding-table-scroll { max-height: none; overflow-x: auto; overflow-y: hidden; }
.field-boarding-count { color: var(--text-secondary, #53657c); }
.field-boarding-message { padding: 10px 12px; border-radius: 8px; background: #e8f5ee; color: #17623d; }
.field-boarding-message.is-error { background: #fff0ef; color: #a52a20; }
.field-boarding-actions { display: flex; align-items: center; justify-content: center; flex-wrap: wrap; gap: 8px; }
.field-boarding-actions :is(.admin-action, .admin-outline) { min-height: 40px; padding: 6px 10px; }
@media (max-width: 760px) { .field-boarding-filters { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); } }
</style>
