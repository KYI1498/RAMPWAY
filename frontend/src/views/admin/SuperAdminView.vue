<script setup>
// 1. 시스템 관리자 조회 및 관리 화면
import UiDropdown from '../../components/ui/UiDropdown.vue'
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import { computed, onMounted, ref, watch } from 'vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { adminRequest, adminError, dateLabel } from '../../services/adminData'
import { downloadAdminCsv } from '../../services/adminCsv'
import { useRoute } from 'vue-router'
import { VIcon } from 'vuetify/components'
import AdminLayout from './AdminLayout.vue'
import AdminLiveDashboard from './AdminLiveDashboard.vue'
import AdminSectionView from './AdminSectionView.vue'
import AdminReports from './AdminReports.vue'
import ResidentReviewPanel from './ResidentReviewPanel.vue'
import AdminVessels from './AdminVessels.vue'
import AdminMembers from './AdminMembers.vue'
import VoyageCatalogEditor from './VoyageCatalogEditor.vue'
import { useAdminReservations } from './adminReservations'
import { presentPendingRefunds } from './notificationPresentation.js'

const route = useRoute()
const reservations = useAdminReservations()
const notifications = computed(() => presentPendingRefunds(reservations.refunds).slice(0, 5))
const menu = [
  { id: 'dashboard', label: '대시보드', icon: 'mdi-view-dashboard-outline' },
  { id: 'voyages', label: '운항 관리', icon: 'mdi-ferry' },
  { id: 'voyage-catalog', label: '노선·운항 일정 등록', icon: 'mdi-map-marker-path' },
  { id: 'vessels', label: '선박 관리', icon: 'mdi-ferry' },
  { id: 'reservations', label: '예약 관리', icon: 'mdi-calendar-blank-outline' },
  { id: 'payments', label: '결제·환불', icon: 'mdi-credit-card-outline' },
  { id: 'members', label: '회원 관리', icon: 'mdi-account-multiple-outline' },
  { id: 'residents', label: '도서민 인증 심사', icon: 'mdi-account-check-outline' },
  { id: 'inquiries', label: '1:1 문의', icon: 'mdi-message-text-outline' },
  { id: 'accounts', label: '관리자·권한', icon: 'mdi-account-group-outline' },
  { id: 'audit', label: '감사 로그', icon: 'mdi-text-box-outline' },
  { id: 'reports', label: '통계 보고서', icon: 'mdi-chart-box-outline' },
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
const voyages = ref([])
const accounts = ref([])
const logs = ref([])
const listPage = ref(0)
const listTotalPages = ref(0)
const listTotal = ref(0)
const listLoading = ref(false)
let listRequest = 0
// 원본 감사 값을 화면에서 읽기 쉬운 이름으로 표시한다.
function auditAction(action) {
  return ({ STATUS_CHANGED: '상태 변경', ROLE_CHANGED: '권한 변경', CREATED: '등록',
    UPDATED: '수정', DELETED: '삭제' })[action] ?? action ?? '—'
}
function auditTime(value) {
  const date = new Date(value)
  if (!value || Number.isNaN(date.getTime())) return dateLabel(value)
  return new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
  }).format(date)
}
function auditDetail(row) {
  const labels = { status: '상태', role: '권한', memberId: '회원 ID', vesselId: '선박 ID' }
  const values = { ACTIVE: '정상', SUSPENDED: '정지', ADMIN: '사이트 관리자',
    SUPER_ADMIN: '시스템 관리자', FIELD_MANAGER: '현장 관리자', VESSEL_MANAGER: '선박 관리자' }
  const format = value => {
    if (value == null) return ''
    if (typeof value !== 'object') return String(value)
    return Object.entries(value).map(([key, val]) =>
      `${labels[key] ?? key}: ${typeof val === 'object' ? JSON.stringify(val) : values[val] ?? val ?? '—'}`).join(' · ')
  }
  const before = format(row.beforeValue)
  const after = format(row.afterValue)
  return before && after ? `${before} → ${after}` : after || before || '—'
}
const loadError = ref('')
const roles = ['사이트 관리자', '현장 관리자', '선박 관리자', '시스템 관리자']
const voyageColumns = [['time', '출항'], ['route', '항로'], ['ship', '선박'], ['bookings', '예매'], ['status', '상태']]
const auditColumns = [['date', '일시'], ['actor', '관리자'], ['type', '작업 유형'], ['detail', '내용']]
const pages = computed(() => ({
  voyages: { title: '전체 운항 현황', filter: '운항 상태', field: 'status', columns: voyageColumns, rows: voyages.value },
  payments: {
    title: '결제·환불 목록',
    filter: '환불 상태',
    field: 'refund',
    columns: [['id', '환불 번호'], ['paymentId', '결제 번호'], ['amount', '취소 금액'], ['refundAmount', '환불 금액'], ['refund', '환불 상태']],
    rows: reservations.refunds,
  },
  accounts: {
    title: '관리자 목록',
    filter: '관리자 역할',
    field: 'role',
    columns: [['id', '관리자 ID'], ['name', '이름'], ['role', '역할'], ['assignment', '담당 범위'], ['status', '상태'], ['date', '최근 접속']],
    rows: accounts.value,
  },
  audit: { title: '감사 로그', filter: '작업 유형', field: 'type', columns: auditColumns, rows: logs.value },
}))
const active = computed(() => menu.find(item => item.id === route.query.section) ?? menu[0])
const page = computed(() => pages.value[active.value.id])
const keyword = ref('')
const appliedKeyword = ref('')
const filter = ref('')
const selectedId = ref('')
const feedback = ref('')
const options = computed(() => page.value
  ? active.value.id === 'voyages'
    ? ['SCHEDULED', 'BOARDING', 'SAILING', 'DELAYED', 'COMPLETED', 'CANCELLED']
    : active.value.id === 'accounts'
      ? roles
      : [...new Set(page.value.rows.map(row => row[page.value.field]).filter(Boolean))]
  : [])
