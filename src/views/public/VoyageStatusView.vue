<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import VoyageStatusTable from '../../components/domain/voyage/VoyageStatusTable.vue'
import { PLANNED_DEPARTURES } from '../../constants/timetable'

const { t } = useI18n()
const banner = `${import.meta.env.BASE_URL}home/ferry.png`
const today = new Intl.DateTimeFormat('sv-SE', {
  dateStyle: 'short',
  timeZone: 'Asia/Seoul',
}).format()
const date = ref(today)
const origin = ref('')
const applied = ref({ date: today, origin: '' })
const origins = [...new Set(PLANNED_DEPARTURES.map(row => row.origin))]
const options = computed(() => [
  { value: '', label: t('notices.all') },
  ...origins.map(value => ({ value, label: t(`island.${value}`) })),
])
// 날짜는 표에 표시할 기준일이다. 실시간 상태 API 연결 전에는 정기 시간표만 사용한다.
const rows = computed(() => PLANNED_DEPARTURES.filter(
  row => !applied.value.origin || row.origin === applied.value.origin,
))

function search() {
  applied.value = { date: date.value, origin: origin.value }
}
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
        <fieldset class="voyage-status-origin">
          <legend>{{ t('homeVoyageBoard.origin') }}</legend>
          <UiDropdown
            v-model="origin"
            :label="options.find(option => option.value === origin)?.label"
            :options="options"
          />
        </fieldset>
        <button class="auth-primary" type="submit">{{ buttonText('searchVoyages', 'homeVoyageBoard.search') }}</button>
      </form>
      <p class="notices-muted" role="status">
        {{ t('homeVoyageBoard.results', { date: applied.date, count: rows.length }) }}
        · {{ t('homeVoyageBoard.scheduleOnly') }}
      </p>
      <VoyageStatusTable
        :date="applied.date"
        :rows="rows"
        labelled-by="voyage-status-title"
      />
    </div>
  </div>
</template>
