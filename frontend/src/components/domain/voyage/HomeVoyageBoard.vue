<script setup>
import { useButtonText } from '../../../composables/useButtonText'
import { onMounted } from 'vue'
import { useI18n } from 'vue-i18n'
import LiveVoyageTable from './LiveVoyageTable.vue'
import { usePagination } from '../../../composables/usePagination'
import { listVoyageStatus } from '../../../services/catalogs'
import { apiErrorMessage } from '../../../services/http'

const { t } = useI18n()
const koreanDate = new Intl.DateTimeFormat('sv-SE', {
  dateStyle: 'short',
  timeZone: 'Asia/Seoul',
}).format()
const buttonText = useButtonText()
const { content, isLoading, error, load } = usePagination(
  ({ page }, signal) => listVoyageStatus({ date: koreanDate, page }, signal),
)
onMounted(load)
</script>

<template>
  <article class="info-panel home-voyage-board">
    <header>
      <h2 id="home-voyage-board-title">{{ t('homeVoyageBoard.title') }}</h2>
      <RouterLink :to="{ name: 'voyage-status' }">
        {{ buttonText('moreVoyages', 'homeVoyageBoard.more') }} <span aria-hidden="true">›</span>
      </RouterLink>
    </header>
    <p class="home-voyage-note">{{ koreanDate }}</p>
    <p v-if="isLoading" role="status">{{ t('supportPages.loading') }}</p>
    <p v-else-if="error" role="alert">{{ apiErrorMessage(error, t('supportPages.error')) }}</p>
    <p v-else-if="!content.length">{{ t('booking.noTrips') }}</p>
    <LiveVoyageTable
      v-else
      :trips="content.slice(0, 4)"
      labelled-by="home-voyage-board-title"
    />
  </article>
</template>
