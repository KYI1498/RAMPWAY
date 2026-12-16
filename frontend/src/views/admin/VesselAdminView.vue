<script setup>
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { VIcon } from 'vuetify/components'
import AdminLayout from './AdminLayout.vue'
import CameraDetectionPreview from './CameraDetectionPreview.vue'
import { previewLoadZones, previewVehicles } from './vesselLoadingPreviewData.js'
import VesselCapacity from './VesselCapacity.vue'

const VesselDeckPreview = defineAsyncComponent(() => import('./VesselDeckPreview.vue'))
const route = useRoute()

const menu = [
  { id: 'dashboard', label: '선박 대시보드', icon: 'mdi-view-dashboard-outline' },
  { id: 'schedule', label: '운항 관리', icon: 'mdi-ferry' },
  { id: 'boarding', label: '승선 관리', icon: 'mdi-account-outline' },
  { id: 'loading', label: '차량 적재 관리', icon: 'mdi-car-outline' },
  { id: 'camera', label: '하선 관리', icon: 'mdi-cctv' },
]

const notifications = ['인천 → 소이작 운항의 탑승이 진행 중이에요.', '적재 대기 차량을 확인해 주세요.']

const trips = [
  { id: 'v2', time: '14:20', route: 'RW03 (인천 → 소이작)', ship: '대부고속페리호', approvalStatus: '승인 대기', status: '탑승 중', passengers: 72, passengerCapacity: 180, loaded: 24, waiting: 4, vehicleCapacity: 32 },
  { id: 'v1', time: '08:00', route: 'RW01 (인천 → 자월)', ship: '대부고속페리호', approvalStatus: '승인 완료', status: '운항 완료', passengers: 91, passengerCapacity: 180, loaded: 20, waiting: 0, vehicleCapacity: 32 },
  { id: 'v3', time: '16:30', route: 'RW04 (소이작 → 인천)', ship: '대부고속페리호', approvalStatus: '승인 대기', status: '출항 예정', passengers: 0, passengerCapacity: 180, loaded: 0, waiting: 2, vehicleCapacity: 32 },
]

const passengers = [
  { id: 'RW-20261214-0001', trip: 'v2', name: '김*현', count: 2, status: '탑승 완료', time: '10:02' },
  { id: 'RW-20261214-0002', trip: 'v2', name: '이*진', count: 4, status: '탑승 완료', time: '10:05' },
  { id: 'RW-20261214-0007', trip: 'v2', name: '박*수', count: 2, status: '탑승 대기', time: '—' },
]

const activity = [
  { time: '14:15', text: 'RW03 (인천 → 소이작) · 차량 적재 배치 확인 중' },
  { time: '14:02', text: 'RW03 (인천 → 소이작) · 여객 탑승 시작' },
]

const active = computed(() => menu.find(item => item.id === route.query.section) ?? menu.find(item => item.id === 'loading'))
const isDashboard = computed(() => active.value.id === 'dashboard')
const isLoadingPage = computed(() => active.value.id === 'loading')
const isSchedule = computed(() => active.value.id === 'schedule')
const isCamera = computed(() => active.value.id === 'camera')

const nextTrip = trips[0]
const tripId = ref(nextTrip.id)
const trip = computed(() => trips.find(item => item.id === tripId.value) ?? nextTrip)
const shipName = ref('대부고속페리호')

const keyword = ref('')
const appliedKeyword = ref('')
const filter = ref('')
const selectedId = ref('V-18')

const rows = computed(() => {
  const list = passengers.filter(row => row.trip === trip.value.id)
  const term = appliedKeyword.value.trim().toLowerCase()
  return list.filter(row => (!filter.value || row.status === filter.value)
    && [row.id, row.name].some(value => value?.toLowerCase().includes(term)))
})

const metrics = [
  { label: '오늘 운항', value: trips.length + '편', section: 'schedule', icon: 'mdi-ferry', tone: 'blue' },
  { label: '다음 출항', value: nextTrip.time, section: 'schedule', icon: 'mdi-clock-outline', tone: 'blue' },
  { label: '탑승 여객', value: nextTrip.passengers + '명', section: 'boarding', icon: 'mdi-account-group-outline', tone: 'purple' },
  { label: '적재 차량', value: nextTrip.loaded + '대', section: 'loading', icon: 'mdi-car-outline', tone: 'green' },
]

watch([() => active.value.id, () => route.query.trip], ([, id]) => {
  tripId.value = trips.find(item => item.id === id)?.id ?? nextTrip.id
  selectedId.value = 'V-18'
}, { immediate: true })

function destination(section, id) {
  return {
    name: 'vessel-admin',
    query: { section, ...(id ? { trip: id } : {}) },
  }
}

function tone(status) {
  if (status.endsWith('완료')) return 'green'
  if (status.endsWith('대기')) return 'amber'
  return 'blue'
}

