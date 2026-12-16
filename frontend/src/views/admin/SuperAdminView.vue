<script setup>
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { VIcon } from 'vuetify/components'
import AdminLayout from './AdminLayout.vue'
import AdminSectionView from './AdminSectionView.vue'
import { useAdminReservations } from './adminReservations'

const route = useRoute()
const reservations = useAdminReservations()
const menu = [
  { id: 'dashboard', label: '대시보드', icon: 'mdi-view-dashboard-outline' },
  { id: 'voyages', label: '운항 관리', icon: 'mdi-ferry' },
  { id: 'reservations', label: '예약 관리', icon: 'mdi-calendar-blank-outline' },
  { id: 'payments', label: '결제·환불', icon: 'mdi-credit-card-outline' },
  { id: 'accounts', label: '관리자·권한', icon: 'mdi-account-group-outline' },
  { id: 'audit', label: '감사 로그', icon: 'mdi-text-box-outline' },
]
const metrics = computed(() => [
  { label: '오늘 운항', value: '8편', section: 'voyages', icon: 'mdi-ferry', tone: 'blue' },
  { label: '오늘 예약', value: '126건', section: 'reservations', icon: 'mdi-ticket-confirmation-outline', tone: 'blue' },
  { label: '환불 처리 대기', value: `${reservations.pendingRefunds}건`, section: 'payments', filter: '처리 대기', icon: 'mdi-restore', tone: 'amber' },
  { label: '담당 미배정', value: '2건', section: 'accounts', filter: '미배정', icon: 'mdi-account-plus-outline', tone: 'purple' },
])
const tasks = computed(() => [
  { label: '환불 처리', value: `${reservations.pendingRefunds}건`, section: 'payments', filter: '처리 대기' },
  { label: '담당 배정', value: '2건', section: 'accounts', filter: '미배정' },
  { label: '운항 지연', value: '1편', section: 'voyages', filter: '지연' },
])
const voyages = [
  { id: 'V-001', time: '08:00', route: '인천 → 자월', ship: '램프웨이 1호', bookings: '96 / 180', status: '운항 완료' },
  { id: 'V-002', time: '10:30', route: '인천 → 자월', ship: '램프웨이 1호', bookings: '72 / 180', status: '정상' },
  { id: 'V-003', time: '11:30', route: '인천 → 승봉', ship: '램프웨이 2호', bookings: '115 / 180', status: '지연' },
  { id: 'V-004', time: '14:30', route: '인천 → 대이작', ship: '램프웨이 1호', bookings: '88 / 180', status: '출항 예정' },
]
const accounts = [
  { id: 'admin_site', name: '김*진', role: '사이트 관리자', assignment: '전체 사이트', status: '정상', date: '2026.12.14 09:21' },
  { id: 'admin_field', name: '박*호', role: '현장 관리자', assignment: '인천항', status: '정상', date: '2026.12.14 08:57' },
  { id: 'admin_ship', name: '이*영', role: '선박 관리자', assignment: '램프웨이 1호', status: '정상', date: '2026.12.14 08:43' },
  { id: 'admin_root', name: '최*민', role: '최고 관리자', assignment: '전체 운영', status: '정상', date: '2026.12.14 09:36' },
  { id: 'admin_field_02', name: '윤*호', role: '현장 관리자', assignment: '미배정', status: '정상', date: '—' },
  { id: 'admin_ship_02', name: '정*수', role: '선박 관리자', assignment: '미배정', status: '정상', date: '—' },
]
const logs = [
  { id: 'A-001', account: 'admin_field', date: '2026.12.14 14:23', actor: 'adm*****', type: '담당 배정', detail: '현장 담당을 인천항으로 변경했어요.' },
  { id: 'A-002', account: '', date: '2026.12.14 11:07', actor: 'adm*****', type: '환불 승인', detail: '예약 RW-20261213-0182의 환불을 승인했어요.' },
  { id: 'A-003', account: 'admin_field', date: '2026.12.10 09:17', actor: 'adm*****', type: '권한 변경', detail: '현장 관리자 권한을 부여했어요.' },
]
const notifications = [
  '환불 요청이 접수됐어요.',
  '담당 배정이 필요한 관리자 계정이 있어요.',
  '인천 → 승봉 운항이 지연됐어요.',
]
const voyageColumns = [['time', '출항'], ['route', '항로'], ['ship', '선박'], ['bookings', '예매'], ['status', '상태']]
const auditColumns = [['date', '일시'], ['actor', '관리자'], ['type', '작업 유형'], ['detail', '내용']]
const pages = computed(() => ({
  voyages: { title: '전체 운항 현황', filter: '운항 상태', field: 'status', columns: voyageColumns, rows: voyages },
  payments: {
    title: '결제·환불 목록',
    filter: '환불 상태',
    field: 'refund',
    columns: [['id', '예약번호'], ['route', '항로'], ['amount', '결제 금액'], ['payment', '결제 상태'], ['refund', '환불 상태']],
    rows: reservations.rows,
  },
  accounts: {
    title: '관리자 목록',
    filter: '담당 범위',
    field: 'assignment',
    columns: [['id', '관리자 ID'], ['name', '이름'], ['role', '역할'], ['assignment', '담당 범위'], ['status', '상태'], ['date', '최근 접속']],
    rows: accounts,
  },
  audit: { title: '감사 로그', filter: '작업 유형', field: 'type', columns: auditColumns, rows: logs },
}))
const active = computed(() => menu.find(item => item.id === route.query.section) ?? menu[0])
const page = computed(() => pages.value[active.value.id])
const keyword = ref('')
const appliedKeyword = ref('')
const filter = ref('')
const roleFilter = ref('')
const selectedId = ref('')
const feedback = ref('')
const roles = [...new Set(accounts.map(account => account.role))]
const options = computed(() => page.value
  ? [...new Set(page.value.rows.map(row => row[page.value.field]))]
  : [])
