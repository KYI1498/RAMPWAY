<script setup>
// 1. 화면 · VoyageTimetableView
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import UiTable from '../../components/ui/UiTable.vue'

const { t } = useI18n()
const columns = computed(() => [
  { key: 'from', label: t('booking.departure') },
  { key: 'to', label: t('booking.arrival') },
  { key: 'check', label: t('publicVoyage.timeHeading') },
])
const islands = ['jawol', 'seungbong', 'daeijak', 'soijak']
const rows = computed(() => islands.map(island => ({
  id: island,
  from: t('island.incheon'),
  to: t(`island.${island}`),
  check: t('publicVoyage.checkDate'),
})))
</script>

<template>
  <div class="fare-page">
    <div class="shell fare-shell">
      <nav class="fare-breadcrumb" :aria-label="t('submenu.timetable')">
        <RouterLink :to="{ name: 'home' }">{{ t('nav.home') }}</RouterLink>
        <span aria-hidden="true">›</span>
        <span>{{ t('nav.schedule') }}</span>
        <span aria-hidden="true">›</span>
        <span aria-current="page">{{ t('submenu.timetable') }}</span>
      </nav>
      <h1>{{ t('submenu.timetable') }}</h1>
      <p class="fare-intro">{{ t('publicVoyage.timetableIntro') }}</p>

      <section class="fare-section" aria-labelledby="voyage-timetable-heading">
        <header class="fare-section-heading">
          <h2 id="voyage-timetable-heading">{{ t('publicVoyage.routeHeading') }}</h2>
        </header>
        <UiTable class="timetable-grid" :columns="columns" :rows="rows" />
      </section>
    </div>
  </div>
</template>
