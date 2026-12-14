<script setup>
import { useButtonText } from '../../../composables/useButtonText'
import { useI18n } from 'vue-i18n'
import VoyageStatusTable from './VoyageStatusTable.vue'
import { PLANNED_DEPARTURES } from '../../../constants/timetable'

const { t } = useI18n()
const koreanDate = new Intl.DateTimeFormat('sv-SE', {
  dateStyle: 'short',
  timeZone: 'Asia/Seoul',
}).format()
const buttonText = useButtonText()
</script>

<template>
  <article class="info-panel home-voyage-board">
    <header>
      <h2 id="home-voyage-board-title">{{ t('homeVoyageBoard.title') }}</h2>
      <RouterLink :to="{ name: 'voyage-status' }">
        {{ buttonText('moreVoyages', 'homeVoyageBoard.more') }} <span aria-hidden="true">›</span>
      </RouterLink>
    </header>
    <p class="home-voyage-note">{{ t('homeVoyageBoard.planned') }}</p>
    <VoyageStatusTable
      :date="koreanDate"
      :rows="PLANNED_DEPARTURES"
      labelled-by="home-voyage-board-title"
    />
  </article>
</template>
