<script setup>
// 1. 화면 · AdminSectionView
import UiDropdown from '../../components/ui/UiDropdown.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import { computed, nextTick, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { VIcon } from 'vuetify/components'
import { adminPages } from './admin-pages'
import { adminRequest, adminList, adminError, dateLabel } from '../../services/adminData'
import { downloadAdminCsv } from '../../services/adminCsv'
import { useAdminInquiries } from './adminInquiries'
import { useAdminReservations } from './adminReservations'

const props = defineProps({
  section: { type: String, required: true },
  siteAdmin: { type: Boolean, default: false },
  fieldAdmin: { type: Boolean, default: false },
})
const route = useRoute()
const router = useRouter()
const inquiries = useAdminInquiries()
const reservations = useAdminReservations()
const postKinds = {
  faq: { label: 'FAQ', bodyLabel: '답변', bodyKey: 'answer', initial: { category: '', status: '비공개' } },
  notices: { label: '공지사항', bodyLabel: '본문', bodyKey: 'body', initial: { status: '초안', category: '기타' } },
  resources: { label: '자료', bodyLabel: '자료 설명', bodyKey: 'body', initial: { status: '초안', category: '기타', attachment: '' } },
}
const postKind = computed(() => postKinds[props.section])
const postRows = ref([])
const liveMembers = ref([])
const apiError = ref('')
const loading = ref(false)
let sectionRequest = 0
const detailRequest = ref(0)
const reservationDetail = ref(null)
const postPath = () => '/' + (props.section === 'faq' ? 'faqs' : props.section)
const postStatus = { DRAFT: '초안', PUBLISHED: '게시 중', HIDDEN: '비공개' }
function normalizePost(row) {
  const attachment = row.attachments?.[0]
  return { ...row, id: String(row.id), title: row.question ?? row.title,
    body: row.content ?? '', answer: row.answer ?? '',
    status: props.section === 'faq' ? (row.status === 'PUBLISHED' ? '공개' : '비공개') : postStatus[row.status],
    date: dateLabel(row.createdAt), attachment: attachment?.fileName ?? '',
    attachmentId: attachment?.id, pinned: row.isPinned ? '고정' : '—', views: '—', downloads: '—' }
}
async function loadSection(requestedPage = 0) {
  const request = ++sectionRequest
  loading.value = true
  apiError.value = ''
  try {
    if (postKind.value) {
      // 게시물은 서버에서 검색과 상태 필터를 적용한 페이지 하나만 받는다.
      const result = await adminRequest('get', postPath(), {
        params: {
          page: requestedPage,
          size: postPageSize,
          ...(appliedKeyword.value.trim() ? { keyword: appliedKeyword.value.trim() } : {}),
          ...(status.value ? { status: ({ '초안': 'DRAFT', '게시 중': 'PUBLISHED', '공개': 'PUBLISHED', '비공개': 'HIDDEN' })[status.value] } : {}),
        },
      })
      if (request !== sectionRequest) return
      postRows.value = (result.content ?? []).map(normalizePost)
      postPage.value = result.page ?? requestedPage
      postPages.value = result.totalPages ?? 0
      postTotal.value = result.totalElements ?? 0
    }
    else if (props.section === 'inquiries') {
      const inquiryStatus = { '답변 완료': 'ANSWERED', '답변 대기': 'RECEIVED' }
      await inquiries.load(requestedPage, {
        ...(tab.value ? { status: inquiryStatus[tab.value] } : {}),
        ...(status.value ? { status: inquiryStatus[status.value] ?? status.value } : {}),
        ...(category.value ? { category: category.value } : {}),
        ...(appliedKeyword.value.trim() ? { keyword: appliedKeyword.value.trim() } : {}),
      })
      apiError.value = inquiries.error
    }
    else if (props.section === 'members') {
      liveMembers.value = (await adminList('/members', { role: 'USER' })).map(row => ({
        ...row, id: String(row.id), phone: row.phoneNumber ?? '—', date: '—',
        status: ({ ACTIVE: '정상', SUSPENDED: '정지', WITHDRAWN: '탈퇴' })[row.status] ?? row.status,
      }))
    } else if (props.section === 'reservations') {
      if (isRefunds.value) {
        const refundStatus = { '처리 대기': 'REQUESTED', '처리 중': 'PROCESSING', '환불 완료': 'COMPLETED', '처리 실패': 'FAILED', '반려': 'REJECTED' }
        await reservations.loadRefunds(requestedPage, status.value ? { status: refundStatus[status.value] ?? status.value } : {})
      } else {
        const reservationStatus = { '예약 확정': 'CONFIRMED', 대기: 'PENDING', '취소 완료': 'CANCELLED', '부분 취소': 'PARTIALLY_CANCELLED', '이용 완료': 'COMPLETED', 만료: 'EXPIRED' }
        await reservations.loadReservations(requestedPage, {
          ...(status.value ? { status: reservationStatus[status.value] ?? status.value } : {}),
          ...(appliedKeyword.value.trim() ? { keyword: appliedKeyword.value.trim() } : {}),
        }, props.fieldAdmin)
      }
      apiError.value = reservations.error || (isRefunds.value ? reservations.refundError : '')
    }
  } catch (e) { if (request === sectionRequest) apiError.value = adminError(e) }
  finally { if (request === sectionRequest) loading.value = false }
}

