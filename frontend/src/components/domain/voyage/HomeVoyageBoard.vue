<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import UiTable from '../../ui/UiTable.vue'
import { sampleVoyage } from '../../../constants/sample-voyage'

const { t } = useI18n()
const dateInKorea = new Intl.DateTimeFormat('sv-SE', { dateStyle: 'short', timeZone: 'Asia/Seoul' })
const displayedDate = ref(dateInKorea.format())
const columns = computed(() => [
  { key: 'vessel', label: t('voyage.vessel') },
  { key: 'route', label: t('fare.route') },
  { key: 'departure', label: t('voyage.departure') },
  { key: 'arrival', label: t('voyage.arrival') },
])
const rows = computed(() => displayedDate.value === sampleVoyage.date
  ? sampleVoyage.sailings.map(sailing => ({
    ...sailing, vessel: sampleVoyage.vessel, route: `${sampleVoyage.from} → ${sampleVoyage.to}`,
  }))
  : [])
let refreshTimer
onMounted(() => {
  refreshTimer = window.setInterval(() => { displayedDate.value = dateInKorea.format() }, 60000)
})
onBeforeUnmount(() => window.clearInterval(refreshTimer))
</script>

<template>
  <article class="info-panel home-voyage-board">
    <header><h2>{{ t('homeVoyageBoard.title') }}</h2></header>
    <p class="home-voyage-note"><time :datetime="displayedDate">{{ displayedDate }}</time></p>
    <template v-if="rows.length">
      <p class="home-voyage-note">{{ t('publicVoyage.sampleSchedule') }}</p>
      <UiTable :columns="columns" :rows="rows" />
    </template>
    <p v-else>{{ t('publicVoyage.noScheduleToday') }}</p>
  </article>
</template>