const rows = computed(() => {
  if (!page.value) return []
  const term = appliedKeyword.value.trim().toLowerCase()

  return page.value.rows.filter(row => (
    (!filter.value || row[page.value.field] === filter.value)
    && (!roleFilter.value || row.role === roleFilter.value)
    && Object.values(row).some(value => String(value).toLowerCase().includes(term))
  ))
})
const selected = computed(() => rows.value.find(row => row.id === selectedId.value) ?? rows.value[0])
const isAccounts = computed(() => active.value.id === 'accounts')
const isPayments = computed(() => active.value.id === 'payments')
const hasDetail = computed(() => isAccounts.value || isPayments.value)
const history = computed(() => logs.filter(log => log.account === selected.value?.id))
const detailFields = computed(() => isAccounts.value
  ? [['role', '역할'], ['status', '상태'], ['assignment', '담당 범위'], ['date', '최근 접속']]
  : [['status', '예약 상태'], ['payment', '결제 상태'], ['refund', '환불 상태'], ['amount', '결제 금액'], ['fee', '취소 수수료'], ['refundAmount', '환불 금액']])

watch([() => active.value.id, () => route.query.filter, () => route.query.search], ([, value, search]) => {
  filter.value = options.value.includes(value) ? value : ''
  keyword.value = typeof search === 'string' ? search : ''
  appliedKeyword.value = keyword.value
  roleFilter.value = ''
  selectedId.value = ''
  feedback.value = ''
}, { immediate: true })
watch(() => selected.value?.id, () => { feedback.value = '' })

function destination(section, value, search) {
  return {
    name: 'super-admin',
    query: section === 'dashboard' ? {} : { section, ...(value ? { filter: value } : {}), ...(search ? { search } : {}) },
  }
}

function tone(status) {
  if (['정상', '운항 완료', '결제 완료', '환불 완료'].includes(status)) return 'green'
  if (['처리 대기', '지연', '미배정'].includes(status)) return 'amber'
  return 'blue'
}

function pending(action) {
  feedback.value = action + ' 기능은 서버 연동 준비 중이에요.'
}

function completeRefund(row) {
  try {
    reservations.completeRefund(row.id)
  } catch {
    feedback.value = '환불 상태를 브라우저에 저장하지 못했어요.'
    return
  }
  filter.value = ''
  selectedId.value = row.id
  feedback.value = '미리보기에서 환불 처리를 완료했어요.'
}
</script>

