<script setup>
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { VIcon } from 'vuetify/components'
import AdminLayout from './AdminLayout.vue'
import VesselCapacity from './VesselCapacity.vue'

const VesselDeckPreview = defineAsyncComponent(() => import('./VesselDeckPreview.vue'))
const route = useRoute()
const menu = [
  { id: 'dashboard', label: '대시보드', icon: 'mdi-view-dashboard-outline' },
  { id: 'schedule', label: '운항 일정', icon: 'mdi-calendar-blank-outline' },
  { id: 'loading', label: '적재 현황', icon: 'mdi-car-outline' },
  { id: 'boarding', label: '탑승 현황', icon: 'mdi-account-group-outline' },
]
const notifications = ['인천 → 자월 운항의 탑승이 진행 중이에요.', '적재 대기 차량을 확인해 주세요.']
const trips = [
  { id: 'v1', time: '08:00', route: '인천 → 자월', ship: '램프웨이 1호', status: '운항 완료', passengers: 91, passengerCapacity: 180, loaded: 20, waiting: 0, vehicleCapacity: 32 },
  { id: 'v2', time: '10:30', route: '인천 → 자월', ship: '램프웨이 1호', status: '탑승 중', passengers: 72, passengerCapacity: 180, loaded: 18, waiting: 6, vehicleCapacity: 32 },
  { id: 'v3', time: '13:30', route: '자월 → 인천', ship: '램프웨이 1호', status: '출항 예정', passengers: 0, passengerCapacity: 180, loaded: 0, waiting: 2, vehicleCapacity: 32 },
  { id: 'v4', time: '16:30', route: '인천 → 대이작', ship: '램프웨이 1호', status: '출항 예정', passengers: 0, passengerCapacity: 180, loaded: 0, waiting: 0, vehicleCapacity: 32 },
]
const vehicles = [
  { id: 'RW-20261214-0001', trip: 'v2', type: '승용차', plate: '12가 ****', status: '적재 완료', time: '10:04' },
  { id: 'RW-20261214-0002', trip: 'v2', type: 'SUV', plate: '34나 ****', status: '적재 완료', time: '10:06' },
  { id: 'RW-20261214-0003', trip: 'v2', type: '승합차', plate: '56다 ****', status: '적재 완료', time: '10:08' },
  { id: 'RW-20261214-0004', trip: 'v2', type: '화물차', plate: '78라 ****', status: '적재 완료', time: '10:09' },
  { id: 'RW-20261214-0007', trip: 'v2', type: '승용차', plate: '23사 ****', status: '적재 대기', time: '—' },
  { id: 'RW-20261214-0008', trip: 'v2', type: 'SUV', plate: '18가 ****', status: '적재 대기', time: '—' },
  { id: 'RW-20261214-0011', trip: 'v3', type: '승용차', plate: '28가 ****', status: '적재 대기', time: '—' },
  { id: 'RW-20261214-0012', trip: 'v3', type: 'SUV', plate: '42나 ****', status: '적재 대기', time: '—' },
]
const passengers = [
  { id: 'RW-20261214-0001', trip: 'v2', name: '김*현', count: 2, status: '탑승 완료', time: '10:02' },
  { id: 'RW-20261214-0002', trip: 'v2', name: '이*진', count: 4, status: '탑승 완료', time: '10:05' },
  { id: 'RW-20261214-0007', trip: 'v2', name: '박*수', count: 2, status: '탑승 대기', time: '—' },
  { id: 'RW-20261214-0008', trip: 'v2', name: '최*영', count: 3, status: '탑승 대기', time: '—' },
  { id: 'RW-20261214-0011', trip: 'v3', name: '정*민', count: 2, status: '탑승 대기', time: '—' },
]
const activity = [
  { time: '10:08', text: '10:30 인천 → 자월 · 차량 적재 확인' },
  { time: '10:02', text: '10:30 인천 → 자월 · 여객 탑승 시작' },
  { time: '08:47', text: '08:00 인천 → 자월 · 운항 완료' },
]
const active = computed(() => menu.find(item => item.id === route.query.section) ?? menu[0])
const isDashboard = computed(() => active.value.id === 'dashboard')
const isLoadingPage = computed(() => active.value.id === 'loading')
const isSchedule = computed(() => active.value.id === 'schedule')
const nextTrip = trips.find(trip => trip.status === '탑승 중') ?? trips[0]
const tripId = ref(nextTrip.id)
const trip = computed(() => trips.find(item => item.id === tripId.value) ?? nextTrip)
const keyword = ref('')
const filter = ref('')
const selectedId = ref('')
const feedback = ref('')
const tripVehicles = computed(() => vehicles.filter(vehicle => vehicle.trip === trip.value.id))
const statusOptions = computed(() => isLoadingPage.value
  ? ['적재 대기', '적재 완료']
  : ['탑승 대기', '탑승 완료'])
