<script setup>
// 1. 화면 · IncheonRecognitionSearch
import { computed, ref, watch } from 'vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import { getIncheonRecognitionVoyages } from '../../services/adminPlateLogs'
import LivePlatePanel from './LivePlatePanel.vue'

const dateFormat = new Intl.DateTimeFormat('sv-SE', {
  timeZone: 'Asia/Seoul', year: 'numeric', month: '2-digit', day: '2-digit',
})
const timeFormat = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Seoul', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
})
const date = ref(dateFormat.format(new Date()))
const voyages = ref([])
const departure = ref('')
const voyageId = ref(null)
const appliedStop = ref(null)
const appliedVoyage = ref(null)
const appliedPort = ref(null)
const loading = ref(false)
const error = ref('')
let initial = true
const timeOf = row => timeFormat.format(new Date(row.departureAt))
const times = computed(() => [...new Set(voyages.value.map(timeOf))])
const options = computed(() => voyages.value.filter(row => timeOf(row) === departure.value))
const selected = computed(() => options.value.find(row => Number(row.voyageId) === Number(voyageId.value)))

watch(date, async (value, _, onCleanup) => {
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  voyages.value = []
  departure.value = ''
  voyageId.value = null
  appliedStop.value = null
  appliedVoyage.value = null
  appliedPort.value = null
  error.value = ''
  if (!value) return
  loading.value = true
  try {
    const rows = await getIncheonRecognitionVoyages(value, controller.signal)
    if (controller.signal.aborted) return
    voyages.value = rows
    departure.value = times.value[0] ?? ''
    voyageId.value = Number(options.value[0]?.voyageId) || null
    appliedStop.value = Number(selected.value?.stopId) || null
    appliedVoyage.value = Number(selected.value?.voyageId) || null
    appliedPort.value = Number(selected.value?.portId) || (appliedStop.value ? 1 : null)
    initial = false
  } catch {
    if (!controller.signal.aborted) error.value = '담당 인천 항차를 조회할 수 없습니다.'
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}, { immediate: true })

watch(selected, row => {
  appliedStop.value = Number(row?.stopId) || null
  appliedVoyage.value = Number(row?.voyageId) || null
  appliedPort.value = Number(row?.portId) || (appliedStop.value ? 1 : null)
})

function changeTime(value) {
  departure.value = value
  voyageId.value = Number(options.value[0]?.voyageId) || null
}
function search() {
  appliedStop.value = Number(selected.value?.stopId) || null
  appliedVoyage.value = Number(selected.value?.voyageId) || null
  appliedPort.value = Number(selected.value?.portId) || (appliedStop.value ? 1 : null)
}
</script>

<template>
  <div class="admin-panel admin-filters">
    <label>운항일 <input v-model="date" type="date" class="rw-select" /></label>
    <label>운항시간 (한국 시간)
      <UiDropdown :model-value="departure" :disabled="loading || !times.length"
        :label="departure || '시간 없음'" :options="times.map(value => ({ value, label: value }))"
        @update:model-value="changeTime" />
    </label>
    <label>항차
      <UiDropdown v-model="voyageId" :disabled="loading || !options.length"
        :label="selected?.voyageNumber ?? '담당 항차 없음'"
        :options="options.map(row => ({ value: Number(row.voyageId), label: row.voyageNumber + ' · ' + row.vesselName }))" />
    </label>
    <label>기항지 <input class="rw-select" value="인천" readonly /></label>
    <button type="button" class="admin-action" :disabled="loading || !selected" @click="search">검색하기</button>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="!loading && !voyages.length" role="status">선택한 날짜에 담당 인천 항차가 없습니다.</p>
  </div>
  <LivePlatePanel
    entry-tools
    :voyage-stop-id="appliedStop"
    :voyage-id="appliedVoyage"
    :port-id="appliedPort"
    :operation-date="date"
  />
</template>
