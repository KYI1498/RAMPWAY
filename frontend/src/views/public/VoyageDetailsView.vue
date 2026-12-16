<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { computed, shallowRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import SupportPageHeading from '../../components/layout/SupportPageHeading.vue'
import UiTable from '../../components/ui/UiTable.vue'
import { getVoyageDetails } from '../../services/voyageDetails'
import { listVesselFares } from '../../services/catalogs'
import { usePagination } from '../../composables/usePagination'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import { apiErrorMessage } from '../../services/http'
import { formatDisplayDate } from '../../utils/displayDate'

const { locale, t } = useI18n()
const route = useRoute()
const voyage = shallowRef()
const error = shallowRef(null)
const dateTime = value => formatDisplayDate(value, locale.value, { dateStyle: 'medium', timeStyle: 'short' })
const ferryImage = import.meta.env.BASE_URL + 'home/ferry.png'
const fares = usePagination(({ page }, signal) => listVesselFares({
  vesselId: voyage.value.vesselId,
  departurePortId: voyage.value.stops[0]?.portId,
  arrivalPortId: voyage.value.stops.at(-1)?.portId,
  date: voyage.value.date,
  page,
}, signal))
const fareColumns = computed(() => [
  { key: 'fareType', label: t('voyage.fareType') },
  { key: 'category', label: t('voyage.remarks') },
  { key: 'price', label: t('voyage.price'), numeric: true },
])
const fareRows = computed(() => fares.content.value.map(fare => ({
  ...fare,
  price: new Intl.NumberFormat(locale.value, { style: 'currency', currency: fare.currency }).format(fare.amount),
})))

watch(() => route.query.id, async (id, _, onCleanup) => {
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  voyage.value = undefined
  error.value = null
  try {
    const data = await getVoyageDetails({ id, signal: controller.signal })
    if (controller.signal.aborted) return
    voyage.value = data
    if (data) void fares.resetAndLoad()
  } catch (reason) {
    if (!controller.signal.aborted) error.value = reason
  }
}, { immediate: true })
const buttonText = useButtonText()
</script>

<template>
  <div>
    <SupportPageHeading
      :title="t('voyage.title')"
      :description="t('voyage.intro')"
      :section="t('nav.schedule')"
    />

    <div class="shell voyage-page-body">
      <p v-if="voyage === null">{{ t('voyage.unavailable') }}</p>

      <p v-if="error" role="alert">{{ apiErrorMessage(error, t('supportPages.error')) }}</p>
      <p v-else-if="voyage === undefined">{{ t('supportPages.loading') }}</p>

      <section v-if="voyage" class="voyage-card voyage-summary">
        <img :src="ferryImage" alt="" width="3840" height="1280" />
        <div>
          <h2>{{ voyage.vesselName }}</h2>
          <p>{{ voyage.voyageNumber }} · {{ voyage.status }}</p>
          <dl class="voyage-facts">
            <div><dt>{{ t('voyage.departure') }}</dt><dd>{{ dateTime(voyage.scheduledDepartureAt) }}</dd></div>
            <div><dt>{{ t('voyage.arrival') }}</dt><dd>{{ dateTime(voyage.scheduledArrivalAt) }}</dd></div>
            <div><dt>{{ t('voyage.capacity') }}</dt><dd>{{ voyage.maxPassengers }} / {{ voyage.maxVehicles }}</dd></div>
          </dl>
          <ol>
            <li v-for="stop in voyage.stops" :key="stop.id">{{ stop.portName }} · {{ dateTime(stop.departureAt ?? stop.arrivalAt) }}</li>
          </ol>
        </div>
        <RouterLink class="ui-button ui-button--primary voyage-book-link" :to="{ name: 'booking', query: { date: voyage.date, from: route.query.from, to: route.query.to } }">
          {{ buttonText('bookVoyage', 'voyage.book') }}
        </RouterLink>
      </section>

      <section v-if="voyage" class="voyage-card">
        <h2>{{ t('voyage.commonFares') }}</h2>
        <p v-if="fares.isLoading.value" role="status">{{ t('supportPages.loading') }}</p>
        <p v-else-if="fares.error.value" role="alert">{{ apiErrorMessage(fares.error.value, t('supportPages.error')) }}</p>
        <p v-else-if="!fareRows.length">{{ t('mypage.empty') }}</p>
        <UiTable v-else :columns="fareColumns" :rows="fareRows" />
        <PaginationBar v-if="fares.totalPages.value > 1" :page="fares.page.value" :total-pages="fares.totalPages.value"
          :first="fares.first.value" :last="fares.last.value" @change-page="fares.changePage" />
      </section>
    </div>
  </div>
</template>
