<script setup>
// 1. 선택한 회원의 예약·문의 이력을 서버 페이지로 조회한다.
import { onBeforeUnmount, ref, watch } from 'vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { adminError, adminRequest } from '../../services/adminData'

const props = defineProps({ memberId: { type: [String, Number], required: true } })
const kind = ref('')
const rows = ref([])
const page = ref(0)
const pages = ref(0)
const loading = ref(false)
const error = ref('')
let controller

async function load(target = 0) {
  controller?.abort()
  if (!kind.value) return
  const request = controller = new AbortController()
  loading.value = true
  error.value = ''
  rows.value = []
  pages.value = 0
  try {
    const result = await adminRequest('get', '/' + kind.value, {
      signal: request.signal, params: { memberId: props.memberId, page: target, size: 10 },
    })
    if (request.signal.aborted) return
    rows.value = result.content ?? []
    page.value = result.page ?? target
    pages.value = result.totalPages ?? 0
  } catch (failure) {
    if (!request.signal.aborted) error.value = adminError(failure)
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
}

watch(kind, () => { void load() })
onBeforeUnmount(() => controller?.abort())
</script>

<template>
  <section class="member-history-panel">
    <h3>회원 이력</h3>
    <div class="admin-row-actions">
      <button type="button" class="admin-outline" :aria-pressed="kind === 'reservations'" @click="kind = 'reservations'">예약 이력</button>
      <button type="button" class="admin-outline" :aria-pressed="kind === 'inquiries'" @click="kind = 'inquiries'">문의 이력</button>
    </div>
    <p v-if="loading" role="status">이력을 불러오는 중입니다.</p>
    <p v-else-if="error" role="alert">{{ error }}</p>
    <ul v-else-if="rows.length" class="admin-list">
      <li v-for="row in rows" :key="row.id" class="admin-list-row">
        {{ row.reservationNumber ?? row.title ?? row.id }} · {{ row.status }}
      </li>
    </ul>
    <p v-else-if="kind">표시할 이력이 없습니다.</p>
    <PaginationBar v-if="pages > 1" :page="page" :total-pages="pages"
      :first="page === 0 || loading" :last="page + 1 >= pages || loading" @change-page="load" />
  </section>
</template>

<style scoped src="../../styles/pages/admin/member-history-panel.css"></style>
