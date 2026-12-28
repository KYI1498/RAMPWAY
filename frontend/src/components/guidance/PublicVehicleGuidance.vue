<script setup>
// 1. 화면 구성 요소 · PublicVehicleGuidance
import { useI18n } from 'vue-i18n'
import { usePublicVehicleGuidance } from '../../composables/usePublicVehicleGuidance'

const props = defineProps({
  stopId: { type: [Number, String], required: true },
  kind: { type: String, required: true },
  showBoardLink: { type: Boolean, default: true },
})
const emit = defineEmits(['boarding-update'])
const { t } = useI18n()
const { data, failed, entryPhase } = usePublicVehicleGuidance(
  () => props.stopId,
  () => props.kind,
  (update) => emit('boarding-update', update),
)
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
