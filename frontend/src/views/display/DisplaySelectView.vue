<script setup>
// 1. 화면 · DisplaySelectView
import VoyageTimeline from '../../components/guidance/VoyageTimeline.vue'
import { useI18n } from 'vue-i18n'
import {
  ref,
  computed,
  onMounted,
  onUnmounted,
} from 'vue'

import {
  useGuidanceStore,
  formatGuidanceTime,
} from '../../stores/guidance'
import { voyageStatusKey } from '../../utils/voyageProgress.js'
import { getOperationDate } from '../../services/guidance'

const guidance = useGuidanceStore()
const { t } = useI18n()

const selectedPortId = ref('')
const selectedVesselId = ref('')
const pageError = ref('')
const refreshing = ref(false)
let refreshTimer = null
let disposed = false
let previousToday = getOperationDate()

const portOrder = [
  'IC',
  'JW',
  'SB',
  'DIJ',
  'SIJ',
]

const orderedPorts = computed(() =>
  [...guidance.ports]
    .filter(port => port.status === 'ACTIVE')
    .sort((a, b) => {
      const aIndex = portOrder.indexOf(a.portCode)
      const bIndex = portOrder.indexOf(b.portCode)

      return (
        (aIndex < 0 ? 999 : aIndex) -
        (bIndex < 0 ? 999 : bIndex)
      )
    }),
)

const activeVessels = computed(() =>
  guidance.vessels.filter(
    vessel => vessel.status === 'ACTIVE',
  ),
)

const filteredVoyages = computed(() =>
  guidance.voyages
    .filter(voyage => {
      const matchesPort =
        !selectedPortId.value ||
        (voyage.stops ?? []).some(
          stop =>
            String(stop.portId) ===
            String(selectedPortId.value),
        )

      const matchesVessel =
        !selectedVesselId.value ||
        String(voyage.vesselId) ===
          String(selectedVesselId.value)

      return matchesPort && matchesVessel
    })
    .sort(
      (a, b) =>
        new Date(a.departureAt) -
        new Date(b.departureAt),
    ),
)



function boardingStop(voyage) {
  const stops = (voyage.stops ?? []).filter(stop => stop.boardingAllowed !== false)
  if (selectedPortId.value) {
    return stops.find(stop => String(stop.portId) === String(selectedPortId.value))
  }
  return stops.find(stop => stop.status === 'BOARDING') ?? stops[0]
}

function getStatusClass(status) {
  return voyageStatusKey(status).toLowerCase()
}

// 2. 날짜 변경
async function changeDate(event) {
  const date = event.target.value

  if (!date || refreshing.value) {
    return
  }

  refreshing.value = true
  pageError.value = ''

  try {
    await guidance.selectDate(date)
  } catch (error) {
    pageError.value =
      error?.message || t('guidance.errorDate')
  } finally {
    refreshing.value = false
  }
}

async function refresh() {
  if (
    disposed ||
    refreshing.value ||
    guidance.loading
  ) {
    return
  }

  refreshing.value = true
  pageError.value = ''

  try {
    const today = getOperationDate()
    if (today !== previousToday && guidance.operationDate === previousToday) {
      await guidance.selectDate(today)
    } else {
      await guidance.refresh()
    }
    previousToday = today
  } catch (error) {
    pageError.value =
      error?.message || t('guidance.errorRefresh')
  } finally {
    refreshing.value = false
  }
}

async function initialize() {
  if (refreshing.value) {
    return
  }

  refreshing.value = true
  pageError.value = ''

  try {
    if (guidance.mode !== 'live') {
      await guidance.setMode('live')
    } else {
      await guidance.initialize()
    }
  } catch (error) {
    pageError.value =
      error?.message || t('guidance.errorInit')
  } finally {
    refreshing.value = false
  }
}

function resetFilters() {
  selectedPortId.value = ''
  selectedVesselId.value = ''
}

onMounted(async () => {
  disposed = false

  await initialize()

  if (disposed) {
    return
  }

  refreshTimer = window.setInterval(
    refresh,
    10000,
  )
})

onUnmounted(() => {
  disposed = true

  if (refreshTimer !== null) {
    window.clearInterval(refreshTimer)
    refreshTimer = null
  }
})
</script>