const rows = computed(() => {
  const list = isLoadingPage.value ? tripVehicles.value : passengers.filter(row => row.trip === trip.value.id)
  const term = keyword.value.trim().toLowerCase()
  return list.filter(row => (!filter.value || row.status === filter.value)
    && [row.id, row.plate, row.name, row.type].some(value => value?.toLowerCase().includes(term)))
})
const selected = computed(() => rows.value.find(row => row.id === selectedId.value) ?? rows.value[0])
const metrics = [
  { label: '오늘 운항', value: trips.length + '편', section: 'schedule', icon: 'mdi-ferry', tone: 'blue' },
  { label: '다음 출항', value: nextTrip.time, section: 'schedule', icon: 'mdi-clock-outline', tone: 'blue' },
  { label: '탑승 여객', value: nextTrip.passengers + '명', section: 'boarding', icon: 'mdi-account-group-outline', tone: 'purple' },
  { label: '적재 차량', value: nextTrip.loaded + '대', section: 'loading', icon: 'mdi-car-outline', tone: 'green' },
]
const scheduleLinks = [
  { label: '적재', section: 'loading' },
  { label: '탑승', section: 'boarding' },
]

watch([() => active.value.id, () => route.query.trip], ([, id]) => {
  tripId.value = trips.find(item => item.id === id)?.id ?? nextTrip.id
  keyword.value = ''
  filter.value = ''
  selectedId.value = ''
  feedback.value = ''
}, { immediate: true })
watch([tripId, () => selected.value?.id], () => { feedback.value = '' })

function destination(section, id) {
  return {
    name: 'vessel-admin',
    query: section === 'dashboard' ? {} : { section, ...(id ? { trip: id } : {}) },
  }
}

function tone(status) {
  if (status.endsWith('완료')) return 'green'
  if (status.endsWith('대기')) return 'amber'
  return 'blue'
}
</script>

