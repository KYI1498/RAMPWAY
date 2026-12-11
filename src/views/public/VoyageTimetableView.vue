<script setup>
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import UiTable from '../../components/ui/UiTable.vue'
import { TIMETABLE } from '../../constants/timetable'

const { t } = useI18n()
const tables = computed(() =>
  TIMETABLE.map(({ id, ports, trips }) => ({
    id,
    title: t(`fare.${id}`),
    columns: [
      { key: 'trip', label: t('timetable.trip') },
      ...ports.map((port, index) => {
        const role = index === 0 ? 'departure' : index === ports.length - 1 ? 'arrival' : 'stop'

        return {
          key: port,
          label: t(`timetable.${role}`, { port: t(`island.${port}`) }),
        }
      }),
    ],
    rows: trips.map((stops, index) => ({
      id: index + 1,
      trip: t('timetable.tripNumber', { number: index + 1 }),
      ...Object.fromEntries(
        ports.map((port, stopIndex) => [port, stops[stopIndex].filter(Boolean).join(' / ')]),
      ),
    })),
  })),
)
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

      <section
        v-for="table in tables"
        :key="table.id"
        class="fare-section"
        :aria-labelledby="`timetable-${table.id}`"
      >
        <header class="fare-section-heading">
          <h2 :id="`timetable-${table.id}`">{{ table.title }}</h2>
        </header>
        <UiTable class="timetable-grid" :columns="table.columns" :rows="table.rows" />
      </section>
    </div>
  </div>
</template>

<style scoped>
.timetable-page :deep(td) {
  font-variant-numeric: tabular-nums;
}
</style>