<template>
  <section class="live-guidance shell">
    <nav
      class="breadcrumb"
      :aria-label="t('guidance.breadcrumb')"
    >
      <RouterLink to="/">
          {{ t('guidance.home') }}
        </RouterLink>

      <span>/</span>
      <span>
          {{ t('guidance.section') }}
        </span>
      <span>/</span>

      <strong aria-current="page">
          {{ t('guidance.title') }}
        </strong>
    </nav>

    <header class="page-heading">
      <h1>
          {{ t('guidance.title') }}
        </h1>

      <p>
          {{ t('guidance.intro') }}
        </p>
    </header>

    <section
      class="search-panel"
      :aria-label="t('guidance.filter')"
    >
      <label class="search-field">
        <span>
          {{ t('guidance.date') }}
        </span>

        <input
          type="date"
          :value="guidance.operationDate"
          :disabled="refreshing || guidance.loading"
          @change="changeDate"
        >
      </label>

      <label class="search-field">
        <span>
          {{ t('guidance.port') }}
        </span>

        <select v-model="selectedPortId">
          <option value="">
          {{ t('guidance.allPorts') }}
        </option>

          <option
            v-for="port in orderedPorts"
            :key="port.id"
            :value="port.id"
          >
            {{ port.name }}
          </option>
        </select>
      </label>

      <label class="search-field">
        <span>
          {{ t('guidance.vessel') }}
        </span>

        <select v-model="selectedVesselId">
          <option value="">
          {{ t('guidance.allVessels') }}
        </option>

          <option
            v-for="vessel in activeVessels"
            :key="vessel.id"
            :value="vessel.id"
          >
            {{ vessel.name }}
          </option>
        </select>
      </label>

      <button
        type="button"
        class="reset-button"
        @click="resetFilters"
      >
        <v-icon
          icon="mdi-refresh"
          size="18"
        />
          {{ t('guidance.reset') }}
        </button>
    </section>

    <section
      v-if="pageError || guidance.error"
      class="error-notice"
      role="alert"
    >
      <span>
        {{ pageError || guidance.error }}
      </span>

      <button
        type="button"
        @click="initialize"
      >
          {{ t('guidance.retry') }}
        </button>
    </section>

    <section class="voyage-results">
      <header class="results-heading">
        <h2>
          {{ t('guidance.results') }}
        <span>
            {{ t('guidance.count', { count: filteredVoyages.length }) }}
          </span>
        </h2>

        <section class="refresh-info">
          <span
            class="connection-state"
            :class="{
              connected: guidance.connected,
            }"
          >
            {{
              guidance.connected
                ? t('guidance.connected')
                : guidance.loading || refreshing
                  ? t('guidance.connecting')
                  : t('guidance.unavailable')
            }}
          </span>

          <button
            type="button"
            class="refresh-button"
            :disabled="refreshing || guidance.loading"
            :aria-label="t('guidance.refresh')"
            @click="refresh"
          >
            <v-icon
              icon="mdi-refresh"
              size="20"
            />
          </button>
        </section>
      </header>

      <section
        v-if="!guidance.connected && !guidance.voyages.length"
        class="empty-state"
      >
        <v-icon
          icon="mdi-information-outline"
          size="36"
        />

        <p>
          {{
            guidance.loading || refreshing
              ? t('guidance.loading')
              : t('guidance.unavailable')
          }}
        </p>
      </section>

      <section
        v-else-if="guidance.connected && !filteredVoyages.length"
        class="empty-state"
      >
        <v-icon
          icon="mdi-calendar-search"
          size="40"
        />

        <strong>
          {{ t('guidance.empty') }}
        </strong>

        <p>
          {{ t('guidance.change') }}
        </p>
      </section>

      <section
        v-else
        class="voyage-list"
      >
        <p v-if="!guidance.connected" class="error-notice" role="status">
          {{ t('guidance.stale', { time: guidance.lastUpdatedAt ? formatGuidanceTime(guidance.lastUpdatedAt) : '--:--' }) }}
        </p>
        <p v-if="!filteredVoyages.length" class="empty-state">{{ t('guidance.empty') }}</p>
        <article
          v-for="voyage in filteredVoyages"
          :key="voyage.voyageId"
          class="voyage-card"
        >
          <header class="voyage-header">
            <v-icon
              icon="mdi-ferry"
              size="32"
              class="ship-icon"
            />

            <section class="vessel-info">
              <h3>{{ voyage.vesselName }}</h3>

              <span>
                {{ t('guidance.operation', { date: voyage.operationDate }) }}
              </span>
            </section>

            <span
              class="guidance-status"
              :class="getStatusClass(voyage.status)"
            >
              {{ t('portDisplay.status.' + voyageStatusKey(voyage.status)) }}
            </span>
          </header>

          <section class="voyage-route">
            <section class="route-time">
              <span>
          {{ t('guidance.departure') }}
        </span>

              <strong>
                {{ formatGuidanceTime(voyage.departureAt) }}
              </strong>

              <b>{{ voyage.departurePortName }}</b>
            </section>

            <VoyageTimeline
              :stops="voyage.stops ?? []"
              :segments="voyage.segments ?? []"
              :status="voyage.status"
            />

            <section class="route-time arrival-time">
              <span>
          {{ t('guidance.arrival') }}
        </span>

              <strong>
                {{ formatGuidanceTime(voyage.arrivalAt) }}
              </strong>

              <b>{{ voyage.arrivalPortName }}</b>
            </section>
          </section>
          <nav class="voyage-board-links" :aria-label="t('guidance.boardLinks')">
            <RouterLink :to="{ name: 'booking-lookup', query: { guide: 'deck' } }">
              {{ t('personalBoarding.locationLink') }}
            </RouterLink>
            <RouterLink
              :to="{ name: 'voyage-tracking', params: { voyageId: voyage.voyageId }, query: { date: voyage.operationDate } }"
            >{{ t('guidance.detail') }}</RouterLink>
            <RouterLink
              v-if="voyage.vesselId"
              :to="{ name: 'display-vessel', params: { vesselId: voyage.vesselId }, query: { date: voyage.operationDate } }"
            >{{ t('guidance.vesselBoard') }}</RouterLink>
            <RouterLink
              v-if="boardingStop(voyage)?.id"
              :to="{ name: 'display-boarding', params: { stopId: boardingStop(voyage).id } }"
            >{{ t('portDisplay.calls') }}</RouterLink>
          </nav>
        </article>
      </section>

      <footer class="results-footer">
        <span>
          <v-icon
            icon="mdi-information-outline"
            size="18"
          />
          {{ t('guidance.notice') }}
        </span>

        <span>
          {{ t('guidance.updated') }}

          {{
            guidance.lastUpdatedAt
              ? formatGuidanceTime(guidance.lastUpdatedAt)
              : '--:--'
          }}
        </span>
      </footer>
    </section>
  </section>
</template>

<style scoped src="../../styles/pages/display/display-select-view.css"></style>
