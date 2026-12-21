<script setup>
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import UiTable from '../../components/ui/UiTable.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { usePagination } from '../../composables/usePagination'
import { getReferenceTimetable, listVoyageTimetables } from '../../services/catalogs'
import { apiErrorMessage } from '../../services/http'

const { t } = useI18n()
const date = ref(new Intl.DateTimeFormat('sv-SE', { dateStyle: 'short', timeZone: 'Asia/Seoul' }).format())
const applied = ref(date.value)
const referenceDate = ref(null)
const searched = ref(false)
const reference = usePagination(async ({ page }, signal) => {
  const result = await getReferenceTimetable(page, signal)
  if (!signal.aborted) referenceDate.value = result.date
  return result.timetable ?? { content: [], page: 0, size: 10, totalElements: 0, totalPages: 0, first: true, last: true }
})
const { content, isLoading, error, page, totalPages, first, last, resetAndLoad, changePage } =
  usePagination(({ page }, signal) => listVoyageTimetables({ date: applied.value, page }, signal))

const columns = computed(() => [
  { key: 'vesselName', label: t('voyage.vessel') },
  { key: 'from', label: t('booking.departure') },
  { key: 'to', label: t('booking.arrival') },
])
const toRows = list => list.map(row => ({
  id: row.timetableId,
  vesselName: row.vesselName,
  from: [row.departurePortName, row.departureTime?.slice(0, 5)].filter(Boolean).join(' '),
  to: [row.arrivalPortName, row.arrivalTime?.slice(0, 5), row.arrivalDayOffset ? '+' + row.arrivalDayOffset : ''].filter(Boolean).join(' '),
}))
const rows = computed(() => toRows(content.value))
const referenceRows = computed(() => toRows(reference.content.value))

function search() {
  searched.value = true
  applied.value = date.value
  return resetAndLoad()
}

onMounted(() => reference.resetAndLoad())
</script>

<template>
  <div class="fare-page timetable-page">
    <div class="shell fare-shell">
      <nav class="fare-breadcrumb" :aria-label="t('voyage.timetable')">
        <RouterLink :to="{ name: 'home' }">{{ t('fare.home') }}</RouterLink>
        <span aria-hidden="true">›</span>
        <span>{{ t('nav.schedule') }}</span>
        <span aria-hidden="true">›</span>
        <span aria-current="page">{{ t('voyage.timetable') }}</span>
      </nav>
      <h1>{{ t('voyage.timetable') }}</h1>
      <p class="fare-intro">{{ t('timetable.description') }}</p>

      <section class="fare-section">
        <header class="fare-section-heading"><h2>{{ t('timetable.reference') }}</h2><span v-if="referenceDate">{{ referenceDate }}</span></header>
        <p class="fare-intro">{{ t('timetable.referenceNote') }}</p>
        <p v-if="reference.isLoading.value" role="status">{{ t('supportPages.loading') }}</p>
        <p v-else-if="reference.error.value" role="alert">{{ apiErrorMessage(reference.error.value, t('supportPages.error')) }}</p>
        <UiTable v-else-if="referenceRows.length" class="timetable-grid" :columns="columns" :rows="referenceRows" />
        <p v-else>{{ t('booking.noTrips') }}</p>
        <PaginationBar v-if="reference.totalPages.value > 1" :page="reference.page.value" :total-pages="reference.totalPages.value"
          :first="reference.first.value" :last="reference.last.value" @change-page="reference.changePage" />
      </section>
      <form class="voyage-status-filters" @submit.prevent="search">
        <label class="auth-field">
          {{ t('homeVoyageBoard.sailingDate') }}
          <input v-model="date" type="date" required />
        </label>
        <button type="submit" class="auth-primary">{{ t('homeVoyageBoard.search') }}</button>
      </form>
      <p v-if="!searched" hidden></p>
      <p v-else-if="isLoading" role="status">{{ t('supportPages.loading') }}</p>
      <p v-else-if="error" role="alert">{{ apiErrorMessage(error, t('supportPages.error')) }}</p>
      <p v-else-if="!rows.length">{{ t('booking.noTrips') }}</p>
      <UiTable v-else class="timetable-grid" :columns="columns" :rows="rows" />
      <PaginationBar v-if="searched && totalPages > 1" :page="page" :total-pages="totalPages"
        :first="first" :last="last" @change-page="changePage" />
    </div>
  </div>
</template>

<style scoped>
.timetable-page :deep(td) {
  font-variant-numeric: tabular-nums;
}
</style>