const rows = computed(() => {
  if (!page.value) return []
  const term = appliedKeyword.value.trim().toLowerCase()

  return page.value.rows.filter(row => (
    (!filter.value || row[page.value.field] === filter.value)
    && Object.values(row).some(value => String(value).toLowerCase().includes(term))
  ))
})
const selected = computed(() => rows.value.find(row => row.id === selectedId.value) ?? rows.value[0])
const isAccounts = computed(() => active.value.id === 'accounts')
const isPayments = computed(() => active.value.id === 'payments')
const hasDetail = computed(() => isAccounts.value || isPayments.value)
const history = computed(() => logs.value.filter(log => log.account === selected.value?.id))
const detailFields = computed(() => isAccounts.value
  ? [['role', '역할'], ['status', '상태'], ['assignment', '담당 범위'], ['date', '최근 접속']]
  : [['refund', '환불 상태'], ['paymentId', '결제 번호'], ['amount', '취소 금액'], ['fee', '취소 수수료'], ['refundAmount', '환불 금액']])

watch([() => active.value.id, () => route.query.filter, () => route.query.search], ([, value, search]) => {
  filter.value = options.value.includes(value) ? value : ''
  keyword.value = typeof search === 'string' ? search : ''
  appliedKeyword.value = keyword.value
  selectedId.value = ''
  feedback.value = ''
}, { immediate: true })
watch(() => selected.value?.id, () => { feedback.value = '' })

const listSize = 10
const managerRoleValues = {
  '사이트 관리자': 'ADMIN', '현장 관리자': 'FIELD_MANAGER', '선박 관리자': 'VESSEL_MANAGER', '시스템 관리자': 'SUPER_ADMIN',
}
const auditActionValues = { '상태 변경': 'STATUS_CHANGED', '권한 변경': 'ROLE_CHANGED', 등록: 'CREATED', 수정: 'UPDATED', 삭제: 'DELETED' }
const refundStatusValues = { '처리 대기': 'REQUESTED', '처리 중': 'PROCESSING', '환불 완료': 'COMPLETED', '처리 실패': 'FAILED', 반려: 'REJECTED' }

// 2. 페이지 불러오기
async function loadPage(target = 0) {
  const section = active.value.id
  if (!['voyages', 'accounts', 'audit', 'payments'].includes(section)) return
  const request = ++listRequest
  listLoading.value = true
  loadError.value = ''
  try {
    const params = { page: target, size: listSize }
    let path = ''
    if (section === 'voyages') {
      path = '/voyages'
      if (filter.value) params.status = filter.value
      if (appliedKeyword.value.trim()) params.keyword = appliedKeyword.value.trim()
    } else if (section === 'accounts') {
      path = '/managers'
      if (filter.value) params.role = managerRoleValues[filter.value] ?? filter.value
      if (appliedKeyword.value.trim()) params.keyword = appliedKeyword.value.trim()
    } else if (section === 'audit') {
      path = '/access-audits'
      if (filter.value) params.action = auditActionValues[filter.value] ?? filter.value
    } else {
      path = '/refunds'
      if (filter.value) params.status = refundStatusValues[filter.value] ?? filter.value
    }
    const result = section === 'payments'
      ? await reservations.loadRefunds(target, params.status ? { status: params.status } : {})
      : await adminRequest('get', path, { params })
    if (request !== listRequest) return
    const content = result.content ?? []
    if (section === 'voyages') voyages.value = content.map(row => ({
      ...row, id: String(row.voyageId), time: row.scheduledDepartureAt ?? '—',
      route: row.voyageNumber ?? '—', ship: row.vesselName ?? '—', bookings: '—', status: row.status,
    }))
    if (section === 'accounts') accounts.value = content.map(row => ({
      ...row, id: String(row.id), assignment: '—', date: '—',
      role: managerRoleValues[row.role] ? Object.keys(managerRoleValues).find(label => managerRoleValues[label] === row.role) : row.role,
      status: ({ ACTIVE: '정상', SUSPENDED: '정지' })[row.status] ?? row.status,
    }))
    if (section === 'audit') logs.value = content.map(row => ({
      ...row, id: String(row.id), account: String(row.targetMemberId), date: auditTime(row.createdAt),
      actor: `관리자 #${row.actorId}`, type: auditAction(row.action), detail: auditDetail(row),
    }))
    // 환불 조회는 공용 예약 저장소가 현재 서버 페이지와 집계를 보관한다.
    listPage.value = result.page ?? target
    listTotalPages.value = result.totalPages ?? 0
    listTotal.value = result.totalElements ?? 0
  } catch (failure) {
    if (request === listRequest) loadError.value = adminError(failure)
  } finally {
    if (request === listRequest) listLoading.value = false
  }
}