const postPage = ref(0)
const postPageSize = 10
const postPages = ref(0)
const postTotal = ref(0)
const postDraft = ref(null)
const attachmentFile = ref(null)
const attachmentError = ref('')
const savingPost = ref(false)
const postDeleteDialog = ref(null)
const postToDelete = ref(null)
const memberStatusDialog = ref(null)
const memberStatusTarget = ref(null)
const memberStatusError = ref('')
const page = computed(() => {
  const definition = adminPages[props.section]
  if (postKind.value) return { ...definition, rows: postRows.value }
  if (props.section === 'inquiries') return { ...definition, rows: inquiries.rows }
  if (props.section === 'reservations') return isRefunds.value
    ? { ...definition, rows: reservations.refunds } : { ...definition, rows: reservations.rows }
  if (props.section === 'members') return { ...definition, rows: liveMembers.value }
  return definition
})
const bookingTabs = computed(() => [
  { label: props.fieldAdmin ? '담당 기항지 예약' : '전체 예약', value: '' },
  ...(!props.siteAdmin && !props.fieldAdmin ? [
    { label: '취소 요청', value: 'cancellations' },
    { label: '환불 관리', value: 'refunds' },
  ] : []),
])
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
  '취소 요청': 'amber', '처리 대기': 'amber', '답변 대기': 'blue', 정지: 'red', 초안: 'amber', 비공개: 'amber',
}
const keyword = ref('')
const appliedKeyword = ref('')
const status = ref('')
const category = ref('')
const payment = ref('')
const startDate = ref('')
const endDate = ref('')
const selectedId = ref('')
const memberTab = ref('profile')
const answer = ref('')
const editingAnswer = ref(false)
const feedback = ref('')
const tabs = computed(() => {
  if (props.section === 'reservations') return bookingTabs.value
  if (props.section === 'inquiries') return inquiryTabs
  return []
})
const tab = computed(() => tabs.value.find(item => item.value === route.query.filter)?.value ?? '')
const statusOptions = computed(() => postKind.value
  ? (props.section === 'faq' ? ['공개', '비공개'] : ['초안', '게시 중', '비공개'])
  : [...new Set(page.value.rows.map(row => row.status))])
const categoryOptions = computed(() => [...new Set(page.value.rows.map(row => row.category).filter(Boolean))])
const paymentOptions = computed(() => [...new Set(reservations.rows.map(row => row.payment))])
const hasDates = computed(() => ['reservations', 'members'].includes(props.section))
const hasDetails = computed(() => Boolean(postKind.value) || ['reservations', 'inquiries', 'members'].includes(props.section))
const isRefunds = computed(() => props.section === 'reservations' && tab.value === 'refunds')
const serverPage = computed(() => props.section === 'inquiries'
  ? { page: inquiries.page, totalPages: inquiries.totalPages, total: inquiries.total }
  : isRefunds.value
    ? { page: reservations.refundPage, totalPages: reservations.refundPages, total: reservations.refundTotal }
    : { page: reservations.reservationPage, totalPages: reservations.reservationPages, total: reservations.reservationTotal })
