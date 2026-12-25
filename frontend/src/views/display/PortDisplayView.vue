<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { fetchGuidanceBoardVoyages, fetchGuidancePort, getOperationDate } from '../../services/guidance'
import VoyageTimeline from '../../components/guidance/VoyageTimeline.vue'
import { getVoyageProgress, voyageStatusKey } from '../../utils/voyageProgress.js'

const route = useRoute()
const { t, locale } = useI18n()
const port = ref(null)
const rows = ref([])
const now = ref(new Date())
const connected = ref(false)
const updated = ref(null)
const error = ref(false)
const root = ref(null)
const fullscreenError = ref(false)
const date = computed(() => /^\d{4}-\d{2}-\d{2}$/.test(String(route.query.date ?? '')) ? route.query.date : getOperationDate())
const logo = `${import.meta.env.BASE_URL}brand/rampway-logo.png`
const clock = computed(() => format(now.value, true))
function format(value, seconds = false) {
  if (!value || !Number.isFinite(new Date(value).getTime())) return '—'
  return new Intl.DateTimeFormat(locale.value, {
    timeZone: 'Asia/Seoul', hour: '2-digit', minute: '2-digit',
    ...(seconds ? { second: '2-digit' } : {}), hourCycle: 'h23',
  }).format(new Date(value))
}
function statusLabel(status) {
  return t(`portDisplay.status.${voyageStatusKey(status)}`)
}
async function fullscreen() {
  fullscreenError.value = false
  try {
    if (document.fullscreenElement) await document.exitFullscreen()
    else await root.value.requestFullscreen()
  } catch { fullscreenError.value = true }
}
watch(() => [route.params.portId, date.value], ([id, day], _, cleanup) => {
  let stopped = false
  let timer
  const controller = new AbortController()
  const signal = controller.signal
  port.value = null
  rows.value = []
  connected.value = false
  updated.value = null
  error.value = false
  const tick = window.setInterval(() => { now.value = new Date() }, 1000)
  cleanup(() => {
    stopped = true
    controller.abort()
    clearTimeout(timer)
    clearInterval(tick)
  })
  async function refresh() {
    try {
      const [p, voyages] = await Promise.all([
        fetchGuidancePort(id, signal),
        fetchGuidanceBoardVoyages({ date: day, portId: id, signal }),
      ])
      const result = voyages.flatMap(voyage => {
        const progress = getVoyageProgress(voyage, voyage.stops, voyage.segments)
        return progress.route.flatMap((stop, index) => String(stop.portId) === String(id)
          ? [{ voyage, stop, next: progress.route[index + 1] ?? null, ordered: progress.route, segments: voyage.segments }]
          : [])
      }).sort((a, b) => new Date(a.stop.arrivalAt ?? a.stop.departureAt) - new Date(b.stop.arrivalAt ?? b.stop.departureAt))
      if (stopped) return
      port.value = p
      rows.value = result
      connected.value = true
      error.value = false
      updated.value = new Date()
    } catch {
      if (!stopped) { connected.value = false; error.value = true }
    } finally {
      if (!stopped) timer = window.setTimeout(refresh, 10000)
    }
  }
  refresh()
}, { immediate: true })
</script>

<template>
  <section ref="root" class="port-display">
    <header class="board-header">
      <img :src="logo" alt="RAMPWAY">
      <h1>{{ port?.name ?? '—' }} · {{ t('portDisplay.title') }}</h1>
      <time>{{ clock }}</time>
    </header>
    <p class="board-meta">{{ date }} · {{ connected ? t('guidance.connected') : t('guidance.unavailable') }}</p>
    <main class="board-content">
      <p v-if="!connected && !rows.length" role="alert">{{ t('guidance.unavailable') }}</p>
      <p v-if="connected && !rows.length">{{ t('guidance.empty') }}</p>
      <p v-if="error && rows.length" role="status">{{ t('guidance.stale', { time: format(updated) }) }}</p>
      <article v-for="row in rows" :key="`${row.voyage.id}-${row.stop.id}`" class="board-voyage">
        <header>
          <h2>{{ row.voyage.vesselName }}</h2>
          <strong>{{ statusLabel(row.voyage.status) }}</strong>
        </header>
        <dl class="board-times">
          <section><dt>{{ t('portDisplay.arrival') }}</dt><dd>{{ format(row.stop.arrivalAt) }}</dd></section>
          <section><dt>{{ t('guidance.departure') }}</dt><dd>{{ format(row.stop.departureAt) }}</dd></section>
          <section><dt>{{ t('portDisplay.next') }}</dt><dd>{{ row.next?.portName ?? '—' }}</dd></section>
          <section><dt>{{ t('portDisplay.nextArrival') }}</dt><dd>{{ format(row.next?.arrivalAt) }}</dd></section>
        </dl>
        <VoyageTimeline :stops="row.ordered" :segments="row.segments" :status="row.voyage.status" />
      </article>
      <section class="board-calls">
        <h2>{{ t('portDisplay.calls') }}</h2>
        <p>{{ t('portDisplay.notLinked') }}</p>
      </section>
    </main>
    <footer class="board-footer">
      <span>{{ t('guidance.notice') }}</span>
      <span>{{ t('guidance.updated') }} {{ format(updated) }}</span>
      <button type="button" @click="fullscreen">{{ t('portDisplay.fullscreen') }}</button>
      <span v-if="fullscreenError" role="alert">{{ t('portDisplay.fullscreenError') }}</span>
    </footer>
  </section>
</template>

<style scoped>
.port-display { min-height: 100dvh; padding: 28px 48px; background: #0B2A5B; color: #fff; display: flex; flex-direction: column; gap: 20px; }
.board-header, .board-voyage header, .board-footer { display: flex; align-items: center; justify-content: space-between; gap: 24px; flex-wrap: wrap; }
.board-header { border-bottom: 1px solid #6987aa; padding-bottom: 18px; }
.board-header img { width: 170px; background: white; padding: 8px; }
.board-header h1 { flex: 1; font-size: clamp(24px, 2.4vw, 42px); }
.board-header time { font-size: clamp(28px, 3vw, 48px); font-variant-numeric: tabular-nums; }
.board-meta, dt { color: #c3d5eb; }
.board-content { flex: 1; display: grid; gap: 20px; align-content: start; }
.board-voyage, .board-calls { background: #143763; padding: 24px; }
.board-voyage h2, .board-calls h2 { font-size: 28px; }
.board-voyage header strong { color: #ffcf70; font-size: 26px; }
.board-times { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 16px; margin: 24px 0; }
.board-times dt { font-size: 20px; }
.board-times dd { margin: 0; font-size: clamp(28px, 3vw, 52px); font-weight: 700; }
.board-calls p { font-size: 24px; }
.board-footer button { border: 1px solid #c3d5eb; padding: 10px 18px; color: white; }
.board-voyage :deep(.timeline-node small), .board-voyage :deep(.timeline-note) { color: #c3d5eb; font-size: 16px; }
.board-voyage :deep(.timeline-node strong) { font-size: 20px; }
.board-voyage :deep(.timeline-dot) { background: #143763; border-color: #a9c5e8; }
.board-voyage :deep(.is-current .timeline-dot), .board-voyage :deep(.is-done .timeline-dot) { background: #7db8ff; }
.board-voyage :deep(.timeline-ship) { color: #fff; }
@media (max-width: 900px) { .board-times { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 700px) { .port-display { padding: 16px; } .board-times { grid-template-columns: 1fr; } }
</style>
