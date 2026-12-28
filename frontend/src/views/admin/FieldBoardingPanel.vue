<script setup>
// 1. 화면 · FieldBoardingPanel
import { computed, ref, watch } from 'vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { preferredBoardingStop, canRequestBoarding } from './boardingSelection.js'
import { koreaDate, koreaTime } from './operationDateTime.js'
import {
  checkInFieldVehicle,
  getFieldBoardingStops,
  getFieldBoardingVehicles,
  markFieldVehicleLoaded,
  markFieldVehicleNoShow,
} from '../../services/fieldBoarding'

const props = defineProps({ preferredStop: [String, Number], vehicleCheck: Boolean })
const date = ref(koreaDate())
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

function departureLabel(value) {
  return koreaTime(value)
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
const boardingAvailable = computed(() => canRequestBoarding(selectedStop.value))

// 2. 오류 요청
function requestError(failure, fallback) {
  if (failure.response?.data?.code === 'INVALID_PARAMETERS') {
    return '차량 조회 조건을 백엔드가 처리하지 못했습니다. 백엔드를 최신 코드로 재시작한 뒤 다시 조회해 주세요.'
  }
  return failure.response?.data?.detail ?? fallback
}

async function loadStops() {
  const ticket = ++stopRequest
  const requestedDate = date.value
  ++vehicleRequest
  loadingVehicles.value = false
  loadingStops.value = true
  error.value = ''
  try {
    const result = await getFieldBoardingStops(requestedDate)
    if (ticket !== stopRequest || requestedDate !== date.value) return
    stops.value = result.stops ?? []
    const preferred = stops.value.find(item => String(item.voyageStopId) === String(stopId.value))
      ?? stops.value.find(item => props.preferredStop != null && String(item.voyageStopId) === String(props.preferredStop))
    const sameVoyage = stops.value.filter(item => String(item.voyageId) === String(voyageId.value))
    const next = preferred ?? preferredBoardingStop(sameVoyage.length ? sameVoyage : stops.value)
    const previousStop = stopId.value
    departure.value = next ? departureLabel(next.scheduledDepartureAt) : ''
    voyageId.value = next ? String(next.voyageId) : ''
    stopId.value = next ? String(next.voyageStopId) : ''
    if (next && previousStop === stopId.value) void loadVehicles(0)
    if (!stops.value.length && result.nearestAssignedDate && result.nearestAssignedDate !== date.value) {
      date.value = result.nearestAssignedDate
      return
    }
  } catch (failure) {
    if (ticket === stopRequest) error.value = requestError(failure, '담당 운항과 기항지를 불러오지 못했습니다.')
  } finally {
    if (ticket === stopRequest) loadingStops.value = false
  }
}

// 3. 차량 불러오기
async function loadVehicles(targetPage = 0) {
  const ticket = ++vehicleRequest
  const requestedVoyage = voyageId.value
  const requestedStop = stopId.value
  const requestedDate = date.value
  vehicles.value = []
  total.value = 0
  totalPages.value = 0
  if (!voyageId.value || !stopId.value) {
    loadingVehicles.value = false
    return
  }
  loadingVehicles.value = true
  error.value = ''
  try {
    const result = await getFieldBoardingVehicles(requestedVoyage, requestedStop, targetPage, size)
    if (ticket !== vehicleRequest || requestedVoyage !== voyageId.value
      || requestedStop !== stopId.value || requestedDate !== date.value) return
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

// 4. 차량 갱신
async function updateVehicle(vehicle, action) {
  if (busyVehicleId.value != null || loadingStops.value || loadingVehicles.value || !selectedStop.value
    || (action !== 'check-in' && !boardingAvailable.value)
    || !vehicles.value.some(row => row.reservationVehicleId === vehicle.reservationVehicleId)) return
  const requestedStop = Number(stopId.value)
  busyVehicleId.value = vehicle.reservationVehicleId
  error.value = ''
  notice.value = ''
  try {
    if (action === 'check-in') {
      await checkInFieldVehicle(vehicle.reservationVehicleId, requestedStop, requestKey())
      notice.value = `${vehicle.plateNumber} 차량을 접수했습니다.`
    } else if (action === 'load') {
      await markFieldVehicleLoaded(vehicle.reservationVehicleId, requestedStop, requestKey())
      notice.value = `${vehicle.plateNumber} 차량을 승선 처리했습니다.`
    } else {
      await markFieldVehicleNoShow(vehicle.reservationVehicleId, requestedStop, requestKey())
      notice.value = `${vehicle.plateNumber} 차량을 미탑승 처리했습니다.`
    }
    await loadVehicles(page.value)
  } catch (failure) {
    error.value = failure.response?.data?.detail ?? '차량 상태를 변경하지 못했습니다. 운항 상태를 새로 조회해 주세요.'
  } finally {
    busyVehicleId.value = null
  }
}

watch(date, () => {
  stops.value = []; voyageId.value = ''; stopId.value = ''; vehicles.value = []
  total.value = 0; totalPages.value = 0; notice.value = ''
  if (date.value) void loadStops()
  else { ++stopRequest; ++vehicleRequest; loadingStops.value = false; loadingVehicles.value = false }
})
watch(departure, value => {
  if (!voyageOptions.value.some(item => item.value === String(voyageId.value))) {
    voyageId.value = voyageOptions.value[0]?.value ?? ''
  }
})
watch(voyageId, value => {
  if (!currentStops.value.some(item => String(item.voyageStopId) === String(stopId.value))) {
    stopId.value = String(preferredBoardingStop(currentStops.value)?.voyageStopId ?? '')
  }
})
watch([voyageId, stopId], () => { page.value = 0; void loadVehicles(0) })

void loadStops()
</script>

<template>
  <section class="admin-panel field-boarding-panel">
    <div class="admin-panel-heading">
      <div>
        <h2>{{ vehicleCheck ? '차량 접수 현황' : '승선 차량 현황' }}</h2>
        <p>차량 상태를 직접 처리하면 적재 관리 현황에도 서버 기준으로 반영됩니다.</p>
      </div>
      <button type="button" class="admin-outline" :disabled="loadingStops || loadingVehicles || !date" @click="loadStops()">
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
    <p v-if="!vehicleCheck && selectedStop && !boardingAvailable" class="field-boarding-message" role="status">
      선택한 기항지는 현재 승선 운영 상태가 아닙니다. 선박 관리자가 실제 입항과 승선 개방을 기록한 뒤 새로고침해 주세요.
    </p>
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
                <button v-if="vehicleCheck" type="button" class="admin-action"
                  :disabled="vehicle.status !== 'RESERVED' || busyVehicleId != null || loadingVehicles"
                  @click="updateVehicle(vehicle, 'check-in')">접수 확인</button>
                <button v-if="!vehicleCheck" type="button" class="admin-action" :disabled="!boardingAvailable || vehicle.status !== 'CHECKED_IN' || busyVehicleId != null || loadingVehicles || loadingStops"
                  @click="updateVehicle(vehicle, 'load')">{{ busyVehicleId === vehicle.reservationVehicleId ? '처리 중' : '탑승 처리' }}</button>
                <button v-if="!vehicleCheck" type="button" class="admin-outline" :disabled="!boardingAvailable || vehicle.status !== 'CHECKED_IN' || busyVehicleId != null || loadingVehicles || loadingStops"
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

<style scoped src="../../styles/pages/admin/field-boarding-panel.css"></style>
