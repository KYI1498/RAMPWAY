<script setup>
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import UiTable from '../../components/ui/UiTable.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { usePagination } from '../../composables/usePagination'
import { listVoyageTimetables } from '../../services/catalogs'
import { apiErrorMessage } from '../../services/http'

const { t } = useI18n()
const date = ref(new Intl.DateTimeFormat('sv-SE', { dateStyle: 'short', timeZone: 'Asia/Seoul' }).format())
const applied = ref(date.value)
const { content, isLoading, error, page, totalPages, first, last, resetAndLoad, changePage } =
  usePagination(({ page }, signal) => listVoyageTimetables({ date: applied.value, page }, signal))

const columns = computed(() => [
  { key: 'vesselName', label: t('voyage.vessel') },
  { key: 'from', label: t('booking.departure') },
  { key: 'to', label: t('booking.arrival') },
])
const rows = computed(() => content.value.map(row => ({
  id: row.timetableId,
  vesselName: row.vesselName,
  from: [row.departurePortName, row.departureTime?.slice(0, 5)].filter(Boolean).join(' '),
  to: [row.arrivalPortName, row.arrivalTime?.slice(0, 5), row.arrivalDayOffset ? '+' + row.arrivalDayOffset : ''].filter(Boolean).join(' '),
})))

function search() {
  applied.value = date.value
  return resetAndLoad()
}

onMounted(search)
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

      <form class="voyage-status-filters" @submit.prevent="search">
        <label class="auth-field">
          {{ t('homeVoyageBoard.sailingDate') }}
          <input v-model="date" type="date" required />
        </label>
        <button type="submit" class="auth-primary">{{ t('homeVoyageBoard.search') }}</button>
      </form>
      <p v-if="isLoading" role="status">{{ t('supportPages.loading') }}</p>
      <p v-else-if="error" role="alert">{{ apiErrorMessage(error, t('supportPages.error')) }}</p>
      <p v-else-if="!rows.length">{{ t('booking.noTrips') }}</p>
      <UiTable v-else class="timetable-grid" :columns="columns" :rows="rows" />
      <PaginationBar v-if="totalPages > 1" :page="page" :total-pages="totalPages"
        :first="first" :last="last" @change-page="changePage" />
    </div>
  </div>
</template>

<style scoped>
.timetable-page :deep(td) {
  font-variant-numeric: tabular-nums;
}
</style>
