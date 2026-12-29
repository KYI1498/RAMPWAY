<script setup>
// 1. 화면 · ResidentReviewPanel
import UiDropdown from '../../components/ui/UiDropdown.vue'
import { nextTick, onMounted, onUnmounted, ref } from 'vue'
import { adminRequest, adminError, dateLabel } from '../../services/adminData'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import { VIcon } from 'vuetify/components'

const labels = { PENDING: '심사 대기', APPROVED: '승인', REJECTED: '반려' }
const rows = ref([])
const page = ref(0)
const totalPages = ref(0)
const filter = ref('')
const keyword = ref('')
const appliedKeyword = ref('')
const total = ref(0)
const selected = ref(null)
const selectedApplicationId = ref('')
const detailLoading = ref(false)
const detailPanel = ref(null)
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
      params: { page: next, size: 20, ...(filter.value && { status: filter.value }),
        ...(appliedKeyword.value && { keyword: appliedKeyword.value }) },
    })
    if (sequence !== listSequence) return
    if (!Array.isArray(data?.content)) throw new Error('신청 목록 형식을 확인해 주세요.')
    rows.value = data.content
    page.value = data.page
    totalPages.value = data.totalPages
    total.value = data.totalElements ?? 0
  } catch (e) {
    if (sequence === listSequence) { rows.value = []; error.value = adminError(e) }
  } finally { if (sequence === listSequence) busy.value = false }
}
function search() {
  appliedKeyword.value = keyword.value.trim()
  resetSelection()
  void load(0)
}
function resetSelection() {
  ++detailSequence
  selected.value = null
  selectedApplicationId.value = ''
  detailLoading.value = false
  clearEvidence()
}
async function select(row) {
  const sequence = ++detailSequence
  selected.value = null
  selectedApplicationId.value = row.applicationId
  detailLoading.value = true
  clearEvidence()
  reason.value = ''
  validUntil.value = ''
  try {
    const data = await adminRequest('get', '/resident-applications/' + row.applicationId)
    if (sequence === detailSequence) {
      selected.value = data
      detailLoading.value = false
      await nextTick()
      if (window.matchMedia('(max-width: 1024px)').matches) {
        detailPanel.value?.scrollIntoView({ block: 'start' })
        detailPanel.value?.focus({ preventScroll: true })
      }
    }
  } catch (e) {
    if (sequence === detailSequence) {
      error.value = adminError(e)
      selectedApplicationId.value = ''
    }
  } finally {
    if (sequence === detailSequence) detailLoading.value = false
  }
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
  <section class="admin-panel admin-query-panel">
    <div class="admin-query-heading"><VIcon icon="mdi-magnify" size="20" /><h2>도서민 인증 검색</h2></div>
    <div class="admin-filters">
    <UiSearchBar v-model="keyword" class="admin-search" button-label="검색하기" placeholder="신청자명, 아이디 또는 항구명" @search="search" />
    <label>심사 상태
      <UiDropdown v-model="filter" :label="labels[filter] ?? '전체'"
        :options="[{ value: '', label: '전체' }, ...Object.entries(labels).map(([value, label]) => ({ value, label }))]"
        @update:model-value="resetSelection(); load()" />
    </label>
    <button class="admin-outline" :disabled="busy" @click="load(page)">새로고침</button>
    </div>
  </section>
  <p v-if="error" class="admin-panel" role="alert">{{ error }}</p>
  <div class="admin-section-grid" :class="{ 'admin-with-detail': selected || detailLoading }">
    <section class="admin-panel">
      <div class="admin-panel-heading"><h2>도서민 인증 신청 <small>{{ total.toLocaleString('ko-KR') }}건</small></h2></div>
      <div class="admin-table-scroll resident-review-table">
        <table>
          <thead><tr><th scope="col">신청자</th><th scope="col">신청 항구</th><th scope="col">심사 상태</th><th scope="col">신청일</th><th scope="col">상세</th></tr></thead>
          <tbody>
            <tr v-for="row in rows" :key="row.applicationId" :class="{ 'admin-selected': selectedApplicationId === row.applicationId }">
              <td>{{ row.memberName }}</td>
              <td>{{ row.portName || (row.portId ? '항구 #' + row.portId : '—') }}</td>
              <td><span class="admin-pill" :class="row.status === 'APPROVED' ? 'green' : row.status === 'PENDING' ? 'amber' : 'blue'">{{ labels[row.status] ?? row.status }}</span></td>
              <td class="resident-date">{{ dateLabel(row.submittedAt) }}</td>
              <td>
                <button type="button" class="admin-outline resident-detail-button"
                  :aria-label="row.memberName + ' 신청 상세보기'"
                  :aria-expanded="selectedApplicationId === row.applicationId"
                  aria-controls="resident-application-detail" @click="select(row)">상세보기</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-if="!rows.length">{{ busy ? '조회 중입니다.' : '신청 내역이 없습니다.' }}</p>
      <PaginationBar v-if="totalPages > 1" :page="page" :total-pages="totalPages"
        :first="page === 0" :last="page >= totalPages - 1" @change-page="resetSelection(); load($event)" />
    </section>
    <section v-if="selected || detailLoading" id="resident-application-detail" ref="detailPanel"
      class="admin-panel admin-detail resident-detail" tabindex="-1" aria-label="신청 상세">
      <h2>신청 상세</h2>
      <p v-if="detailLoading" role="status">상세 정보를 불러오는 중입니다.</p>
      <template v-if="selected">
      <p class="admin-detail-highlight">{{ selected.memberName }} · {{ labels[selected.status] ?? selected.status }}</p>
      <dl class="admin-detail-fields">
        <div><dt>아이디</dt><dd>{{ selected.loginId || '—' }}</dd></div>
        <div><dt>신청 항구</dt><dd>{{ selected.portName || selected.portId || '—' }}</dd></div>
        <div><dt>신청일</dt><dd>{{ dateLabel(selected.submittedAt) }}</dd></div>
        <div><dt>유효기간</dt><dd>{{ selected.eligibility?.validUntil ?? '—' }}</dd></div>
        <div v-if="selected.rejectionReason"><dt>반려 사유</dt><dd>{{ selected.rejectionReason }}</dd></div>
      </dl>
      <div class="admin-row-actions resident-evidence-actions">
        <button v-if="selected.evidenceAvailable" class="admin-outline" @click="showEvidence">증빙 열람</button>
        <span v-else class="resident-no-evidence">등록된 증빙이 없습니다.</span>
        <a v-if="evidenceUrl" :href="evidenceUrl" target="_blank" rel="noopener">증빙 파일 열기</a>
      </div>
      <div v-if="selected.status === 'PENDING'" class="admin-answer">
        <label>승인 유효기간 <input v-model="validUntil" type="date" /></label>
        <button class="admin-action" :disabled="busy || !validUntil || !selected.evidenceAvailable" @click="decide(true)">승인</button>
        <label>반려 사유 <textarea v-model="reason" maxlength="2000" /></label>
        <button class="admin-outline" :disabled="busy || !reason.trim()" @click="decide(false)">반려</button>
      </div>
      </template>
    </section>
  </div>
</template>

<style scoped src="../../styles/pages/admin/resident-review.css"></style>
