<script setup>
// 1. 화면 · PortDisplayView
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { fetchGuidanceBoardVoyages, fetchGuidancePort } from '../../services/guidance'
import VoyageTimeline from '../../components/guidance/VoyageTimeline.vue'
import PublicVehicleGuidance from '../../components/guidance/PublicVehicleGuidance.vue'
import { TtsService } from '../../services/ttsService'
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
const voiceEnabled = ref(false)
const voiceError = ref('')
const voiceState = ref('')
const voice = new TtsService({
  onError: message => { voiceError.value = message },
  onState: state => { voiceState.value = state },
})
const currentCalls = new Map()
const spoken = new Map()
const announcementPhases = new Set(['CALLED', 'REMINDER_1', 'REMINDER_2', 'REMINDER_3'])
function announceCall(call) {
  if (!voiceEnabled.value || !call?.plateNumber || !announcementPhases.has(call.phase)) return
  const key = [call.plateNumber, call.calledAt, call.phase].join('|')
  if (spoken.get(call.stop) === key) return
  spoken.set(call.stop, key)
  voice.enqueuePlate(call.plateNumber, call.phase.startsWith('REMINDER'), true)
}
function updateCall(call) {
  if (!call.plateNumber) {
    currentCalls.delete(call.stop)
    spoken.delete(call.stop)
    return
  }
  currentCalls.set(call.stop, call)
  announceCall(call)
}
function toggleVoice() {
  voiceEnabled.value = !voiceEnabled.value
  voiceError.value = ''
  voice.setMuted(!voiceEnabled.value)
  if (voiceEnabled.value) currentCalls.forEach(announceCall)
  else spoken.clear()
}
onBeforeUnmount(() => voice.stop())
watch(() => [route.params.portId, date.value], () => {
  currentCalls.clear()
  spoken.clear()
  voice.stop()
})
const date = computed(() => {
  if (/^\d{4}-\d{2}-\d{2}$/.test(String(route.query.date ?? ''))) return route.query.date
  return now.value.toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' })
})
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
        <PublicVehicleGuidance :stop-id="row.stop.id" kind="boarding" @boarding-update="updateCall" />
      </article>
    </main>
    <footer class="board-footer">
      <span>{{ t('guidance.notice') }}</span>
      <span>{{ t('guidance.updated') }} {{ format(updated) }}</span>
      <button type="button" @click="fullscreen">{{ t('portDisplay.fullscreen') }}</button>
      <button type="button" :aria-pressed="voiceEnabled" @click="toggleVoice">
        {{ voiceEnabled ? '음성 끄기' : '음성 켜기' }}
      </button>
      <span v-if="voiceEnabled && voiceState" role="status">
        {{ ({ server: '서버 음성 재생', fallback: '서버 음성 연결 실패', browser: '브라우저 음성 사용' })[voiceState] }}
      </span>
      <span v-if="voiceError" role="alert">{{ voiceError }}</span>
      <span v-if="fullscreenError" role="alert">{{ t('portDisplay.fullscreenError') }}</span>
    </footer>
  </section>
</template>

<style scoped src="../../styles/pages/display/port-display-view.css"></style>
