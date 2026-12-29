<script setup>
import { computed, nextTick, ref, watch } from 'vue'

const props = defineProps({
  controls: { type: Object, default: null },
  stopId: { type: [Number, String], default: null },
  speed: { type: Number, default: 1 },
})
const emit = defineEmits(['execute', 'call', 'process-call', 'recall', 'skip', 'update:speed'])
const track = ref(null)
const labels = {
  generate: '배치 생성', approve: '배치 확정', START: '운항 시작',
  'ramp-open': '램프 개방', 'ramp-close': '램프 폐쇄',
  OPEN_BOARDING: '승선 개방', ARRIVE: '기항지 도착', DEPART: '출항',
  FINISH: '운항 종료', load: '전체 승선 처리', unload: '전체 하선 처리',
}
const actionLabel = computed(() => labels[props.controls?.action] ?? '처리 대기')
watch(() => props.controls?.index, async () => {
  await nextTick()
  const current = track.value?.querySelector('[aria-current="step"]')
  if (current && track.value) {
    const left = current.offsetLeft - track.value.offsetLeft
    if (left < track.value.scrollLeft || left + current.offsetWidth > track.value.scrollLeft + track.value.clientWidth)
      track.value.scrollTo({ left: Math.max(0, left - 12), behavior: 'smooth' })
  }
})
</script>

<template>
  <section class="operation-timeline" aria-label="운항 순서표">
    <header>
      <strong>운항 순서표</strong>
      <span v-if="controls?.steps?.length && controls.index >= 0">
        {{ controls.index + 1 }} / {{ controls.steps.length }} 단계
      </span>
    </header>
    <ol v-if="controls?.steps?.length" ref="track" class="timeline-track">
      <li v-for="(step, index) in controls.steps" :key="step"
        :class="{ current: index === controls.index, done: index < controls.index }"
        :aria-current="index === controls.index ? 'step' : undefined">
        <span>{{ index < controls.index ? '✓' : index + 1 }}</span>{{ step }}
      </li>
    </ol>
    <div class="timeline-actions">
      <div class="next-action">
        <span role="status">{{ controls?.hint ?? '운항 상태 조회 중입니다.' }}</span>
        <button type="button" class="primary" :disabled="!controls?.enabled" @click="emit('execute')">
          {{ controls?.busy ? '처리 중' : actionLabel }}
        </button>
      </div>
      <div class="timeline-call" v-if="controls?.callAvailable">
        <strong>승선 호출</strong>
        <button type="button" :disabled="!controls?.canCall" @click="emit('call')">다음 차량 호출</button>
        <button type="button" :disabled="!controls?.canRecall" @click="emit('recall')">재안내</button>
        <button type="button" :disabled="!controls?.canRecall" @click="emit('skip')">건너뛰기</button>
        <button type="button" :disabled="!controls?.canProcessCall" @click="emit('process-call')">호출 차량 승선</button>
        <span v-if="controls?.call">{{ controls.call.plateNumber }}</span>
      </div>
      <div v-if="controls?.callAvailable && stopId" class="timeline-board">
        <RouterLink :to="{ name: 'display-boarding', params: { stopId } }" target="_blank" rel="noopener">고객용 승선 안내</RouterLink>
      </div>
      <div class="timeline-tools">
        <span>속도</span>
        <button v-for="value in [1, 2, 4]" :key="value" type="button" :aria-pressed="speed === value"
          @click="emit('update:speed', value)">{{ value }}배</button>
      </div>
    </div>
    <p v-if="controls?.error" class="error" role="alert">{{ controls.error }}</p>
    <p v-else-if="controls?.notice" role="status">{{ controls.notice }}</p>
  </section>
</template>

<style scoped>
.operation-timeline { padding: 14px 18px; background: #fff; color: #123768; border-bottom: 1px solid #c5d5e5; }
header, .timeline-actions, .next-action, .timeline-tools, .timeline-call { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
header { justify-content: space-between; }
header span, .timeline-tools { font-size: 13px; }
.timeline-track { position: relative; display: flex; gap: 8px; overflow-x: auto; padding: 10px 0; margin: 0; list-style: none; }
.timeline-track li { display: flex; align-items: center; flex-shrink: 0; gap: 6px; border: 1px solid #c5d5e5; border-radius: 8px; padding: 6px 10px; font-size: 13px; }
.timeline-track li span { display: grid; place-items: center; width: 20px; height: 20px; border-radius: 50%; background: #e5edf7; }
.timeline-track .current { border-color: #1767e8; background: #eaf2ff; color: #145bc8; font-weight: 700; }
.timeline-track .current span { color: white; background: #1767e8; }
.timeline-track .done span { color: #08734d; background: #d1fae5; }
.timeline-actions { justify-content: flex-start; }
.timeline-tools { margin-left: auto; }
button { border: 1px solid #aabed5; border-radius: 7px; background: white; color: #17477c; padding: 6px 10px; cursor: pointer; }
button:disabled { opacity: .5; cursor: not-allowed; }
.timeline-board a { display: inline-block; border: 1px solid #aabed5; border-radius: 7px; padding: 6px 10px; color: #17477c; text-decoration: none; }
.primary, button[aria-pressed="true"] { background: #1767e8; color: white; border-color: #1767e8; }
p { margin: 6px 0 0; font-size: 13px; }
.error { color: #b42318; }
</style>
