<script setup>
// 1. 화면 구성 요소 · VoyageTimeline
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

<style scoped src="../../styles/components/guidance/voyage-timeline.css"></style>
