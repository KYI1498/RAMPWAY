<script setup>
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { http, apiErrorMessage } from '../../services/http'
import { useAdminAuthStore } from '../../stores/adminAuth'
import { adaptPlacementCandidate } from './placementPreviewAdapter.js'
import { previewLoadZones, previewVehicles } from './vesselLoadingPreviewData.js'

const VesselDeckPreview = defineAsyncComponent(() => import('./VesselDeckPreview.vue'))

const props = defineProps({ stopId: [String, Number] })
const route = useRoute()
const router = useRouter()
const admin = useAdminAuthStore()
const authorized = () => ({ headers: { Authorization: `Bearer ${admin.adminAccessToken()}` }, timeout: 120000 })
const input = ref(null)
const vehicleModels = ref([])
const vehicleCatalogError = ref('')
const result = ref(null)
const jobId = ref(null)
const busy = ref(false)
const error = ref('')
const message = ref('')
const stopIdEntry = ref('')
const jobIdEntry = ref('')
const comparisonMode = ref('api')
const selectedDeckId = ref(null)
const validStop = computed(() => /^[1-9]\d*$/.test(String(props.stopId ?? '')))
const candidates = computed(() => result.value?.candidates ?? [])
const selected = computed(() => candidates.value[0] ?? null)
const adapted = computed(() => adaptPlacementCandidate(selected.value, input.value, vehicleModels.value, selectedDeckId.value))
const jobStatus = computed(() => result.value?.job?.status ?? '')

function selectStop() {
  const id = stopIdEntry.value.trim()
  if (!/^[1-9]\d*$/.test(id)) {
    error.value = '유효한 기항지 ID를 입력해 주세요.'
    return
  }
  router.push({ query: { ...route.query, stopId: id } })
}
function selectJob() {
  const id = jobIdEntry.value.trim()
  if (!/^[1-9]\d*$/.test(id)) {
    error.value = '유효한 작업 ID를 입력해 주세요.'
    return
  }
  router.replace({ query: { ...route.query, jobId: id } })
}

async function loadVehicleModels(vehicles) {
  vehicleCatalogError.value = ''
  const modelIds = [...new Set((vehicles ?? [])
    .map(vehicle => vehicle.vehicleModelId ?? vehicle.vehicle_model_id)
    .filter(Boolean)
    .map(String))]
  const rows = await Promise.all(modelIds.map(async id => {
    try {
      return (await http.get(`/vehicle-models/${id}`)).data
    } catch {
      vehicleCatalogError.value = '차량 마스터 API를 조회하지 못한 모델이 있습니다.'
      return null
    }
  }))
  vehicleModels.value = rows.filter(Boolean)
}

async function run(action) {
  if (!validStop.value) return
  busy.value = true
  error.value = ''
  try {
    await action()
  } catch (cause) {
    error.value = apiErrorMessage(cause, cause?.message || 'API 요청 실패')
  } finally {
    busy.value = false
  }
}
function loadInput() {
  return run(async () => {
    input.value = (await http.get(`/voyage-stops/${props.stopId}/placement-input`, authorized())).data
    selectedDeckId.value = null
    await loadVehicleModels(input.value.vehicles)
    message.value = '기항지 입력 조회 완료'
  })
}
function requestPlan() {
  return run(async () => {
    const data = (await http.post(`/voyage-stops/${props.stopId}/placement-jobs?mode=FINAL`, null, authorized())).data
    jobId.value = data.job?.id ?? data.id ?? data.jobId
    if (!jobId.value) throw new Error('API 응답에 작업 ID가 없습니다.')
    await router.replace({ query: { ...route.query, jobId: String(jobId.value) } })
    result.value = (await http.get(`/placement-jobs/${jobId.value}/result`, authorized())).data
    message.value = '엔진 결과 조회 완료'
  })
}
function refresh() {
  return run(async () => {
    result.value = (await http.get(`/placement-jobs/${jobId.value}/result`, authorized())).data
    message.value = '저장된 결과 재조회 완료'
  })
}
function restoreSavedResult() {
  const savedJobId = route.query.jobId
  if (!/^[1-9]\d*$/.test(String(savedJobId ?? ''))) return
  jobIdEntry.value = String(savedJobId)
  jobId.value = String(savedJobId)
  return refresh()
}
function decide(kind) {
  return run(async () => {
    const plan = selected.value
    const id = plan?.id ?? plan?.planId
    if (!id || plan?.revision == null) throw new Error('배치안 ID 또는 revision이 없습니다.')
    const data = (await http.post(`/placement-plans/${id}/${kind}`, { revision: plan.revision }, authorized())).data
    message.value = `${kind} HTTP 응답 수신`
    result.value = (await http.get(`/placement-jobs/${jobId.value}/result`, authorized())).data
    return data
  })
}
watch(() => props.stopId, () => {
  stopIdEntry.value = String(props.stopId ?? '')
  input.value = null
  result.value = null
  jobId.value = null
  message.value = ''
  if (validStop.value) loadInput()
}, { immediate: true })
watch(() => route.query.jobId, () => {
  if (validStop.value && route.query.jobId) restoreSavedResult()
})
</script>

