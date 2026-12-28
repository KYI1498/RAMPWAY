<script setup>
// 1. 화면 구성 요소 · HomeVoyageBoard
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import UiTable from '../../ui/UiTable.vue'
import { listVoyageStatus } from '../../../services/catalogs'

const { t } = useI18n()
const dateInKorea = new Intl.DateTimeFormat('sv-SE', { dateStyle: 'short', timeZone: 'Asia/Seoul' })
const displayedDate = ref(dateInKorea.format())
const rows = ref([])
const loading = ref(false)
const error = ref('')
let requestController
let refreshTimer
let dateTimer

const statusLabels = {
  SCHEDULED: 'scheduled', BOARDING: 'boarding', SAILING: 'sailing', DELAYED: 'delayed',
  COMPLETED: 'completed', CANCELLED: 'cancelled',
}
const columns = computed(() => [
  { key: 'vessel', label: t('homeVoyageBoard.vessel') },
  { key: 'route', label: t('homeVoyageBoard.stops') },
  { key: 'departure', label: t('homeVoyageBoard.departure') },
  { key: 'status', label: t('homeVoyageBoard.status') },
])

function formatTime(value) {
  if (!value) return '—'
  return new Intl.DateTimeFormat(undefined, {
    timeZone: 'Asia/Seoul', hour: '2-digit', minute: '2-digit', hourCycle: 'h23',
  }).format(new Date(value))
}

// 2. 승선 불러오기
async function loadBoard() {
  requestController?.abort()
  const current = requestController = new AbortController()
  loading.value = true
  error.value = ''
  try {
    const result = await listVoyageStatus({ date: displayedDate.value, page: 0 }, current.signal)
    if (current.signal.aborted) return
    rows.value = (result.content ?? []).map(voyage => ({
      id: voyage.voyageId,
      vessel: voyage.vesselName ?? '—',
      route: (voyage.stops ?? []).map(stop => stop.portName).filter(Boolean).join(' → ') || '—',
      departure: formatTime(voyage.departureAt),
      status: t(`homeVoyageBoard.statuses.${statusLabels[voyage.status] ?? 'unknown'}`),
    }))
  } catch (reason) {
    if (!current.signal.aborted) {
      rows.value = []
      error.value = reason
    }
  } finally {
    if (!current.signal.aborted) loading.value = false
  }
}

onMounted(() => {
  void loadBoard()
  refreshTimer = window.setInterval(() => { void loadBoard() }, 30000)
  dateTimer = window.setInterval(() => {
    const today = dateInKorea.format()
    if (today !== displayedDate.value) {
      displayedDate.value = today
      void loadBoard()
    }
  }, 60000)
})
onBeforeUnmount(() => {
  requestController?.abort()
  window.clearInterval(refreshTimer)
  window.clearInterval(dateTimer)
})
</script>

<template>
  <article class="info-panel home-voyage-board" aria-live="polite">
    <header>
      <h2>{{ t('guidance.title') }}</h2>
      <RouterLink :to="{ name: 'display-select' }">
        {{ t('guidance.detail') }} <span aria-hidden="true">›</span>
      </RouterLink>
    </header>
    <p class="home-voyage-note"><time :datetime="displayedDate">{{ displayedDate }}</time></p>
    <p v-if="loading && !rows.length">{{ t('supportPages.loading') }}</p>
    <p v-else-if="error" role="alert">{{ t('homeVoyageBoard.loadError') }}</p>
    <UiTable v-else-if="rows.length" :columns="columns" :rows="rows" />
    <p v-else>{{ t('publicVoyage.noScheduleToday') }}</p>
  </article>
</template>
