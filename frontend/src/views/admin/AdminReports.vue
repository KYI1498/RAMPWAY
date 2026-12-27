<script setup>
// 1. 화면 · AdminReports
import UiDropdown from '../../components/ui/UiDropdown.vue'
import { computed, onMounted, ref } from 'vue'
import { adminError } from '../../services/adminData'
import { downloadAdminCsv } from '../../services/adminCsv'
import { getAdminReport, getReportCsvRows, reportDefinitions } from '../../services/adminReports'

// 날짜 입력과 서버 집계는 한국 시간의 달력 날짜를 사용한다.
const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date())
const kind = ref('sales')
const from = ref(today)
const to = ref(today)
const portId = ref('')
const vesselId = ref('')
const applied = ref(null)
const page = ref(0)
const result = ref(null)
const busy = ref(false)
const exporting = ref(false)
const error = ref('')
const columns = computed(() => reportDefinitions[applied.value?.kind ?? kind.value].columns)
function recentPeriod() {
  const start = new Date(today + 'T00:00:00Z')
  start.setUTCDate(start.getUTCDate() - 29)
  from.value = start.toISOString().slice(0, 10)
  to.value = today
  void load(0, true)
}

async function load(nextPage = 0, apply = false) {
  if (busy.value || exporting.value) return
  if (apply || !applied.value) {
    if (!from.value || !to.value || from.value > to.value) {
      error.value = '조회 기간을 확인해 주세요.'
      return
    }
    applied.value = { kind: kind.value, filters: {
      from: from.value, to: to.value,
      ...(kind.value !== 'admin-activity' && portId.value ? { portId: portId.value } : {}),
      ...(kind.value !== 'admin-activity' && vesselId.value ? { vesselId: vesselId.value } : {}),
    } }
  }
  busy.value = true
  error.value = ''
  result.value = null
  try {
    result.value = await getAdminReport(applied.value.kind, { ...applied.value.filters, page: nextPage, size: 10 })
    page.value = nextPage
  } catch (e) { error.value = adminError(e) }
  finally { busy.value = false }
}

async function exportCsv() {
  if (!applied.value || busy.value || exporting.value) return
  exporting.value = true
  error.value = ''
  try {
    const rows = await getReportCsvRows(applied.value.kind, applied.value.filters)
    downloadAdminCsv('rampway-' + applied.value.kind, columns.value, rows)
  } catch (e) { error.value = e.response ? adminError(e) : e.message }
  finally { exporting.value = false }
}
onMounted(() => load())
</script>

<template>
  <section class="admin-panel">
    <form class="admin-filters" @submit.prevent="load(0, true)">
      <label>보고서
        <UiDropdown v-model="kind" :label="reportDefinitions[kind].label"
          :options="Object.entries(reportDefinitions).map(([value, item]) => ({ value, label: item.label }))" />
      </label>
      <label>시작일 <input v-model="from" type="date" required /></label>
      <label>종료일 <input v-model="to" type="date" required /></label>
      <template v-if="kind !== 'admin-activity'">
        <label>항구 ID <input v-model="portId" type="number" min="1" /></label>
        <label>선박 ID <input v-model="vesselId" type="number" min="1" /></label>
      </template>
      <button class="admin-action" :disabled="busy || exporting">조회</button>
      <button class="admin-outline" type="button" :disabled="busy || exporting" @click="recentPeriod">최근 30일</button>
    </form>
    <p v-if="error" role="alert">{{ error }}</p>
    <div class="admin-panel-heading">
      <h2>{{ reportDefinitions[applied?.kind ?? kind].label }} · {{ result?.totalElements ?? 0 }}건</h2>
      <button class="admin-outline" :disabled="!result?.totalElements || busy || exporting" @click="exportCsv">CSV 다운로드</button>
    </div>
    <div class="admin-table-scroll">
      <table>
        <thead><tr><th v-for="[key, label] in columns" :key="key">{{ label }}</th></tr></thead>
        <tbody>
        <tr v-if="busy"><td :colspan="columns.length">보고서를 조회하고 있습니다.</td></tr>
        <tr v-else-if="error && !result"><td :colspan="columns.length">조회에 실패했습니다. 다시 조회해 주세요.</td></tr>
        <tr v-else-if="result && !result.content?.length"><td :colspan="columns.length">선택한 기간과 조건에 해당하는 내역이 없습니다. 조회 기간을 변경해 주세요.</td></tr>
        <tr v-for="(row, index) in result?.content ?? []" :key="index">
          <td v-for="[key] in columns" :key="key">{{ row[key] ?? '—' }}</td>
        </tr></tbody>
      </table>
    </div>
    <div class="admin-panel-heading">
      <button class="admin-outline" :disabled="page === 0 || busy || exporting" @click="load(page - 1)">이전</button>
      <span>{{ page + 1 }} / {{ Math.max(1, result?.totalPages ?? 0) }}</span>
      <button class="admin-outline" :disabled="busy || exporting || page + 1 >= (result?.totalPages ?? 0)" @click="load(page + 1)">다음</button>
    </div>
  </section>
</template>
