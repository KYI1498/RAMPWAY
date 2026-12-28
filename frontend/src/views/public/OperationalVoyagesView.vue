<script setup>
// 운항 일정과 상세는 같은 운항 API의 항차를 사용한다.
import { ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { fetchLiveVoyages, getOperationDate } from '../../services/guidance'
import { apiErrorMessage } from '../../services/http'
import LiveVoyageTable from '../../components/domain/voyage/LiveVoyageTable.vue'
import PaginationBar from '../../components/ui/PaginationBar.vue'

const route = useRoute()
const { t } = useI18n()
const date = ref(getOperationDate())
const page = ref(0)
const result = ref(null)
const loading = ref(false)
const error = ref(null)
watch([date, page], async ([day, current], _, cleanup) => {
  if (!day) return
  const controller = new AbortController()
  cleanup(() => controller.abort())
  loading.value = true
  error.value = null
  result.value = null
  try {
    const data = await fetchLiveVoyages({ date: day, page: current, signal: controller.signal })
    if (!controller.signal.aborted) result.value = data
  } catch (reason) {
    if (!controller.signal.aborted) error.value = reason
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}, { immediate: true })
function changeDate(event) {
  page.value = 0
  date.value = event.target.value
}
</script>

<template>
  <main class="fare-page">
    <div class="shell fare-shell">
      <h1 id="operational-voyages-title">{{ t(route.name === 'voyage-timetable' ? 'submenu.timetable' : 'voyage.title') }}</h1>
      <section class="fare-section">
        <label>
          {{ t('homeVoyageBoard.sailingDate') }}
          <input type="date" :value="date" @change="changeDate">
        </label>
        <p v-if="loading" role="status">{{ t('supportPages.loading') }}</p>
        <p v-else-if="error" role="alert">{{ apiErrorMessage(error, t('supportPages.error')) }}</p>
        <p v-else-if="!result?.content?.length">{{ t('voyage.unavailable') }}</p>
        <LiveVoyageTable v-else :trips="result.content" show-date labelled-by="operational-voyages-title" />
        <PaginationBar v-if="result?.totalPages > 1" :page="page" :total-pages="result.totalPages"
          :first="page === 0" :last="page + 1 >= result.totalPages" @change-page="page = $event" />
      </section>
    </div>
  </main>
</template>
