<script setup>
// 1. 담당 운항 일정을 날짜와 페이지별로 조회한다.
import { onBeforeUnmount, ref, watch } from 'vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { getVesselAdminSummary } from '../../services/adminVesselScene'

const date = ref(new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date()))
const rows = ref([])
const page = ref(0)
const pages = ref(0)
const total = ref(0)
const loading = ref(false)
const error = ref('')
let controller

function formatTime(value) {
  if (!value) return '—'
  return new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul', dateStyle: 'short', timeStyle: 'short',
  }).format(new Date(value))
}

async function load(target = 0) {
  controller?.abort()
  const request = controller = new AbortController()
  loading.value = true
  error.value = ''
  rows.value = []
  pages.value = 0
  total.value = 0
  try {
    const result = await getVesselAdminSummary(date.value, target, request.signal)
    if (request.signal.aborted) return
    if (result.date !== date.value || !Array.isArray(result.voyages)) {
      throw new Error('운항 일정 응답을 확인해 주세요.')
    }
    rows.value = result.voyages
    page.value = result.page ?? target
    pages.value = result.totalPages ?? 0
    total.value = result.totalElements ?? 0
  } catch (failure) {
    if (!request.signal.aborted) error.value = failure.response?.data?.detail ?? '운항 일정을 불러오지 못했습니다.'
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
}

watch(date, () => { if (date.value) void load() }, { immediate: true })
onBeforeUnmount(() => controller?.abort())
</script>

<template>
  <section class="admin-panel vessel-schedule-panel">
    <div class="admin-panel-heading">
      <h2>담당 운항 일정 <small>{{ total }}건</small></h2>
      <label>운항일 <input v-model="date" class="rw-select" type="date"></label>
    </div>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="loading" role="status">운항 일정을 불러오는 중입니다.</p>
    <div v-else class="admin-table-scroll">
      <table>
        <thead><tr><th>항차</th><th>선박</th><th>출항</th><th>상태</th><th>조회</th></tr></thead>
        <tbody>
          <tr v-for="row in rows" :key="row.voyageId">
            <td>{{ row.voyageNumber }}</td><td>{{ row.vesselName }}</td>
            <td>{{ formatTime(row.scheduledDepartureAt) }}</td><td>{{ row.status }}</td>
            <td><RouterLink class="admin-row-button" :to="{ name: 'vessel-admin', query: { section: 'loading', date, voyageId: row.voyageId } }">배치 보기</RouterLink></td>
          </tr>
          <tr v-if="!rows.length && !error"><td colspan="5">담당 운항 일정이 없습니다.</td></tr>
        </tbody>
      </table>
    </div>
    <PaginationBar v-if="pages > 1" :page="page" :total-pages="pages"
      :first="page === 0 || loading" :last="page + 1 >= pages || loading" @change-page="load" />
  </section>
</template>

<style scoped src="../../styles/pages/admin/vessel-schedule-panel.css"></style>
