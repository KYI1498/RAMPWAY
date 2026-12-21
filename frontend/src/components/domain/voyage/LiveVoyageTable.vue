<script setup>
import { useI18n } from 'vue-i18n'
import { useButtonText } from '../../../composables/useButtonText'
import { formatDisplayDate } from '../../../utils/displayDate'

defineProps({
  trips: { type: Array, required: true },
  showDate: Boolean,
  labelledBy: { type: String, required: true },
})
const { t, locale } = useI18n()
const buttonText = useButtonText()
</script>

<template>
  <div class="home-voyage-table">
    <table :aria-labelledby="labelledBy">
      <thead>
        <tr>
          <th v-if="showDate" scope="col">{{ t('homeVoyageBoard.sailingDate') }}</th>
          <th scope="col">{{ t('booking.departure') }}</th>
          <th scope="col">{{ t('booking.arrival') }}</th>
          <th scope="col">{{ t('voyage.vessel') }}</th>
          <th scope="col">{{ t('homeVoyageBoard.status') }}</th>
          <th scope="col">{{ t('voyage.title') }}</th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="trip in trips" :key="trip.voyageId">
          <td v-if="showDate">{{ trip.operationDate || '—' }}</td>
          <td>{{ trip.departurePortName }} {{ formatDisplayDate(trip.departureAt, locale, { timeStyle: 'short' }) }}</td>
          <td>{{ trip.arrivalPortName }} {{ formatDisplayDate(trip.arrivalAt, locale, { timeStyle: 'short' }) }}</td>
          <td>{{ trip.vesselName }}</td>
          <td>{{ trip.status || '—' }}</td>
          <td>
            <RouterLink :to="{ name: 'voyage-details', query: { id: trip.voyageId } }">
              {{ buttonText('viewDetails', 'bookingLookup.details') }}
            </RouterLink>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>
