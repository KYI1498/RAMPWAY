<script setup>
// 1. 화면 · ResidentReviewPanel
import UiDropdown from '../../components/ui/UiDropdown.vue'
import { onMounted, onUnmounted, ref } from 'vue'
import { adminRequest, adminError, dateLabel } from '../../services/adminData'
import PaginationBar from '../../components/ui/PaginationBar.vue'

const labels = { PENDING: '심사 대기', APPROVED: '승인', REJECTED: '반려' }
const rows = ref([])
const page = ref(0)
const totalPages = ref(0)
const filter = ref('')
const selected = ref(null)
const busy = ref(false)
const error = ref('')
const validUntil = ref('')
const reason = ref('')
const evidenceUrl = ref('')
let listSequence = 0
let detailSequence = 0

function clearEvidence() {
  if (evidenceUrl.value) URL.revokeObjectURL(evidenceUrl.value)
  evidenceUrl.value = ''
}
async function load(next = 0) {
  const sequence = ++listSequence
  busy.value = true
  error.value = ''
  try {
    const data = await adminRequest('get', '/resident-applications', {
      params: { page: next, size: 20, ...(filter.value && { status: filter.value }) },
    })
    if (sequence !== listSequence) return
    if (!Array.isArray(data?.content)) throw new Error('신청 목록 형식을 확인해 주세요.')
    rows.value = data.content
    page.value = data.page
    totalPages.value = data.totalPages
  } catch (e) {
    if (sequence === listSequence) { rows.value = []; error.value = adminError(e) }
  } finally { if (sequence === listSequence) busy.value = false }
}
async function select(row) {
  const sequence = ++detailSequence
  selected.value = null
  clearEvidence()
  reason.value = ''
  validUntil.value = ''
  try {
    const data = await adminRequest('get', '/resident-applications/' + row.applicationId)
    if (sequence === detailSequence) selected.value = data
  } catch (e) { if (sequence === detailSequence) error.value = adminError(e) }
}
async function showEvidence() {
  const id = selected.value?.applicationId
  try {
    const blob = await adminRequest('get', '/resident-applications/' + id + '/evidence', { responseType: 'blob' })
    if (selected.value?.applicationId !== id) return
    clearEvidence()
    evidenceUrl.value = URL.createObjectURL(blob)
  } catch (e) { error.value = adminError(e) }
}
async function decide(approve) {
  if (!selected.value || busy.value) return
  const id = selected.value.applicationId
  busy.value = true
  error.value = ''
  try {
    selected.value = await adminRequest('post', '/resident-applications/' + id + (approve ? '/approve' : '/reject'), {
      data: approve ? { validUntil: validUntil.value } : { reason: reason.value.trim() },
    })
    clearEvidence()
    await load(page.value)
  } catch (e) { error.value = adminError(e) }
  finally { busy.value = false }
}
onMounted(() => load())
onUnmounted(() => { ++listSequence; ++detailSequence; clearEvidence() })
</script>

<template>
  <div class="admin-panel admin-filters">
    <label>심사 상태
      <UiDropdown v-model="filter" :label="labels[filter] ?? '전체'"
        :options="[{ value: '', label: '전체' }, ...Object.entries(labels).map(([value, label]) => ({ value, label }))]"
        @update:model-value="selected = null; clearEvidence(); load()" />
    </label>
    <button class="admin-outline" :disabled="busy" @click="load(page)">새로고침</button>
  </div>
  <p v-if="error" class="admin-panel" role="alert">{{ error }}</p>
  <div class="admin-section-grid" :class="{ 'admin-with-detail': selected }">
    <section class="admin-panel">
      <h2>도서민 인증 신청</h2>
      <div class="admin-table-scroll">
        <table>
          <thead><tr><th>신청자</th><th>항구 ID</th><th>상태</th><th>신청일</th></tr></thead>
          <tbody>
            <tr v-for="row in rows" :key="row.applicationId">
              <td><button class="admin-outline" @click="select(row)">{{ row.memberName }}</button></td>
              <td>{{ row.portId }}</td><td>{{ labels[row.status] ?? row.status }}</td><td>{{ dateLabel(row.submittedAt) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-if="!rows.length">{{ busy ? '조회 중입니다.' : '신청 내역이 없습니다.' }}</p>
      <PaginationBar v-if="totalPages > 1" :page="page" :total-pages="totalPages"
        :first="page === 0" :last="page >= totalPages - 1" @change-page="load" />
    </section>
    <section v-if="selected" class="admin-panel admin-detail">
      <h2>신청 상세</h2>
      <p>{{ selected.memberName }} · {{ labels[selected.status] ?? selected.status }}</p>
      <p>유효기간 {{ selected.eligibility?.validUntil ?? '—' }}</p>
      <p v-if="selected.rejectionReason">반려 사유 {{ selected.rejectionReason }}</p>
      <button v-if="selected.evidenceAvailable" class="admin-outline" @click="showEvidence">증빙 열람</button>
      <a v-if="evidenceUrl" :href="evidenceUrl" target="_blank" rel="noopener">증빙 파일 열기</a>
      <div v-if="selected.status === 'PENDING'" class="admin-answer">
        <label>승인 유효기간 <input v-model="validUntil" type="date" /></label>
        <button class="admin-action" :disabled="busy || !validUntil || !selected.evidenceAvailable" @click="decide(true)">승인</button>
        <label>반려 사유 <textarea v-model="reason" maxlength="2000" /></label>
        <button class="admin-outline" :disabled="busy || !reason.trim()" @click="decide(false)">반려</button>
      </div>
    </section>
  </div>
</template>
