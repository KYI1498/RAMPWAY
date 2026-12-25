<script setup>
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'

const props = defineProps({
  stops: { type: Array, default: () => [] },
  status: { type: String, default: '' },
})
const { t } = useI18n()
const nodes = computed(() => [...props.stops].sort(
  (a, b) => (a.stopSequence ?? a.stopOrder) - (b.stopSequence ?? b.stopOrder),
))
const current = computed(() => {
  if (props.status === 'SCHEDULED') return 0
  if (['COMPLETED', 'CANCELLED'].includes(props.status)) return -1
  return nodes.value.findIndex(stop => ['ARRIVED', 'BOARDING'].includes(stop.status))
})
const segment = computed(() => {
  if (props.status !== 'SAILING') return -1
  const index = nodes.value.findLastIndex(stop => stop.status === 'DEPARTED')
  return index >= 0 && index < nodes.value.length - 1 ? index : -1
})
const unknown = computed(() => !['SCHEDULED', 'COMPLETED', 'CANCELLED'].includes(props.status) && current.value < 0 && segment.value < 0)
function completed(stop) {
  return props.status === 'COMPLETED' || ['DEPARTED', 'COMPLETED'].includes(stop.status)
}
function label(stop, index) {
  if (completed(stop)) return 'done'
  if (props.status === 'SCHEDULED' && index === 0) return 'waiting'
  if (stop.status === 'ARRIVED') return 'arrived'
  if (stop.status === 'BOARDING') return 'boarding'
  if (index === 0) return 'origin'
  if (index === nodes.value.length - 1) return 'terminal'
  return 'pending'
}
</script>

<template>
  <section class="guidance-timeline" :aria-label="t('guidance.route')">
    <ol class="timeline-nodes">
      <li
        v-for="(stop, index) in nodes"
        :key="stop.id ?? stop.stopSequence ?? stop.stopOrder ?? index"
        class="timeline-node"
        :class="{ 'is-current': current === index, 'is-done': completed(stop), 'is-segment': segment === index }"
      >
        <v-icon
          v-if="current === index || segment === index"
          icon="mdi-ferry"
          class="timeline-ship"
          size="24"
          :aria-label="t('guidance.approx')"
        />
        <span class="timeline-dot" aria-hidden="true"></span>
        <strong>{{ stop.portName }}</strong>
        <small>{{ t(`guidance.${label(stop, index)}`) }}</small>
      </li>
    </ol>
    <p v-if="unknown" class="timeline-note">{{ t('guidance.unknown') }}</p>
    <p v-else-if="segment >= 0" class="timeline-note">{{ t('guidance.approx') }}</p>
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
.timeline-ship { position: absolute; top: -28px; left: 50%; transform: translateX(-50%); color: rgb(var(--v-theme-secondary)); }
.is-segment .timeline-ship { left: 100%; }
.timeline-node strong { font-size: 14px; }
.timeline-node small, .timeline-note { font-size: 12px; color: rgb(var(--v-theme-muted)); }
.timeline-note { margin: 8px 0 0; text-align: center; }
</style>
