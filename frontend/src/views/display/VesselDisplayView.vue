<script setup>
// 1. 화면 · VesselDisplayView
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { fetchGuidanceBoardVoyages, fetchGuidanceVessel } from '../../services/guidance'
import VoyageTimeline from '../../components/guidance/VoyageTimeline.vue'
import DisplayFooter from '../../components/guidance/DisplayFooter.vue'
import { http } from '../../services/http'
import { useBoardingVoice } from '../../composables/useBoardingVoice'
import PublicVehicleGuidance from '../../components/guidance/PublicVehicleGuidance.vue'
import { getVoyageProgress, voyageStatusKey } from '../../utils/voyageProgress.js'

const route = useRoute()
const { t, locale } = useI18n()
const vessel = ref(null)
const rows = ref([])
const now = ref(new Date())
const connected = ref(false)
const updated = ref(null)
const error = ref(false)
const root = ref(null)
const fullscreenError = ref(false)
const date = computed(() => {
  if (/^\d{4}-\d{2}-\d{2}$/.test(String(route.query.date ?? ''))) return route.query.date
  return now.value.toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' })
})
const { voiceEnabled, voiceError, voiceState, updateCall, replaceNotices, replacePlacementNotices, replaceOperationNotices, toggleVoice } =
  useBoardingVoice(() => [route.params.vesselId, date.value], { autoEnabled: true })
const logo = `${import.meta.env.BASE_URL}brand/rampway-logo.png`
const clock = computed(() => format(now.value, true))
// 바로가기의 기항지는 해당 선박의 당일 항차에 속할 때만 표시한다.
const requestedStopId = computed(() => /^#boarding-calls-(\d+)$/.exec(route.hash)?.[1] ?? null)
function callStop(row) {
  const requested = row.progress.route.find(stop => String(stop.id) === requestedStopId.value)
  return requested ?? (row.voyage.status === 'BOARDING' ? row.progress.currentStop : null)
}
watch(() => [route.hash, rows.value.some(row => callStop(row) && String(callStop(row).id) === requestedStopId.value)],
  async ([hash, found]) => {
    if (!found || !requestedStopId.value) return
    await nextTick()
    root.value?.querySelector(hash)?.scrollIntoView({ block: 'start' })
  }, { immediate: true })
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
function currentLocation(progress) {
  if (progress.position.kind === 'segment') {
    return `${progress.previousStop?.portName ?? '—'} → ${progress.nextStop?.portName ?? '—'}`
  }
  return progress.currentStop?.portName ?? '—'
}
async function fullscreen() {
  fullscreenError.value = false
  try {
    if (document.fullscreenElement) await document.exitFullscreen()
    else await root.value.requestFullscreen()
  } catch { fullscreenError.value = true }
}
watch(() => [route.params.vesselId, date.value], ([id, day], _, cleanup) => {
  let stopped = false
  let timer
  const controller = new AbortController()
  const signal = controller.signal
  vessel.value = null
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
        fetchGuidanceVessel(id, signal),
        fetchGuidanceBoardVoyages({ date: day, vesselId: id, signal }),
      ])
      const result = voyages.map(voyage => ({
        voyage,
        progress: getVoyageProgress(voyage, voyage.stops, voyage.segments),
      })).sort((a, b) => new Date(a.voyage.scheduledDepartureAt) - new Date(b.voyage.scheduledDepartureAt))
      if (stopped) return
      vessel.value = p
      rows.value = result
      // 실제 배치안이 생성된 기항지의 30분 전 안내만 조회한다.
      const stops = result.flatMap(row => row.progress.route)
        .filter(stop => stop.boardingAllowed && stop.departureAt
          && new Date(stop.departureAt).getTime() > Date.now()
          && new Date(stop.departureAt).getTime() - Date.now() <= 1800000)
      const notices = await Promise.all(stops.map(async stop => {
        try {
          const { data } = await http.get(`/guidance/voyage-stops/${stop.id}/boarding-notice`, { signal })
          return data || null
        } catch { return null }
      }))
      if (stopped) return
      replaceNotices(notices)
      // 선박 전광판에서도 배치 생성·확정·운항 시작 안내를 수신한다.
      const boardingStops = result.flatMap(row => row.progress.route).filter(stop => stop.boardingAllowed)
      const events = await Promise.all(boardingStops.map(async stop => {
        try {
          const [placement, operations] = await Promise.all([
            http.get(`/guidance/voyage-stops/${stop.id}/placement-notice`, { signal }),
            http.get(`/guidance/voyage-stops/${stop.id}/operation-notices`, { signal }),
          ])
          return { placement: placement.data, operations: operations.data ?? [] }
        } catch { return { placement: null, operations: [] } }
      }))
      if (stopped) return
      replacePlacementNotices(events.map(event => event.placement))
      replaceOperationNotices(events.flatMap(event => event.operations))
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
  <section ref="root" class="vessel-display">
    <header class="board-header">
      <img :src="logo" alt="RAMPWAY">
      <h1>{{ vessel?.name ?? '—' }} · {{ t('vesselDisplay.title') }}</h1>
      <time>{{ clock }}</time>
    </header>
    <p class="board-meta">{{ date }} · {{ connected ? t('guidance.connected') : t('guidance.unavailable') }}</p>
    <main class="board-content">
      <p v-if="!connected && !rows.length" role="alert">{{ t('guidance.unavailable') }}</p>
      <p v-if="connected && !rows.length">{{ t('guidance.empty') }}</p>
      <p v-if="error && rows.length" role="status">{{ t('guidance.stale', { time: format(updated) }) }}</p>
      <article v-for="row in rows" :key="row.voyage.id" class="board-voyage">
        <header>
          <h2>{{ row.voyage.vesselName }}</h2>
          <strong>{{ statusLabel(row.voyage.status) }}</strong>
        </header>
        <dl class="board-times">
          <section><dt>{{ t('vesselDisplay.current') }}</dt><dd>{{ currentLocation(row.progress) }}</dd></section>
          <section><dt>{{ t('portDisplay.next') }}</dt><dd>{{ row.progress.nextStop?.portName ?? '—' }}</dd></section>
          <section><dt>{{ t('portDisplay.nextArrival') }}</dt><dd>{{ format(row.progress.nextStop?.arrivalAt) }}</dd></section>
        </dl>
        <VoyageTimeline :stops="row.progress.route" :segments="row.voyage.segments" :status="row.voyage.status" />
        <p class="board-meta">{{ t('guidance.approx') }}</p>
        <PublicVehicleGuidance
          v-if="callStop(row)?.id"
          :id="`boarding-calls-${callStop(row).id}`"
          :stop-id="callStop(row).id"
          kind="boarding"
          @boarding-update="updateCall"
        />
      </article>
    </main>
    <DisplayFooter
      :updated="format(updated)"
      :voice-enabled="voiceEnabled"
      :voice-state="voiceState"
      :voice-error="voiceError"
      @toggle-voice="toggleVoice"
      :fullscreen-error="fullscreenError"
      @fullscreen="fullscreen"
    />
  </section>
</template>

<style scoped src="../../styles/pages/display/vessel-display-view.css"></style>
