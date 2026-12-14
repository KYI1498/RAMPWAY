<script setup>
import { useButtonText } from '../../composables/useButtonText'
import { computed, shallowRef, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import SupportPageHeading from '../../components/layout/SupportPageHeading.vue'
import UiTable from '../../components/ui/UiTable.vue'
import { bookingRoute } from '../../constants/booking'
import { getVoyageDetails } from '../../services/voyageDetails'
import { formatDisplayDate } from '../../utils/displayDate'

const { locale, t } = useI18n()
const route = useRoute()
const voyage = shallowRef()
const ferryImage = `${import.meta.env.BASE_URL}home/ferry.png`
const sections = ['overview', 'fares', 'ship', 'notes']
const travelNotes = ['noteWeather', 'noteVehicle', 'noteArrival', 'noteFare']

watch(
  () => route.query.demo,
  async (demo) => {
    voyage.value = await getVoyageDetails({ demo: demo === '1' })
  },
  { immediate: true },
)

const columns = (keys) =>
  keys.map((key) => ({
    key,
    label: t(`voyage.${key}`),
    numeric: key === 'price',
  }))

const scheduleColumns = computed(() =>
  columns(['trip', 'origin', 'destination', 'departure', 'arrival', 'duration', 'status']),
)
const fareColumns = computed(() => columns(['fareType', 'price', 'remarks']))
const duration = computed(() =>
  t('voyage.durationValue', {
    hours: Math.floor(voyage.value.durationMinutes / 60),
    minutes: voyage.value.durationMinutes % 60,
  }),
)
const capacity = computed(() => t('voyage.capacityValue', voyage.value))
const routeLabel = computed(() =>
  `${t(voyage.value.originKey)} ↔ ${t(voyage.value.destinationKey)}`,
)
const bookingTarget = computed(() => ({
  ...bookingRoute,
  query: {
    ...bookingRoute.query,
    from: voyage.value.originKey.slice('island.'.length),
    to: voyage.value.destinationKey.slice('island.'.length),
    date: voyage.value.date,
  },
}))
const scheduleRows = computed(() =>
  voyage.value.departures.map((trip) => ({
    ...trip,
    trip: trip.id,
    origin: t(voyage.value.originKey),
    destination: t(voyage.value.destinationKey),
    duration: duration.value,
    status: t('voyage.bookable'),
  })),
)
const fareRows = computed(() => {
  const format = new Intl.NumberFormat(locale.value, { style: 'currency', currency: 'KRW' })

  return voyage.value.fares.map(({ id, fare, remark }) => ({
    id,
    fareType: t(`voyage.${id}`),
    price: format.format(fare),
    remarks: t(`voyage.${remark}`),
  }))
})
const summary = computed(() => {
  const { date, departures } = voyage.value
  const formattedDate = formatDisplayDate(`${date}T00:00:00+09:00`, locale.value, {
    dateStyle: 'full',
  })

  return [
    ['route', routeLabel.value],
    ['date', formattedDate],
    ['departure', departures[0].departure],
    ['arrival', departures[0].arrival],
    ['duration', duration.value],
    ['capacity', capacity.value],
  ]
})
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

      <template v-if="voyage">
        <p class="voyage-demo">{{ t('voyage.demo') }}</p>
        <section id="ship" class="voyage-card voyage-summary" aria-labelledby="vessel-title">
          <img :src="ferryImage" alt="" width="3840" height="1280" />
          <div>
            <small class="voyage-badge">{{ t('voyage.regular') }}</small>
            <h2 id="vessel-title">{{ t('voyage.vessel') }}</h2>
            <dl class="voyage-facts">
              <div v-for="[label, value] in summary" :key="label">
                <dt>{{ t(`voyage.${label}`) }}</dt>
                <dd>{{ value }}</dd>
              </div>
            </dl>
          </div>
          <RouterLink
            class="ui-button ui-button--primary voyage-book-link"
            :to="bookingTarget"
          >
            {{ buttonText('bookVoyage', 'voyage.book') }}
          </RouterLink>
        </section>

        <section class="voyage-card voyage-sections">
          <nav class="voyage-section-nav" :aria-label="t('voyage.overview')">
            <RouterLink
              v-for="section in sections"
              :key="section"
              :to="{ hash: `#${section}`, query: route.query }"
            >
              {{ t(`voyage.${section}`) }}
            </RouterLink>
          </nav>

          <div class="voyage-content">
            <div class="voyage-tables">
              <section id="overview">
                <h2>{{ t('voyage.itinerary') }}</h2>
                <div class="voyage-timeline">
                  <div>
                    <strong>{{ t(voyage.originKey) }}</strong>
                    <span>{{ t('voyage.departure') }} {{ voyage.departures[0].departure }}</span>
                  </div>
                  <span class="voyage-timeline-duration">{{ duration }}</span>
                  <div>
                    <strong>{{ t(voyage.destinationKey) }}</strong>
                    <span>{{ t('voyage.arrival') }} {{ voyage.departures[0].arrival }}</span>
                  </div>
                </div>
              </section>
              <section>
                <h2>{{ t('voyage.timetable') }} ({{ routeLabel }})</h2>
                <UiTable
                  class="voyage-schedule-grid"
                  :columns="scheduleColumns"
                  :rows="scheduleRows"
                />
              </section>
              <section id="fares">
                <h2>{{ t('voyage.fares') }}</h2>
                <UiTable class="voyage-fare-grid" :columns="fareColumns" :rows="fareRows" />
              </section>
            </div>

            <aside class="voyage-sidebar">
              <section class="voyage-panel">
                <h2>{{ t('voyage.status') }}</h2>
                <strong class="voyage-status">{{ t('voyage.normal') }}</strong>
                <ul>
                  <li v-for="status in ['bookable', 'vehicles', 'weather']" :key="status">
                    <span aria-hidden="true">✓</span> {{ t(`voyage.${status}`) }}
                  </li>
                </ul>
              </section>
              <section class="voyage-panel">
                <h2>{{ t('voyage.routeGuide') }}</h2>
                <p class="voyage-route">{{ routeLabel }}</p>
                <p>{{ t('voyage.distance', { km: voyage.distanceKm }) }} · {{ duration }}</p>
              </section>
              <section id="notes" class="voyage-panel voyage-notes">
                <h2>{{ t('voyage.notes') }}</h2>
                <ul>
                  <li v-for="note in travelNotes" :key="note">{{ t(`voyage.${note}`) }}</li>
                </ul>
              </section>
            </aside>
          </div>
        </section>
      </template>
    </div>
  </div>
</template>
