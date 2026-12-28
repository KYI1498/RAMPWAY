<script setup>
// 1. 화면 · PersonalBoardingView
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { useAuthStore } from '../../stores/auth'
import {
  endGuestSession,
  getGuestReservation,
  getReservation,
  listReservationVehicles,
  requestGuestReservationCode,
} from '../../services/reservations'
import { verifyBookingEmailCode } from '../../services/booking'
import { getVoyageDetails } from '../../services/voyageDetails'
import { listVoyageSegments } from '../../services/catalogs'
import { apiErrorMessage } from '../../services/http'
import { getVoyageProgress, voyageStatusKey } from '../../utils/voyageProgress.js'
import VehicleGuidanceDetails from '../../components/guidance/VehicleGuidanceDetails.vue'
import { findVehicleByPlate } from '../../utils/vehiclePlateSearch.js'

const route = useRoute()
const auth = useAuthStore()
const { t, locale } = useI18n()
const reservationId = computed(() => /^\d+$/.test(String(route.params.reservationId ?? ''))
  && Number.isSafeInteger(Number(route.params.reservationId))
  ? Number(route.params.reservationId) : null)

const guestSession = ref(null)
const guidanceToken = ref('')
const reservationNumber = ref('')
const email = ref('')
const code = ref('')
const challenge = ref(null)
const busy = ref(false)
const loading = ref(false)
const connected = ref(false)
const error = ref(null)
const reservation = ref(null)
const vehicles = ref([])
const plateInput = ref('')
const searchedPlate = ref('')
const deckSearch = computed(() => route.query.guide === 'deck')
const matchingVehicles = computed(() => findVehicleByPlate(vehicles.value, searchedPlate.value))
const visibleVehicles = computed(() => deckSearch.value ? matchingVehicles.value : vehicles.value)

function searchPlate() {
  searchedPlate.value = plateInput.value.trim()
}
const voyage = ref(null)
const progress = ref(null)
const voyageError = ref(false)
const lastUpdatedAt = ref(null)

let timer = null
let controller = null
let generation = 0
let active = false
let lastVoyageFetchAt = 0

const voyageStatus = computed(() => t(`portDisplay.status.${voyageStatusKey(voyage.value?.status)}`))
const operationDate = computed(() => voyage.value?.date ?? reservation.value?.boarding?.scheduledAt?.slice(0, 10) ?? '—')

function formatDateTime(value) {
  if (!value || !Number.isFinite(new Date(value).getTime())) return '—'
  return new Intl.DateTimeFormat(locale.value, {
    timeZone: 'Asia/Seoul', dateStyle: 'medium', timeStyle: 'short',
  }).format(new Date(value))
}

function reservationStatusLabel(status) {
  const value = String(status ?? '').toUpperCase()
  const key = ['PENDING', 'CONFIRMED', 'PARTIALLY_CANCELLED', 'CANCELLED', 'EXPIRED', 'COMPLETED'].includes(value)
    ? value : null
  return key ? t(`personalBoarding.reservationStatus.${key}`) : t('personalBoarding.unknown')
}