watch([() => props.section, tab, appliedKeyword, status, category], ([section]) => {
  if (['inquiries', 'reservations'].includes(section)) void loadSection(0)
  else void loadSection()
}, { immediate: true })
const columns = computed(() => {
  if (isRefunds.value) return [['id', '환불 번호'], ['paymentId', '결제 번호'], ['amount', '취소 금액'], ['refundAmount', '환불 금액'], ['refund', '환불 상태'], ['date', '요청일']]
  if (props.section === 'members') return [['id', '회원번호'], ['name', '이름'], ['email', '이메일'], ['role', '역할'], ['status', '회원 상태']]
  if (props.section === 'notices') return [['title', '제목'], ['category', '분류'], ['status', '게시 상태'], ['date', '등록일']]
  if (props.section === 'resources') return [['title', '제목'], ['category', '분류'], ['status', '게시 상태'], ['date', '등록일']]
  if (props.section === 'reservations') return [['reservationNumber', '예약번호'], ['kind', '예약 구분'], ['name', '예약자'], ['date', '예약일'], ['status', '예약 상태']]
  return page.value.columns.filter(([key]) => key !== 'refund' && !(props.section === 'reservations' && key === 'payment'))
})
const dateError = computed(() => startDate.value && endDate.value && startDate.value > endDate.value)
const rows = computed(() => {
  if (dateError.value) return []

  const term = appliedKeyword.value.trim().toLocaleLowerCase()
  return page.value.rows.filter(row => {
    if (props.section === 'reservations') {
      if (tab.value === 'cancellations' && row.status !== '취소 요청') return false

      if (payment.value && row.payment !== payment.value) return false
    }
    if (props.section === 'inquiries' && !tab.value && status.value && row.status !== status.value) return false
    if (!postKind.value && props.section !== 'inquiries' && status.value && (isRefunds.value ? row.refund : row.status) !== status.value) return false
    if (!postKind.value && category.value && row.category !== category.value) return false

    const date = row.date.slice(0, 10).replaceAll('.', '-')
    if (startDate.value && date < startDate.value) return false
    if (endDate.value && date > endDate.value) return false
    if (postKind.value || ['inquiries', 'reservations'].includes(props.section)) return true
    return [row.id, row.title, row.name, row.email, row.reservationNumber].some(value => value?.toLocaleLowerCase().includes(term))
  })
})
const totalPostPages = computed(() => postPages.value)
const visibleRows = computed(() => rows.value)
const dropdownOptions = values => [{ label: '전체', value: '' }, ...values.map(value => ({ label: value, value }))]
const selected = computed(() => visibleRows.value.find(row => row.id === selectedId.value) ?? visibleRows.value[0])
const memberHistory = ref([])
const historyError = ref('')
const historyPage = ref(0)
const historyPages = ref(0)

async function loadMemberHistory(target = 0, signal) {
  const id = selected.value?.id
  const tab = memberTab.value
  if (!id || tab === 'profile') return
  historyError.value = ''
  try {
    // 회원 ID를 서버에 전달해 해당 회원의 이력만 조회한다.
    const result = await adminRequest('get', tab === 'reservations' ? '/reservations' : '/inquiries', {
      signal, params: { memberId: id, page: target, size: 10 },
    })
    if (signal?.aborted || selected.value?.id !== id || memberTab.value !== tab) return
    memberHistory.value = (result.content ?? []).map(row => ({
      id: String(row.id), title: row.title ?? row.reservationNumber, status: row.status,
    }))
    historyPage.value = result.page ?? target
    historyPages.value = result.totalPages ?? 0
  } catch (e) { if (!signal?.aborted) historyError.value = adminError(e) }
}

watch([() => selected.value?.id, memberTab], ([id, tab], _, onCleanup) => {
  memberHistory.value = []
  historyError.value = ''
  historyPage.value = 0
  historyPages.value = 0
  if (props.section !== 'members' || !id || tab === 'profile') return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  void loadMemberHistory(0, controller.signal)
})
const detailFields = computed(() => {
  if (isRefunds.value) return [['paymentId', '결제 번호'], ['amount', '취소 금액'], ['fee', '수수료'], ['refundAmount', '환불 금액'], ['refund', '환불 상태']]
  if (props.section === 'members') {
    return [['id', '회원번호'], ['name', '이름'], ['email', '이메일'], ['phone', '연락처'], ['date', '가입일'], ['status', '회원 상태']]
  }
  const fields = [
    ['reservationNumber', '예약번호'], ['kind', '예약 구분'], ['name', '예약자명'], ['date', '예약일'],
    ['status', '예약 상태'],
  ]
  if (selected.value?.refundAmount) fields.push(['fee', '취소 수수료'], ['refundAmount', '환불 금액'])
  return fields
})

watch(tab, () => {
  status.value = ''
  selectedId.value = ''
  feedback.value = ''
  if (props.section === 'reservations') apiError.value = tab.value === 'refunds' ? reservations.refundError : reservations.error
})

watch(() => selected.value?.id, () => {
  answer.value = ''
  editingAnswer.value = false
  memberTab.value = 'profile'
})

watch([() => selected.value?.id, isRefunds], async ([id, refunds], _, onCleanup) => {
  reservationDetail.value = null
  if (props.section !== 'reservations' || !id || refunds) return
  let active = true
  onCleanup(() => { active = false })
  try {
    const detail = await adminRequest('get', (props.fieldAdmin ? '/field-reservations/' : '/reservations/') + id)
    if (active) reservationDetail.value = detail
  } catch (e) { if (active) feedback.value = adminError(e) }
}, { immediate: true })

