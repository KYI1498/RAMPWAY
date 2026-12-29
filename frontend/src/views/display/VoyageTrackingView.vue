<script setup>
// 1. 화면 · VoyageTrackingView
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useLiveVoyage } from '../../composables/useLiveVoyage.js'
import VoyageTimeline from '../../components/guidance/VoyageTimeline.vue'
import { voyageStatusKey, voyageStopStatusKey } from '../../utils/voyageProgress.js'
import { formatGuidanceTime } from '../../stores/guidance'

const route = useRoute()
const { t, locale } = useI18n()
const voyageId = computed(() => route.params.voyageId)
const { voyage, orderedStops, orderedSegments, progress, loading, connected, error, lastUpdatedAt } = useLiveVoyage(voyageId)

const points = computed(() => orderedStops.value.map((stop, index) => ({
  ...stop,
  x: 70 + 860 * index / Math.max(1, orderedStops.value.length - 1),
  y: index % 2 ? 145 : 95,
})))

const path = computed(() => points.value.map((point, index) => {
  if (!index) return `M ${point.x} ${point.y}`
  const previous = points.value[index - 1]
  const middle = (previous.x + point.x) / 2
  return `C ${middle} ${previous.y}, ${middle} ${point.y}, ${point.x} ${point.y}`
}).join(' '))

const shipPoint = computed(() => {
  if (progress.value.position.kind === 'stop') {
    return points.value.find(point => String(point.id) === String(progress.value.position.stopId)) ?? null
  }
  if (progress.value.position.kind === 'segment') {
    const from = points.value.find(point => String(point.id) === String(progress.value.position.fromStopId))
    const to = points.value.find(point => String(point.id) === String(progress.value.position.toStopId))
    return from && to ? { x: (from.x + to.x) / 2, y: (from.y + to.y) / 2 } : null
  }
  return null
})

function format(value) {
  if (!value || !Number.isFinite(new Date(value).getTime())) return '—'
  return new Intl.DateTimeFormat(locale.value, {
    timeZone: 'Asia/Seoul', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
  }).format(new Date(value))
}

const statusLabel = computed(() => t(`portDisplay.status.${voyageStatusKey(voyage.value?.status)}`))
// 현재 기항지가 없으면 다음 기항지의 승선 호출을 연다.
const callStop = computed(() => progress.value.currentStop ?? progress.value.nextStop)
const boardDate = computed(() => {
  // 상세 DTO의 운항일은 date이고 목록 DTO에서는 operationDate다.
  const operationDate = voyage.value?.date ?? voyage.value?.operationDate
  if (operationDate) return operationDate
  if (route.query.date) return route.query.date
  const departure = new Date(voyage.value?.scheduledDepartureAt ?? voyage.value?.departureAt)
  return Number.isFinite(departure.getTime())
    ? departure.toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' })
    : undefined
})
</script>

<template>
  <section class="tracking-page">
    <RouterLink to="/display">{{ t('tracking.back') }}</RouterLink>
    <h1>{{ t('tracking.title') }}</h1>
    <p v-if="loading && !voyage" role="status">{{ t('tracking.loading') }}</p>
    <p v-if="error" role="alert">{{ t('tracking.error') }}</p>
    <p v-if="error && voyage" role="status">{{ t('guidance.stale', { time: formatGuidanceTime(lastUpdatedAt) }) }}</p>

    <template v-if="voyage">
      <header class="tracking-heading">
        <h2>{{ voyage.vesselName || '—' }}</h2>
        <strong>{{ statusLabel }}</strong>
      </header>
      <nav class="tracking-actions" :aria-label="t('guidance.boardLinks')">
        <RouterLink
          v-if="voyage.vesselId"
          :to="{ name: 'display-vessel', params: { vesselId: voyage.vesselId }, query: { date: boardDate } }"
        >{{ t('guidance.vesselBoard') }}</RouterLink>
        <RouterLink
          v-if="callStop?.id"
          :to="{ name: 'display-boarding', params: { stopId: callStop.id } }"
        >{{ t('portDisplay.calls') }}</RouterLink>
        <RouterLink
          :to="{ name: 'booking-lookup', query: { guide: 'deck', voyageId: String(voyageId) } }"
        >{{ t('personalBoarding.deckTitle') }}</RouterLink>
      </nav>

      <section class="tracking-summary">
        <article>
          <span>{{ t('tracking.current') }}</span>
          <strong v-if="progress.position.kind === 'segment'">
            {{ progress.previousStop?.portName }} → {{ progress.nextStop?.portName }}
          </strong>
          <strong v-else>{{ progress.currentStop?.portName || '—' }}</strong>
        </article>
        <article><span>{{ t('tracking.next') }}</span><strong>{{ progress.nextStop?.portName || '—' }}</strong></article>
        <article><span>{{ t('tracking.arrival') }}</span><strong>{{ format(progress.nextStop?.arrivalAt) }}</strong></article>
      </section>

      <section class="tracking-map" :aria-label="t('tracking.route')">
        <svg viewBox="0 0 1000 240" role="img" :aria-label="t('tracking.approx')">
          <path :d="path" fill="none" stroke="#719ACB" stroke-width="3" stroke-dasharray="8 6" />
          <g v-for="point in points" :key="point.id">
            <circle
              :cx="point.x"
              :cy="point.y"
              r="8"
              :fill="progress.stopState(point) === 'next' ? '#FFB020' : ['current', 'done'].includes(progress.stopState(point)) ? '#1D6FE8' : '#FFFFFF'"
              stroke="#1D6FE8"
              stroke-width="2"
            />
            <text :x="point.x" :y="point.y + 32" text-anchor="middle" fill="#0B2A5B" font-size="17">{{ point.portName }}</text>
          </g>
          <g v-if="shipPoint" class="tracking-ship" :style="{ transform: `translate(${shipPoint.x}px, ${shipPoint.y - 24}px)` }" fill="#0B2A5B">
            <path d="M-16 0 H16 L9 10 H-10 Z M-11 -2 V-11 H8 L14 -2 Z M-5 -11 V-16 H3 V-11 Z" />
          </g>
        </svg>
        <p>{{ t('tracking.approx') }}</p>
        <p v-if="progress.locationUnknown" role="status">{{ t('guidance.unknown') }}</p>
      </section>

      <VoyageTimeline :stops="orderedStops" :segments="orderedSegments" :status="voyage.status" />
      <p class="tracking-updated">{{ t('guidance.updated') }} {{ formatGuidanceTime(lastUpdatedAt) }} · {{ connected ? t('guidance.connected') : t('guidance.unavailable') }}</p>

      <section class="tracking-table">
        <table>
          <thead><tr><th>{{ t('tracking.port') }}</th><th>{{ t('tracking.arrival') }}</th><th>{{ t('tracking.departure') }}</th><th>{{ t('tracking.status') }}</th></tr></thead>
          <tbody>
            <tr v-for="stop in orderedStops" :key="stop.id">
              <td>{{ stop.portName }}</td>
              <td>{{ format(stop.arrivalAt) }}</td>
              <td>{{ format(stop.departureAt) }}</td>
              <td>{{ t(`guidance.${voyageStopStatusKey(stop.status)}`) }}</td>
            </tr>
          </tbody>
        </table>
      </section>
    </template>
  </section>
</template>

<style scoped src="../../styles/pages/display/voyage-tracking-view.css"></style>