<template>
  <AdminLayout
    role="선박 관리자"
    :title="isDashboard ? '선박 관리자 대시보드' : active.label"
    :menu="menu"
    :active="active.id"
    :notifications="notifications"
    :destination="destination"
  >
    <div v-if="isDashboard" class="admin-metrics">
      <RouterLink v-for="metric in metrics" :key="metric.label" class="admin-panel admin-metric" :to="destination(metric.section, nextTrip.id)">
        <span class="admin-metric-icon" :class="metric.tone"><VIcon :icon="metric.icon" size="28" aria-hidden="true" /></span>
        <span>{{ metric.label }}<strong>{{ metric.value }}</strong></span>
      </RouterLink>
    </div>

    <div v-if="isDashboard || isSchedule" :class="{ 'admin-primary': isDashboard }">
      <section class="admin-panel">
        <div class="admin-panel-heading">
          <h2>배정 운항</h2>
          <RouterLink v-if="isDashboard" :to="destination('schedule')">운항 일정 보기</RouterLink>
        </div>
        <div class="admin-table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">출항 시각</th>
                <th scope="col">항로</th>
                <th scope="col">선박</th>
                <th scope="col">운항 상태</th>
                <th v-if="isSchedule" scope="col">운항 현황</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in trips" :key="item.id">
                <td>{{ item.time }}</td>
                <td>{{ item.route }}</td>
                <td>{{ item.ship }}</td>
                <td><span class="admin-pill" :class="tone(item.status)">{{ item.status }}</span></td>
                <td v-if="isSchedule">
                  <div class="admin-row-actions">
                    <RouterLink v-for="link in scheduleLinks" :key="link.section" class="admin-row-button" :to="destination(link.section, item.id)">
                      {{ link.label }} 보기
                    </RouterLink>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
      <section v-if="isDashboard" class="admin-panel">
        <h2>다음 운항</h2>
        <p class="admin-detail-highlight">{{ nextTrip.route }} · {{ nextTrip.time }}</p>
        <p>{{ nextTrip.ship }}</p>
        <VesselCapacity label="여객" :count="nextTrip.passengers" :capacity="nextTrip.passengerCapacity" unit="명" />
        <VesselCapacity label="차량" :count="nextTrip.loaded" :capacity="nextTrip.vehicleCapacity" unit="대" />
      </section>
    </div>

    <section v-if="isDashboard" class="admin-panel">
      <h2>최근 운항 현황</h2>
      <ul class="admin-list">
        <li v-for="item in activity" :key="item.time" class="admin-list-row">
          <span>{{ item.text }}</span>
          <time>{{ item.time }}</time>
        </li>
      </ul>
    </section>

    <template v-if="!isDashboard && !isSchedule">
      <div class="admin-panel admin-filters">
        <label>
          운항
          <select v-model="tripId">
            <option v-for="item in trips" :key="item.id" :value="item.id">{{ item.route }} · {{ item.time }}</option>
          </select>
        </label>
        <label class="admin-search">
          검색
          <input v-model="keyword" type="search" :placeholder="isLoadingPage ? '예약번호, 차량번호, 차종' : '예약번호 또는 예약자명'" />
        </label>
        <label>
          상태
          <select v-model="filter">
            <option value="">전체</option>
            <option v-for="status in statusOptions" :key="status">{{ status }}</option>
          </select>
        </label>
      </div>

      <section class="admin-panel">
        <h2>{{ trip.route }} · {{ trip.time }}</h2>
        <VesselCapacity v-if="isLoadingPage" label="적재 차량" :count="trip.loaded" :capacity="trip.vehicleCapacity" unit="대" />
        <VesselCapacity v-else label="탑승 여객" :count="trip.passengers" :capacity="trip.passengerCapacity" unit="명" />
        <p v-if="isLoadingPage" class="vessel-waiting">적재 대기 {{ trip.waiting }}대</p>
      </section>

      <div class="admin-section-grid admin-with-detail">
        <section class="admin-panel">
          <h2>{{ isLoadingPage ? '차량 적재 명단' : '여객 탑승 명단' }} <small>예시 {{ rows.length }}건</small></h2>
          <div class="admin-table-scroll">
            <table>
              <thead>
                <tr>
                  <th scope="col">예약번호</th>
                  <th scope="col">{{ isLoadingPage ? '차종' : '예약자' }}</th>
                  <th scope="col">{{ isLoadingPage ? '차량번호' : '인원' }}</th>
                  <th scope="col">{{ isLoadingPage ? '선적 상태' : '탑승 상태' }}</th>
                  <th scope="col">확인 시각</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in rows" :key="row.id" :class="{ 'admin-selected': selected?.id === row.id }">
                  <td>
                    <button class="admin-row-button" type="button" :aria-pressed="selected?.id === row.id" @click="selectedId = row.id">
                      {{ row.id }}
                    </button>
                  </td>
                  <td>{{ isLoadingPage ? row.type : row.name }}</td>
                  <td>{{ isLoadingPage ? row.plate : row.count + '명' }}</td>
                  <td><span class="admin-pill" :class="tone(row.status)">{{ row.status }}</span></td>
                  <td>{{ row.time }}</td>
                </tr>
                <tr v-if="!rows.length"><td colspan="5">조건에 맞는 예시 내역이 없어요.</td></tr>
              </tbody>
            </table>
          </div>
        </section>
        <section v-if="selected" class="admin-panel admin-detail">
          <h2>{{ isLoadingPage ? '선택 차량 상세' : '선택 예약 상세' }}</h2>
          <p class="admin-detail-highlight">{{ selected.id }}</p>
          <dl class="admin-detail-fields">
            <div><dt>운항</dt><dd>{{ trip.route }} · {{ trip.time }}</dd></div>
            <div v-if="isLoadingPage"><dt>차량</dt><dd>{{ selected.type }} · {{ selected.plate }}</dd></div>
            <div v-else><dt>여객</dt><dd>{{ selected.name }} · {{ selected.count }}명</dd></div>
            <div><dt>상태</dt><dd>{{ selected.status }}</dd></div>
            <div><dt>확인 시각</dt><dd>{{ selected.time }}</dd></div>
          </dl>
          <button
            v-if="isLoadingPage && selected.status === '적재 대기' && trip.status === '탑승 중'"
            class="admin-action"
            type="button"
            @click="feedback = '적재 확인은 서버 연동 준비 중이에요.'"
          >
            적재 확인
          </button>
          <p v-if="feedback" class="admin-feedback" role="status">{{ feedback }}</p>
        </section>
      </div>

      <VesselDeckPreview v-if="isLoadingPage" :vehicles="tripVehicles" :selected-id="selected?.id" />
    </template>
  </AdminLayout>
</template>

<style scoped>
.vessel-waiting { margin-top: 8px; font-size: 14px; }
</style>
