<script setup>
import UiDropdown from '../../components/ui/UiDropdown.vue'
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import { computed, nextTick, ref, watch, onBeforeUnmount } from 'vue'
import { decideBoarding, listBoardingAlerts } from '../../services/boardingCalls'
import { createBoardingPoller } from './boardingPoller.js'
import { presentBoardingAlerts } from './notificationPresentation.js'

import { useRoute } from 'vue-router'
import { VIcon } from 'vuetify/components'
import AdminLayout from './AdminLayout.vue'
import AdminLiveDashboard from './AdminLiveDashboard.vue'
import FieldBoardingPanel from './FieldBoardingPanel.vue'

import CameraDetectionPreview from './CameraDetectionPreview.vue'

const route = useRoute()
const menu = [
  { id: 'dashboard', label: '대시보드', icon: 'mdi-view-dashboard-outline' },
  { id: 'boarding', label: '접수·탑승 관리', icon: 'mdi-clipboard-check-outline' },
  { id: 'vehicles', label: '차량 확인', icon: 'mdi-car-outline' },
  { id: 'camera', label: '예약 차량 탐지', icon: 'mdi-cctv' },
  { id: 'operations', label: '현장 운영 현황', icon: 'mdi-chart-box-outline' },
]

const notifications = ref([])
const notificationError = ref('')
const rawAlerts = ref([])
const dismissedAlerts = ref(new Set())
const alertDialog = ref(null)
const decisionBusy = ref(false)
const decisionMessage = ref('')
const alertKey = alert => [alert.stopId, alert.current.vehicleId, alert.current.calledAt].join(':')
const nextAlert = computed(() => rawAlerts.value.find(alert => !dismissedAlerts.value.has(alertKey(alert))) ?? null)
watch(nextAlert, async alert => {
  await nextTick()
  if (alert && !alertDialog.value?.open) alertDialog.value?.showModal()
  else if (!alert && alertDialog.value?.open) alertDialog.value.close()
})
function dismissAlert() {
  if (nextAlert.value) dismissedAlerts.value = new Set([...dismissedAlerts.value, alertKey(nextAlert.value)])
}
async function decideAlert(noShow) {
  const alert = nextAlert.value
  if (!alert || decisionBusy.value) return
  decisionBusy.value = true
  decisionMessage.value = ''
  try {
    const result = await decideBoarding(alert.stopId, alert.current.vehicleId, noShow)
    dismissedAlerts.value = new Set([...dismissedAlerts.value, alertKey(alert)])
    decisionMessage.value = result.status === 'REPLAN_FAILED'
      ? '미탑승 처리 완료 · 재배치 실패. 선박 관리자에게 배치 화면 확인을 요청해 주세요.'
      : noShow ? '미탑승 처리 및 재배치안 생성 완료' : '탑승 확인 완료'
    notificationPoller.start()
  } catch (error) {
    decisionMessage.value = error.response?.data?.detail ?? '현장 확인을 처리하지 못했습니다.'
  } finally {
    decisionBusy.value = false
  }
}
const notificationPoller = createBoardingPoller({
  request: listBoardingAlerts, interval: 2000,
  onData(data) {
    rawAlerts.value = Array.isArray(data) ? data : []
    notifications.value = presentBoardingAlerts(data)
    notificationError.value = ''
  },
  onError() { rawAlerts.value = []; notifications.value = []; notificationError.value = '승선 알림을 불러오지 못했습니다.' },
  onDenied() { rawAlerts.value = []; notifications.value = []; notificationError.value = '승선 알림을 조회할 권한이 없습니다.' },
})
notificationPoller.start()
onBeforeUnmount(() => notificationPoller.stop())