function tabTarget(value) {
  return {
    name: route.name,
    query: { section: props.section, ...(value ? { filter: value } : {}) },
  }
}

function clearFilters() {
  keyword.value = ''
  appliedKeyword.value = keyword.value
  status.value = ''
  category.value = ''
  payment.value = ''
  startDate.value = ''
  endDate.value = ''
}

function pending(label) {
  feedback.value = label + ' 기능은 서버 연동 준비 중이에요.'
}

// 2. 회원 상태 열기
async function openMemberStatus(row) {
  memberStatusTarget.value = { id: row.id, name: row.name, next: row.status === '정지' ? '정상' : '정지' }
  memberStatusError.value = ''
  await nextTick()
  if (memberStatusDialog.value && !memberStatusDialog.value.open) memberStatusDialog.value.showModal()
}
async function confirmMemberStatus() {
  const target = memberStatusTarget.value
  if (!target) return
  try {
    await adminRequest('patch', '/members/' + target.id + '/status', {
      data: { status: target.next === '정지' ? 'SUSPENDED' : 'ACTIVE' },
    })
    await loadSection()
    memberStatusDialog.value.close()
    feedback.value = '회원 상태를 변경했어요.'
  } catch (e) { memberStatusError.value = adminError(e) }
}
async function cancelOnsiteReservation(row) {
  if (!window.confirm('이 현장 예약을 취소할까요? 결제된 금액은 기존 환불 절차로 접수됩니다.')) return
  try {
    await adminRequest('post', '/reservations/' + encodeURIComponent(row.id) + '/cancel', { data: {} })
    await loadSection(reservations.reservationPage)
    feedback.value = '예약 취소가 완료됐습니다. 결제된 예약은 환불 상태를 확인해 주세요.'
  } catch (e) { feedback.value = adminError(e) }
}
async function completeRefund(row) {
  try {
    await reservations.completeRefund(row.refundId)
    feedback.value = '환불 처리 결과를 갱신했어요.'
  } catch (e) { feedback.value = adminError(e) }
}

function openAnswerEditor() {
  answer.value = selected.value.answer
  editingAnswer.value = true
}

async function submitAnswer() {
  const item = selected.value
  const text = answer.value.trim()
  if (!item || !text) return

  try {
    await inquiries.saveAnswer(item.id, text, editingAnswer.value || Boolean(item.answer))
  } catch (error) {
    feedback.value = adminError(error)
    return
  }
  editingAnswer.value = false
  if (tab.value === '답변 대기') {
    await router.replace({
      name: route.name,
      query: { ...route.query, filter: '답변 완료', item: item.id },
    })
  }
  if (status.value && status.value !== '답변 완료') status.value = ''
  selectedId.value = item.id
  feedback.value = item.answer ? '답변을 수정했어요.' : '답변을 등록했어요.'
}

async function openPostEditor(row) {
  const { bodyKey, initial } = postKind.value
  attachmentFile.value = null
  attachmentError.value = ''
  if (row) {
    try { row = normalizePost(await adminRequest('get', postPath() + '/' + row.id)) }
    catch (e) { feedback.value = adminError(e); return }
  }
  postDraft.value = row
    ? { [bodyKey]: '', ...row }
    : { ...initial, title: '', [bodyKey]: '', isPinned: false }
  if (!row && props.section === 'faq') postDraft.value.category = category.value || '기타'
  await nextTick()
  if (row) selectedId.value = row.id
}

