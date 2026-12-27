<script setup>
// 1. 화면 · VoyageFaresView
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  daebuAdditionalVehicleFares,
  daebuPassengerFares,
  daebuVehicleFares,
} from '../../constants/daebu-fares'

const { locale, t } = useI18n()
const directions = ['outbound', 'inbound']
const direction = ref('outbound')
const passengerGroups = ['adult', 'senior', 'child']
const routeGroups = ['jawolRoute', 'otherRoute']
const loadTypes = ['empty', 'loaded']
const passengerTypes = ['resident', 'general']
const notes = ['classification', 'driver', 'citizen', 'fuel', 'surcharge']
const format = computed(() => new Intl.NumberFormat(locale.value))
const label = key => t(`ferryFare.${key}`)
const price = value => value === null ? '—' : format.value.format(value)

function routeName(island) {
  const name = island === 'ijak' ? label('ijak') : t(`island.${island}`)
  const port = t('island.incheon')
  return direction.value === 'outbound' ? `${port} → ${name}` : `${name} → ${port}`
}
</script>

<template>
  <div class="fare-page">
    <div class="shell fare-shell">
      <nav class="fare-breadcrumb" :aria-label="t('fare.route')">
        <RouterLink :to="{ name: 'home' }">{{ t('fare.home') }}</RouterLink>
        <span aria-hidden="true">›</span>
        <span>{{ t('nav.schedule') }}</span>
        <span aria-hidden="true">›</span>
        <span aria-current="page">{{ t('fare.title') }}</span>
      </nav>
      <h1>{{ label('title') }}</h1>
      <p class="fare-intro"><a href="tel:0328876669">☎ 032-887-6669</a></p>
      <ul class="fare-notes">
        <li v-for="note in notes" :key="note">{{ label(note) }}</li>
      </ul>

      <div class="fare-directions" role="group" :aria-label="t('fare.route')">
        <button
          v-for="item in directions"
          :key="item"
          type="button"
          :aria-pressed="direction === item"
          @click="direction = item"
        >
          {{ label(item) }}
        </button>
      </div>

      <section class="fare-section" aria-labelledby="daebu-passenger-title">
        <header class="fare-section-heading">
          <h2 id="daebu-passenger-title">{{ label(direction) }}</h2>
          <span>{{ t('fare.perPassenger') }}</span>
        </header>
        <div class="ui-table-wrap">
          <table class="ui-table fare-passenger-table" aria-labelledby="daebu-passenger-title">
            <colgroup span="1"></colgroup>
            <colgroup v-for="group in passengerGroups" :key="group" span="2" class="fare-column-group"></colgroup>
            <thead>
              <tr>
                <th rowspan="2" scope="col">{{ t('fare.route') }}</th>
                <th v-for="group in passengerGroups" :key="group" colspan="2" scope="colgroup">{{ label(group) }}</th>
              </tr>
              <tr>
                <template v-for="group in passengerGroups" :key="group">
                  <th scope="col">{{ label('general') }}</th>
                  <th scope="col">{{ label('resident') }}</th>
                </template>
              </tr>
            </thead>
            <tbody>
              <tr v-for="[island, prices] in daebuPassengerFares[direction]" :key="island">
                <th scope="row">{{ routeName(island) }}</th>
                <td v-for="(value, index) in prices" :key="index" class="is-numeric">{{ price(value) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="fare-section" aria-labelledby="daebu-vehicle-title">
        <header class="fare-section-heading">
          <h2 id="daebu-vehicle-title">{{ t('fare.vehicle') }}</h2>
          <span>{{ t('fare.perVehicle') }}</span>
        </header>
        <div class="ui-table-wrap">
          <table class="ui-table fare-passenger-table" aria-labelledby="daebu-vehicle-title">
            <colgroup span="1"></colgroup>
            <colgroup v-for="group in routeGroups" :key="group" span="4" class="fare-column-group"></colgroup>
            <thead>
              <tr>
                <th rowspan="3" scope="col">{{ t('fare.category') }}</th>
                <th v-for="group in routeGroups" :key="group" colspan="4" scope="colgroup">{{ label(group) }}</th>
              </tr>
              <tr>
                <template v-for="group in routeGroups" :key="group">
                  <th v-for="type in loadTypes" :key="type" colspan="2">{{ label(type) }}</th>
                </template>
              </tr>
              <tr>
                <template v-for="group in routeGroups" :key="group">
                  <template v-for="type in loadTypes" :key="type">
                    <th v-for="kind in passengerTypes" :key="kind" scope="col">{{ label(kind) }}</th>
                  </template>
                </template>
              </tr>
            </thead>
            <tbody>
              <tr v-for="[vehicle, jawol, other] in daebuVehicleFares" :key="vehicle">
                <th scope="row" class="fare-vehicle-name">{{ label(`vehicles.${vehicle}`) }}</th>
                <td v-for="(value, index) in [...jawol, ...other]" :key="index" class="is-numeric">
                  <span v-if="value === null" :aria-label="t('fare.notListed')">—</span>
                  <template v-else>{{ price(value) }}</template>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p class="fare-rule">{{ t('fare.notes') }}</p>
      </section>

      <section class="fare-section" aria-labelledby="daebu-extra-title">
        <header class="fare-section-heading">
          <h2 id="daebu-extra-title">{{ label('additional') }}</h2>
          <span>{{ label('oneWayWon') }}</span>
        </header>
        <div class="ui-table-wrap">
          <table class="ui-table fare-passenger-table" aria-labelledby="daebu-extra-title">
            <thead>
              <tr>
                <th scope="col">{{ t('fare.category') }}</th>
                <th v-for="group in routeGroups" :key="group" scope="col">{{ label(group) }}</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="[vehicle, jawol, other] in daebuAdditionalVehicleFares" :key="vehicle">
                <th scope="row">{{ label(`vehicles.${vehicle}`) }}</th>
                <td class="is-numeric">{{ price(jawol) }}</td>
                <td class="is-numeric">{{ price(other) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </div>
  </div>
</template>
