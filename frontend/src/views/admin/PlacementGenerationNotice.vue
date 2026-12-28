<script setup>
// 배치 생성 요청부터 결과 수신까지 경과 시간을 표시한다.
import { computed, onBeforeUnmount, ref } from 'vue'

const props = defineProps({ generation: { type: Object, required: true } })
const now = ref(Date.now())
const timer = window.setInterval(() => { now.value = Date.now() }, 1000)
onBeforeUnmount(() => window.clearInterval(timer))
const elapsed = computed(() => {
  const started = Date.parse(props.generation.requestedAt ?? '')
  return Number.isFinite(started) ? Math.max(0, Math.floor((now.value - started) / 1000)) : 0
})
const label = computed(() => ({
  REQUESTING: '배치 생성 요청 중',
  QUEUED: '배치 생성 대기 중',
  RUNNING: '차량 배치 및 경로 계산 중',
  RESULT_LOADING: '배치 결과 불러오는 중',
}[props.generation.status] ?? '배치 생성 중'))
</script>

<template>
  <Teleport to="body">
    <div class="generation-backdrop">
      <div class="generation-dialog" role="status" aria-live="polite">
        <span class="generation-spinner" aria-hidden="true"></span>
        <div>
          <strong>배치 생성 중</strong>
          <p>{{ label }}</p>
          <p>
            <template v-if="generation.vehicleCount != null">대상 차량 {{ generation.vehicleCount }}대 · </template>
            경과 {{ elapsed }}초
          </p>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.generation-backdrop {
  position: fixed;
  inset: 0;
  z-index: 2500;
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgb(15 23 42 / 38%);
}
.generation-dialog {
  display: flex;
  align-items: center;
  gap: 18px;
  width: min(100%, 380px);
  padding: 24px;
  border: 1px solid #cbd5e1;
  border-radius: 14px;
  background: #fff;
  color: #123768;
  box-shadow: 0 12px 36px rgb(15 23 42 / 20%);
}
.generation-dialog strong { font-size: 20px; }
.generation-dialog p { margin: 4px 0 0; font-size: 14px; }
.generation-spinner {
  flex: 0 0 36px;
  width: 36px;
  height: 36px;
  border: 4px solid #dbeafe;
  border-top-color: #2563eb;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}
@keyframes spin { to { transform: rotate(360deg); } }
@media (prefers-reduced-motion: reduce) {
  .generation-spinner { animation: none; }
}
</style>
