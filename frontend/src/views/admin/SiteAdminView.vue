<script setup>
import { computed, onMounted, ref } from 'vue'
import { adminList, adminError, dateLabel } from '../../services/adminData'
import { useRoute } from 'vue-router'
import { VIcon } from 'vuetify/components'
import AdminLayout from './AdminLayout.vue'
import AdminStatusChart from './AdminStatusChart.vue'
import AdminSectionView from './AdminSectionView.vue'
import { useAdminInquiries } from './adminInquiries'
import { useAdminReservations } from './adminReservations'

const route = useRoute()
const menu = [
  { id: 'dashboard', label: '대시보드', icon: 'mdi-view-dashboard-outline' },
  { id: 'reservations', label: '예약 관리', icon: 'mdi-calendar-blank-outline' },
  { id: 'inquiries', label: '1:1 문의', icon: 'mdi-message-text-outline' },
  { id: 'notices', label: '공지사항', icon: 'mdi-bullhorn-outline' },
  { id: 'faq', label: 'FAQ', icon: 'mdi-help-circle-outline' },
  { id: 'resources', label: '자료실', icon: 'mdi-folder-outline' },
  { id: 'members', label: '회원 관리', icon: 'mdi-account-group-outline' },
]
const inquiries = useAdminInquiries()
const reservations = useAdminReservations()
const recentNotices = ref([])
const noticeError = ref('')
onMounted(async () => {
  await Promise.all([inquiries.load(), reservations.load()])
  try {
    recentNotices.value = (await adminList('/notices', { status: 'PUBLISHED' })).slice(0, 5)
      .map(r => ({ id: String(r.id), title: r.title, date: dateLabel(r.createdAt) }))
  } catch (e) { noticeError.value = adminError(e) }
})
const pendingInquiries = computed(() => inquiries.rows
  .filter(inquiry => inquiry.status === '답변 대기')
  .sort((first, second) => second.date.localeCompare(first.date)))
const metrics = computed(() => [
  { label: '표시 예약', value: `${reservations.rows.length}건`, icon: 'mdi-calendar-blank-outline', tone: 'blue', section: 'reservations' },
  { label: '취소 요청', value: `${reservations.pendingCancellations}건`, icon: 'mdi-close-circle-outline', tone: 'red', section: 'reservations', filter: 'cancellations' },
  { label: '환불 처리 대기', value: `${reservations.pendingRefunds}건`, icon: 'mdi-restore', tone: 'amber', section: 'reservations', filter: 'refunds' },
  { label: '미답변 문의', value: `${pendingInquiries.value.length}건`, icon: 'mdi-message-processing-outline', tone: 'purple', section: 'inquiries', filter: '답변 대기' },
])
const bookingTones = { '예약 확정': 'green', '취소 요청': 'red', '취소 완료': 'amber' }
const bookings = computed(() => reservations.rows.slice(0, 3))
const bookingDistribution = computed(() => ['예약 확정', '취소 요청', '취소 완료'].map(label => ({
  label, value: reservations.rows.filter(row => row.status === label).length,
})))
const content = computed(() => ({
  notices: recentNotices.value,
  inquiries: pendingInquiries.value.slice(0, 5),
}))
const summaries = [
  { id: 'notices', title: '최근 공지사항', tag: '공지' },
  { id: 'inquiries', title: '답변 대기 중인 1:1 문의', tag: '답변 대기', filter: '답변 대기' },
]
const notifications = computed(() => pendingInquiries.value.slice(0, 5).map(r => r.title))
const active = computed(() => menu.find(item => item.id === route.query.section) ?? menu[0])
const isDashboard = computed(() => active.value.id === 'dashboard')
function destination(section, filter, item) {
  return {
    name: 'site-admin',
    query: section === 'dashboard' ? {} : { section, ...(filter ? { filter } : {}), ...(item ? { item } : {}) },
  }
}
</script>

<template>
  <AdminLayout
    role="사이트 관리자"
    :title="isDashboard ? '사이트 관리자 대시보드' : active.label"
    :menu="menu"
    :active="active.id"
    :notifications="notifications"
    :destination="destination"
  >
    <p v-if="isDashboard && (inquiries.error || reservations.error || noticeError)" class="admin-panel" role="alert">
      {{ inquiries.error || reservations.error || noticeError }}
    </p>
    <div v-if="isDashboard" class="admin-metrics">
      <RouterLink
        v-for="metric in metrics"
        :key="metric.label"
        class="admin-panel admin-metric"
        :to="destination(metric.section, metric.filter)"
      >
        <span class="admin-metric-icon" :class="metric.tone">
          <VIcon :icon="metric.icon" size="28" aria-hidden="true" />
        </span>
        <span>{{ metric.label }}<strong>{{ metric.value }}</strong></span>
      </RouterLink>
    </div>

    <div v-if="isDashboard" class="admin-primary">
      <section class="admin-panel">
        <h2>최근 예약</h2>
        <div class="admin-table-scroll">
          <table>
            <thead>
              <tr>
                <th scope="col">예약번호</th>
                <th scope="col">항로</th>
                <th scope="col">출항일</th>
                <th scope="col">예약 상태</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="booking in bookings" :key="booking.id">
                <td>{{ booking.id }}</td>
                <td>{{ booking.route }}</td>
                <td>{{ booking.date }}</td>
                <td><span class="admin-pill" :class="bookingTones[booking.status]">{{ booking.status }}</span></td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="admin-panel">
        <h2>처리 대기</h2>
        <div class="admin-list">
          <RouterLink
            v-for="metric in metrics.slice(1)"
            :key="metric.label"
            class="admin-list-row"
            :to="destination(metric.section, metric.filter)"
          >
            <strong>{{ metric.label }}</strong>
            <span>{{ metric.value }} <VIcon icon="mdi-chevron-right" size="20" /></span>
          </RouterLink>
        </div>
      </section>
    </div>

    <AdminStatusChart v-if="isDashboard" title="예약 상태 분포" :items="bookingDistribution" />
    <div v-if="isDashboard" class="admin-secondary">
      <section v-for="summary in summaries" :key="summary.id" class="admin-panel">
        <div class="admin-panel-heading">
          <h2>{{ summary.title }}</h2>
          <RouterLink :to="destination(summary.id, summary.filter)">더보기 <VIcon icon="mdi-chevron-right" size="17" /></RouterLink>
        </div>
        <ul class="admin-list">
          <li v-for="item in content[summary.id]" :key="item.id ?? item.title">
            <RouterLink v-if="summary.id === 'inquiries'" class="admin-list-row"
              :to="destination(summary.id, summary.filter, item.id)">
              <span class="admin-entry"><span class="admin-pill amber">{{ summary.tag }}</span>{{ item.title }}</span>
              <time>{{ item.date }}</time>
            </RouterLink>
            <div v-else class="admin-list-row">
              <span class="admin-entry"><span class="admin-pill blue">{{ summary.tag }}</span>{{ item.title }}</span>
              <time>{{ item.date }}</time>
            </div>
          </li>
          <li v-if="!content[summary.id].length" class="admin-list-row">표시할 항목이 없어요.</li>
        </ul>
      </section>
    </div>
    <AdminSectionView v-else :key="active.id" :section="active.id" />
  </AdminLayout>
</template>
