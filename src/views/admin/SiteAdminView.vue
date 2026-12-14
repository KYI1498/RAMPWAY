<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { VIcon } from 'vuetify/components'
import AdminLayout from './AdminLayout.vue'
import AdminSectionView from './AdminSectionView.vue'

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
const metrics = [
  { label: '오늘 예약', value: '126건', icon: 'mdi-calendar-blank-outline', tone: 'blue', section: 'reservations' },
  { label: '취소 요청', value: '5건', icon: 'mdi-close-circle-outline', tone: 'red', section: 'reservations', filter: 'cancellations' },
  { label: '환불 처리 대기', value: '3건', icon: 'mdi-restore', tone: 'amber', section: 'reservations', filter: 'refunds' },
  { label: '미답변 문의', value: '4건', icon: 'mdi-message-processing-outline', tone: 'purple', section: 'inquiries' },
]
const bookings = [
  { id: 'RW-20261214-0189', route: '인천 → 자월', date: '2026.12.16 (수) 10:30', status: '예약 확정', tone: 'green' },
  { id: 'RW-20261214-0188', route: '인천 → 승봉', date: '2026.12.16 (수) 13:40', status: '취소 요청', tone: 'red' },
  { id: 'RW-20261214-0187', route: '인천 → 대이작', date: '2026.12.17 (목) 09:10', status: '취소 완료', refund: '처리 대기', tone: 'amber' },
]
const content = {
  notices: [
    { title: '동절기(12~2월) 운항 시간 변경 안내', date: '2026.12.10' },
    { title: '연말·연시 특별 수송 기간 운영 안내', date: '2026.12.05' },
  ],
  faq: [
    { title: '예약 취소는 언제까지 가능한가요?', date: '2026.12.08' },
    { title: '운임 할인은 어떻게 적용되나요?', date: '2026.12.01' },
  ],
}
const summaries = [
  { id: 'notices', title: '최근 공지사항', tag: '공지' },
  { id: 'faq', title: '최근 FAQ', tag: 'FAQ' },
]
const notifications = ['환불 요청이 접수됐어요.', '새 1:1 문의가 등록됐어요.', '예약 취소 요청이 접수됐어요.']
const active = computed(() => menu.find(item => item.id === route.query.section) ?? menu[0])
const isDashboard = computed(() => active.value.id === 'dashboard')
function destination(section, filter) {
  return {
    name: 'site-admin',
    query: section === 'dashboard' ? {} : { section, ...(filter ? { filter } : {}) },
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
                <td><span class="admin-pill" :class="booking.tone">{{ booking.status }}</span></td>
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

    <div v-if="isDashboard" class="admin-secondary">
      <section v-for="summary in summaries" :key="summary.id" class="admin-panel">
        <div class="admin-panel-heading">
          <h2>{{ summary.title }}</h2>
          <RouterLink :to="destination(summary.id)">더보기 <VIcon icon="mdi-chevron-right" size="17" /></RouterLink>
        </div>
        <ul class="admin-list">
          <li v-for="item in content[summary.id]" :key="item.title" class="admin-list-row">
            <span class="admin-entry"><span class="admin-pill blue">{{ summary.tag }}</span>{{ item.title }}</span>
            <time>{{ item.date }}</time>
          </li>
        </ul>
      </section>
    </div>
    <AdminSectionView v-else :key="active.id" :section="active.id" />
  </AdminLayout>
</template>
