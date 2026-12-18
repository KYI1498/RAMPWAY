<script setup>
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import { computed, nextTick, ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { VIcon } from 'vuetify/components'
import { adminPages, sampleMemberHistory } from './admin-pages'
import { useAdminInquiries } from './adminInquiries'
import { useAdminReservations } from './adminReservations'
import { getResourceAttachment, removeResourceAttachment, saveResourceAttachment } from './resourceAttachments'

const props = defineProps({ section: { type: String, required: true } })
const route = useRoute()
const router = useRouter()
const inquiries = useAdminInquiries()
const reservations = useAdminReservations()
const postKinds = {
  faq: { label: 'FAQ', bodyLabel: '답변', bodyKey: 'answer', initial: { category: '', status: '비공개' } },
  notices: { label: '공지사항', bodyLabel: '본문', bodyKey: 'body', initial: { status: '초안', pinned: '—', views: 0 } },
  resources: { label: '자료', bodyLabel: '자료 설명', bodyKey: 'body', initial: { status: '초안', attachment: '', downloads: 0 } },
}
const postKind = computed(() => postKinds[props.section])
const postStorageKey = `rampway-admin-${props.section}-preview`
const postRows = ref(loadPostRows())
const postDialog = ref(null)
const postDraft = ref(null)
const attachmentFile = ref(null)
const attachmentError = ref('')
const savingPost = ref(false)
const postDeleteDialog = ref(null)
const postToDelete = ref(null)
const memberStatusKey = 'rampway-admin-member-status-preview'
const memberStatuses = ref(loadMemberStatuses())
const memberStatusDialog = ref(null)
const memberStatusTarget = ref(null)
const memberStatusError = ref('')
const page = computed(() => {
  const definition = adminPages[props.section]
  if (postKind.value) return { ...definition, rows: postRows.value }
  if (props.section === 'inquiries') return { ...definition, rows: inquiries.rows }
  if (props.section === 'reservations') return { ...definition, rows: reservations.rows }
  if (props.section === 'members') {
    return { ...definition, rows: definition.rows.map(row => ({
      ...row, status: memberStatuses.value[row.id] ?? row.status,
    })) }
  }
  return definition
})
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
  if (props.section === 'reservations') return bookingTabs
  if (props.section === 'inquiries') return inquiryTabs
  return []
})
const tab = computed(() => tabs.value.find(item => item.value === route.query.filter)?.value ?? '')
const statusOptions = computed(() => [...new Set(page.value.rows.map(row => row.status))])
const categoryOptions = computed(() => [...new Set(page.value.rows.map(row => row.category).filter(Boolean))])
const paymentOptions = computed(() => [...new Set(reservations.rows.map(row => row.payment))])
const hasDates = computed(() => ['reservations', 'members'].includes(props.section))
const hasDetails = computed(() => Boolean(postKind.value) || ['reservations', 'inquiries', 'members'].includes(props.section))
const isRefunds = computed(() => props.section === 'reservations' && tab.value === 'refunds')
const columns = computed(() => page.value.columns.filter(([key]) => key !== 'refund' || isRefunds.value))
const dateError = computed(() => startDate.value && endDate.value && startDate.value > endDate.value)
const rows = computed(() => {
  if (dateError.value) return []

  const term = appliedKeyword.value.trim().toLocaleLowerCase()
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
  const history = memberTab.value === 'inquiries' ? inquiries.rows : reservations.rows
  return history.filter(row => ids.includes(row.id))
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
  editingAnswer.value = false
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

function loadMemberStatuses() {
  try {
    const saved = JSON.parse(localStorage.getItem(memberStatusKey))
    return Object.fromEntries(adminPages.members.rows.flatMap(({ id }) =>
      ['정상', '정지'].includes(saved?.[id]) ? [[id, saved[id]]] : [],
    ))
  } catch {
    return {}
  }
}

async function openMemberStatus(row) {
  memberStatusTarget.value = { id: row.id, name: row.name, next: row.status === '정지' ? '정상' : '정지' }
  memberStatusError.value = ''
  await nextTick()
  if (memberStatusDialog.value && !memberStatusDialog.value.open) memberStatusDialog.value.showModal()
}

function confirmMemberStatus() {
  const target = memberStatusTarget.value
  if (!target) return
  const next = { ...memberStatuses.value, [target.id]: target.next }
  try {
    localStorage.setItem(memberStatusKey, JSON.stringify(next))
  } catch {
    memberStatusError.value = '회원 상태를 브라우저에 저장하지 못했어요. 다시 시도해 주세요.'
    return
  }
  memberStatuses.value = next
  if (status.value && status.value !== target.next) status.value = ''
  selectedId.value = target.id
  feedback.value = target.next === '정지' ? '회원 상태를 정지로 변경했어요.' : '회원 정지를 해제했어요.'
  memberStatusDialog.value.close()
}

async function approveCancellation(row) {
  try {
    reservations.approveCancellation(row.id)
  } catch {
    feedback.value = '취소 상태를 브라우저에 저장하지 못했어요.'
    return
  }
  if (tab.value === 'cancellations') {
    await router.replace({ name: route.name, query: { section: 'reservations', item: row.id } })
  }
  status.value = ''
  selectedId.value = row.id
  const updated = reservations.rows.find(item => item.id === row.id)
  feedback.value = updated.refund === '처리 대기'
    ? '취소를 승인했어요. 환불 관리에서 처리할 수 있어요.'
    : '취소를 승인했어요.'
}

function completeRefund(row) {
  try {
    reservations.completeRefund(row.id)
  } catch {
    feedback.value = '환불 상태를 브라우저에 저장하지 못했어요.'
    return
  }
  status.value = ''
  payment.value = ''
  selectedId.value = row.id
  feedback.value = '미리보기에서 환불 처리를 완료했어요.'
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
    inquiries.saveAnswer(item.id, text)
  } catch {
    feedback.value = '브라우저에 답변을 저장하지 못했어요. 저장 공간을 확인하고 다시 시도해 주세요.'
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

function loadPostRows() {
  if (!postKind.value) return []
  const { bodyKey } = postKind.value
  try {
    const stored = JSON.parse(localStorage.getItem(postStorageKey))
    const requiredKeys = ['title', 'status', 'date']
    if (Array.isArray(stored) && stored.every(row =>
      row && typeof row.id === 'string' && requiredKeys.every(key => typeof row[key] === 'string'),
    )) return stored.map(row => ({ [bodyKey]: '', ...row }))
  } catch {
    // 저장된 미리보기 데이터를 읽을 수 없으면 기본 목록을 사용한다.
  }
  return adminPages[props.section].rows.map(row => ({ [bodyKey]: '', ...row }))
}

async function openPostEditor(row) {
  const { bodyKey, initial } = postKind.value
  attachmentFile.value = null
  attachmentError.value = ''
  postDraft.value = row
    ? { [bodyKey]: '', ...row }
    : { ...initial, title: '', [bodyKey]: '' }
  if (!row && props.section === 'faq') postDraft.value.category = category.value
  await nextTick()
  if (postDialog.value && !postDialog.value.open) postDialog.value.showModal()
}

async function savePost() {
  const draft = postDraft.value
  const { bodyKey, label } = postKind.value
  if (savingPost.value || !draft?.title.trim() || !draft[bodyKey].trim()) return

  const row = {
    ...draft,
    id: draft.id ?? crypto.randomUUID(),
    title: draft.title.trim(),
    [bodyKey]: draft[bodyKey].trim(),
    date: postDate(draft),
  }
  if (props.section === 'faq' && row.order == null) {
    row.order = Math.max(0, ...postRows.value.map(item => item.order)) + 1
  }
  const file = attachmentFile.value
  if (file) {
    savingPost.value = true
    attachmentError.value = ''
    row.attachmentId = crypto.randomUUID()
    row.attachment = file.name
    try {
      await saveResourceAttachment(row.attachmentId, file)
    } catch {
      attachmentError.value = '파일을 브라우저에 저장하지 못했어요. 저장 공간을 확인한 뒤 다시 시도해 주세요.'
      return
    } finally {
      savingPost.value = false
    }
  }
  const next = draft.id ? postRows.value.map(item => item.id === row.id ? row : item) : [...postRows.value, row]
  const saved = storePostRows(next, Boolean(file))
  if (file && !saved) {
    discardAttachment(row.attachmentId)
    attachmentError.value = '자료 목록을 저장하지 못했어요. 브라우저 저장 공간을 확인한 뒤 다시 시도해 주세요.'
    return
  }
  if (file) discardAttachment(draft.attachmentId)
  // 저장으로 질문이나 공개 상태가 바뀌어도 방금 저장한 행을 바로 보여준다.
  if (!rows.value.some(item => item.id === row.id)) clearFilters()
  selectedId.value = row.id
  postFeedback(draft.id ? `${label} 수정이 완료됐어요.` : `${label} 등록이 완료됐어요.`, saved)
  postDialog.value.close()
}

function postDate(draft) {
  if (draft.status === '초안') return '—'
  if (props.section !== 'faq' && draft.date && draft.date !== '—') return draft.date
  return new Intl.DateTimeFormat('sv-SE', { dateStyle: 'short', timeZone: 'Asia/Seoul' }).format().replaceAll('-', '.')
}

function storePostRows(rows, requirePersistence = false) {
  try {
    localStorage.setItem(postStorageKey, JSON.stringify(rows))
    postRows.value = rows
    return true
  } catch {
    if (!requirePersistence) postRows.value = rows
    return false
  }
}

function discardAttachment(id) {
  if (id) void removeResourceAttachment(id).catch(() => {})
}

function chooseAttachment(event) {
  attachmentFile.value = event.target.files[0] ?? null
  attachmentError.value = ''
}

async function downloadAttachment(row) {
  try {
    const file = await getResourceAttachment(row.attachmentId)
    if (!(file instanceof Blob)) throw new Error('Attachment missing')
    const url = URL.createObjectURL(file)
    const link = document.createElement('a')
    link.href = url
    link.download = row.attachment
    link.click()
    window.setTimeout(() => URL.revokeObjectURL(url), 10000)
  } catch {
    feedback.value = '이 브라우저에서 첨부파일을 찾을 수 없어요. 수정에서 파일을 다시 올려 주세요.'
  }
}

function postFeedback(message, persisted) {
  feedback.value = persisted ? message : message + ' 브라우저 저장 공간을 사용할 수 없어 현재 화면에만 반영됐어요.'
}

async function openPostDelete(row) {
  postToDelete.value = { id: row.id, title: row.title }
  await nextTick()
  if (postDeleteDialog.value && !postDeleteDialog.value.open) postDeleteDialog.value.showModal()
}

function deletePost() {
  const id = postToDelete.value?.id
  if (!id) return
  const deleted = postRows.value.find(row => row.id === id)
  const remaining = postRows.value.filter(row => row.id !== id)
  const saved = storePostRows(remaining)
  if (saved) discardAttachment(deleted?.attachmentId)
  if (selectedId.value === id) selectedId.value = ''
  postFeedback(`${postKind.value.label} 삭제가 완료됐어요.`, saved)
  postDeleteDialog.value.close()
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
      <UiSearchBar v-model="keyword" class="admin-search" :placeholder="page.search"
          @search="appliedKeyword = keyword" />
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
      <button v-if="page.action" class="admin-action" type="button" @click="openPostEditor()">
        <VIcon icon="mdi-plus" size="18" /> {{ page.action }}
      </button>
    </div>
    <p v-if="dateError" role="alert">종료일은 시작일과 같거나 이후여야 해요.</p>
    <p v-if="feedback" class="admin-panel admin-feedback" role="status">{{ feedback }}</p>

    <div class="admin-section-grid" :class="{ 'admin-with-detail': hasDetails && selected }">
      <section class="admin-panel">
        <h2>{{ isRefunds ? '환불 목록' : page.title }} <small>{{ rows.length }}건</small></h2>
        <div class="admin-table-scroll">
          <table>
            <thead>
              <tr>
                <th v-for="[key, label] in columns" :key="key" :data-column="key" scope="col">{{ label }}</th>
                <th v-if="page.action" data-column="actions" scope="col">관리</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in rows" :key="row.id" :class="{ 'admin-selected': hasDetails && selected?.id === row.id }">
                <td v-for="[key] in columns" :key="key">
                  <button
                    v-if="hasDetails && key === (postKind ? 'title' : columns[0][0])"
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
      </section>

      <section v-if="hasDetails && selected" class="admin-panel admin-detail">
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
            <button class="admin-outline" type="button" @click="openAnswerEditor">답변 수정</button>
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
          <h2>{{ postKind.label }} 상세</h2>
          <p class="admin-detail-meta">
            <span v-if="selected.category">{{ selected.category }}</span>
            <span v-if="selected.date !== '—'">{{ selected.date }}</span>
            <span class="admin-pill" :class="tones[selected.status]">{{ selected.status }}</span>
            <span v-if="selected.pinned === '고정'" class="admin-pill blue">상단 고정</span>
          </p>
          <h3 class="admin-inquiry-body">{{ selected.title }}</h3>
          <h3>{{ postKind.bodyLabel }}</h3>
          <p class="admin-post-body">{{ selected[postKind.bodyKey] || '등록된 내용이 없어요.' }}</p>
          <div v-if="section === 'resources' && selected.attachment" class="admin-row-actions">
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
          <ul v-else-if="memberHistory.length" class="admin-list">
            <li v-for="row in memberHistory" :key="row.id" class="admin-list-row">
              <button type="button" class="admin-row-button" @click="openHistory(row)">{{ row.title || row.id }}</button>
              <span>{{ row.status }}</span>
            </li>
          </ul>
          <p v-else>표시할 이력이 없어요.</p>
          <button v-if="section === 'members'" type="button"
            :class="selected.status === '정지' ? 'admin-outline' : 'admin-outline admin-delete'"
            @click="openMemberStatus(selected)">
            {{ selected.status === '정지' ? '정지 해제' : '회원 정지' }}
          </button>
          <button v-if="section === 'reservations' && selected.status === '취소 요청'"
            class="admin-action" type="button" @click="approveCancellation(selected)">
            취소 승인
          </button>
          <button v-if="section === 'reservations' && selected.refund === '처리 대기'"
            class="admin-action" type="button" @click="completeRefund(selected)">
            환불 처리
          </button>
        </template>
      </section>
    </div>
    <dialog v-if="postKind" ref="postDialog" class="admin-panel admin-faq-dialog"
      aria-labelledby="admin-post-editor-title" @cancel="event => { if (savingPost) event.preventDefault() }"
      @close="postDraft = null">
      <form v-if="postDraft" class="admin-answer" @submit.prevent="savePost">
        <h2 id="admin-post-editor-title">{{ postKind.label }} {{ postDraft.id ? '수정' : '등록' }}</h2>
        <div class="admin-filters">
          <label v-if="section === 'faq'" class="admin-search">
            분류
            <input v-model.trim="postDraft.category" maxlength="40" placeholder="분류 입력" />
          </label>
          <label>
            {{ statusLabels[section] }}
            <select v-model="postDraft.status">
              <option v-for="option in section === 'faq' ? ['비공개', '공개'] : ['초안', '게시 중']"
                :key="option" :value="option">{{ option }}</option>
            </select>
          </label>
        </div>
        <label v-if="section === 'notices'">
          상단 고정
          <input v-model="postDraft.pinned" type="checkbox" true-value="고정" false-value="—" />
        </label>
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
          <small v-if="postDraft.attachment && !attachmentFile">현재 첨부파일 · {{ postDraft.attachment }}</small>
        </label>
        <p v-if="attachmentError" class="ui-field-error" role="alert">{{ attachmentError }}</p>
        <div class="admin-row-actions">
          <button type="button" class="admin-outline" :disabled="savingPost" @click="postDialog.close()">취소</button>
          <button type="submit" class="admin-action" :disabled="savingPost">{{ savingPost ? '저장 중' : '저장' }}</button>
        </div>
      </form>
    </dialog>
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
