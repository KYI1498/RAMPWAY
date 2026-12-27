<script setup>
// 1. 화면 구성 요소 · PublicVehicleGuidance
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { http } from '../../services/http'

const props = defineProps({
  stopId: { type: [Number, String], required: true },
  kind: { type: String, required: true },
  showBoardLink: { type: Boolean, default: true },
  demo: { type: Boolean, default: false },
})
const emit = defineEmits(['boarding-update'])
const { t } = useI18n()
const data = ref(null)
const failed = ref(false)
const entryPhase = computed(() => ['CALLED', 'REMINDER_1', 'REMINDER_2', 'REMINDER_3'].includes(data.value?.phase))
watch(() => [props.stopId, props.kind, props.demo], ([stop, kind, demo], _, cleanup) => {
  const controller = new AbortController()
  let timer
  cleanup(() => {
    controller.abort()
    clearTimeout(timer)
    if (kind === 'boarding') emit('boarding-update', { stop, phase: 'UNAVAILABLE' })
  })
  data.value = null
  failed.value = false
  async function refresh() {
    try {
      const path = kind === 'boarding' ? (demo ? 'demo-boarding-call' : 'boarding-call') : 'alighting-plan'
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
    if (!controller.signal.aborted) timer = setTimeout(refresh, demo ? 1000 : 5000)
  }
  if (stop) void refresh()
}, { immediate: true })
</script>

<template>
  <section v-if="kind === 'boarding'" class="boarding-led" aria-live="polite" aria-atomic="true">
    <div class="led-heading">
      <h2>{{ t('portDisplay.calls') }}</h2>
      <RouterLink v-if="showBoardLink" :to="{ name: 'display-boarding', params: { stopId } }">
        {{ t('portDisplay.openCallBoard') }}
      </RouterLink>
    </div>
    <p v-if="failed" class="led-message">{{ t('guidance.unavailable') }}</p>
    <p v-else-if="!data" class="led-message">{{ t('guidance.loading') }}</p>
    <div v-else class="led-grid">
      <div class="led-current">
        <span>{{ t('portDisplay.currentCall') }}</span>
        <strong>{{ data.plateNumber || '—' }}</strong>
        <p v-if="data.plateNumber && entryPhase">{{ t('portDisplay.boardNow') }}</p>
        <p v-else>{{ t('personalBoarding.guidanceState.' + (data.phase || 'NOT_CURRENTLY_CALLED')) }}</p>
        <small v-if="data.loadingOrder">{{ t('personalBoarding.loadingOrder') }} {{ data.loadingOrder }}</small>
      </div>
      <div class="led-next">
        <span>{{ t('portDisplay.nextCall') }}</span>
        <strong>{{ data.nextPlateNumber || '—' }}</strong>
        <small v-if="data.nextLoadingOrder">{{ t('personalBoarding.loadingOrder') }} {{ data.nextLoadingOrder }}</small>
        <p v-else>{{ t('portDisplay.noNextCall') }}</p>
      </div>
    </div>
  </section>
  <section v-else class="board-calls" aria-live="polite">
    <h2>{{ kind === 'boarding' ? t('portDisplay.calls') : t('personalBoarding.plannedAlighting') }}</h2>
    <p v-if="failed">{{ t('guidance.unavailable') }}</p>
    <template v-else-if="data && kind === 'alighting'">
      <ol v-if="data.length">
        <li v-for="(item, index) in data" :key="index">{{ item.unloadingOrder }} · {{ item.plateNumber }} 님, 하선해 주세요.</li>
      </ol>
      <p v-else>{{ t('guidance.empty') }}</p>
    </template>
    <p v-else>{{ t('guidance.loading') }}</p>
  </section>
</template>

<style scoped src="../../styles/components/guidance/public-vehicle-guidance.css"></style>