<template>
  <AdminLayout
    role="최고 관리자"
    :title="active.id === 'dashboard' ? '최고 관리자 대시보드' : active.label"
    :menu="menu"
    :active="active.id"
    :notifications="notifications"
    :destination="destination"
  >
    <template v-if="active.id === 'dashboard'">
      <div class="admin-metrics">
        <RouterLink v-for="metric in metrics" :key="metric.label" class="admin-panel admin-metric" :to="destination(metric.section, metric.filter)">
          <span class="admin-metric-icon" :class="metric.tone"><VIcon :icon="metric.icon" size="28" aria-hidden="true" /></span>
          <span>{{ metric.label }}<strong>{{ metric.value }}</strong></span>
        </RouterLink>
      </div>

      <div class="admin-primary">
        <section class="admin-panel">
          <div class="admin-panel-heading">
            <h2>전체 운항 현황</h2>
            <RouterLink :to="destination('voyages')">전체 보기</RouterLink>
          </div>
          <div class="admin-table-scroll">
            <table>
              <thead><tr><th v-for="[key, label] in voyageColumns" :key="key" scope="col">{{ label }}</th></tr></thead>
              <tbody>
                <tr v-for="voyage in voyages" :key="voyage.id">
                  <td v-for="[key] in voyageColumns" :key="key">
                    <span v-if="key === 'status'" class="admin-pill" :class="tone(voyage[key])">{{ voyage[key] }}</span>
                    <template v-else>{{ voyage[key] }}</template>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
        <section class="admin-panel">
          <h2>처리 대기</h2>
          <div class="admin-list">
            <RouterLink v-for="task in tasks" :key="task.label" class="admin-list-row" :to="destination(task.section, task.filter)">
              <strong>{{ task.label }}</strong>
              <span>{{ task.value }} <VIcon icon="mdi-chevron-right" size="20" /></span>
            </RouterLink>
          </div>
        </section>
      </div>

      <section class="admin-panel">
        <div class="admin-panel-heading">
          <h2>최근 관리 활동</h2>
          <RouterLink :to="destination('audit')">전체 보기</RouterLink>
        </div>
        <div class="admin-table-scroll">
          <table>
            <thead><tr><th v-for="[key, label] in auditColumns" :key="key" :data-column="key" scope="col">{{ label }}</th></tr></thead>
            <tbody>
              <tr v-for="log in logs" :key="log.id">
                <td v-for="[key] in auditColumns" :key="key">{{ log[key] }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>

    <AdminSectionView v-else-if="active.id === 'reservations'" section="reservations" />

    <template v-else-if="page">
      <div class="admin-panel admin-filters">
        <UiSearchBar v-model="keyword" class="admin-search" :placeholder="isAccounts ? '관리자명 또는 계정' : '목록에서 검색'"
          @search="appliedKeyword = keyword" />
        <label v-if="isAccounts">
          역할
          <select v-model="roleFilter">
            <option value="">전체 역할</option>
            <option v-for="role in roles" :key="role">{{ role }}</option>
          </select>
        </label>
        <label>
          {{ page.filter }}
          <select v-model="filter">
            <option value="">전체</option>
            <option v-for="option in options" :key="option">{{ option }}</option>
          </select>
        </label>
        <button v-if="isAccounts" class="admin-action" type="button" @click="pending('관리자 등록')">관리자 등록</button>
      </div>

      <p v-if="feedback" class="admin-panel admin-feedback" role="status">{{ feedback }}</p>

      <div class="admin-section-grid" :class="{ 'admin-with-detail': hasDetail && selected }">
        <section class="admin-panel">
          <h2>{{ page.title }} <small>{{ rows.length }}건</small></h2>
          <div class="admin-table-scroll">
            <table>
              <thead><tr><th v-for="[key, label] in page.columns" :key="key" :data-column="key" scope="col">{{ label }}</th></tr></thead>
              <tbody>
                <tr v-for="row in rows" :key="row.id" :class="{ 'admin-selected': hasDetail && selected?.id === row.id }">
                  <td v-for="[key] in page.columns" :key="key">
                    <button v-if="hasDetail && key === 'id'" class="admin-row-button" type="button" :aria-pressed="selected?.id === row.id" @click="selectedId = row.id">
                      {{ row[key] }}
                    </button>
                    <span v-else-if="['status', 'payment', 'refund', 'role'].includes(key)" class="admin-pill" :class="tone(row[key])">{{ row[key] }}</span>
                    <template v-else>{{ row[key] }}</template>
                  </td>
                </tr>
                <tr v-if="!rows.length"><td :colspan="page.columns.length">조건에 맞는 예시 내역이 없어요.</td></tr>
              </tbody>
            </table>
          </div>
        </section>
        <section v-if="hasDetail && selected" class="admin-panel admin-detail">
          <h2>{{ isAccounts ? '계정 상세 정보' : '결제·환불 상세' }}</h2>
          <p class="admin-detail-highlight">{{ isAccounts ? selected.name + ' · ' : '' }}{{ selected.id }}</p>
          <dl class="admin-detail-fields">
            <div v-for="[key, label] in detailFields" :key="key">
              <dt>{{ label }}</dt>
              <dd>
                <span v-if="['status', 'payment', 'refund'].includes(key) && selected[key]"
                  class="admin-pill" :class="tone(selected[key])">{{ selected[key] }}</span>
                <template v-else>{{ selected[key] ?? '—' }}</template>
              </dd>
            </div>
          </dl>
          <div v-if="isAccounts" class="admin-row-actions super-admin-actions">
            <button class="admin-outline" type="button" @click="pending('담당 배정')">담당 배정</button>
            <button class="admin-action" type="button" @click="pending('권한 변경')">권한 변경</button>
          </div>
          <button v-else-if="selected.refund === '처리 대기'" class="admin-action" type="button" @click="completeRefund(selected)">
            환불 처리
          </button>
          <template v-if="isAccounts">
            <div class="admin-panel-heading super-admin-actions">
              <h2>변경 이력</h2>
              <RouterLink :to="destination('audit', '', selected.id)">변경 이력 보기</RouterLink>
            </div>
            <ul v-if="history.length" class="admin-list">
              <li v-for="log in history" :key="log.id" class="admin-list-row">
                <span>{{ log.detail }}</span><time>{{ log.date }}</time>
              </li>
            </ul>
            <p v-else>표시할 변경 이력이 없어요.</p>
          </template>
        </section>
      </div>
    </template>
  </AdminLayout>
</template>

<style scoped>
.super-admin-actions { margin-top: 16px; }
</style>
