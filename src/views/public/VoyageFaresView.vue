<script setup>
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import UiTable from '../../components/ui/UiTable.vue'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import {
  ISLAND_FARE_TIERS,
  PASSENGER_FARES,
  VEHICLE_CLASSES,
  VEHICLE_FARES,
} from '../../constants/fares'

const { locale, t } = useI18n()
const routes = ['outbound', 'inbound', 'interIsland']
const islands = Object.keys(ISLAND_FARE_TIERS)
const activeRoute = ref('outbound')
const departure = ref('jawol')
const arrival = ref('seungbong')
const isInterIsland = computed(() => activeRoute.value === 'interIsland')
const fareText = (key) => t(`fare.${key}`)
const islandName = (key) => t(`island.${key}`)

function islandOptions(unavailableIsland) {
  return islands.map((island) => ({
    value: island,
    label: islandName(island),
    disabled: island === unavailableIsland,
  }))
}
const numberFormat = computed(() => new Intl.NumberFormat(locale.value))

const passengerGroups = {
  basic: [
    { label: 'general', columns: ['adult', 'student', 'discounted', 'child'] },
    { label: 'residents', columns: ['adult', 'discount'] },
    { label: 'incheon', columns: ['standard', 'child'] },
  ],
  surcharge: [
    { label: 'general', columns: ['adult', 'surchargeStudent', 'surchargeSenior', 'surchargeChild'] },
    { label: 'incheon', columns: ['exempt'] },
  ],
}

const vehicleColumns = computed(() =>
  ['category', 'detail', 'generalEmpty', 'generalLoaded', 'residentEmpty', 'residentLoaded'].map(
    (key, index) => ({ key, label: fareText(key), numeric: index >= 2 }),
  ),
)

const vehicleRows = computed(() => {
  const rates = VEHICLE_FARES[isInterIsland.value ? 'island' : 'mainland']

  return VEHICLE_CLASSES.map(({ id, category, detail }, index) => {
    const [generalEmpty, generalLoaded, residentEmpty, residentLoaded] = rates[index]

    return {
      id,
      category: fareText(category),
      detail: t(detail),
      generalEmpty,
      generalLoaded,
      residentEmpty,
      residentLoaded,
    }
  })
})

const pathName = computed(() => {
  if (isInterIsland.value) {
    return [islandName(departure.value), fareText('transit'), islandName(arrival.value)].join(' → ')
  }

  const stops = ['incheon', ...islands]
  if (activeRoute.value === 'inbound') stops.reverse()

  return stops.map(islandName).join(' → ')
})

const passengerRows = computed(() => {
  if (isInterIsland.value) {
    return [{ id: 'island', label: pathName.value, ...PASSENGER_FARES.island }]
  }

  const outbound = activeRoute.value === 'outbound'
  const orderedIslands = outbound ? islands : [...islands].reverse()

  return orderedIslands.map((id) => {
    const stops = outbound ? ['incheon', id] : [id, 'incheon']

    return {
      id,
      label: stops.map(islandName).join(' → '),
      ...PASSENGER_FARES[ISLAND_FARE_TIERS[id]][activeRoute.value],
    }
  })
})
</script>

<template>
  <div class="fare-page">
    <div class="shell fare-shell">
      <nav class="fare-breadcrumb" :aria-label="fareText('route')">
        <RouterLink :to="{ name: 'home' }">{{ fareText('home') }}</RouterLink>
        <span aria-hidden="true">›</span>
        <span>{{ t('nav.schedule') }}</span>
        <span aria-hidden="true">›</span>
        <span aria-current="page">{{ fareText('title') }}</span>
      </nav>
      <h1>{{ fareText('title') }}</h1>
      <p class="fare-intro">{{ fareText('intro') }}</p>

      <div class="fare-directions" role="group" :aria-label="fareText('route')">
        <button
          v-for="direction in routes"
          :key="direction"
          type="button"
          :aria-pressed="activeRoute === direction"
          @click="activeRoute = direction"
        >
          {{ fareText(direction) }}
        </button>
      </div>

      <div v-if="isInterIsland" class="fare-island-pickers">
        <div class="fare-island-picker" role="group" :aria-label="fareText('departure')">
          <span>{{ fareText('departure') }}</span>
          <UiDropdown
            v-model="departure"
            :label="islandName(departure)"
            :options="islandOptions(arrival)"
          />
        </div>
        <div class="fare-island-picker" role="group" :aria-label="fareText('arrival')">
          <span>{{ fareText('arrival') }}</span>
          <UiDropdown
            v-model="arrival"
            :label="islandName(arrival)"
            :options="islandOptions(departure)"
          />
        </div>
      </div>
      <p class="fare-path" aria-live="polite">{{ pathName }}</p>
      <p class="fare-rule">{{ fareText(isInterIsland ? 'viaRule' : 'sameFare') }}</p>

      <section
        v-for="(groups, table) in passengerGroups"
        :key="table"
        class="fare-section"
        :aria-labelledby="`fare-heading-${table}`"
      >
        <header class="fare-section-heading">
          <h2 :id="`fare-heading-${table}`">{{ fareText(table) }}</h2>
          <span>{{ fareText('perPassenger') }}</span>
        </header>
        <div class="ui-table-wrap">
          <table class="ui-table fare-passenger-table" :aria-labelledby="`fare-heading-${table}`">
            <colgroup span="1"></colgroup>
            <colgroup
              v-for="group in groups"
              :key="group.label"
              :span="group.columns.length"
              class="fare-column-group"
            ></colgroup>
            <thead>
              <tr>
                <th rowspan="2" scope="col">{{ fareText('route') }}</th>
                <th
                  v-for="group in groups"
                  :key="group.label"
                  :colspan="group.columns.length"
                  scope="colgroup"
                >
                  {{ fareText(group.label) }}
                </th>
              </tr>
              <tr>
                <template v-for="group in groups" :key="group.label">
                  <th v-for="column in group.columns" :key="column" scope="col">
                    {{ fareText(column) }}
                  </th>
                </template>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in passengerRows" :key="row.id">
                <th scope="row">{{ row.label }}</th>
                <td
                  v-for="(price, index) in row[table]"
                  :key="index"
                  class="is-numeric"
                >
                  {{ numberFormat.format(price) }}
                </td>
                <td v-if="table === 'surcharge'" class="is-numeric">
                  {{ fareText('exempt') }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="fare-section" aria-labelledby="fare-vehicle-heading">
        <header class="fare-section-heading">
          <h2 id="fare-vehicle-heading">{{ fareText('vehicle') }}</h2>
          <span>{{ fareText('perVehicle') }}</span>
        </header>
        <UiTable
          class="fare-vehicle-table"
          :columns="vehicleColumns"
          :rows="vehicleRows"
          :empty-text="fareText('notListed')"
        >
          <template
            v-for="key in ['generalEmpty', 'generalLoaded', 'residentEmpty', 'residentLoaded']"
            :key="key"
            #[`cell-${key}`]="{ value }"
          >
            <span v-if="value === null" :aria-label="fareText('notListed')">—</span>
            <template v-else>{{ numberFormat.format(value) }}</template>
          </template>
        </UiTable>
      </section>
    </div>
  </div>
</template>