const trips = [
  { id: 'jawol', time: '09:00', route: '인천 → 자월', checkIn: 28, boarded: 28, status: '탑승 완료' },
  { id: 'seungbong', time: '11:30', route: '인천 → 승봉', checkIn: 24, boarded: 20, status: '탑승 진행 중' },
  { id: 'daeijak', time: '14:30', route: '인천 → 대이작', checkIn: 0, boarded: 0, status: '탑승 전' },
]
const records = [
  { id: 'RW-20261214-00428', trip: 'seungbong', name: '김*현', phone: '010-****-7321', people: 2, vehicle: '12가****', checkIn: '접수 대기', boarding: '탑승 대기', vehicleStatus: '확인 대기', identity: '확인 대기' },
  { id: 'RW-20261214-00427', trip: 'seungbong', name: '이*진', phone: '010-****-1845', people: 4, vehicle: '34나****', checkIn: '접수 완료', boarding: '탑승 대기', vehicleStatus: '확인 완료', identity: '확인 완료' },
  { id: 'RW-20261214-00426', trip: 'jawol', name: '박*수', phone: '010-****-9076', people: 2, vehicle: '', checkIn: '접수 완료', boarding: '탑승 완료', vehicleStatus: '해당 없음', identity: '확인 완료' },
  { id: 'RW-20261214-00425', trip: 'jawol', name: '최*영', phone: '010-****-3379', people: 3, vehicle: '78라****', checkIn: '접수 완료', boarding: '탑승 완료', vehicleStatus: '확인 완료', identity: '확인 완료' },
  { id: 'RW-20261214-00424', trip: 'daeijak', name: '정*민', phone: '010-****-6620', people: 1, vehicle: '90마****', checkIn: '접수 대기', boarding: '탑승 대기', vehicleStatus: '확인 대기', identity: '확인 대기' },
]
const metrics = [
  { label: '오늘 출항', value: '8편', section: 'operations', icon: 'mdi-ferry', tone: 'blue' },
  { label: '접수 대기', value: '18건', section: 'boarding', filter: 'check-in', icon: 'mdi-clipboard-text-outline', tone: 'amber' },
  { label: '차량 확인 대기', value: '6대', section: 'vehicles', filter: 'vehicle', icon: 'mdi-car-outline', tone: 'purple' },
  { label: '탑승 완료', value: '72명', section: 'boarding', filter: 'boarded', icon: 'mdi-account-group-outline', tone: 'green' },
]
const pendingItems = [
  { label: '본인 확인', value: '10건', section: 'boarding', filter: 'identity' },
  { label: '차량 확인', value: '6대', section: 'vehicles', filter: 'vehicle' },
  { label: '미탑승 확인', value: '2건', section: 'boarding', filter: 'not-boarded' },
]
const boardingTabs = [
  { label: '전체', value: '' },
  { label: '접수 대기', value: 'check-in' },
  { label: '본인 확인 대기', value: 'identity' },
  { label: '탑승 대기', value: 'not-boarded' },
  { label: '탑승 완료', value: 'boarded' },
]
const vehicleTabs = [
  { label: '전체', value: '' },
  { label: '확인 대기', value: 'vehicle' },
  { label: '확인 완료', value: 'vehicle-confirmed' },
]
const filters = {
  'check-in': row => row.checkIn === '접수 대기',
  identity: row => row.identity === '확인 대기',
  'not-boarded': row => row.boarding === '탑승 대기',
  boarded: row => row.boarding === '탑승 완료',
  vehicle: row => row.vehicleStatus === '확인 대기',
  'vehicle-confirmed': row => row.vehicleStatus === '확인 완료',
}

const active = computed(() => menu.find(item => item.id === route.query.section) ?? menu[0])
const tripId = ref('')
const keyword = ref('')
const appliedKeyword = ref('')
const selectedId = ref('')
const feedback = ref('')
const isDashboard = computed(() => active.value.id === 'dashboard')
const isOperations = computed(() => active.value.id === 'operations')
const isVehicle = computed(() => active.value.id === 'vehicles')
const isCamera = computed(() => active.value.id === 'camera')
const tabs = computed(() => isVehicle.value ? vehicleTabs : boardingTabs)
const filter = computed(() => tabs.value.find(tab => tab.value === route.query.filter)?.value ?? '')
const tripById = Object.fromEntries(trips.map(trip => [trip.id, trip]))
const rows = computed(() => {
  const term = appliedKeyword.value.trim().toLowerCase()
  const filterRow = filters[filter.value]

  return records.filter(row => {
    if (isVehicle.value && !row.vehicle) return false
    if (tripId.value && row.trip !== tripId.value) return false
    if (filterRow && !filterRow(row)) return false
    return [row.id, row.name, row.vehicle].some(value => value.toLowerCase().includes(term))
  })
})
const selected = computed(() => rows.value.find(row => row.id === selectedId.value) ?? rows.value[0])
const detail = computed(() => {
  if (!selected.value) return []

  const row = selected.value
  const trip = tripById[row.trip]
  return [
    ['예약번호', row.id], ['운항 정보', trip.route + ' ' + trip.time], ['예약자', row.name],
    ['연락처', row.phone], ['여객', row.people + '명'], ['차량번호', row.vehicle || '해당 없음'],
    ['본인 확인', row.identity], ['차량 확인', row.vehicleStatus], ['접수 상태', row.checkIn], ['탑승 상태', row.boarding],
  ]
})

watch(() => active.value.id, () => {
  keyword.value = ''
  appliedKeyword.value = keyword.value
  selectedId.value = ''
})

