<script setup>
import { computed } from 'vue'
import IndividualVehicleControls from './IndividualVehicleControls.vue'

const props = defineProps({
  controls: { type: Object, default: null },
  planStatus: { type: String, default: '' },
  canGenerate: Boolean,
  canEdit: Boolean,
  canApprove: Boolean,
  editing: Boolean,
  dirty: Boolean,
  busy: Boolean,
  speed: { type: Number, default: 1 },
})
const emit = defineEmits(['generate', 'edit', 'save', 'approve', 'execute', 'call', 'process-call',
  'recall', 'skip', 'vehicle', 'update:speed'])
const actionLabels = {
  START: '운항 시작', 'ramp-open': '램프 개방', 'ramp-close': '램프 폐쇄',
  OPEN_BOARDING: '승선 개방', ARRIVE: '기항지 도착', DEPART: '출항',
  FINISH: '운항 종료', load: '전체 승선 처리', unload: '전체 하선 처리',
}
const nextLabel = computed(() => actionLabels[props.controls?.action] ?? '')
</script>

<template>
  <section class="operation-cards" aria-label="3D 운항 제어">
    <strong class="toolbar-title">운항 제어</strong>
    <div class="cards-grid">
      <article class="operation-card">
        <span class="group-label" :title="busy ? '배치 작업 처리 중' : planStatus ? '배치 상태 · ' + planStatus : '저장된 배치안 없음'">배치</span>
        <div class="card-actions">
          <button v-if="!planStatus" class="primary" type="button" :disabled="!canGenerate || busy" @click="emit('generate')">배치 생성</button>
          <template v-else>
            <button v-if="planStatus !== 'DRAFT'" type="button" :disabled="!canGenerate || busy" @click="emit('generate')">새 배치 생성</button>
            <button type="button" :disabled="!canEdit || busy" @click="emit('edit')">수동 모드 수정</button>
            <button v-if="editing || dirty" type="button" :disabled="!dirty || busy" @click="emit('save')">배치 저장</button>
            <button v-if="planStatus === 'DRAFT'" class="primary" type="button" :disabled="!canApprove || dirty || busy" @click="emit('approve')">배치 확정</button>
          </template>
        </div>
        <small v-if="dirty">변경 좌표 저장 필요</small>
      </article>
      <article class="operation-card">
        <span class="group-label" :title="controls?.hint ?? '운항 상태 조회 중입니다.'">운항</span>
        <div class="card-actions">
          <button v-if="nextLabel" class="primary" type="button" :disabled="!controls?.enabled" @click="emit('execute')">{{ nextLabel }}</button>
        </div>
        <div class="card-actions speed" aria-label="승하선 애니메이션 속도">
          <span>속도</span>
          <button v-for="value in [1, 2, 4]" :key="value" type="button" :aria-pressed="speed === value"
            @click="emit('update:speed', value)">{{ value }}배</button>
        </div>
      </article>
      <article class="operation-card">
        <span class="group-label" :title="controls?.call ? controls.call.plateNumber + ' · ' + controls.call.phase : '호출 대기'">호출</span>
        <div class="card-actions">
          <button type="button" :disabled="!controls?.canCall" @click="emit('call')">다음 차량 호출</button>
          <button type="button" :disabled="!controls?.canRecall" @click="emit('recall')">재안내</button>
          <button type="button" :disabled="!controls?.canRecall" @click="emit('skip')">건너뛰기</button>
          <button type="button" :disabled="!controls?.canProcessCall" @click="emit('process-call')">호출 차량 승선</button>
        </div>
      </article>
    </div>
    <p v-if="controls?.error" class="toolbar-status error" role="alert">{{ controls.error }}</p>
    <p v-else class="toolbar-status" role="status">
      {{ planStatus ? '배치 · ' + planStatus : '저장된 배치안 없음' }} ·
      {{ controls?.notice || controls?.hint || '운항 상태 조회 중입니다.' }}
      <template v-if="controls?.call"> · 호출 {{ controls.call.plateNumber }}</template>
    </p>
    <IndividualVehicleControls :vehicles="controls?.vehicles ?? []" @process="emit('vehicle', $event)" />
  </section>
</template>

<style scoped>
.operation-cards { display: flex; align-items: center; justify-content: flex-start; flex-wrap: wrap; gap: 8px; color: #12325a; }
.toolbar-title, .group-label { font-size: 13px; white-space: nowrap; }
.cards-grid, .operation-card, .card-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 5px; }
.cards-grid { justify-content: flex-start; gap: 8px; }
.operation-card { border-left: 1px solid #c5d5e5; padding-left: 8px; }
.speed { font-size: 12px; }
button { border: 1px solid #aabed5; border-radius: 7px; background: white; color: #17477c; padding: 6px 9px; font-size: 13px; cursor: pointer; }
button:disabled { opacity: .5; cursor: not-allowed; }
.primary, button[aria-pressed="true"] { background: #1767e8; color: white; border-color: #1767e8; }
.error { color: #b42318; }
.toolbar-status { flex-basis: 100%; margin: 0; text-align: left; font-size: 12px; }
</style>
