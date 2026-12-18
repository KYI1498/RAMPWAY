<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { usePagination } from '../../composables/usePagination'
import { listVoyageStatus } from '../../services/catalogs'
import { apiErrorMessage } from '../../services/http'
import LiveVoyageTable from '../../components/domain/voyage/LiveVoyageTable.vue'

const { t } = useI18n()
const banner = `${import.meta.env.BASE_URL}home/ferry.png`
const today = new Intl.DateTimeFormat('sv-SE', {
  dateStyle: 'short',
  timeZone: 'Asia/Seoul',
}).format()
const date = ref(today)
const applied = ref(today)
const { content, page, totalPages, first, last, totalElements, isLoading, error, resetAndLoad, changePage } =
  usePagination(({ page }, signal) => listVoyageStatus({ date: applied.value, page }, signal))

function search() {
  applied.value = date.value
  return resetAndLoad()
}

onMounted(search)
const buttonText = useButtonText()
</script>

<template>
  <div class="notices-page voyage-status-page">
    <header class="notices-hero support-hero">
      <img :src="banner" alt="" />
      <div class="shell notices-hero-copy">
        <div class="notices-breadcrumb">
          <RouterLink :to="{ name: 'home' }">{{ t('nav.home') }}</RouterLink>
          <span aria-hidden="true">›</span>
          <span>{{ t('nav.schedule') }}</span>
          <span aria-hidden="true">›</span>
          <span aria-current="page">{{ t('submenu.status') }}</span>
        </div>
        <h1 id="voyage-status-title">{{ t('submenu.status') }}</h1>
        <p>{{ t('homeVoyageBoard.intro') }}</p>
      </div>
    </header>

    <div class="shell notices-content">
      <form class="voyage-status-filters" @submit.prevent="search">
        <label class="auth-field">
          {{ t('homeVoyageBoard.sailingDate') }}
          <input v-model="date" type="date" required />
        </label>
        <button class="auth-primary" type="submit">{{ buttonText('searchVoyages', 'homeVoyageBoard.search') }}</button>
      </form>
      <p v-if="isLoading" role="status">{{ t('supportPages.loading') }}</p>
      <p v-else-if="error" role="alert">{{ apiErrorMessage(error, t('supportPages.error')) }}</p>
      <p v-else-if="!content.length">{{ t('booking.noTrips') }}</p>
      <template v-else>
        <p class="notices-muted">{{ t('homeVoyageBoard.results', { date: applied, count: totalElements }) }}</p>
        <LiveVoyageTable
          :trips="content"
          labelled-by="voyage-status-title"
        />
        <PaginationBar v-if="totalPages > 1" :page="page" :total-pages="totalPages" :first="first" :last="last" @change-page="changePage" />
      </template>
    </div>
  </div>
</template>