watch([() => active.value.id, () => route.query.trip], () => {
  tripId.value = typeof route.query.trip === 'string' && tripById[route.query.trip] ? route.query.trip : ''
}, { immediate: true })

watch([() => route.query.trip, filter, () => selected.value?.id], () => { feedback.value = '' })

function destination(section, filter = '', trip = '') {
  return {
    name: 'field-admin',
    query: section === 'dashboard' ? {} : { section, ...(filter ? { filter } : {}), ...(trip ? { trip } : {}) },
  }
}

function tone(status) {
  if (status.endsWith('완료')) return 'green'
  if (status.endsWith('대기')) return 'amber'
  return 'blue'
}

function pending(label) {
  feedback.value = label + ' 기능은 서버 연동 준비 중이에요.'
}
</script>

<template>
  <AdminLayout
    role="현장 관리자"
    :title="isDashboard ? '현장 관리자 대시보드' : active.label"
    :menu="menu"
    :active="active.id"
    :notifications="notifications"
    :notification-error="notificationError"
    notification-source="승선 확인 대상"

    :destination="destination"
  >
    <dialog ref="alertDialog" class="admin-panel field-decision-dialog" @cancel.prevent="dismissAlert">
      <template v-if="nextAlert">
        <h2>승선 현장 확인</h2>
        <p>{{ nextAlert.current.plateNumber }} · 기항지 {{ nextAlert.stopId }}</p>
        <p>번호판 진입 또는 3회 안내 후 현장 확인이 필요합니다.</p>
        <div class="admin-row-actions">
          <button type="button" class="admin-action" :disabled="decisionBusy" @click="decideAlert(false)">탑승</button>
          <button type="button" class="admin-outline" :disabled="decisionBusy || !['REMINDER_2', 'NO_SHOW_ALERTED'].includes(nextAlert.current.phase)"
            @click="decideAlert(true)">미탑승</button>
          <button type="button" class="admin-outline" :disabled="decisionBusy" @click="dismissAlert">나중에</button>
        </div>
        <p v-if="decisionMessage" role="status">{{ decisionMessage }}</p>
      </template>
    </dialog>
    <p v-if="decisionMessage" class="admin-panel" role="status">{{ decisionMessage }}</p>
    <AdminLiveDashboard v-if="isDashboard" kind="field" :destination="destination" />
    <template v-else>
    <FieldBoardingPanel v-if="active.id === 'boarding'" :preferred-stop="route.query.stopId" />
    <template v-if="active.id !== 'boarding'">

    <div v-if="isDashboard" class="admin-metrics">
      <RouterLink
        v-for="metric in metrics"
        :key="metric.label"
        class="admin-panel admin-metric"
        :to="destination(metric.section, metric.filter)"
      >
        <span>{{ metric.label }}<strong>{{ metric.value }}</strong></span>
      </RouterLink>
    </div>

    <div v-if="isDashboard || isOperations" :class="isDashboard ? 'admin-primary' : 'admin-section-grid'">
      <section class="admin-panel">
        <div class="admin-panel-heading">
          <h2>오늘 출항</h2>
          <RouterLink v-if="isDashboard" :to="destination('operations')">운영 현황 보기</RouterLink>
        </div>
        <div class="admin-table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">출항 시각</th>
                <th scope="col">항로</th>
                <th scope="col">접수</th>
                <th scope="col">탑승</th>
                <th scope="col">상태</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="trip in trips" :key="trip.id">
                <td>{{ trip.time }}</td>
                <td><RouterLink class="admin-row-button" :to="destination('boarding', '', trip.id)">{{ trip.route }}</RouterLink></td>
                <td>{{ trip.checkIn }}건</td>
                <td>{{ trip.boarded }}명</td>
                <td><span class="admin-pill" :class="tone(trip.status)">{{ trip.status }}</span></td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
      <section v-if="isDashboard" class="admin-panel">
        <h2>현장 처리 대기</h2>
        <div class="admin-list">
          <RouterLink
            v-for="item in pendingItems"
            :key="item.label"
            class="admin-list-row"
            :to="destination(item.section, item.filter)"
          >
            <strong>{{ item.label }}</strong>
            <span>{{ item.value }} <VIcon icon="mdi-chevron-right" size="20" /></span>
          </RouterLink>
        </div>
      </section>
    </div>

    <section v-if="isDashboard || isOperations" class="admin-panel" :class="{ 'admin-fill-panel': isOperations }">
      <div class="admin-panel-heading">
        <h2>최근 접수 내역</h2>
        <RouterLink :to="destination('boarding')">전체 보기</RouterLink>
      </div>
      <div class="admin-table-scroll">
        <table>
          <thead>
            <tr>
              <th scope="col">예약번호</th>
              <th scope="col">예약자</th>
              <th scope="col">항로</th>
              <th scope="col">인원</th>
              <th scope="col">접수 상태</th>
              <th scope="col">탑승 상태</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in records.slice(0, 4)" :key="row.id">
              <td>{{ row.id }}</td>
              <td>{{ row.name }}</td>
              <td>{{ tripById[row.trip].route }}</td>
              <td>{{ row.people }}명</td>
              <td><span class="admin-pill" :class="tone(row.checkIn)">{{ row.checkIn }}</span></td>
              <td><span class="admin-pill" :class="tone(row.boarding)">{{ row.boarding }}</span></td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <CameraDetectionPreview v-else-if="isCamera" camera-label="현장 카메라" field />
    <template v-else>
      <div class="admin-panel admin-filters">
        <label>
          운항
          <UiDropdown v-model="tripId" :label="trips.find(item => item.id === tripId)?.route ?? '전체 운항'"
            :options="[{ value: '', label: '전체 운항' }, ...trips.map(item => ({ value: item.id, label: item.route + ' · ' + item.time }))]" />
        </label>
        <UiSearchBar v-model="keyword" class="admin-search" :placeholder="isVehicle ? '예약번호 또는 차량번호' : '예약번호 또는 예약자명'"
          @search="appliedKeyword = keyword" />
      </div>
      <nav class="admin-booking-tabs admin-section-tabs" aria-label="업무 상태">
        <RouterLink
          v-for="tab in tabs"
          :key="tab.label"
          :to="destination(active.id, tab.value, tripId)"
          :aria-current="filter === tab.value ? 'page' : undefined"
        >
          {{ tab.label }}
        </RouterLink>
      </nav>
      <div class="admin-section-grid admin-with-detail">
        <section class="admin-panel">
          <h2>{{ isVehicle ? '차량 목록' : '예약 목록' }} <small>{{ rows.length }}건</small></h2>
          <div class="admin-table-scroll">
            <table>
              <thead>
                <tr>
                  <th scope="col">예약번호</th>
                  <th scope="col">예약자</th>
                  <th scope="col">{{ isVehicle ? '차량번호' : '인원' }}</th>
                  <th scope="col">{{ isVehicle ? '차량 확인' : '접수 상태' }}</th>
                  <th v-if="!isVehicle" scope="col">탑승 상태</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in rows" :key="row.id" :class="{ 'admin-selected': selected?.id === row.id }">
                  <td>
                    <button type="button" class="admin-row-button" :aria-pressed="selected?.id === row.id" @click="selectedId = row.id">{{ row.id }}</button>
                  </td>
                  <td>{{ row.name }}</td>
                  <td>{{ isVehicle ? row.vehicle : row.people + '명' }}</td>
                  <td><span class="admin-pill" :class="tone(isVehicle ? row.vehicleStatus : row.checkIn)">{{ isVehicle ? row.vehicleStatus : row.checkIn }}</span></td>
                  <td v-if="!isVehicle"><span class="admin-pill" :class="tone(row.boarding)">{{ row.boarding }}</span></td>
                </tr>
                <tr v-if="!rows.length">
                  <td :colspan="isVehicle ? 4 : 5">조건에 맞는 항목이 없어요.</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
        <section v-if="selected" class="admin-panel admin-detail">
          <h2>{{ isVehicle ? '차량 상세' : '예약 확인' }}</h2>
          <dl class="admin-detail-fields">
            <div v-for="[label, value] in detail" :key="label">
              <dt>{{ label }}</dt>
              <dd>
                <span v-if="['본인 확인', '차량 확인', '접수 상태', '탑승 상태'].includes(label)"
                  class="admin-pill" :class="tone(value)">{{ value }}</span>
                <template v-else>{{ value }}</template>
              </dd>
            </div>
          </dl>
          <button v-if="isVehicle && selected.vehicleStatus === '확인 대기'" type="button" class="admin-action" @click="pending('차량 확인')">
            차량 확인
          </button>
          <template v-else-if="!isVehicle">
            <button v-if="selected.checkIn === '접수 대기'" type="button" class="admin-action" @click="pending('접수 확인')">접수 확인</button>
            <button v-else-if="selected.boarding === '탑승 대기'" type="button" class="admin-action" @click="pending('탑승 확인')">탑승 확인</button>
          </template>
          <p v-if="feedback" class="admin-feedback" role="status">{{ feedback }}</p>
        </section>
      </div>
    </template>
    </template>
    </template>

  </AdminLayout>
</template>

<style scoped src="../../styles/pages/admin/field-admin-view.css"></style>
