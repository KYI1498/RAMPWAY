<script setup>
// 1. 화면 · FieldBoardingPanel
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import DemoHistoryReset from './DemoHistoryReset.vue'
import { preferredBoardingStop, canRequestBoarding } from './boardingSelection.js'
import { koreaDate, koreaTime } from './operationDateTime.js'
import { fieldDecisionFor, canMarkNoShow } from './fieldBoardingDecision.js'
import {
  checkInFieldVehicle,
  getFieldBoardingStops,
  getFieldOperationContext,
  getFieldBoardingVehicles,
} from '../../services/fieldBoarding'

const props = defineProps({
  preferredStop: [String, Number],
  boardingAlerts: { type: Array, default: () => [] }, decisionBusy: Boolean,
  activeCall: { type: Object, default: null },
})
const emit = defineEmits(['decide-alert'])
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
const sharedContext = ref(null)
const assignmentRequired = ref(false)
const requiredPortName = ref('')
const contextError = ref('')
let lastContextKey = ''
let stopRequest = 0
let vehicleRequest = 0
const size = 10

function departureLabel(value) {
  return koreaTime(value)
}
// 항차 출발시간과 기항지별 출항시간을 구분한다.
const departureOptions = computed(() => [...new Set(stops.value.map(item => departureLabel(item.voyageDepartureAt)).filter(Boolean))].sort())
const voyageOptions = computed(() => {
  const unique = new Map()
  for (const stop of stops.value) {
    if (departure.value && departureLabel(stop.voyageDepartureAt) !== departure.value) continue
    unique.set(String(stop.voyageId), stop)
  }
  return [...unique.values()].map(stop => ({
    value: String(stop.voyageId), label: stop.vesselName || '선박 이름 없음',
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
const vehicleTypeLabels = {
  PASSENGER_CAR: '승용차', SUV: 'SUV', VAN: '승합차', TRUCK: '트럭',
  BUS: '버스', MOTORCYCLE: '이륜차', OTHER: '기타',
}
function vehicleTypeLabel(vehicle) {
  return vehicleTypeLabels[vehicle.vehicleType] ?? vehicle.vehicleType ?? '차종 미확인'
}
function vehicleModelDetail(vehicle) {
  const name = vehicle.vehicleModelName?.trim() ?? ''
  const trim = vehicle.vehicleTrimName?.trim() ?? ''
  return [name, trim && !name.includes(trim) ? trim : ''].filter(Boolean).join(' · ')
}
const decisionFor = vehicle => boardingAvailable.value
  ? fieldDecisionFor(vehicle, stopId.value, props.boardingAlerts) : null
const decisionLocked = computed(() => props.decisionBusy || busyVehicleId.value != null
  || loadingVehicles.value || loadingStops.value)

function decideVehicle(vehicle, noShow) {
  const alert = decisionFor(vehicle)
  if (!alert || decisionLocked.value || (noShow && !canMarkNoShow(alert))) return
  emit('decide-alert', noShow, alert)
}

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
    const preferred = (sharedContext.value?.operationDate === requestedDate
      ? stops.value.find(item => String(item.voyageStopId) === String(sharedContext.value.stopId)) : null)
      ?? (props.activeCall
      ? stops.value.find(item => String(item.voyageStopId) === String(props.activeCall.stopId)) : null)
      ?? stops.value.find(item => String(item.voyageStopId) === String(stopId.value))
      ?? stops.value.find(item => props.preferredStop != null && String(item.voyageStopId) === String(props.preferredStop))
    const sameVoyage = stops.value.filter(item => String(item.voyageId) === String(voyageId.value))
    const next = preferred ?? preferredBoardingStop(sameVoyage.length ? sameVoyage : stops.value)
    const previousStop = stopId.value
    departure.value = next ? departureLabel(next.voyageDepartureAt) : ''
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
async function loadVehicles(targetPage = 0, background = false) {
  const ticket = ++vehicleRequest
  const requestedVoyage = voyageId.value
  const requestedStop = stopId.value
  const requestedDate = date.value
  if (!background) {
    vehicles.value = []
    total.value = 0
    totalPages.value = 0
  }
  if (!voyageId.value || !stopId.value) {
    loadingVehicles.value = false
    return
  }
  if (!background) {
    loadingVehicles.value = true
    error.value = ''
  }
  try {
    const result = await getFieldBoardingVehicles(requestedVoyage, requestedStop, targetPage, size)
    if (ticket !== vehicleRequest || requestedVoyage !== voyageId.value
      || requestedStop !== stopId.value || requestedDate !== date.value) return
    vehicles.value = result.content ?? []
    page.value = result.page ?? targetPage
    totalPages.value = result.totalPages ?? 0
    total.value = result.totalElements ?? 0
  } catch (failure) {
    if (ticket === vehicleRequest && !background) error.value = requestError(failure, '승선 차량 현황을 불러오지 못했습니다.')
  } finally {
    if (ticket === vehicleRequest) loadingVehicles.value = false
  }
}

function requestKey() {
  return globalThis.crypto?.randomUUID?.() ?? `field-${Date.now()}-${Math.random().toString(16).slice(2)}`
}

// 4. 차량 갱신
async function updateVehicle(vehicle, action) {
  // 접수 확인은 현장 승선 판단과 별도로 처리한다.
  if (action !== 'check-in') return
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

// 선박에서 새 호출을 시작하면 담당 현장 화면도 해당 날짜·항차·기항지로 이동한다.
watch(() => [props.activeCall?.stopId, props.activeCall?.operationDate],
  ([stop, operationDate], previous) => {
    if (sharedContext.value) return
    if (!stop || (previous && stop === previous[0])) return
    if (operationDate && date.value !== operationDate) {
      date.value = operationDate
      return
    }
    const target = stops.value.find(item => String(item.voyageStopId) === String(stop))
    if (!target) return
    departure.value = departureLabel(target.voyageDepartureAt)
    voyageId.value = String(target.voyageId)
    stopId.value = String(target.voyageStopId)
  }, { immediate: true })

void loadStops()

// 다른 관리자 화면에서 저장한 차량 상태를 현재 선택과 페이지를 유지하며 갱신한다.
let refreshTimer
let refreshing = false
async function refreshVisibleVehicles() {
  if (document.hidden || refreshing || loadingStops.value || loadingVehicles.value || busyVehicleId.value != null) return
  refreshing = true
  try {
    let selection
    try {
      selection = await getFieldOperationContext()
      contextError.value = ''
    } catch {
      contextError.value = '선박 조회 조건을 동기화하지 못했습니다. 백엔드 재시작 및 현장 관리자 로그인을 확인해 주세요.'
      return
    }
    assignmentRequired.value = selection?.assignmentRequired === true
    requiredPortName.value = selection?.requiredPortName ?? ''
    if (assignmentRequired.value) {
      sharedContext.value = null
      lastContextKey = ''
    }
    const context = selection?.context
    const key = context ? [context.stopId, context.selectedAt].join(':') : ''
    if (key && key !== lastContextKey) {
      lastContextKey = key
      sharedContext.value = context
      if (date.value !== context.operationDate) {
        date.value = context.operationDate
        return
      }
      const target = stops.value.find(item => String(item.voyageStopId) === String(context.stopId))
      if (target) {
        departure.value = departureLabel(target.voyageDepartureAt)
        voyageId.value = String(target.voyageId)
        stopId.value = String(target.voyageStopId)
      } else {
        await loadStops()
      }
    }
    if (voyageId.value && stopId.value) await loadVehicles(page.value, true)
  }
  finally { refreshing = false }
}
onMounted(() => {
  void refreshVisibleVehicles()
  refreshTimer = window.setInterval(refreshVisibleVehicles, 3000)
})
onBeforeUnmount(() => { window.clearInterval(refreshTimer); ++vehicleRequest; ++stopRequest })
</script>

<template>
  <section class="admin-panel field-boarding-panel">
    <div class="admin-panel-heading">
      <div>
        <h2>접수·탑승 차량 현황</h2>
        <p>차량 접수부터 탑승·미탑승 확인까지 한곳에서 처리합니다.</p>
      </div>
      <button type="button" class="admin-outline" :disabled="loadingStops || loadingVehicles || !date" @click="loadStops()">
        {{ loadingVehicles ? '조회 중' : '상태 새로고침' }}
      </button>
    </div>

    <DemoHistoryReset v-if="voyageId && stopId" :voyage-id="Number(voyageId)"
      :stop-id="Number(stopId)" kind="BOARDING" @reset="loadVehicles(0)" />

    <section v-if="boardingAlerts.length" class="field-call-alerts" aria-label="승선 현장 확인">
      <article v-for="alert in boardingAlerts" :key="alert.stopId + ':' + alert.current.vehicleId"
        class="field-call-alert" role="status">
        <div>
          <strong>승선 현장 확인 · {{ alert.current.plateNumber }}</strong>
          <p>기항지 {{ alert.stopId }} · 승선 순서 {{ alert.current.loadingOrder }}번</p>
          <p>{{ alert.current.phase === 'ENTERED' ? '번호판 진입 확인' : '3회 안내 완료 · 탑승 여부를 확인해 주세요.' }}</p>
        </div>
        <div class="field-boarding-actions">
          <button type="button" class="admin-action" :disabled="decisionBusy" @click="emit('decide-alert', false, alert)">탑승</button>
          <button type="button" class="admin-outline" :disabled="decisionBusy || !canMarkNoShow(alert)"
            @click="emit('decide-alert', true, alert)">미탑승</button>
        </div>
      </article>
    </section>

    <p v-if="assignmentRequired" class="field-boarding-message is-error" role="status">
      선박 관리자가 {{ requiredPortName || '새 기항지' }}를 선택했습니다. 이 계정에 해당 기항지가 배정되지 않아 차량을 조회할 수 없습니다. 시스템 관리자에게 기항지 배정을 요청해 주세요.
    </p>
    <p v-if="contextError" class="field-boarding-message is-error" role="alert">{{ contextError }}</p>
    <template v-if="!assignmentRequired">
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

    <p v-if="sharedContext && String(sharedContext.stopId) === String(stopId)" class="field-boarding-message" role="status">
      선박 배치 관제와 같은 운항을 표시합니다. 차량 상태는 자동 갱신됩니다.
    </p>

    <p v-if="error" class="field-boarding-message is-error" role="alert">{{ error }}</p>
    <p v-if="selectedStop && !boardingAvailable" class="field-boarding-message" role="status">
      선택한 기항지는 현재 승선 운영 상태가 아닙니다. 선박 관리자가 실제 입항과 승선 개방을 기록한 뒤 새로고침해 주세요.
    </p>
    <p v-if="notice" class="field-boarding-message" role="status">{{ notice }}</p>
    <p class="field-boarding-count">전체 {{ total }}대</p>
    <div class="admin-table-scroll field-boarding-table-scroll">
      <table>
        <thead><tr><th scope="col">차량번호</th><th scope="col">예약번호</th><th scope="col">차종</th><th scope="col">승선 순서</th><th scope="col">상태</th><th scope="col">수동 처리</th></tr></thead>
        <tbody>
          <tr v-for="vehicle in visibleVehicles" :key="vehicle.reservationVehicleId"
            :class="{ 'field-decision-target': decisionFor(vehicle) }">
            <td>{{ vehicle.plateNumber || '번호 미확인' }}</td>
            <td>{{ vehicle.reservationNumber }}</td>
            <td>
              {{ vehicleTypeLabel(vehicle) }}
              <small v-if="vehicleModelDetail(vehicle)" class="field-vehicle-model">{{ vehicleModelDetail(vehicle) }}</small>
            </td>
            <td>{{ vehicle.loadingOrder ?? '미정' }}</td>
            <td>
              {{ ({ RESERVED: '접수 대기', CHECKED_IN: '승선 대기', LOADED: '승선 완료', NO_SHOW: '미탑승', UNLOADED: '하선 완료' })[vehicle.status] ?? vehicle.status }}
              <strong v-if="decisionFor(vehicle)" class="field-decision-badge">현장 확인 대상</strong>
            </td>
            <td>
              <div class="field-boarding-actions">
                <button v-if="vehicle.status === 'RESERVED'" type="button" class="admin-action"
                  :disabled="vehicle.status !== 'RESERVED' || busyVehicleId != null || loadingVehicles"
                  @click="updateVehicle(vehicle, 'check-in')">접수 확인</button>
                <button v-if="vehicle.status === 'CHECKED_IN'" type="button" class="admin-action"
                  :disabled="!decisionFor(vehicle) || decisionLocked" @click="decideVehicle(vehicle, false)">탑승 처리</button>
                <button v-if="vehicle.status === 'CHECKED_IN'" type="button" class="admin-outline"
                  :disabled="!canMarkNoShow(decisionFor(vehicle)) || decisionLocked"
                  @click="decideVehicle(vehicle, true)">미탑승 처리</button>
              </div>
            </td>
          </tr>
          <tr v-if="!visibleVehicles.length"><td colspan="6">{{ loadingVehicles ? '차량 현황을 불러오는 중입니다.' : '조건에 맞는 승선 차량이 없습니다.' }}</td></tr>
        </tbody>
      </table>
    </div>
    <PaginationBar v-if="totalPages > 1 && !loadingVehicles" :page="page" :total-pages="totalPages"
      :first="page === 0" :last="page + 1 >= totalPages" @change-page="loadVehicles" />
    </template>
  </section>
</template>

<style scoped src="../../styles/pages/admin/field-boarding-panel.css"></style>