async function savePost() {
  const draft = postDraft.value
  const { bodyKey } = postKind.value
  if (savingPost.value || !draft?.title.trim() || !draft[bodyKey].trim()) return
  const status = ({ '초안': 'DRAFT', '게시 중': 'PUBLISHED', '공개': 'PUBLISHED', '비공개': 'HIDDEN' })[draft.status]
  const data = props.section === 'faq'
    ? { question: draft.title.trim(), answer: draft.answer.trim(), category: draft.category, status }
    : { title: draft.title.trim(), content: draft.body.trim(), category: draft.category || '기타', status }
  if (props.section === 'notices') data.isPinned = Boolean(draft.isPinned)
  savingPost.value = true
  attachmentError.value = ''
  try {
    const result = await adminRequest(draft.id ? 'patch' : 'post',
      postPath() + (draft.id ? '/' + draft.id : ''), { data })
    if (attachmentFile.value) {
      const form = new FormData()
      form.append('file', attachmentFile.value)
      try {
        await adminRequest('post', '/attachments', { params: { resourceId: result.id }, data: form })
        if (draft.attachmentId) {
          try { await adminRequest('delete', '/attachments/' + draft.attachmentId) }
          catch (e) {
            attachmentError.value = '새 파일은 등록됐지만 이전 파일을 제거하지 못했어요. ' + adminError(e)
            await loadSection()
            return
          }
        }
      } catch (e) {
        draft.id = String(result.id)
        attachmentError.value = '게시물은 저장됐지만 파일 업로드에 실패했어요. ' + adminError(e)
        await loadSection()
        return
      }
    }
    await loadSection()
    clearFilters()
    selectedId.value = String(result.id)
    feedback.value = '저장했어요.'
    postDraft.value = null
  } catch (e) { attachmentError.value = adminError(e) }
  finally { savingPost.value = false }
}
function chooseAttachment(event) {
  attachmentFile.value = event.target.files[0] ?? null
  attachmentError.value = ''
  // 첨부 서비스와 동일하게 파일 한 건의 크기를 확인한다.
  if (attachmentFile.value && (attachmentFile.value.size < 1 || attachmentFile.value.size > 1048576)) {
    attachmentFile.value = null
    event.target.value = ''
    attachmentError.value = '첨부파일은 비어 있지 않은 1 MiB 이하의 파일이어야 합니다.'
  }
}
async function downloadAttachment(row) {
  try {
    const blob = await adminRequest('get', '/attachments/' + row.attachmentId + '/download', { responseType: 'blob' })
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = row.attachment
    link.click()
    window.setTimeout(() => URL.revokeObjectURL(url), 10000)
  } catch (e) { feedback.value = adminError(e) }
}
async function openPostDelete(row) {
  postToDelete.value = { id: row.id, title: row.title }
  await nextTick()
  if (postDeleteDialog.value && !postDeleteDialog.value.open) postDeleteDialog.value.showModal()
}

async function deletePost() {
  const id = postToDelete.value?.id
  if (!id) return
  try {
    await adminRequest('delete', postPath() + '/' + id)
    await loadSection()
    selectedId.value = ''
    feedback.value = '삭제했어요.'
    postDeleteDialog.value.close()
  } catch (e) { feedback.value = adminError(e); postDeleteDialog.value.close() }
}
async function loadSelectedDetail(id) {
  if (!id || !postKind.value) return
  const sequence = ++detailRequest.value
  try {
    const detail = normalizePost(await adminRequest('get', postPath() + '/' + id))
    if (sequence !== detailRequest.value || selected.value?.id !== id) return
    postRows.value = postRows.value.map(row => row.id === id ? detail : row)
  } catch (e) { if (sequence === detailRequest.value) feedback.value = adminError(e) }
}
watch(() => selected.value?.id, loadSelectedDetail, { immediate: true })
async function exportCsv() {
  if (!postKind.value) {
    downloadAdminCsv('rampway-' + props.section, columns.value, rows.value)
    return
  }
  // 전체 CSV 요청에서만 모든 게시물 페이지를 읽는다.
  try {
    const data = []
    let page = 0
    let pages = 1
    while (page < pages) {
      const result = await adminRequest('get', postPath(), {
        params: {
          page, size: 100,
          ...(appliedKeyword.value.trim() ? { keyword: appliedKeyword.value.trim() } : {}),
          ...(status.value ? { status: ({ '초안': 'DRAFT', '게시 중': 'PUBLISHED', '공개': 'PUBLISHED', '비공개': 'HIDDEN' })[status.value] } : {}),
        },
      })
      data.push(...(result.content ?? []).map(normalizePost))
      pages = result.totalPages ?? 0
      page += 1
    }
    downloadAdminCsv('rampway-' + props.section, columns.value, data)
  } catch (error) { feedback.value = adminError(error) }
}

