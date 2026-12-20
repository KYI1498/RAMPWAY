<script setup>
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import { formatDisplayDate } from '../../../utils/displayDate'

const props = defineProps({
  date: { type: String, required: true },
  rows: { type: Array, required: true },
  labelledBy: { type: String, required: true },
})

const { t, locale } = useI18n()
const columns = ['date', 'origin', 'departure', 'vessel', 'stops', 'status']
const dateLabel = computed(() =>
  formatDisplayDate(`${props.date}T12:00:00+09:00`, locale.value, {
    month: 'numeric',
    day: 'numeric',
  }),
)
const stopFormatter = computed(() => new Intl.ListFormat(locale.value, { type: 'unit' }))
</script>

<template>
  <div class="home-voyage-table">
    <table :aria-labelledby="labelledBy">
      <thead>
        <tr>
          <th v-for="column in columns" :key="column" scope="col">
            {{ t(`homeVoyageBoard.${column}`) }}
          </th>
        </tr>
      </thead>
      <tbody>
        <tr v-for="row in rows" :key="row.id">
          <td><time :datetime="date">{{ dateLabel }}</time></td>
          <td>{{ t(`island.${row.origin}`) }}</td>
          <td><time :datetime="row.departure">{{ row.departure }}</time></td>
          <td>{{ t('homeVoyageBoard.unconfirmed') }}</td>
          <td>{{ stopFormatter.format(row.stops.map(port => t(`island.${port}`))) }}</td>
          <td><span class="voyage-status-label">{{ t('homeVoyageBoard.pending') }}</span></td>
        </tr>
      </tbody>
    </table>
  </div>
</template>
