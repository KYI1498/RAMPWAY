<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { getVesselVehicleProgress } from '../../services/adminVesselScene'

const props = defineProps({
  voyageId: { type: Number, default: null },
  stopId: { type: Number, default: null },
})
const vehicles = ref([])
const loading = ref(false)
const error = ref('')
let controller, timer

// 예약의 하선 기항지가 선택한 기항지인 차량만 집계한다.
const unloading = computed(() => vehicles.value.filter(v => Number(v.alightingStopId) === props.stopId
  && ['LOADED', 'UNLOADED'].includes(v.status)))
const pending = computed(() => unloading.value.filter(v => v.status === 'LOADED').length)
const completed = computed(() => unloading.value.filter(v => v.status === 'UNLOADED').length)
const ordered = computed(() => [...unloading.value].sort((a, b) =>
  (a.unloadingOrder ?? Number.MAX_SAFE_INTEGER) - (b.unloadingOrder ?? Number.MAX_SAFE_INTEGER)
  || a.reservationVehicleId - b.reservationVehicleId))

async function refresh() {
  if (!props.voyageId || !props.stopId) return
  controller?.abort()
  const request = controller = new AbortController()
  loading.value = true
  try {
    const rows = []
    let page = 0, pages = 1
    do {
      const result = await getVesselVehicleProgress(props.voyageId, props.stopId, page, request.signal)
      if (request.signal.aborted) return
      rows.push(...(result.content ?? []))
      pages = result.totalPages ?? 1
      page++
    } while (page < pages)
    vehicles.value = rows
    error.value = ''
  } catch (e) {
    if (!request.signal.aborted) {
      vehicles.value = []
      error.value = e.response?.data?.detail ?? '하선 차량 현황을 조회하지 못했습니다.'
    }
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
}

watch(() => [props.voyageId, props.stopId], () => {
  controller?.abort()
  vehicles.value = []; error.value = ''; loading.value = false
  void refresh()
})
onMounted(() => { void refresh(); timer = setInterval(() => { if (!loading.value) void refresh() }, 10000) })
onBeforeUnmount(() => { controller?.abort(); clearInterval(timer) })
</script>

<template>
  <details class="admin-panel unloading-manifest" open>
    <summary>하선 예정·완료 차량</summary>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="loading && !vehicles.length" role="status">하선 차량 현황을 조회 중입니다.</p>
    <template v-else>
      <div class="unloading-counts" aria-live="polite">
        <p>하선 대상 <strong>{{ pending + completed }}대</strong></p>
        <p>하선 대기 <strong>{{ pending }}대</strong></p>
        <p>하선 완료 <strong>{{ completed }}대</strong></p>
      </div>
      <p class="unloading-note">현재 기항지에서 내리는 선적 완료 차량과 하선 완료 차량 기준입니다.</p>
      <div v-if="ordered.length" class="admin-table-scroll">
        <table>
          <thead><tr><th>차량번호</th><th>상태</th><th>하선 순서</th></tr></thead>
          <tbody><tr v-for="vehicle in ordered" :key="vehicle.reservationVehicleId">
            <td>{{ vehicle.plateNumber || '—' }}</td>
            <td>{{ vehicle.status === 'UNLOADED' ? '하선 완료' : '하선 대기' }}</td>
            <td>{{ vehicle.unloadingOrder ?? '미정' }}</td>
          </tr></tbody>
        </table>
      </div>
      <p v-else>현재 기항지의 하선 대상 차량이 없습니다.</p>
    </template>
  </details>
</template>

<style scoped src="../../styles/pages/admin/vessel-unloading-manifest.css"></style>
