<script setup>
// 1. 화면 구성 요소 · PublicVehicleGuidance
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { http } from '../../services/http'

const props = defineProps({
  stopId: { type: [Number, String], required: true },
  kind: { type: String, required: true },
})
const emit = defineEmits(['boarding-update'])
const { t } = useI18n()
const data = ref(null)
const failed = ref(false)
const entryPhase = computed(() => ['CALLED', 'REMINDER_1', 'REMINDER_2', 'REMINDER_3'].includes(data.value?.phase))
watch(() => [props.stopId, props.kind], ([stop, kind], _, cleanup) => {
  const controller = new AbortController()
  let timer
  cleanup(() => { controller.abort(); clearTimeout(timer) })
  data.value = null
  failed.value = false
  async function refresh() {
    try {
      const path = kind === 'boarding' ? 'boarding-call' : 'alighting-plan'
      const response = await http.get(`/guidance/voyage-stops/${encodeURIComponent(stop)}/${path}`,
        { signal: controller.signal })
      if (controller.signal.aborted) return
      data.value = response.data
      failed.value = false
      if (kind === 'boarding') emit('boarding-update', { stop, ...response.data })
    } catch {
      if (controller.signal.aborted) return
      data.value = null
      failed.value = true
      if (kind === 'boarding') emit('boarding-update', { stop, phase: 'UNAVAILABLE' })
    }
    if (!controller.signal.aborted) timer = setTimeout(refresh, 5000)
  }
  if (stop) void refresh()
}, { immediate: true })
</script>

<template>
  <section class="board-calls" aria-live="polite">
    <h2>{{ kind === 'boarding' ? t('portDisplay.calls') : t('personalBoarding.plannedAlighting') }}</h2>
    <p v-if="failed">{{ t('guidance.unavailable') }}</p>
    <template v-else-if="data && kind === 'boarding'">
      <p v-if="data.plateNumber && entryPhase">
        {{ data.plateNumber }} 님, 입장해 주세요.
      </p>
      <p v-else-if="data.plateNumber">{{ data.plateNumber }} · {{ t('personalBoarding.guidanceState.' + data.phase) }}</p>
      <p v-else>{{ t('personalBoarding.emptyCalls') }}</p>
    </template>
    <template v-else-if="data && kind === 'alighting'">
      <ol v-if="data.length">
        <li v-for="(item, index) in data" :key="index">{{ item.unloadingOrder }} · {{ item.plateNumber }} 님, 하선해 주세요.</li>
      </ol>
      <p v-else>{{ t('guidance.empty') }}</p>
    </template>
    <p v-else>{{ t('guidance.loading') }}</p>
  </section>
</template>