function selectDeckVehicle(id) {
  selectedId.value = id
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
    <template v-if="isLoadingPage">
      <div class="rw-loading-header">
        <div class="rw-loading-titles">
          <span class="rw-breadcrumb">선박 관리자 / 차량 적재 관리</span>
          <h2 class="rw-page-subtitle">차량 적재 관리</h2>
          <p class="rw-page-desc">차량 배치를 확인하고 수정할 수 있습니다.</p>
        </div>

        <div class="rw-loading-filters">
          <label class="rw-filter-group">
            <span class="rw-filter-label">선박명</span>
            <select v-model="shipName" class="rw-select">
              <option value="대부고속페리호">대부고속페리호</option>
              <option value="램프웨이 1호">램프웨이 1호</option>
            </select>
          </label>

          <label class="rw-filter-group">
            <span class="rw-filter-label">항차</span>
            <select v-model="tripId" class="rw-select rw-select-wide">
              <option v-for="item in trips" :key="item.id" :value="item.id">
                {{ item.route }}
              </option>
            </select>
          </label>

          <span class="rw-filter-sep" aria-hidden="true" />

          <div class="rw-approval-group">
            <span class="rw-filter-label">배치 상태 :</span>
            <span class="rw-status-badge">{{ trip.approvalStatus }}</span>
          </div>
        </div>
      </div>

      <VesselDeckPreview
        :key="tripId"
        :vehicles="previewVehicles"
        :trip-id="tripId"
        :selected-id="selectedId"
        :sample="true"
        :load-zones="previewLoadZones"
        @select="selectDeckVehicle"
      />
    </template>

    <template v-else-if="isDashboard || isSchedule">
      <div v-if="isDashboard" class="admin-metrics">
        <RouterLink v-for="metric in metrics" :key="metric.label" class="admin-panel admin-metric" :to="destination(metric.section, nextTrip.id)">
          <span class="admin-metric-icon" :class="metric.tone"><VIcon :icon="metric.icon" size="28" aria-hidden="true" /></span>
          <span>{{ metric.label }}<strong>{{ metric.value }}</strong></span>
        </RouterLink>
      </div>

      <div :class="isDashboard ? 'admin-primary' : 'admin-fill-panel admin-section-grid'">
        <section class="admin-panel">
          <div class="admin-panel-heading">
            <h2>배정 운항</h2>
          </div>
          <div class="admin-table-scroll">
            <table>
              <thead>
                <tr>
                  <th scope="col">출항 시각</th>
                  <th scope="col">항로</th>
                  <th scope="col">선박</th>
                  <th scope="col">운항 상태</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="item in trips" :key="item.id">
                  <td>{{ item.time }}</td>
                  <td>{{ item.route }}</td>
                  <td>{{ item.ship }}</td>
                  <td><span class="admin-pill" :class="tone(item.status)">{{ item.status }}</span></td>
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
    </template>

    <CameraDetectionPreview v-else-if="isCamera" camera-label="선박 카메라" />

    <template v-else>
      <div class="admin-panel admin-filters">
        <UiSearchBar v-model="keyword" class="admin-search" placeholder="예약번호 또는 예약자명" @search="appliedKeyword = keyword" />
      </div>
      <section class="admin-panel">
        <h2>여객 탑승 명단</h2>
        <div class="admin-table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">예약번호</th>
                <th scope="col">예약자</th>
                <th scope="col">인원</th>
                <th scope="col">탑승 상태</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id">
                <td>{{ row.id }}</td>
                <td>{{ row.name }}</td>
                <td>{{ row.count }}명</td>
                <td><span class="admin-pill" :class="tone(row.status)">{{ row.status }}</span></td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>
  </AdminLayout>
</template>

<style scoped>
.rw-loading-header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 16px;
  margin-bottom: 16px;
}

.rw-loading-titles {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.rw-breadcrumb {
  font-size: 12px;
  color: #64748b;
  font-weight: 500;
}

.rw-page-subtitle {
  margin: 0;
  font-size: 20px;
  font-weight: 800;
  color: #0f172a;
}

.rw-page-desc {
  margin: 0;
  font-size: 13.5px;
  color: #64748b;
}

.rw-loading-filters {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
}

.rw-filter-group {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.rw-filter-label {
  font-size: 13.5px;
  font-weight: 700;
  color: #334155;
}

.rw-select {
  height: 36px;
  padding: 0 32px 0 12px;
  border-radius: 8px;
  border: 1px solid #cbd5e1;
  background-color: #ffffff;
  font-size: 13.5px;
  font-weight: 600;
  color: #0f172a;
  cursor: pointer;
}

.rw-select-wide {
  min-width: 195px;
}

.rw-filter-sep {
  width: 1px;
  height: 22px;
  background: #cbd5e1;
}

.rw-approval-group {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.rw-status-badge {
  display: inline-flex;
  align-items: center;
  height: 30px;
  padding: 0 12px;
  border-radius: 6px;
  background: #fef3c7;
  color: #b45309;
  font-size: 13px;
  font-weight: 700;
}
</style>
