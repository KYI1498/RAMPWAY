<script setup>
// 1. 화면 · AdminMembers
import { computed, onMounted, ref, watch } from 'vue'
import { VIcon } from 'vuetify/components'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import UiSearchBar from '../../components/ui/UiSearchBar.vue'
import MemberHistoryPanel from './MemberHistoryPanel.vue'
import { adminError, adminRequest, dateLabel } from '../../services/adminData'

const roleOptions = [
  { value: '', label: '전체 역할' },
  { value: 'USER', label: '일반 회원' },
  { value: 'ADMIN', label: '사이트 관리자' },
  { value: 'FIELD_MANAGER', label: '현장 관리자' },
  { value: 'VESSEL_MANAGER', label: '선박 관리자' },
  { value: 'SUPER_ADMIN', label: '시스템 관리자' },
]
const statusOptions = [
  { value: '', label: '전체 상태' },
  { value: 'ACTIVE', label: '정상' },
  { value: 'SUSPENDED', label: '정지' },
  { value: 'WITHDRAWN', label: '탈퇴' },
]
const roleLabels = Object.fromEntries(roleOptions.filter(item => item.value).map(item => [item.value, item.label]))
const statusLabels = Object.fromEntries(statusOptions.filter(item => item.value).map(item => [item.value, item.label]))
const keyword = ref('')
const appliedKeyword = ref('')
const role = ref('')
const status = ref('')
const rows = ref([])
const page = ref(0)
const totalPages = ref(0)
const totalElements = ref(0)
const selectedId = ref('')
const loading = ref(false)
const savingId = ref('')
const error = ref('')
const notice = ref('')
let requestId = 0

const selected = computed(() => rows.value.find(row => String(row.id) === selectedId.value) ?? rows.value[0] ?? null)

// 2. 페이지 불러오기
async function loadPage(target = 0) {
  const currentRequest = ++requestId
  loading.value = true
  error.value = ''
  try {
    const result = await adminRequest('get', '/members', {
      params: {
        page: target,
        size: 10,
        ...(role.value ? { role: role.value } : {}),
        ...(status.value ? { status: status.value } : {}),
        ...(appliedKeyword.value.trim() ? { keyword: appliedKeyword.value.trim() } : {}),
      },
    })
    if (currentRequest !== requestId) return
    rows.value = result.content ?? []
    page.value = result.page ?? target
    totalPages.value = result.totalPages ?? 0
    totalElements.value = result.totalElements ?? 0
    if (!rows.value.some(row => String(row.id) === selectedId.value)) {
      selectedId.value = String(rows.value[0]?.id ?? '')
    }
  } catch (failure) {
    if (currentRequest === requestId) error.value = adminError(failure)
  } finally {
    if (currentRequest === requestId) loading.value = false
  }
}

watch([role, status, appliedKeyword], () => {
  selectedId.value = ''
  notice.value = ''
  void loadPage(0)
})

onMounted(() => { void loadPage(0) })

function search() {
  appliedKeyword.value = keyword.value
}

// 3. 상태 변경
async function changeStatus(member) {
  if (savingId.value || member.role === 'SUPER_ADMIN' || member.status === 'WITHDRAWN') return
  const nextStatus = member.status === 'ACTIVE' ? 'SUSPENDED' : 'ACTIVE'
  const action = nextStatus === 'SUSPENDED' ? '정지' : '활성화'
  if (!window.confirm(`${member.name} 회원을 ${action}할까요?`)) return

  savingId.value = String(member.id)
  error.value = ''
  notice.value = ''
  try {
    const updated = await adminRequest('patch', `/members/${member.id}/status`, {
      data: { status: nextStatus },
    })
    rows.value = rows.value.map(row => row.id === updated.id ? updated : row)
    notice.value = `${updated.name} 회원을 ${statusLabels[updated.status] ?? updated.status}(으)로 변경했습니다.`
  } catch (failure) {
    error.value = adminError(failure)
  } finally {
    savingId.value = ''
  }
}
</script>