// 3. 이력 열기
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
  <div class="admin-section-page" :class="{ 'site-resource-section': siteAdmin && section === 'resources' }">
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
      <UiSearchBar v-model="keyword" class="admin-search" :placeholder="page.search"
          @search="appliedKeyword = keyword" />
      <label v-if="!postKind && categoryOptions.length">
        분류
        <UiDropdown v-model="category" :label="category || '전체'" :options="dropdownOptions(categoryOptions)" />
      </label>
      <label v-if="statusLabels[section]">
        {{ isRefunds ? '환불 상태' : statusLabels[section] }}
        <UiDropdown v-model="status" :label="status || '전체'"
          :options="dropdownOptions(isRefunds ? ['처리 대기', '환불 완료'] : statusOptions)" />
      </label>
      <label v-if="section === 'reservations' && !isRefunds">
        결제 상태
        <UiDropdown v-model="payment" :label="payment || '전체'" :options="dropdownOptions(paymentOptions)" />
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
      <button v-if="page.action" class="admin-action" type="button" @click="openPostEditor()">
        <VIcon icon="mdi-plus" size="18" /> {{ page.action }}
      </button>
    </div>
    <p v-if="apiError" class="admin-panel admin-feedback" role="alert">{{ apiError }} <button class="admin-outline" @click="loadSection()">다시 조회</button></p>
    <p v-if="dateError" role="alert">종료일은 시작일과 같거나 이후여야 해요.</p>
    <p v-if="feedback" class="admin-panel admin-feedback" role="status">{{ feedback }}</p>

    <div class="admin-section-grid" :class="{ 'admin-with-detail': hasDetails && (selected || postDraft) }">
      <section class="admin-panel">
        <div class="admin-panel-heading">
          <h2>{{ isRefunds ? '환불 목록' : page.title }} <small>{{ ['inquiries', 'reservations'].includes(section) ? serverPage.total.toLocaleString('ko-KR') : postKind ? postTotal.toLocaleString('ko-KR') : rows.length }}건</small></h2>
          <button class="admin-outline" type="button" :disabled="loading || !rows.length" @click="exportCsv">CSV 다운로드</button>
        </div>
        <div class="admin-table-scroll">
          <table>
            <thead>
              <tr>
                <th v-for="[key, label] in columns" :key="key" :data-column="key" scope="col">{{ label }}</th>
                <th v-if="page.action" data-column="actions" scope="col">관리</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in visibleRows" :key="row.id" :class="{ 'admin-selected': hasDetails && selected?.id === row.id }">
                <td v-for="[key] in columns" :key="key" :data-column="key">
                  <button
                    v-if="hasDetails && key === (postKind ? 'title' : columns[0][0])"
                    class="admin-row-button"
                    type="button"
                    :aria-pressed="selected?.id === row.id"
                    @click="selectedId = row.id"
                  >
                    <span v-if="row.pinned === '고정'" class="admin-pin-mark">고정</span> {{ row[key] }}
                  </button>
                  <span v-else-if="['status', 'payment', 'refund'].includes(key)" class="admin-pill" :class="tones[row[key]]">
                    {{ row[key] }}
                  </span>
                  <template v-else>{{ key === 'attachment' ? row[key] || '—' : row[key] }}</template>
                </td>
                <td v-if="page.action">
                  <div class="admin-row-actions">
                    <button v-if="section === 'resources' && row.attachmentId" type="button" class="admin-outline"
                      @click="downloadAttachment(row)">
                      다운로드
                    </button>
                    <button type="button" class="admin-outline" @click="openPostEditor(row)">수정</button>
                    <button type="button" class="admin-outline admin-delete"
                      @click="openPostDelete(row)">삭제</button>
                  </div>
                </td>
              </tr>
              <tr v-if="!rows.length">
                <td :colspan="columns.length + Number(Boolean(page.action))">조건에 맞는 항목이 없어요.</td>
              </tr>
            </tbody>
          </table>
        </div>
        <PaginationBar v-if="['inquiries', 'reservations'].includes(section) && serverPage.totalPages > 1"
          :page="serverPage.page" :total-pages="serverPage.totalPages"
          :first="serverPage.page === 0 || loading" :last="serverPage.page + 1 >= serverPage.totalPages || loading"
          @change-page="loadSection" />
        <PaginationBar v-else-if="postKind && totalPostPages > 1" :page="postPage" :total-pages="totalPostPages"
          :first="postPage === 0" :last="postPage >= totalPostPages - 1" @change-page="loadSection" />
      </section>

      <section v-if="hasDetails && selected && !postDraft" class="admin-panel admin-detail">
        <template v-if="section === 'inquiries'">
          <h2>{{ selected.title }}</h2>
          <p class="admin-detail-meta">
            {{ selected.category }} · {{ selected.date }}
            <span class="admin-pill" :class="tones[selected.status]">{{ selected.status }}</span>
          </p>
          <p class="admin-inquiry-body">{{ selected.body }}</p>
          <template v-if="selected.answer && !editingAnswer">
            <h3>답변 내용</h3>
            <p class="admin-post-body">{{ selected.answer }}</p>
            <button type="button" class="admin-outline" @click="openAnswerEditor">답변 수정</button>
          </template>
          <form v-else class="admin-answer" @submit.prevent="submitAnswer">
            <label>
              답변 내용
              <textarea v-model.trim="answer" rows="5" maxlength="5000" required placeholder="답변 내용을 입력하세요." />
            </label>
            <div class="admin-row-actions">
              <button v-if="editingAnswer" class="admin-outline" type="button" @click="editingAnswer = false">취소</button>
              <button class="admin-action" type="submit">{{ editingAnswer ? '수정 저장' : '답변 등록' }}</button>
            </div>
          </form>
        </template>

        <template v-else-if="postKind">
          <div class="admin-panel-heading">
            <h2>{{ postKind.label }} 상세</h2>
            <button v-if="!postDraft" type="button" class="admin-outline" @click="openPostEditor(selected)">수정</button>
          </div>
          <p class="admin-detail-meta">
            <span v-if="selected.category">{{ selected.category }}</span>
            <span v-if="selected.date !== '—'">{{ selected.date }}</span>
            <span class="admin-pill" :class="tones[selected.status]">{{ selected.status }}</span>
            <span v-if="selected.pinned === '고정'" class="admin-pill blue">상단 고정</span>
          </p>
          <h3 class="admin-inquiry-body">{{ selected.title }}</h3>
          <h3>{{ postKind.bodyLabel }}</h3>
          <p class="admin-post-body">{{ selected[postKind.bodyKey] || '등록된 내용이 없어요.' }}</p>
          <div v-if="section === 'resources' && selected.attachment" class="admin-row-actions admin-attachment">
            <span>첨부파일 · {{ selected.attachment }}</span>
            <button v-if="selected.attachmentId" type="button" class="admin-outline"
              @click="downloadAttachment(selected)">다운로드</button>
          </div>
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
              <dd>
                <span v-if="['status', 'payment', 'refund'].includes(key)" class="admin-pill" :class="tones[selected[key]]">
                  {{ selected[key] }}
                </span>
                <template v-else>{{ selected[key] }}</template>
              </dd>
            </div>
          </dl>
          <template v-if="section === 'reservations' && !isRefunds && reservationDetail">
            <h3>승객</h3>
            <p v-for="person in reservationDetail.passengers" :key="person.id">{{ person.name }} · {{ person.status }}</p>
            <h3>차량</h3>
            <p v-for="vehicle in reservationDetail.vehicles" :key="vehicle.id">{{ vehicle.plateNumber }} · {{ vehicle.status }}</p>
            <h3>결제</h3>
            <p v-for="payment in reservationDetail.payments" :key="payment.paymentId">
              {{ Number(payment.amount).toLocaleString('ko-KR') }}원 · {{ payment.status }}
            </p>
          </template>
          <ul v-else-if="memberHistory.length" class="admin-list">
            <li v-for="row in memberHistory" :key="row.id" class="admin-list-row">
              <button type="button" class="admin-row-button" @click="openHistory(row)">{{ row.title || row.id }}</button>
              <span>{{ row.status }}</span>
            </li>
          </ul>
          <p v-else>{{ historyError || '표시할 이력이 없어요.' }}</p>
          <PaginationBar v-if="section === 'members' && memberTab !== 'profile' && historyPages > 1"
            :page="historyPage" :total-pages="historyPages" :first="historyPage === 0"
            :last="historyPage + 1 >= historyPages" @change-page="loadMemberHistory" />
          <button v-if="section === 'members'" type="button"
            :class="selected.status === '정지' ? 'admin-outline' : 'admin-outline admin-delete'"
            @click="openMemberStatus(selected)">
            {{ selected.status === '정지' ? '정지 해제' : '회원 정지' }}
          </button>
          <button v-if="section === 'reservations' && !isRefunds && !siteAdmin && selected.bookingChannel === 'ONSITE' && ['예약 확정', '대기'].includes(selected.status)"
            class="admin-outline admin-delete" type="button" @click="cancelOnsiteReservation(selected)">
            현장 예약 취소
          </button>
          <button v-if="isRefunds && selected.refund === '처리 대기'"
            class="admin-action" type="button" @click="completeRefund(selected)">
            환불 처리
          </button>
        </template>
      </section>
    <section v-if="postKind && postDraft" class="admin-panel admin-detail">
      <form v-if="postDraft" class="admin-answer admin-inline-editor" @submit.prevent="savePost">
        <h2 id="admin-post-editor-title">{{ postKind.label }} {{ postDraft.id ? '수정' : '등록' }}</h2>
        <div class="admin-filters">
          <label class="admin-search">
            분류
            <input v-model.trim="postDraft.category" maxlength="40" placeholder="분류 입력" />
          </label>
          <label>
            {{ statusLabels[section] }}
            <UiDropdown v-model="postDraft.status" :label="postDraft.status"
              :options="(section === 'faq' ? ['비공개', '공개'] : ['초안', '게시 중', '비공개']).map(value => ({ label: value, value }))" />
          </label>
        </div>
        <label>
          {{ section === 'faq' ? '질문' : '제목' }}
          <input v-model.trim="postDraft.title" class="admin-faq-question" autofocus required maxlength="200" />
        </label>
        <label>
          {{ postKind.bodyLabel }}
          <textarea v-model.trim="postDraft[postKind.bodyKey]" required maxlength="5000" rows="7" />
        </label>
        <label v-if="section === 'resources'">
          {{ postDraft.attachment ? '첨부파일 교체' : '첨부파일' }}
          <input type="file" :disabled="savingPost" @change="chooseAttachment" />
          <small>파일 한 건당 최대 1 MiB(1,048,576바이트)까지 첨부할 수 있습니다. 파일명은 255자 이하로 입력해 주세요.</small>
          <small v-if="postDraft.attachment && !attachmentFile">현재 첨부파일 · {{ postDraft.attachment }}</small>
        </label>
        <label v-if="section === 'notices'" class="admin-pin-check">
          <input v-model="postDraft.isPinned" type="checkbox" /> 상단 고정
        </label>
        <p v-if="attachmentError" class="ui-field-error" role="alert">{{ attachmentError }}</p>
        <div class="admin-row-actions">
          <button type="button" class="admin-outline" :disabled="savingPost" @click="postDraft = null; attachmentError = ''">취소</button>
          <button type="submit" class="admin-action" :disabled="savingPost">{{ savingPost ? '저장 중' : '저장' }}</button>
        </div>
      </form>
    </section>
    </div>
    <dialog v-if="section === 'members'" ref="memberStatusDialog" class="admin-panel admin-faq-dialog admin-faq-confirm"
      aria-labelledby="admin-member-status-title" aria-describedby="admin-member-status-description" @close="memberStatusTarget = null">
      <form v-if="memberStatusTarget" class="admin-answer" @submit.prevent="confirmMemberStatus">
        <h2 id="admin-member-status-title">{{ memberStatusTarget.next === '정지' ? '회원을 정지할까요?' : '회원 정지를 해제할까요?' }}</h2>
        <p class="admin-detail-highlight">{{ memberStatusTarget.name }} · {{ memberStatusTarget.id }}</p>
        <p id="admin-member-status-description">회원 상태가 {{ memberStatusTarget.next }}으로 바뀌어요.</p>
        <p v-if="memberStatusError" class="ui-field-error" role="alert">{{ memberStatusError }}</p>
        <div class="admin-row-actions">
          <button type="button" class="admin-outline" autofocus @click="memberStatusDialog.close()">취소</button>
          <button type="submit" class="admin-action" :class="{ 'admin-danger-action': memberStatusTarget.next === '정지' }">
            {{ memberStatusTarget.next === '정지' ? '회원 정지' : '정지 해제' }}
          </button>
        </div>
      </form>
    </dialog>
    <dialog v-if="postKind" ref="postDeleteDialog" class="admin-panel admin-faq-dialog admin-faq-confirm"
      aria-labelledby="admin-post-delete-title" aria-describedby="admin-post-delete-description" @close="postToDelete = null">
      <form v-if="postToDelete" class="admin-answer" @submit.prevent="deletePost">
        <h2 id="admin-post-delete-title">선택한 {{ postKind.label }} 항목을 삭제할까요?</h2>
        <p class="admin-detail-highlight">{{ postToDelete.title }}</p>
        <p id="admin-post-delete-description">삭제한 항목은 목록과 상세 화면에서 사라져요.</p>
        <div class="admin-row-actions">
          <button type="button" class="admin-outline" autofocus @click="postDeleteDialog.close()">취소</button>
          <button type="submit" class="admin-action admin-danger-action">삭제</button>
        </div>
      </form>
    </dialog>
  </div>
</template>

<style scoped>
/* 자료실 목록의 제목은 왼쪽에 두고 관리 버튼은 한 줄로 배치한다. */
.site-resource-section .admin-table-scroll table {
  min-width: 650px;
  table-layout: auto;
}
.site-resource-section .admin-table-scroll :is(th, td) {
  padding: 12px 10px;
  text-align: center;
}
.site-resource-section .admin-table-scroll :is(th, td)[data-column='title'] {
  text-align: left;
  width: auto;
  min-width: 150px;
}
.site-resource-section .admin-table-scroll .admin-row-button { text-align: left; }
.site-resource-section .admin-table-scroll th[data-column='actions'] { width: 1%; }
.site-resource-section .admin-table-scroll .admin-row-actions {
  display: flex;
  flex-wrap: nowrap;
  gap: 5px;
}
.site-resource-section .admin-table-scroll .admin-outline {
  padding: 5px 9px;
  min-height: 34px;
  font-size: 13px;
  white-space: nowrap;
}
.site-resource-section .admin-answer small {
  display: block;
  line-height: 1.5;
  color: rgb(var(--v-theme-muted));
}
@media (max-width: 1300px) {
  .site-resource-section .admin-with-detail { grid-template-columns: minmax(0, 1fr); }
}
</style>
