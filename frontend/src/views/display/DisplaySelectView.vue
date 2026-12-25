<script setup>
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

const guidance = useGuidanceStore()
const { t } = useI18n()

const selectedPortId = ref('')
const selectedVesselId = ref('')
const pageError = ref('')
const refreshing = ref(false)

let refreshTimer = null
let disposed = false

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



function getStatusClass(status) {
  return voyageStatusKey(status).toLowerCase()
}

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
    await guidance.refresh()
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
          <RouterLink
            class="voyage-detail-link"
            :to="{ name: 'voyage-tracking', params: { voyageId: voyage.voyageId } }"
          >
            {{ t('guidance.detail') }}
          </RouterLink>
          <nav class="voyage-board-links" :aria-label="t('guidance.boardLinks')">
            <RouterLink
              v-if="voyage.departurePortId"
              :to="{ name: 'display-port', params: { portId: voyage.departurePortId }, query: { date: voyage.operationDate } }"
            >{{ t('guidance.portBoard') }}</RouterLink>
            <RouterLink
              v-if="voyage.vesselId"
              :to="{ name: 'display-vessel', params: { vesselId: voyage.vesselId }, query: { date: voyage.operationDate } }"
            >{{ t('guidance.vesselBoard') }}</RouterLink>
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

<style scoped>
.live-guidance {
  --guidance-ink: rgb(var(--v-theme-ink));
  --guidance-muted: rgb(var(--v-theme-muted));
  --guidance-line: rgb(var(--v-theme-border));
  --guidance-surface: rgb(var(--v-theme-surface));
  --guidance-bg: rgb(var(--v-theme-background));
  --guidance-blue: rgb(var(--v-theme-secondary));

  width: 100%;
  max-width: 1240px;
  min-height: 65vh;

  margin: 0 auto;
  padding: 36px 24px 64px;

  color: var(--guidance-ink);
}

.breadcrumb {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;

  margin-bottom: 24px;

  color: var(--guidance-muted);
  font-size: 13px;
}

.breadcrumb a {
  color: inherit;
  text-decoration: none;
}

.breadcrumb a:hover {
  text-decoration: underline;
}

.breadcrumb strong {
  color: var(--guidance-ink);
  font-weight: 600;
}

.page-heading {
  margin-bottom: 28px;
}

.page-heading h1 {
  margin: 0 0 10px;

  font-size: 32px;
  font-weight: 700;
}

.page-heading p {
  margin: 0;

  color: var(--guidance-muted);
  font-size: 15px;
}

.search-panel {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr auto;
  align-items: end;
  gap: 20px;

  margin-bottom: 36px;
  padding: 24px;

  border: 1px solid var(--guidance-line);
  border-radius: 8px;

  background: var(--guidance-surface);
}

.search-field {
  display: flex;
  flex-direction: column;
  gap: 9px;

  min-width: 0;

  font-size: 14px;
  font-weight: 600;
}

.search-field input,
.search-field select {
  width: 100%;
  height: 46px;
  padding: 0 14px;

  border: 1px solid var(--guidance-line);
  border-radius: 6px;

  background: var(--guidance-surface);
  color: var(--guidance-ink);

  font: inherit;
  font-weight: 400;
}

.reset-button,
.refresh-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;

  height: 46px;
  padding: 0 16px;

  border: 1px solid var(--guidance-line);
  border-radius: 6px;

  background: var(--guidance-surface);
  color: var(--guidance-ink);

  font: inherit;
  font-size: 14px;

  cursor: pointer;
}

.reset-button:hover,
.refresh-button:hover {
  border-color: var(--guidance-blue);
  color: var(--guidance-blue);
}

.refresh-button:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.results-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;

  margin-bottom: 16px;
}

.results-heading h2 {
  margin: 0;

  font-size: 23px;
  font-weight: 700;
}

.results-heading h2 span {
  margin-left: 8px;

  color: var(--guidance-blue);
  font-size: 16px;
}

.refresh-info {
  display: flex;
  align-items: center;
  gap: 12px;
}

.connection-state {
  color: var(--guidance-muted);
  font-size: 13px;
}

.connection-state.connected {
  color: var(--guidance-blue);
}

.refresh-button {
  width: 36px;
  height: 36px;
  padding: 0;
}

