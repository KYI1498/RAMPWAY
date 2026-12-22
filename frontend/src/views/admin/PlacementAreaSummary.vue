<script setup>
import { computed, ref, watch } from 'vue'
import { getPlacementAreaSummary } from '../../services/adminVesselScene'

const props = defineProps({ stopId: { type: Number, default: null }, revision: { type: [Number, String], default: 0 } })
const data = ref(null)
const error = ref('')
const loading = ref(false)
const retry = ref(0)
const policies = [
  { pool: 'WHITELIST', label: '화이트리스트', policyPercent: 10 },
  { pool: 'ISLAND_RESIDENT', label: '도서민', policyPercent: 20 },
  { pool: 'GENERAL', label: '일반', policyPercent: 70 },
]
watch(() => [props.stopId, props.revision, retry.value], async ([stop], _, cleanup) => {
  data.value = null
  error.value = ''
  loading.value = false
  if (!stop) return
  const request = new AbortController()
  cleanup(() => request.abort())
  loading.value = true
  try {
    const result = await getPlacementAreaSummary(stop, request.signal)
    if (!request.signal.aborted) data.value = Array.isArray(result?.pools) ? result : null
  } catch (failure) {
    if (!request.signal.aborted) {
      const status = failure.response?.status
      error.value = status === 401 || status === 403 ? '면적 조회 권한을 확인해 주세요.'
        : status ? '현황 조회 실패 · HTTP ' + status : '백엔드 연결을 확인해 주세요.'
    }
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
}, { immediate: true })
const pools = computed(() => policies.map(policy => ({
  ...policy, ...data.value?.pools?.find(pool => pool.pool === policy.pool),
})))
const loadedTotal = computed(() => (data.value?.pools ?? []).reduce((sum, p) => sum + Number(p.loadedCount), 0))
const percent = count => loadedTotal.value ? (Number(count) / loadedTotal.value * 100).toFixed(1) + '%' : '—'
const area = value => (Number(value) / 1e6).toLocaleString('ko-KR', { maximumFractionDigits: 2 }) + ' m²'
</script>

<template>
  <section class="admin-panel area-summary">
    <div class="area-heading">
      <h2>기항지 차량 승선 현황</h2>
      <span v-if="data">전체 {{ loadedTotal }}대 승선</span>
    </div>
    <div class="area-metrics">
      <div v-for="pool in pools" :key="pool.pool" class="pool-metric">
        <small>{{ pool.label }} · 정책 {{ pool.policyPercent }}%</small>
        <strong>{{ data && pool.loadedCount != null ? pool.loadedCount + '대 · ' + percent(pool.loadedCount) : '—' }}</strong>
        <small>예약 면적 {{ pool.usedAreaMm2 != null ? area(pool.usedAreaMm2) : '—' }}</small>
      </div>
    </div>
    <div v-if="data && loadedTotal" class="area-track" aria-label="승선 차량 비율">
      <span v-for="pool in pools" :key="pool.pool" :class="'pool-' + pool.pool"
        :style="{ width: (Number(pool.loadedCount) / loadedTotal * 100) + '%' }"></span>
    </div>
    <small v-else-if="data">아직 승선 완료된 차량이 없습니다.</small>
    <div v-else class="summary-status" role="status">
      <small>{{ error || (loading ? '현황 조회 중…' : '이 기항지의 구간 정책 정보가 없습니다.') }}</small>
      <button v-if="!loading" type="button" class="admin-outline" @click="retry++">다시 조회</button>
    </div>
  </section>
</template>

<style scoped>
.summary-status, .area-heading { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; }
.area-heading { justify-content: space-between; }
.area-heading h2 { margin: 0; }
.area-heading span, .area-metrics small, .summary-status small { color: var(--admin-muted, #526b87); font-size: 14px; }
.area-metrics { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 16px; margin: 16px 0; }
.pool-metric { display: flex; flex-direction: column; gap: 4px; }
.pool-metric + .pool-metric { border-left: 1px solid #cbd5e1; padding-left: 16px; }
.pool-metric strong { font-size: 18px; }
.area-track { display: flex; height: 8px; border-radius: 8px; background: #dce6f2; overflow: hidden; }
.area-track span { height: 100%; }
.pool-WHITELIST { background: #2168db; }
.pool-ISLAND_RESIDENT { background: #24a88a; }
.pool-GENERAL { background: #8da6c5; }
@media (max-width: 600px) {
  .area-metrics { grid-template-columns: 1fr; gap: 10px; }
  .pool-metric + .pool-metric { border-left: 0; border-top: 1px solid #cbd5e1; padding: 10px 0 0; }
}
</style>