<template>
  <section aria-label="실제 배치 API 결과">
    <form @submit.prevent="selectStop">
      <label for="placement-stop-id">기항지 ID</label>
      <input id="placement-stop-id" v-model="stopIdEntry" inputmode="numeric" pattern="[1-9][0-9]*" required>
      <button type="submit">기항지 조회</button>
    </form>
    <p v-if="!validStop">실제 기항지 ID를 입력해 주세요. 샘플 차량은 표시하지 않습니다.</p>
    <template v-else>
      <p>기항지 {{ stopId }} · API 상태 {{ busy ? '요청 중' : message || '대기' }}</p>
      <p v-if="error" role="alert">{{ error }}</p>
      <button type="button" :disabled="busy" @click="loadInput">입력 새로고침</button>
      <button type="button" :disabled="busy || !input" @click="requestPlan">배치 요청 및 결과 조회</button>
      <button type="button" :disabled="busy || !jobId" @click="refresh">DB 결과 재조회</button>
      <button type="button" :disabled="busy || !selected" @click="decide('validate')">검증</button>
      <button type="button" :disabled="busy || !selected" @click="decide('approve')">승인</button>
      <form class="saved-job-form" @submit.prevent="selectJob">
        <label for="placement-job-id">저장된 작업 ID</label>
        <input id="placement-job-id" v-model="jobIdEntry" inputmode="numeric" pattern="[1-9][0-9]*" required>
        <button type="submit" :disabled="busy">저장된 작업 불러오기</button>
      </form>
      <p>기존 차량·선박 모델을 사용하는 2.5D 로컬 시뮬레이션입니다. 실선 좌표 및 선박 형상 검증 전 실제 운항 적용은 차단됩니다.</p>
      <p v-if="input">입력에 포함된 갑판 {{ input.decks?.length ?? 0 }}개, 차량 {{ input.vehicles?.length ?? 0 }}대</p>
      <p v-if="vehicleCatalogError" role="status">{{ vehicleCatalogError }} · 추정 모델로 대체하지 않습니다.</p>
      <p v-if="result">작업 {{ jobId }} · 상태 {{ jobStatus }} · 저장된 후보 {{ candidates.length }}건</p>
      <button type="button" @click="comparisonMode = comparisonMode === 'api' ? 'legacy' : 'api'">
        {{ comparisonMode === 'api' ? '기존 더미 화면과 비교' : '실제 API 배치로 돌아가기' }}
      </button>
      <VesselDeckPreview
        v-if="comparisonMode === 'legacy'"
        :vehicles="previewVehicles"
        trip-id="legacy-dummy-preview"
        selected-id="V-18"
        :sample="true"
        :load-zones="previewLoadZones"
      />
      <div v-if="selected && adapted.errors.length" role="alert" class="preview-warning">
        <strong>기존 선박 모델 미리보기를 중단했습니다.</strong>
        <ul><li v-for="warning in adapted.errors" :key="warning">{{ warning }}</li></ul>
      </div>
      <p v-if="selected && adapted.excluded.length" role="status" class="preview-warning">
        렌더링 필수 데이터가 없는 차량 {{ adapted.excluded.length }}대는 임의 모델/제원으로 표시하지 않았습니다.
        <span v-for="item in adapted.excluded" :key="item.id">{{ item.id }}: {{ item.reason }} </span>
      </p>
      <div v-if="comparisonMode === 'api' && selected && input?.decks?.length > 1" class="deck-selector" aria-label="DB 갑판 선택">
        <span>DB 갑판:</span>
        <button
          v-for="deck in input.decks"
          :key="deck.id"
          type="button"
          :aria-pressed="String(deck.id) === String(adapted.deck?.id)"
          @click="selectedDeckId = deck.id"
        >{{ deck.deckLevel }}층 {{ deck.deckName }}</button>
      </div>
      <p v-if="selected && adapted.warnings.length" class="preview-warning" role="note">
        <strong>개략 미리보기 상태</strong>
        <ul><li v-for="warning in adapted.warnings" :key="warning">{{ warning }}</li></ul>
      </p>
      <VesselDeckPreview
        v-if="comparisonMode === 'api' && selected && adapted.deck && !adapted.errors.length"
        :key="`${jobId}-${selected.id ?? selected.planId ?? 0}`"
        :vehicles="adapted.placements"
        :vessel="adapted.vessel"
        :deck="adapted.deck"
        :deck-geometry="adapted.geometry"
        :trip-id="String(input?.voyage?.id ?? input?.voyageId ?? stopId)"
        :selected-id="adapted.placements[0]?.id ?? ''"
        :sample="false"
        :read-only="true"
      />
      <table v-if="selected?.placements?.length && comparisonMode === 'api'">
        <caption>API 배치 결과와 기존 렌더러 입력 데이터</caption>
        <thead><tr><th>차량 ID</th><th>차종 / 모델 ID</th><th>길이×너비×높이 mm</th><th>API X/Y mm</th><th>중량 kg</th><th>선적 순서</th><th>회전°</th></tr></thead>
        <tbody>
          <tr v-for="item in adapted.placements" :key="item.id">
            <td>{{ item.id }}</td><td>{{ item.type }} / {{ item.vehicleModelId }}</td><td>{{ item.lengthMm }}×{{ item.widthMm }}×{{ item.heightMm }}</td><td>{{ item.apiXmm }} / {{ item.apiYmm }}</td><td>{{ item.weightKg ?? '미제공' }}</td><td>{{ item.order }}</td><td>{{ item.rotationDeg }}</td>
          </tr>
        </tbody>
      </table>
    </template>
  </section>
</template>

<style scoped>
.preview-warning {
  margin: 12px 0;
  padding: 10px 12px;
  border: 1px solid #fbbf24;
  border-radius: 8px;
  background: #fffbeb;
  color: #78350f;
}
.preview-warning ul { margin: 6px 0 0; padding-left: 20px; }
.deck-selector { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin: 12px 0; }
.deck-selector button { padding: 6px 10px; border: 1px solid #cbd5e1; border-radius: 6px; background: #fff; }
.deck-selector button[aria-pressed="true"] { border-color: #2563eb; color: #1d4ed8; font-weight: 700; }
</style>