<template>
  <section class="admin-members-page">
    <section class="admin-panel admin-query-panel">
      <div class="admin-query-heading"><VIcon icon="mdi-magnify" size="20" /><h2>회원 검색</h2></div>
      <div class="admin-filters admin-members-filters">
      <UiSearchBar v-model="keyword" class="admin-search" button-label="검색하기" placeholder="이름, 아이디 또는 이메일" @search="search" />
      <label>
        회원 역할
        <select v-model="role">
          <option v-for="item in roleOptions" :key="item.value" :value="item.value">{{ item.label }}</option>
        </select>
      </label>
      <label>
        회원 상태
        <select v-model="status">
          <option v-for="item in statusOptions" :key="item.value" :value="item.value">{{ item.label }}</option>
        </select>
      </label>
      <button class="admin-outline" type="button" :disabled="loading" @click="loadPage(page)">새로고침</button>
      </div>
    </section>

    <p v-if="error" class="admin-panel admin-members-message is-error" role="alert">{{ error }}</p>
    <p v-else-if="notice" class="admin-panel admin-members-message" role="status">{{ notice }}</p>

    <div class="admin-section-grid admin-with-detail admin-members-grid">
      <section class="admin-panel">
        <div class="admin-panel-heading">
          <h2>회원 목록 <small>{{ totalElements.toLocaleString('ko-KR') }}명</small></h2>
          <span v-if="loading" class="admin-members-loading" role="status">불러오는 중…</span>
        </div>
        <div class="admin-table-scroll">
          <table class="member-list-table">
            <thead>
              <tr>
                <th scope="col">회원</th>
                <th scope="col">아이디</th>
                <th scope="col">이메일</th>
                <th scope="col">역할</th>
                <th scope="col">상태</th>
                <th scope="col">가입일</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="member in rows" :key="member.id" :class="{ 'admin-selected': selected?.id === member.id }">
                <td><button class="admin-row-button" type="button" @click="selectedId = String(member.id)">{{ member.name }}</button></td>
                <td>{{ member.loginId }}</td>
                <td><span class="member-email-cell" :title="member.email || '이메일 미등록'">{{ member.email || '—' }}</span></td>
                <td><span class="admin-pill">{{ roleLabels[member.role] ?? member.role }}</span></td>
                <td><span class="admin-pill" :class="member.status === 'ACTIVE' ? 'green' : member.status === 'SUSPENDED' ? 'amber' : 'blue'">{{ statusLabels[member.status] ?? member.status }}</span></td>
                <td>{{ dateLabel(member.createdAt) }}</td>
              </tr>
              <tr v-if="!loading && !rows.length"><td colspan="6">조건에 맞는 회원이 없습니다.</td></tr>
            </tbody>
          </table>
        </div>
        <PaginationBar
          v-if="totalPages > 1"
          class="admin-members-pagination"
          :page="page"
          :total-pages="totalPages"
          :first="page === 0"
          :last="page + 1 >= totalPages || loading"
          @change-page="loadPage"
        />
      </section>

      <section v-if="selected" class="admin-panel admin-detail member-detail-panel">
        <h2>회원 상세</h2>
        <div class="member-detail-identity">
          <div><strong>{{ selected.name }}</strong><small>회원 번호 {{ selected.id }}</small></div>
          <span class="admin-pill" :class="selected.status === 'ACTIVE' ? 'green' : 'blue'">{{ statusLabels[selected.status] ?? selected.status }}</span>
        </div>
        <dl class="admin-detail-fields">
          <div><dt>아이디</dt><dd>{{ selected.loginId }}</dd></div>
          <div><dt>이메일</dt><dd class="member-detail-email">{{ selected.email || '—' }}</dd></div>
          <div><dt>전화번호</dt><dd>{{ selected.phoneNumber || '—' }}</dd></div>
          <div><dt>역할</dt><dd>{{ roleLabels[selected.role] ?? selected.role }}</dd></div>
          <div><dt>상태</dt><dd>{{ statusLabels[selected.status] ?? selected.status }}</dd></div>
          <div><dt>가입일</dt><dd>{{ dateLabel(selected.createdAt) }}</dd></div>
        </dl>
        <button
          v-if="selected.role !== 'SUPER_ADMIN' && selected.status !== 'WITHDRAWN'"
          :class="selected.status === 'ACTIVE' ? 'admin-outline' : 'admin-action'"
          type="button"
          :disabled="Boolean(savingId)"
          @click="changeStatus(selected)"
        >
          {{ savingId === String(selected.id) ? '저장 중…' : selected.status === 'ACTIVE' ? '회원 정지' : '회원 활성화' }}
        </button>
        <p v-else class="admin-members-protected">탈퇴 또는 시스템 관리자 계정은 여기서 상태를 변경할 수 없습니다.</p>
        <MemberHistoryPanel :key="selected.id" :member-id="selected.id" />
      </section>
    </div>
  </section>
</template>

<style scoped src="../../styles/pages/admin/members.css"></style>