watch([() => active.value.id, filter, appliedKeyword], () => {
  if (['voyages', 'accounts', 'audit', 'payments'].includes(active.value.id)) void loadPage(0)
})
onMounted(() => {
  void reservations.load()
  void adminRequest('get', '/access-audits', { params: { page: 0, size: 5 } })
    .then(result => { logs.value = (result.content ?? []).map(row => ({
      ...row, id: String(row.id), account: String(row.targetMemberId), date: auditTime(row.createdAt),
      actor: `관리자 #${row.actorId}`, type: auditAction(row.action), detail: auditDetail(row),
    })) })
    .catch(() => { logs.value = [] })
})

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

async function completeRefund(row) {
  try {
    await reservations.completeRefund(row.refundId)
    filter.value = ''
    feedback.value = '환불 처리 결과를 갱신했어요.'
  } catch (e) { feedback.value = adminError(e) }
}
function exportCsv() {
  if (page.value) downloadAdminCsv('rampway-' + active.value.id, page.value.columns, rows.value)
}
</script>

<template>
  <AdminLayout
    role="시스템 관리자"
    :title="active.id === 'dashboard' ? '시스템 관리자 대시보드' : active.label"
    :menu="menu.filter(item => item.id !== 'reservations')"
    :active="active.id"
    :notifications="notifications"
    :notification-error="reservations.refundError ? '환불 대기 목록을 불러오지 못했습니다.' : ''"
    notification-source="조회된 환불 대기 · 최대 5건"
    :destination="destination"
  >
    <AdminLiveDashboard v-if="active.id === 'dashboard'" kind="super" :destination="destination" />
    <template v-else>
    <template v-if="active.id === 'dashboard'">
      <div class="admin-metrics">
        <RouterLink v-for="metric in metrics" :key="metric.label" class="admin-panel admin-metric" :to="destination(metric.section, metric.filter)">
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
                <td v-for="[key] in auditColumns" :key="key" :data-column="key">{{ log[key] }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>

    <VoyageCatalogEditor v-else-if="active.id === 'voyage-catalog'" />
    <AdminVessels v-else-if="active.id === 'vessels'" />
    <AdminMembers v-else-if="active.id === 'members'" />
    <AdminReports v-else-if="active.id === 'reports'" />
    <ResidentReviewPanel v-else-if="active.id === 'residents'" />
    <AdminSectionView v-else-if="active.id === 'inquiries'" section="inquiries" />
    <AdminSectionView v-else-if="active.id === 'reservations'" section="reservations" />

    <template v-else-if="page">
      <div class="admin-panel admin-filters">
        <UiSearchBar v-model="keyword" class="admin-search" :placeholder="isAccounts ? '관리자명 또는 계정' : '목록에서 검색'"
          @search="appliedKeyword = keyword" />
        <label>
          {{ page.filter }}
          <UiDropdown v-model="filter" :label="filter || '전체'"
            :options="[{ label: '전체', value: '' }, ...options.map(value => ({ label: value, value }))]" />
        </label>
        <button v-if="isAccounts" class="admin-action" type="button" @click="pending('관리자 등록')">관리자 등록</button>
      </div>

      <p v-if="loadError || (isPayments && reservations.refundError)" class="admin-panel" role="alert">{{ loadError || reservations.refundError }}</p>
      <p v-if="feedback" class="admin-panel admin-feedback" role="status">{{ feedback }}</p>

      <div class="admin-section-grid" :class="{ 'admin-with-detail': hasDetail && selected }">
        <section class="admin-panel">
          <div class="admin-panel-heading">
          <h2>{{ page.title }} <small>{{ listTotal.toLocaleString('ko-KR') }}건</small></h2>
            <button class="admin-outline" :disabled="!rows.length" @click="exportCsv">CSV 다운로드</button>
          </div>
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
          <PaginationBar
            v-if="listTotalPages > 1"
            class="super-list-pagination"
            :page="listPage"
            :total-pages="listTotalPages"
            :first="listPage === 0"
            :last="listPage + 1 >= listTotalPages || listLoading"
            @change-page="loadPage"
          />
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
    </template>
  </AdminLayout>
</template>

<style scoped src="../../styles/pages/admin/super.css"></style>