function vehicleStatusKey(status) {
  const value = String(status ?? '').toUpperCase()
  return ['RESERVED', 'CHECKED_IN', 'LOADED', 'UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(value)
    ? value : 'UNKNOWN'
}

function vehicleAction(status) {
  const reservationState = String(reservation.value?.reservationStatus ?? '').toUpperCase()
  if (reservationState === 'PENDING') return 'paymentPending'
  if (['CANCELLED', 'EXPIRED'].includes(reservationState)) return 'reservationClosed'
  const actions = {
    RESERVED: 'checkIn',
    CHECKED_IN: 'fieldConfirmed',
    LOADED: 'boarded',
    UNLOADED: 'alighted',
    CANCELLED: 'vehicleCancelled',
    NO_SHOW: 'noShow',
  }
  return actions[String(status ?? '').toUpperCase()] ?? 'unknownAction'
}

function vehicleSteps(status) {
  const value = vehicleStatusKey(status)
  if (['CANCELLED', 'NO_SHOW', 'UNKNOWN'].includes(value)) return []
  const sailing = value === 'LOADED' && voyage.value?.status === 'SAILING'
  const current = sailing ? 3 : { RESERVED: 0, CHECKED_IN: 1, LOADED: 2, UNLOADED: 4 }[value]
  return ['RESERVED', 'CHECKED_IN', 'LOADED', 'SAILING', 'UNLOADED'].map((key, index) => ({
    key,
    state: index < current ? 'done' : index === current ? 'current' : 'pending',
  }))
}

function content(response) {
  if (Array.isArray(response?.content)) return response.content
  if (Array.isArray(response)) return response
  throw new Error(t('personalBoarding.error'))
}

async function allVehicles(token, id, signal) {
  const first = await listReservationVehicles(token, id, 0, signal)
  const rows = [...content(first)]
  const pages = Math.max(1, Number(first?.totalPages ?? 1))
  for (let page = 1; page < pages; page += 1) {
    if (signal.aborted) throw new DOMException('Request cancelled', 'AbortError')
    rows.push(...content(await listReservationVehicles(token, id, page, signal)))
  }
  return rows
}

async function loadSnapshot(version) {
  if (!active || !reservationId.value || loading.value) return
  loading.value = true
  error.value = null
  controller = new AbortController()
  const signal = controller.signal
  try {
    const isMember = Boolean(auth.loginId)
    const token = isMember ? await auth.ensureMemberAccessToken() : guestSession.value?.accessToken
    if (!token) return

    const currentReservation = isMember
      ? await getReservation(token, reservationId.value, signal)
      : await getGuestReservation(token, signal)
    if (version !== generation || !active) return
    if (Number(currentReservation?.id) !== reservationId.value) {
      if (!isMember && guestSession.value?.accessToken) {
        const rejectedSession = guestSession.value
        guestSession.value = null
        void endGuestSession(rejectedSession.accessToken).catch(() => {})
      }
      throw new Error(t('personalBoarding.notAuthorized'))
    }

    const currentVehicles = await allVehicles(token, reservationId.value, signal)
    if (version !== generation || !active) return

    reservation.value = currentReservation
    vehicles.value = currentVehicles
    guidanceToken.value = token
    const shouldRefreshVoyage = Date.now() - lastVoyageFetchAt >= 10000
    if (shouldRefreshVoyage && currentReservation.voyageId) {
      try {
        const [currentVoyage, firstSegments] = await Promise.all([
          getVoyageDetails({ id: currentReservation.voyageId, signal }),
          listVoyageSegments(currentReservation.voyageId, 0, signal),
        ])
        const segments = [...content(firstSegments)]
        const pages = Math.max(1, Number(firstSegments?.totalPages ?? 1))
        for (let page = 1; page < pages; page += 1) {
          segments.push(...content(await listVoyageSegments(currentReservation.voyageId, page, signal)))
        }
        if (version !== generation || !active) return
        voyage.value = currentVoyage
        progress.value = getVoyageProgress(currentVoyage, currentVoyage?.stops, segments)
        lastVoyageFetchAt = Date.now()
        voyageError.value = false
      } catch (reason) {
        if (reason?.name === 'AbortError' || reason?.code === 'ERR_CANCELED') throw reason
        lastVoyageFetchAt = Date.now()
        voyageError.value = true
      }
    }
    connected.value = true
    lastUpdatedAt.value = new Date().toISOString()
  } catch (reason) {
    if (version !== generation || reason?.name === 'AbortError' || reason?.code === 'ERR_CANCELED') return
    connected.value = false
    if ([401, 403, 404].includes(reason.response?.status)) {
      reservation.value = null
      vehicles.value = []
      voyage.value = null
      progress.value = null
      lastUpdatedAt.value = null
    }
    if (!auth.loginId && [401, 403].includes(reason.response?.status)) {
      const expired = guestSession.value
      guestSession.value = null
      reservation.value = null
      vehicles.value = []
      voyage.value = null
      progress.value = null
      voyageError.value = false
      if (expired?.accessToken) void endGuestSession(expired.accessToken).catch(() => {})
    }
    error.value = reason
  } finally {
    if (version === generation) {
      loading.value = false
      controller = null
      if (active && (auth.loginId || guestSession.value)) {
        timer = window.setTimeout(() => loadSnapshot(version), 3000)
      }
    }
  }
}

function stopPolling() {
  active = false
  window.clearTimeout(timer)
  timer = null
  controller?.abort()
  controller = null
  loading.value = false
}

function startPolling() {
  stopPolling()
  active = true
  const version = ++generation
  void loadSnapshot(version)
}

async function requestCode() {
  if (busy.value) return
  const version = generation
  busy.value = true
  error.value = null
  try {
    const result = await requestGuestReservationCode(
      reservationNumber.value.trim(), email.value.trim(), challenge.value?.challengeId,
    )
    if (version === generation) challenge.value = result
  } catch (reason) {
    if (version === generation) error.value = reason
  } finally {
    if (version === generation) busy.value = false
  }
}

async function verifyGuest() {
  if (busy.value || !challenge.value?.challengeId) return
  const version = generation
  busy.value = true
  error.value = null
  try {
    const session = await verifyBookingEmailCode(challenge.value.challengeId, code.value.trim())
    if (version !== generation) {
      if (session.accessToken) void endGuestSession(session.accessToken).catch(() => {})
      return
    }
    const expiresAt = Date.parse(session.session?.expiresAt)
    if (session.session?.purpose !== 'MANAGE' || !session.accessToken
      || !Number.isFinite(expiresAt) || expiresAt <= Date.now()) {
      if (session.accessToken) void endGuestSession(session.accessToken).catch(() => {})
      throw new Error(t('personalBoarding.notAuthorized'))
    }
    guestSession.value = session
    startPolling()
  } catch (reason) {
    if (version === generation) error.value = reason
  } finally {
    busy.value = false
  }
}

function restartVerification() {
  if (busy.value) return
  challenge.value = null
  code.value = ''
  error.value = null
}

watch(() => [route.params.reservationId, auth.loginId], () => {
  guidanceToken.value = ''
  if (guestSession.value?.accessToken) void endGuestSession(guestSession.value.accessToken).catch(() => {})
  generation += 1
  stopPolling()
  reservation.value = null
  vehicles.value = []
  plateInput.value = ''
  searchedPlate.value = ''
  voyage.value = null
  progress.value = null
  voyageError.value = false
  lastUpdatedAt.value = null
  connected.value = false
  error.value = null
  challenge.value = null
  code.value = ''
  busy.value = false
  guestSession.value = null
  lastVoyageFetchAt = 0
  if (reservationId.value && auth.loginId) startPolling()
}, { immediate: true })

onBeforeUnmount(() => {
  generation += 1
  stopPolling()
  if (guestSession.value?.accessToken) void endGuestSession(guestSession.value.accessToken).catch(() => {})
})
</script>

<template>
  <main class="personal-boarding shell">
    <header class="personal-heading">
      <RouterLink to="/booking/lookup">{{ t('personalBoarding.back') }}</RouterLink>
      <h1>{{ t('personalBoarding.title') }}</h1>
      <p>{{ t('personalBoarding.intro') }}</p>
    </header>

    <section v-if="!reservationId" class="personal-panel" role="alert">
      {{ t('personalBoarding.notFound') }}
    </section>

    <section v-if="!auth.loginId && !guestSession" class="personal-panel guest-auth">
      <h2>{{ t('personalBoarding.guestTitle') }}</h2>
      <p>{{ t('personalBoarding.guestHelp') }}</p>
      <form @submit.prevent="challenge ? verifyGuest() : requestCode()">
        <label>
          {{ t('personalBoarding.reservationNumber') }}
          <input v-model.trim="reservationNumber" maxlength="50" required :disabled="busy || !!challenge">
        </label>
        <label v-if="!challenge">
          {{ t('personalBoarding.email') }}
          <input v-model.trim="email" type="email" maxlength="255" autocomplete="email" required :disabled="busy">
        </label>
        <label v-if="challenge">
          {{ t('personalBoarding.code') }}
          <input v-model.trim="code" inputmode="numeric" autocomplete="one-time-code" pattern="[0-9]{6}" maxlength="6" required :disabled="busy">
        </label>
        <div class="personal-actions">
          <button type="submit" :disabled="busy">
            {{ challenge ? t('personalBoarding.verify') : t('personalBoarding.sendCode') }}
          </button>
          <button v-if="challenge" type="button" :disabled="busy" @click="requestCode">
            {{ t('personalBoarding.resendCode') }}
          </button>
          <button v-if="challenge" type="button" :disabled="busy" @click="restartVerification">
            {{ t('personalBoarding.restart') }}
          </button>
        </div>
      </form>
    </section>

    <p v-if="loading && !reservation" class="personal-panel" role="status">{{ t('personalBoarding.loading') }}</p>
    <p v-if="error" class="personal-error" role="alert">{{ apiErrorMessage(error, t('personalBoarding.error')) }}</p>
    <p v-if="error && reservation" class="personal-stale" role="status">
      {{ t('personalBoarding.stale', { time: formatDateTime(lastUpdatedAt) }) }}
    </p>

    <template v-if="reservation">
      <section class="personal-panel">
        <header class="panel-heading">
          <h2>{{ t('personalBoarding.reservation') }}</h2>
          <span class="connection-state" :class="{ connected }">
            {{ connected ? t('personalBoarding.connected') : t('personalBoarding.disconnected') }}
          </span>
        </header>
        <dl class="reservation-summary">
          <div><dt>{{ t('personalBoarding.reservationNumber') }}</dt><dd>{{ reservation.reservationNumber }}</dd></div>
          <div><dt>{{ t('personalBoarding.vessel') }}</dt><dd>{{ voyage?.vesselName ?? t('personalBoarding.unknown') }}</dd></div>
          <div><dt>{{ t('personalBoarding.operationDate') }}</dt><dd>{{ operationDate }}</dd></div>
          <div><dt>{{ t('personalBoarding.route') }}</dt><dd>{{ reservation.boarding?.portName ?? '—' }} → {{ reservation.alighting?.portName ?? '—' }}</dd></div>
          <div><dt>{{ t('personalBoarding.departure') }}</dt><dd>{{ formatDateTime(reservation.boarding?.scheduledAt) }}</dd></div>
          <div><dt>{{ t('personalBoarding.arrival') }}</dt><dd>{{ formatDateTime(reservation.alighting?.scheduledAt) }}</dd></div>
          <div><dt>{{ t('personalBoarding.reservationStatusLabel') }}</dt><dd>{{ reservationStatusLabel(reservation.reservationStatus) }}</dd></div>
          <div v-if="voyage"><dt>{{ t('personalBoarding.voyageStatus') }}</dt><dd>{{ voyageStatus }}</dd></div>
          <div v-if="progress?.nextStop"><dt>{{ t('personalBoarding.nextPort') }}</dt><dd>{{ progress.nextStop.portName }}</dd></div>
        </dl>
        <p v-if="voyageError" class="data-limit" role="status">{{ t('personalBoarding.voyageUnavailable') }}</p>
      </section>

      <section class="personal-panel">
        <h2>{{ deckSearch ? t('personalBoarding.deck') : t('personalBoarding.vehicles') }}</h2>
        <form v-if="deckSearch" class="plate-search" @submit.prevent="searchPlate">
          <label>
            {{ t('personalBoarding.plateSearch') }}
            <input v-model="plateInput" maxlength="20" required autocomplete="off" @input="searchedPlate = ''">
          </label>
          <button type="submit" class="plate-search-button">{{ t('personalBoarding.search') }}</button>
        </form>
        <p v-if="deckSearch && searchedPlate && !matchingVehicles.length" role="status">{{ t('personalBoarding.plateNotFound') }}</p>
        <p v-if="!vehicles.length">{{ t('personalBoarding.noVehicles') }}</p>
        <article v-for="vehicle in visibleVehicles" :key="vehicle.id" class="vehicle-summary">
          <header>
            <h3>{{ vehicle.plateNumber }}</h3>
            <strong>{{ t(`personalBoarding.vehicleStatus.${vehicleStatusKey(vehicle.status)}`) }}</strong>
          </header>
          <p>{{ t('personalBoarding.vehicleType') }} · {{ vehicle.vehicleType || t('personalBoarding.unknown') }}</p>
          <ol v-if="vehicleSteps(vehicle.status).length" class="vehicle-steps">
            <li v-for="step in vehicleSteps(vehicle.status)" :key="step.key" :class="step.state"
              :aria-current="step.state === 'current' ? 'step' : undefined">
              <span>{{ step.key === 'SAILING' ? t('personalBoarding.sailing') : t(`personalBoarding.vehicleStatus.${step.key}`) }}</span>
              <small>{{ t(`personalBoarding.step.${step.state}`) }}</small>
            </li>
          </ol>
          <p class="next-action">{{ t(`personalBoarding.action.${vehicleAction(vehicle.status)}`) }}</p>
          <VehicleGuidanceDetails :token="guidanceToken" :reservation-id="reservationId" :vehicle-id="vehicle.id"
            :plate-number="vehicle.plateNumber" />
          <p class="data-limit">{{ t('personalBoarding.operationDataLimit') }}</p>
        </article>
        <RouterLink v-if="auth.loginId" class="deck-link" :to="{ name: 'personal-deck', params: { reservationId } }">
          {{ t('personalBoarding.deck') }}
        </RouterLink>
      </section>

      <footer class="personal-footer">
        <span>{{ t('personalBoarding.updated') }} · {{ formatDateTime(lastUpdatedAt) }}</span>
        <button type="button" :disabled="loading" @click="startPolling">{{ t('personalBoarding.refresh') }}</button>
      </footer>
    </template>
  </main>
</template>

<style scoped src="../../styles/pages/guidance/personal-boarding-view.css"></style>
