<script setup>
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { getVoyageProgress } from '../../utils/voyageProgress.js'

const props = defineProps({
  stops: { type: Array, default: () => [] },
  segments: { type: Array, default: () => [] },
  status: { type: String, default: '' },
})
const { t } = useI18n()
const progress = computed(() => getVoyageProgress({ status: props.status }, props.stops, props.segments))
const nodes = computed(() => progress.value.route)
const currentIndex = computed(() => nodes.value.findIndex(stop => String(stop.id) === String(progress.value.currentStop?.id)))
const segmentIndex = computed(() => {
  const active = progress.value.activeSegment
  return active ? nodes.value.findIndex((stop, index) =>
    String(stop.id) === String(active.departureStopId)
      && String(nodes.value[index + 1]?.id) === String(active.arrivalStopId)) : -1
})

function label(stop) {
  const state = progress.value.stopState(stop)
  if (state === 'done') return 'done'
  if (state === 'current') {
    const stopStatus = String(stop.status ?? '').toUpperCase()
    if (stopStatus === 'SCHEDULED') return 'waiting'
    return stopStatus === 'BOARDING' ? 'boarding' : 'arrived'
  }
  if (state === 'next') return 'next'
  if (state === 'cancelled') return 'cancelled'
  return 'pending'
}
</script>

<template>
  <section class="guidance-timeline" :aria-label="t('guidance.route')">
    <ol class="timeline-nodes">
      <li
        v-for="(stop, index) in nodes"
        :key="stop.id ?? stop.stopOrder ?? index"
        class="timeline-node"
        :class="{
          'is-current': currentIndex === index,
          'is-done': progress.stopState(stop) === 'done',
          'is-next': progress.stopState(stop) === 'next',
          'is-segment': segmentIndex === index,
          'is-cancelled': progress.stopState(stop) === 'cancelled',
        }"
      >
        <v-icon
          v-if="currentIndex === index || segmentIndex === index"
          icon="mdi-ferry"
          class="timeline-ship"
          size="24"
          :aria-label="t('guidance.approx')"
        />
        <span class="timeline-dot" aria-hidden="true"></span>
        <strong>{{ stop.portName }}</strong>
        <small>{{ t(`guidance.${label(stop)}`) }}</small>
      </li>
    </ol>
    <p v-if="progress.locationUnknown" class="timeline-note">{{ t('guidance.unknown') }}</p>
    <p v-else-if="progress.position.kind === 'segment'" class="timeline-note">{{ t('guidance.approx') }}</p>
  </section>
</template>

<style scoped>
.guidance-timeline { min-width: 0; overflow-x: auto; }
.timeline-nodes { display: flex; list-style: none; margin: 0; padding: 28px 0 0; }
.timeline-node { position: relative; flex: 1; min-width: 56px; display: flex; flex-direction: column; align-items: center; gap: 5px; text-align: center; }
.timeline-node:not(:last-child)::after { content: ''; position: absolute; top: 6px; left: 50%; width: 100%; height: 2px; background: rgb(var(--v-theme-border)); }
.timeline-node.is-done:not(:last-child)::after { background: rgb(var(--v-theme-secondary)); }
.timeline-dot { position: relative; z-index: 1; width: 14px; height: 14px; border: 2px solid rgb(var(--v-theme-muted)); border-radius: 50%; background: rgb(var(--v-theme-surface)); }
.is-current .timeline-dot, .is-done .timeline-dot { background: rgb(var(--v-theme-secondary)); border-color: rgb(var(--v-theme-secondary)); }
.is-next .timeline-dot { border-color: rgb(var(--v-theme-accent)); box-shadow: 0 0 0 3px rgba(var(--v-theme-accent), .18); }
.is-cancelled .timeline-dot { border-style: dashed; }
.timeline-ship { position: absolute; top: -28px; left: 50%; transform: translateX(-50%); color: rgb(var(--v-theme-secondary)); }
.is-segment .timeline-ship { left: 100%; }
.timeline-node strong { font-size: 14px; }
.timeline-node small, .timeline-note { color: rgb(var(--v-theme-muted)); font-size: 12px; }
.timeline-note { margin: 14px 0 0; }
@media (prefers-reduced-motion: reduce) { *, *::before, *::after { scroll-behavior: auto !important; } }
</style>
