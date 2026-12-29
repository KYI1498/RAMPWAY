<script setup>
// 1. 선박 정원과 현재 선적 차량을 실제 배치 장면에서 조회한다.
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { getVesselPlacementScene } from '../../services/adminVesselScene'
const props = defineProps({ stopId: { type: [Number, String], default: null }, scene: { type: Object, default: null } })
const fetched = ref(null), error = ref('')
let controller, timer
const source = computed(() => props.scene ?? fetched.value)
const loaded = computed(() => (source.value?.vehicles ?? []).filter(v => v.status === 'LOADED'))
async function refresh() {
  if (!props.stopId || props.scene) return
  controller?.abort()
  const request = controller = new AbortController()
  try {
    const result = await getVesselPlacementScene(props.stopId, request.signal)
    if (!request.signal.aborted) { fetched.value = result; error.value = '' }
  } catch {
    if (!request.signal.aborted) error.value = '선적 현황을 조회하지 못했습니다.'
  }
}
watch(() => [props.stopId, !!props.scene], () => {
  controller?.abort(); fetched.value = null; error.value = ''; void refresh()
})
onMounted(() => { void refresh(); timer = setInterval(refresh, 10000) })
onBeforeUnmount(() => { controller?.abort(); clearInterval(timer) })
</script>

<template>
  <details class="admin-panel manifest" open>
    <summary>승선 정원·실제 선적 차량</summary>
    <p v-if="error" role="alert">{{ error }}</p>
    <p>최대 승선 인원 · {{ source?.vessel?.maxPassengers == null ? '확인 중' : source.vessel.maxPassengers.toLocaleString('ko-KR') + '명' }}</p>
    <p>실제 선적 차량 · {{ loaded.length }}대</p>
    <p class="note">차량 적재 가능 여부는 차량별 규격·중량·갑판 배치 제약을 기준으로 판단합니다.</p>
    <div v-if="loaded.length" class="admin-table-scroll">
      <table><thead><tr><th>차량번호</th><th>상태</th><th>승선 순서</th></tr></thead>
        <tbody><tr v-for="v in loaded" :key="v.id">
          <td>{{ v.plateNumber ?? v.plate ?? '—' }}</td><td>선적 완료</td><td>{{ v.loadingOrder ?? '—' }}</td>
        </tr></tbody></table>
    </div>
    <p v-else>현재 선적 완료 차량이 없습니다.</p>
  </details>
</template>

<style scoped>
.manifest summary { cursor: pointer; font-weight: 700; font-size: 1.05rem; }
.manifest .note { font-size: .9rem; }
</style>
