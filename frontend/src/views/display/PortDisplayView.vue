<script setup>
// 1. 화면 · PortDisplayView
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { fetchGuidanceBoardVoyages, fetchGuidancePort } from '../../services/guidance'
import VoyageTimeline from '../../components/guidance/VoyageTimeline.vue'
import DisplayFooter from '../../components/guidance/DisplayFooter.vue'
import PublicVehicleGuidance from '../../components/guidance/PublicVehicleGuidance.vue'
import { useBoardingVoice } from '../../composables/useBoardingVoice'
import { http } from '../../services/http'
import { operationNoticeText } from '../../services/ttsService'
import { getVoyageProgress, voyageStatusKey } from '../../utils/voyageProgress.js'

const route = useRoute()
const { t, locale } = useI18n()
const port = ref(null)
const rows = ref([])
const operationNotices = ref([])
const now = ref(new Date())
const connected = ref(false)
const updated = ref(null)
const error = ref(false)
const root = ref(null)
watch(() => [route.hash, rows.value.some(row => route.hash === `#boarding-calls-${row.stop.id}`)], async ([hash, found]) => {
  if (!found) return
  if (!/^#boarding-calls-\d+$/.test(hash)) return
  await nextTick()
  root.value?.querySelector(hash)?.scrollIntoView({ block: 'start' })
}, { immediate: true })
const fullscreenError = ref(false)
const date = computed(() => {
  if (/^\d{4}-\d{2}-\d{2}$/.test(String(route.query.date ?? ''))) return route.query.date
  return now.value.toLocaleDateString('sv-SE', { timeZone: 'Asia/Seoul' })
})
const logo = `${import.meta.env.BASE_URL}brand/rampway-logo.png`
const clock = computed(() => format(now.value, true))
const { voiceEnabled, voiceError, voiceState, updateCall, replaceNotices, replacePlacementNotices, replaceOperationNotices, toggleVoice } =
  useBoardingVoice(() => [route.params.portId, date.value], { autoEnabled: true })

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
  operationNotices.value = []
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
      // 터미널 관할 기항지의 신규 운영 배치안만 조회한다.
      const notices = await Promise.all(result.map(async row => {
        try {
          const response = await http.get(`/guidance/voyage-stops/${row.stop.id}/placement-notice`, { signal })
          return response.data || null
        } catch { return null }
      }))
      if (stopped) return
      replacePlacementNotices(notices)
      // 승인·운항 시작 안내를 기항지별로 조회해 전광판과 음성에 함께 반영한다.
      const operations = await Promise.all(result.map(async row => {
        try {
          return (await http.get(`/guidance/voyage-stops/${row.stop.id}/operation-notices`, { signal })).data || []
        } catch { return [] }
      }))
      if (stopped) return
      operationNotices.value = operations.flat()
      replaceOperationNotices(operationNotices.value)
      // 생성 이후 출항 30분 구간에 진입한 경우에도 한 번 안내한다.
      const upcoming = result.filter(row => {
        const remaining = new Date(row.stop.departureAt).getTime() - Date.now()
        return row.stop.boardingAllowed && remaining > 0 && remaining <= 1800000
      })
      const departureNotices = await Promise.all(upcoming.map(async row => {
        try {
          return (await http.get(`/guidance/voyage-stops/${row.stop.id}/boarding-notice`, { signal })).data || null
        } catch { return null }
      }))
      if (stopped) return
      replaceNotices(departureNotices)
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
        <p v-for="notice in operationNotices.filter(n => n.stopId === row.stop.id)" :key="notice.key" role="status">
          {{ operationNoticeText(notice.vesselName, notice.type, notice.destinations ?? []) }}
        </p>
        <PublicVehicleGuidance :id="`boarding-calls-${row.stop.id}`" :stop-id="row.stop.id" kind="boarding" @boarding-update="updateCall" />
      </article>
    </main>
    <DisplayFooter
      :updated="format(updated)"
      :voice-enabled="voiceEnabled"
      :voice-state="voiceState"
      :voice-error="voiceError"
      :fullscreen-error="fullscreenError"
      @fullscreen="fullscreen"
      @toggle-voice="toggleVoice"
    />
  </section>
</template>

<style scoped src="../../styles/pages/display/port-display-view.css"></style>