.voyage-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.voyage-card {
  padding: 20px;

  border: 1px solid var(--guidance-line);
  border-radius: 8px;

  background: var(--guidance-surface);
}

.voyage-header {
  display: flex;
  align-items: center;
  gap: 14px;

  padding-bottom: 14px;

  border-bottom: 1px solid var(--guidance-line);
}

.ship-icon {
  color: var(--guidance-blue);
}

.vessel-info {
  flex: 1;
}

.vessel-info h3 {
  margin: 0 0 5px;

  font-size: 21px;
  font-weight: 700;
}

.vessel-info span {
  color: var(--guidance-muted);
  font-size: 13px;
}

.voyage-card .guidance-status {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 7px 14px;
  border: none;
  border-radius: 5px;
  box-shadow: none;
  background: rgba(var(--v-theme-secondary), 0.09);
  color: rgb(var(--v-theme-secondary));
  font-size: 14px;
  font-weight: 600;
  white-space: nowrap;
}

.voyage-card .guidance-status.sailing,
.voyage-card .guidance-status.boarding {
  background: rgba(var(--v-theme-success), 0.1);
  color: rgb(var(--v-theme-success));
}

.voyage-card .guidance-status.delayed {
  background: rgba(var(--v-theme-accent), 0.15);
  color: var(--guidance-ink);
}

.voyage-card .guidance-status.cancelled {
  background: rgba(var(--v-theme-error), 0.1);
  color: rgb(var(--v-theme-error));
}

.voyage-card .guidance-status.completed {
  background: rgba(var(--v-theme-muted), 0.1);
  color: var(--guidance-muted);
}

.voyage-card .guidance-status::before,
.voyage-card .guidance-status::after {
  content: none;
}

.voyage-detail-link,
.voyage-board-links a {
  color: var(--guidance-blue);
  font-size: 14px;
  font-weight: 600;
  text-decoration: none;
}

.voyage-detail-link { display: inline-block; margin-top: 16px; }
.voyage-board-links { display: inline-flex; flex-wrap: wrap; gap: 16px; margin: 16px 0 0 20px; }
.voyage-detail-link:hover,
.voyage-board-links a:hover { text-decoration: underline; }

.voyage-route {
  display: grid;
  grid-template-columns: 150px minmax(0, 1fr) 150px;
  align-items: center;
  gap: 24px;

  padding-top: 16px;
}

.route-time {
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.route-time span {
  color: var(--guidance-muted);
  font-size: 13px;
}

.route-time strong {
  color: var(--guidance-blue);

  font-size: 36px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.route-time b {
  font-size: 17px;
  font-weight: 600;
}

.arrival-time {
  text-align: right;
}

.arrival-time strong {
  color: var(--guidance-ink);
}

.results-footer {
  display: flex;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;

  margin-top: 20px;

  color: var(--guidance-muted);
  font-size: 13px;
}

.results-footer span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 12px;

  min-height: 240px;
  padding: 24px;

  border: 1px solid var(--guidance-line);
  border-radius: 8px;

  background: var(--guidance-surface);
  color: var(--guidance-muted);

  text-align: center;
}

.empty-state strong {
  color: var(--guidance-ink);
  font-size: 18px;
}

.empty-state p {
  margin: 0;
}

.error-notice {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;

  margin-bottom: 24px;
  padding: 16px;

  border-left: 3px solid rgb(var(--v-theme-error));

  background: var(--guidance-surface);
}

.error-notice button {
  color: var(--guidance-blue);
  font-weight: 600;
  cursor: pointer;
}

.search-field input:focus-visible,
.search-field select:focus-visible,
button:focus-visible {
  outline: 2px solid var(--guidance-blue);
  outline-offset: 3px;
}

:global(.v-theme--rampwayDark) .search-field input,
:global(.v-theme--rampwayDark) .search-field select {
  color-scheme: dark;
}

@media (max-width: 900px) {
  .search-panel { grid-template-columns: 1fr 1fr; }
  .voyage-route { grid-template-columns: 1fr 1fr; }
  .voyage-route :deep(.guidance-timeline) { grid-column: 1 / -1; grid-row: 2; }
}
@media (max-width: 600px) {
  .search-panel { grid-template-columns: 1fr; }
  .live-guidance { padding: 24px 16px; }
  .voyage-card { padding: 16px; }
  .route-time strong { font-size: 28px; }
}
</style>
