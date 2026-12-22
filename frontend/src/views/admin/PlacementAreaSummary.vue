<script setup>
import { computed, ref, watch } from 'vue'
import { placementAreaTrack } from './placementAreaTrack.js'
import { getPlacementAreaSummary } from '../../services/adminVesselScene'

const props = defineProps({ stopId: { type: Number, default: null }, revision: { type: [Number, String], default: 0 } })
const data = ref(null)
const error = ref('')
const loading = ref(false)
const retry = ref(0)
let displayedStop = null
watch(() => [props.stopId, props.revision, retry.value], async ([stop], _, cleanup) => {
  if (stop !== displayedStop) {
    data.value = null
    displayedStop = stop
  }
  error.value = ''
  loading.value = false
  if (!stop) return
  const request = new AbortController()
  cleanup(() => request.abort())
  loading.value = !data.value
  try {
    const result = await getPlacementAreaSummary(stop, request.signal)
    if (!request.signal.aborted) {
      if (result?.pools && result.pools.some(pool => pool.effectiveAreaMm2 == null)) {
        error.value = '예약 면적 정책 응답 버전을 확인해 주세요.'
      } else data.value = result ?? null
    }
  } catch (failure) {
    if (!request.signal.aborted) {
      const status = failure.response?.status
      error.value = status === 401 ? '관리자 인증을 확인해 주세요. · HTTP 401'
        : status === 403 ? '면적 조회 권한이 없습니다. · HTTP 403'
        : status ? '현황 조회 실패 · HTTP ' + status : '백엔드 연결을 확인해 주세요.'
    }
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
}, { immediate: true })

const labels = { GENERAL: '일반 기본', ISLAND_RESIDENT: '도서민 우대', WHITELIST: '화이트리스트 우대' }
const pools = computed(() => ['GENERAL', 'ISLAND_RESIDENT', 'WHITELIST']
  .map(key => data.value?.pools?.find(pool => pool.pool === key)).filter(Boolean))
const area = value => value == null ? '—' : (Number(value) / 1e6).toLocaleString('ko-KR', {
  minimumFractionDigits: 2, maximumFractionDigits: 2,
}) + '㎡'
const track = computed(() => placementAreaTrack(pools.value))
</script>

<template>
  <details class="admin-panel area-summary" aria-label="기항지별 예약 면적 비율">
    <summary>기항지별 예약 면적 비율</summary>
    <p>비율은 예약 우대 정책이며 갑판의 고정 주차 구역이 아닙니다. 배정된 예약 풀을 기준으로 사용량을 집계합니다.</p>
    <p v-if="loading" role="status">면적 현황 조회 중</p>
    <div v-if="error" role="alert">{{ error }} <button type="button" class="admin-outline" @click="retry++">다시 조회</button></div>
    <p v-if="!loading && !error && (!data || pools.length !== 3)">이 기항지의 출항 구간 정책 정보가 없습니다.</p>
    <template v-if="data && pools.length === 3">
      <div class="policy-caption">전체 가용 면적 {{ area(data.usableAreaMm2) }} · 100%</div>
      <div class="policy-track" role="img" aria-label="원래 예약 정책 일반 70%, 도서민 20%, 화이트리스트 10%. 진한 색은 사용, 옅은 색은 남은 면적, 빗금은 일반 풀 전환 면적입니다.">
        <div v-for="pool in track" :key="pool.pool" class="policy-segment" :class="'pool-' + pool.pool"
          :style="{ flexBasis: pool.policyPercent + '%' }"
          :title="labels[pool.pool] + ' · 사용 ' + area(pool.usedAreaMm2) + ' · 남음 ' + area(pool.remainingAreaMm2)">
          <span v-for="part in pool.parts" :key="part.kind" class="area-part" :class="part.kind"
            :style="{ width: part.width + '%' }" aria-hidden="true"></span>
          <strong>{{ pool.policyPercent }}%</strong>
        </div>
      </div>
      <p class="track-key">진한 색 · 사용 / 옅은 색 · 남은 면적 / 빗금 · 일반 풀 전환</p>
      <ul class="policy-legend">
        <li v-for="pool in pools" :key="pool.pool" :class="'pool-' + pool.pool">
          <span class="legend-swatch" aria-hidden="true"></span>
          <div>
            <strong>{{ labels[pool.pool] }} {{ pool.policyPercent }}%</strong>
            <small>사용 {{ area(pool.usedAreaMm2) }} · 남음 {{ area(pool.remainingAreaMm2) }}</small>
            <small v-if="pool.pool === 'GENERAL' && pool.transferredInAreaMm2 > 0">
              일반 풀 추가 전환 {{ area(pool.transferredInAreaMm2) }}
            </small>
            <small v-else-if="pool.releasedToGeneralAreaMm2 > 0">
              미사용분 일반 풀 전환 {{ area(pool.releasedToGeneralAreaMm2) }}
            </small>
          </div>
        </li>
        <li v-if="data.pools.some(pool => pool.releasedToGeneralAreaMm2 > 0)">
          <span class="legend-swatch transfer-swatch" aria-hidden="true"></span>
          <div><strong>빗금 · 일반 풀 전환</strong><small>원래 우대 구간 안에 표시한 전환 면적 · 진한 빗금은 일반 사용분</small></div>
        </li>
      </ul>
    </template>
  </details>
</template>

<style scoped>
.area-summary > summary { cursor: pointer; font-size: 18px; font-weight: 700; }
.area-summary > summary::marker { color: #2563eb; }
.area-summary p { color: var(--admin-muted, #526b87); }
.policy-caption { font-size: 14px; font-weight: 600; margin-bottom: 8px; }
.policy-track { display: flex; height: 30px; overflow: hidden; border-radius: 7px; }
.pool-GENERAL { --pool-color: #2168db; --pool-light: #c5d9fa; }
.pool-ISLAND_RESIDENT { --pool-color: #16836e; --pool-light: #bce6d9; }
.pool-WHITELIST { --pool-color: #7255b3; --pool-light: #ddd2f4; }
.policy-segment { position: relative; flex: 0 0 auto; min-width: 0; display: flex; align-items: stretch; background: var(--pool-light); color: white; }
.policy-segment strong { position: absolute; inset: 0; display: grid; place-items: center; z-index: 1; font-size: 13px; text-shadow: 0 1px 3px #172334; }
.area-part { flex: 0 0 auto; height: 100%; }
.area-part.used { background: var(--pool-color); }
.area-part.remaining { background: var(--pool-light); }
.area-part.transferFree, .area-part.transferUsed, .transfer-swatch { background: repeating-linear-gradient(135deg, #2168db 0 4px, #a9c8fa 4px 7px); }
.area-part.transferUsed { background: repeating-linear-gradient(135deg, #154aab 0 4px, #5b91eb 4px 7px); }
.policy-legend { display: flex; flex-wrap: wrap; gap: 10px 24px; padding: 0; margin: 14px 0 0; list-style: none; }
.policy-legend li { display: flex; align-items: flex-start; gap: 7px; font-size: 14px; }
.legend-swatch { flex: 0 0 12px; height: 12px; margin-top: 4px; border-radius: 3px; background: var(--pool-color); }
.legend-swatch.transfer-swatch { background: repeating-linear-gradient(135deg, #2168db 0 4px, #a9c8fa 4px 7px); }
.policy-legend small { display: block; color: var(--admin-muted, #526b87); font-size: 12px; }
@media (max-width: 480px) { .policy-segment strong { font-size: 11px; } }
</style>
