<script setup>
import { computed, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { VIcon } from 'vuetify/components'
import { adminPages, sampleMemberHistory } from './admin-pages'

const props = defineProps({ section: { type: String, required: true } })
const route = useRoute()
const router = useRouter()
const page = computed(() => adminPages[props.section])
const bookingTabs = [
  { label: '전체 예약', value: '' },
  { label: '취소 요청', value: 'cancellations' },
  { label: '환불 관리', value: 'refunds' },
]
const inquiryTabs = [
  { label: '전체', value: '' },
  { label: '답변 대기', value: '답변 대기' },
  { label: '답변 완료', value: '답변 완료' },
]
const memberTabs = [
  { label: '기본 정보', value: 'profile' },
  { label: '예약 이력', value: 'reservations' },
  { label: '문의 이력', value: 'inquiries' },
]
const statusLabels = {
  reservations: '예약 상태',
  notices: '게시 상태',
  faq: '공개 상태',
  resources: '게시 상태',
  members: '회원 상태',
}
const tones = {
  '예약 확정': 'green', '결제 완료': 'green', '환불 완료': 'green',
  '답변 완료': 'green', '게시 중': 'green', 공개: 'green', 정상: 'green',
  '취소 요청': 'amber', '처리 대기': 'amber', '답변 대기': 'blue', 정지: 'red',
}
const keyword = ref('')
const status = ref('')
const category = ref('')
const payment = ref('')
const startDate = ref('')
const endDate = ref('')
const selectedId = ref('')
const memberTab = ref('profile')
const answer = ref('')
const feedback = ref('')
const tabs = computed(() => {
  if (props.section === 'reservations') return bookingTabs
  if (props.section === 'inquiries') return inquiryTabs
  return []
})
const tab = computed(() => tabs.value.find(item => item.value === route.query.filter)?.value ?? '')
const statusOptions = computed(() => [...new Set(page.value.rows.map(row => row.status))])
const categoryOptions = computed(() => [...new Set(page.value.rows.map(row => row.category).filter(Boolean))])
const paymentOptions = [...new Set(adminPages.reservations.rows.map(row => row.payment))]
const hasDates = computed(() => ['reservations', 'members'].includes(props.section))
const hasDetails = computed(() => ['reservations', 'inquiries', 'members'].includes(props.section))
const isRefunds = computed(() => props.section === 'reservations' && tab.value === 'refunds')
const columns = computed(() => page.value.columns.filter(([key]) => key !== 'refund' || isRefunds.value))
const dateError = computed(() => startDate.value && endDate.value && startDate.value > endDate.value)
const rows = computed(() => {
  if (dateError.value) return []

  const term = keyword.value.trim().toLocaleLowerCase()
  return page.value.rows.filter(row => {
    if (props.section === 'reservations') {
      if (tab.value === 'cancellations' && row.status !== '취소 요청') return false
      if (isRefunds.value && row.refund === '해당 없음') return false
      if (payment.value && row.payment !== payment.value) return false
    }
    if (props.section === 'inquiries' && tab.value && row.status !== tab.value) return false
    if (status.value && (isRefunds.value ? row.refund : row.status) !== status.value) return false
    if (category.value && row.category !== category.value) return false

    const date = row.date.slice(0, 10).replaceAll('.', '-')
    if (startDate.value && date < startDate.value) return false
    if (endDate.value && date > endDate.value) return false
    return [row.id, row.title, row.name].some(value => value?.toLocaleLowerCase().includes(term))
  })
})
const selected = computed(() => rows.value.find(row => row.id === selectedId.value) ?? rows.value[0])
const memberHistory = computed(() => {
  if (props.section !== 'members' || memberTab.value === 'profile') return []

  const ids = sampleMemberHistory[selected.value?.id]?.[memberTab.value] ?? []
  return adminPages[memberTab.value].rows.filter(row => ids.includes(row.id))
})
const detailFields = computed(() => {
  if (props.section === 'members') {
    return [['id', '회원번호'], ['name', '이름'], ['email', '이메일'], ['phone', '연락처'], ['date', '가입일'], ['status', '회원 상태']]
  }
  const fields = [
    ['kind', '예약 구분'], ['name', '예약자명'], ['route', '항로'], ['date', '출항일'],
    ['passengers', '예약 인원'], ['status', '예약 상태'], ['payment', '결제 상태'],
    ['refund', '환불 상태'], ['amount', '결제 금액'],
  ]
  if (selected.value?.refundAmount) fields.push(['fee', '취소 수수료'], ['refundAmount', '환불 금액'])
  return fields
})

watch(tab, () => {
  status.value = ''
  selectedId.value = ''
  feedback.value = ''
})

watch(() => selected.value?.id, () => {
  answer.value = ''
  memberTab.value = 'profile'
})

function tabTarget(value) {
  return {
    name: route.name,
    query: { section: props.section, ...(value ? { filter: value } : {}) },
  }
}

function clearFilters() {
  keyword.value = ''
  status.value = ''
  category.value = ''
  payment.value = ''
  startDate.value = ''
  endDate.value = ''
}

function pending(label) {
  feedback.value = label + ' 기능은 서버 연동 준비 중이에요.'
}

function openHistory(row) {
  router.push({
    name: route.name,
    query: { section: memberTab.value, item: row.id },
  })
}

watch(() => route.query.item, (id) => {
  if (typeof id === 'string') selectedId.value = id
}, { immediate: true })
</script>

<template>
  <div class="admin-section-page">
    <nav v-if="tabs.length" class="admin-booking-tabs admin-section-tabs" :aria-label="page.title">
      <RouterLink
        v-for="item in tabs"
        :key="item.label"
        :to="tabTarget(item.value)"
        :aria-current="tab === item.value ? 'page' : undefined"
      >
        {{ item.label }}
      </RouterLink>
    </nav>

    <div class="admin-panel admin-filters" aria-label="검색 필터">
      <label class="admin-search">
        검색
        <input v-model="keyword" type="search" :placeholder="page.search" />
      </label>
      <label v-if="categoryOptions.length">
        분류
        <select v-model="category">
          <option value="">전체</option>
          <option v-for="option in categoryOptions" :key="option">{{ option }}</option>
        </select>
      </label>
      <label v-if="statusLabels[section]">
        {{ isRefunds ? '환불 상태' : statusLabels[section] }}
        <select v-model="status">
          <option value="">전체</option>
          <option v-for="option in isRefunds ? ['처리 대기', '환불 완료'] : statusOptions" :key="option">
            {{ option }}
          </option>
        </select>
      </label>
      <label v-if="section === 'reservations' && !isRefunds">
        결제 상태
        <select v-model="payment">
          <option value="">전체</option>
          <option v-for="option in paymentOptions" :key="option">{{ option }}</option>
        </select>
      </label>
      <div v-if="hasDates" class="admin-date-range">
        <label>
          {{ section === 'members' ? '가입 시작일' : '출항 시작일' }}
          <input v-model="startDate" type="date" />
        </label>
        <label>
          {{ section === 'members' ? '가입 종료일' : '출항 종료일' }}
          <input v-model="endDate" type="date" />
        </label>
      </div>
      <button class="admin-outline" type="button" @click="clearFilters">초기화</button>
      <button v-if="page.action" class="admin-action" type="button" @click="pending(page.action)">
        <VIcon icon="mdi-plus" size="18" /> {{ page.action }}
      </button>
    </div>
    <p v-if="dateError" role="alert">종료일은 시작일과 같거나 이후여야 해요.</p>
    <p v-if="feedback" class="admin-panel admin-feedback" role="status">{{ feedback }}</p>

    <div class="admin-section-grid" :class="{ 'admin-with-detail': hasDetails }">
      <section class="admin-panel">
        <h2>{{ isRefunds ? '환불 목록' : page.title }} <small>{{ rows.length }}건</small></h2>
        <div class="admin-table-scroll">
          <table>
            <thead>
              <tr>
                <th v-for="[key, label] in columns" :key="key" scope="col">{{ label }}</th>
                <th v-if="page.action" scope="col">관리</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id" :class="{ 'admin-selected': hasDetails && selected?.id === row.id }">
                <td v-for="[key] in columns" :key="key">
                  <button
                    v-if="hasDetails && key === columns[0][0]"
                    class="admin-row-button"
                    type="button"
                    :aria-pressed="selected?.id === row.id"
                    @click="selectedId = row.id"
                  >
                    {{ row[key] }}
                  </button>
                  <span v-else-if="['status', 'payment', 'refund'].includes(key)" class="admin-pill" :class="tones[row[key]]">
                    {{ row[key] }}
                  </span>
                  <template v-else>{{ row[key] }}</template>
                </td>
                <td v-if="page.action" class="admin-row-actions">
                  <button v-if="section === 'resources'" type="button" class="admin-outline" @click="pending('첨부파일 다운로드')">
                    다운로드
                  </button>
                  <button type="button" class="admin-outline" @click="pending('수정')">수정</button>
                  <button type="button" class="admin-outline admin-delete" @click="pending('삭제')">삭제</button>
                </td>
              </tr>
              <tr v-if="!rows.length">
                <td :colspan="columns.length + Number(Boolean(page.action))">조건에 맞는 항목이 없어요.</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section v-if="hasDetails && selected" class="admin-panel admin-detail">
        <template v-if="section === 'inquiries'">
          <h2>{{ selected.title }}</h2>
          <p class="admin-detail-meta">
            {{ selected.category }} · {{ selected.date }}
            <span class="admin-pill" :class="tones[selected.status]">{{ selected.status }}</span>
          </p>
          <p class="admin-inquiry-body">{{ selected.body }}</p>
          <p v-if="selected.answer">{{ selected.answer }}</p>
          <form v-else class="admin-answer" @submit.prevent="pending('답변 등록')">
            <label>
              답변 내용
              <textarea v-model="answer" rows="5" required placeholder="답변 내용을 입력하세요." />
            </label>
            <button class="admin-action" type="submit">답변 등록</button>
          </form>
        </template>

        <template v-else>
          <h2>{{ section === 'members' ? '회원 상세 정보' : isRefunds ? '환불 상세' : '예약 상세 정보' }}</h2>
          <p class="admin-detail-highlight">{{ selected.name }} · {{ selected.id }}</p>
          <div v-if="section === 'members'" class="admin-booking-tabs" aria-label="회원 상세">
            <button
              v-for="item in memberTabs"
              :key="item.value"
              type="button"
              :aria-pressed="memberTab === item.value"
              @click="memberTab = item.value"
            >
              {{ item.label }}
            </button>
          </div>
          <dl v-if="section !== 'members' || memberTab === 'profile'" class="admin-detail-fields">
            <div v-for="[key, label] in detailFields" :key="key">
              <dt>{{ label }}</dt>
              <dd>{{ selected[key] }}</dd>
            </div>
          </dl>
          <ul v-else-if="memberHistory.length" class="admin-list">
            <li v-for="row in memberHistory" :key="row.id" class="admin-list-row">
              <button type="button" class="admin-row-button" @click="openHistory(row)">{{ row.title || row.id }}</button>
              <span>{{ row.status }}</span>
            </li>
          </ul>
          <p v-else>표시할 이력이 없어요.</p>
          <button v-if="isRefunds && selected.refund === '처리 대기'" class="admin-action" type="button" @click="pending('환불 승인')">
            환불 승인
          </button>
        </template>
      </section>
    </div>
  </div>
</template>
