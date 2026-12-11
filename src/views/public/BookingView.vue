<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute } from 'vue-router'
import UiDropdown from '../../components/ui/UiDropdown.vue'
import { DESTINATIONS } from '../../constants/destinations'
import { VEHICLE_CLASSES } from '../../constants/fares'
import { lookupBookingVehicle, quoteBooking, searchBookingTrips } from '../../services/booking'
import { getReservationLookupDemo } from '../../services/reservationLookup'
import { bookingLookupRoute } from '../../constants/booking'
import { useAuthStore } from '../../stores/auth'
import { useMemberStore } from '../../stores/member'

const { t, locale } = useI18n()
const route = useRoute()
const auth = useAuthStore()
const member = useMemberStore()
const demo = computed(() => import.meta.env.DEV && route.query.demo === '1')
const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul', dateStyle: 'short' }).format()
const portKeys = DESTINATIONS.map(({ key }) => key)
const prefilledRoute = portKeys.includes(route.query.from)
  && portKeys.includes(route.query.to)
  && route.query.from !== route.query.to
const requestedDate = route.query.date
const validDate = typeof requestedDate === 'string'
  && /^\d{4}-\d{2}-\d{2}$/.test(requestedDate)
  && requestedDate >= today
  && new Date(`${requestedDate}T00:00:00Z`).toJSON()?.slice(0, 10) === requestedDate
const step = ref(0)
const steps = ['trip', 'details', 'payment', 'complete']
const filters = reactive({
  mode: 'oneWay',
  from: prefilledRoute ? route.query.from : 'incheon',
  to: prefilledRoute ? route.query.to : 'jawol',
  date: validDate ? requestedDate : today,
  returnDate: validDate ? requestedDate : today,
  passengerCount: 1,
  vehicleCount: 0,
})
const booker = reactive({ name: '', phone: '', email: '' })
const results = ref([])
const selections = ref([])
const passengers = ref([])
const vehicles = ref([])
const lookupTimers = new Map()
const quote = ref(null)
const reservationNumber = ref('')
const status = ref('')
const pending = ref(false)
const otpSent = ref('')
const otp = ref('')
const verifiedEmail = ref('')
const surchargeLegs = ref([])
const demoCode = '123456'
const ports = computed(() => DESTINATIONS.map(({ key }) => ({ value: key, label: portName(key) })))
const passengerTypes = computed(() => [
  ['general', 'adult'],
  ['general', 'student'],
  ['general', 'discounted'],
  ['general', 'child'],
  ['residents', 'adult'],
  ['residents', 'discount'],
  ['incheon', 'standard'],
  ['incheon', 'child'],
].map(([group, fare], value) => ({
  value,
  label: `${t(`fare.${group}`)} · ${t(`fare.${fare}`)}`,
})))
const vehicleRates = computed(() => ['generalEmpty', 'generalLoaded', 'residentEmpty', 'residentLoaded'].map(
  (key, value) => ({ value, label: t(`fare.${key}`) }),
))
const trips = computed(() => results.value.map((leg, index) =>
  leg.find(trip => trip.id === selections.value[index]),
))
const canContinue = computed(() => trips.value.length > 0 && trips.value.every(Boolean))
const guestVerified = computed(() => Boolean(verifiedEmail.value) && verifiedEmail.value === booker.email)

function portName(port) {
  return t(`island.${port}`)
}

function currency(amount) {
  return new Intl.NumberFormat(locale.value, { style: 'currency', currency: 'KRW' }).format(amount)
}

function invalidateTrips() {
  results.value = []
  selections.value = []
  status.value = ''
  surchargeLegs.value = []
}

async function searchTrips() {
  invalidateTrips()
  if (filters.from === filters.to || (filters.mode === 'roundTrip' && filters.returnDate < filters.date)) {
    status.value = 'invalidRoute'
    return
  }

  const requests = [{
    from: filters.from,
    to: filters.to,
    date: filters.date,
  }]
  if (filters.mode === 'roundTrip') {
    requests.push({ from: filters.to, to: filters.from, date: filters.returnDate })
  }

  pending.value = true
  try {
    const legs = await Promise.all(requests.map(request => searchBookingTrips(request, demo.value)))
    if (legs.some(leg => !leg)) {
      status.value = 'integrationPending'
    } else if (legs.some(leg => !leg.length)) {
      status.value = 'noTrips'
    } else {
      results.value = legs
    }
  } catch {
    status.value = 'error'
  } finally {
    pending.value = false
  }
}

onMounted(() => {
  if (demo.value && prefilledRoute && validDate) void searchTrips()
})

function moveTo(next) {
  status.value = ''
  step.value = next
}

function openDetails() {
  if (trips.value.length === 2) {
    const [outbound, returning] = trips.value
    if (outbound.date === returning.date && outbound.arrival >= returning.departure) {
      status.value = 'invalidReturn'
      return
    }
  }

  passengers.value = Array.from({ length: filters.passengerCount }, (_, index) =>
    passengers.value[index] ?? { name: '', birthDate: '', type: 0 },
  )
  vehicles.value = Array.from({ length: filters.vehicleCount }, (_, index) =>
    vehicles.value[index] ?? { plate: '', driver: 0, rate: 0, match: null, fare: null, status: '' },
  )
  for (const vehicle of vehicles.value) {
    clearVehicle(vehicle)
    if (vehicle.driver >= passengers.value.length) vehicle.driver = 0
  }
  moveTo(1)
  for (const vehicle of vehicles.value) void lookupVehicle(vehicle)
}

function clearVehicle(vehicle) {
  clearTimeout(lookupTimers.get(vehicle))
  lookupTimers.delete(vehicle)
  vehicle.request = null
  vehicle.match = null
  vehicle.fare = null
  vehicle.status = ''
  quote.value = null
}

function scheduleVehicleLookup(vehicle) {
  clearVehicle(vehicle)
  const plate = vehicle.plate.replace(/\s+/g, '')
  if (!/^\d{2,3}[가-힣]\d{4}$/.test(plate)) return

  lookupTimers.set(vehicle, setTimeout(() => lookupVehicle(vehicle), 350))
}

onBeforeUnmount(() => {
  for (const timer of lookupTimers.values()) clearTimeout(timer)
  lookupTimers.clear()
})

async function lookupVehicle(vehicle) {
  clearVehicle(vehicle)
  const plate = vehicle.plate.replace(/\s+/g, '').toUpperCase()
  vehicle.plate = plate
  if (!plate) return

  const request = Symbol()
  vehicle.request = request
  vehicle.status = 'loading'
  try {
    const match = await lookupBookingVehicle(plate, demo.value)
    if (vehicle.request !== request || vehicle.plate !== plate) return
    if (!match) {
      vehicle.status = 'vehicleMissing'
      return
    }

    vehicle.match = match
    await priceVehicle(vehicle)
  } catch {
    if (vehicle.request === request && vehicle.plate === plate) vehicle.status = 'error'
  }
}

async function priceVehicle(vehicle) {
  if (!vehicle.match) return

  const request = Symbol()
  vehicle.request = request
  vehicle.fare = null
  vehicle.status = 'loading'
  try {
    const result = await quoteBooking({
      trips: trips.value,
      passengerTypes: [],
      vehicles: [{ ...vehicle.match, rate: vehicle.rate }],
    }, demo.value)
    if (vehicle.request !== request) return
    vehicle.fare = result?.vehicles ?? null
    vehicle.status = result ? '' : 'fareUnavailable'
  } catch {
    if (vehicle.request === request) vehicle.status = 'error'
  }
}

function sendCode() {
  if (!demo.value || !booker.email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(booker.email)) {
    status.value = 'invalidEmail'
    return
  }
  verifiedEmail.value = ''
  otpSent.value = booker.email
  otp.value = ''
  status.value = ''
}

function verifyCode() {
  if (otpSent.value !== booker.email || otp.value !== demoCode) {
    status.value = 'invalidCode'
    return
  }
  verifiedEmail.value = booker.email
  status.value = ''
}

async function reviewBooking() {
  if (!auth.loginId && !guestVerified.value) {
    status.value = 'verifyEmail'
    return
  }
  if (vehicles.value.some(vehicle => !vehicle.match || vehicle.fare === null)) {
    status.value = 'vehiclesRequired'
    return
  }
  if (new Set(vehicles.value.map(vehicle => vehicle.plate)).size !== vehicles.value.length) {
    status.value = 'duplicateVehicle'
    return
  }

  pending.value = true
  try {
    quote.value = await quoteBooking({
      trips: trips.value.map(trip => ({ ...trip, surcharge: surchargeLegs.value.includes(trip.id) })),
      passengerTypes: passengers.value.map(passenger => passenger.type),
      vehicles: vehicles.value.map(vehicle => ({ ...vehicle.match, rate: vehicle.rate })),
    }, demo.value)
    if (!quote.value) {
      status.value = 'fareUnavailable'
      return
    }
    moveTo(2)
  } catch {
    status.value = 'error'
  } finally {
    pending.value = false
  }
}

async function completeDemo() {
  if (!demo.value || !quote.value || pending.value) return

  pending.value = true
  try {
    const number = `RW-DEMO-${crypto.randomUUID().slice(0, 8).toUpperCase()}`
    const entries = trips.value.map((trip, index) => ({
      id: trips.value.length > 1 ? `${number}-${index + 1}` : number,
      from: trip.from,
      to: trip.to,
      date: `${trip.date} ${trip.departure}`,
      amount: quote.value.legs[index].passengers + quote.value.legs[index].vehicles,
    }))
    if (auth.loginId) {
      await member.load()
      member.bookings.unshift(...entries)
    } else {
      const lookup = await getReservationLookupDemo(demo.value)
      lookup.saveGuestBooking(number, verifiedEmail.value, entries)
    }
    reservationNumber.value = number
    moveTo(3)
  } catch {
    status.value = 'error'
  } finally {
    pending.value = false
  }
}
</script>

<template>
  <section class="booking-page">
    <div class="shell booking-layout">
      <header class="booking-heading">
        <div>
          <h1>{{ t('action.booking') }}</h1>
          <p v-if="demo" class="notices-muted">{{ t('booking.demo') }}</p>
        </div>
        <ol class="auth-steps">
          <li
            v-for="(item, index) in steps"
            :key="item"
            :aria-current="index === step ? 'step' : undefined"
          >
            <span>{{ index + 1 }}</span>
            {{ t(`booking.${item}`) }}
          </li>
        </ol>
      </header>

      <template v-if="step === 0">
        <form class="booking-card" @submit.prevent="searchTrips">
          <div class="notices-categories">
            <button
              v-for="mode in ['oneWay', 'roundTrip']"
              :key="mode"
              type="button"
              :disabled="pending"
              :aria-pressed="mode === filters.mode"
              @click="filters.mode = mode; invalidateTrips()"
            >
              {{ t(`booking.${mode}`) }}
            </button>
          </div>
          <fieldset class="booking-fields" :disabled="pending">
            <label class="auth-field">
              {{ t('booking.from') }}
              <select v-model="filters.from" @change="invalidateTrips">
                <option v-for="port in ports" :key="port.value" :value="port.value">{{ port.label }}</option>
              </select>
            </label>
            <label class="auth-field">
              {{ t('booking.to') }}
              <select v-model="filters.to" @change="invalidateTrips">
                <option v-for="port in ports" :key="port.value" :value="port.value">{{ port.label }}</option>
              </select>
            </label>
            <label class="auth-field">
              {{ t('booking.outboundDate') }}
              <input v-model="filters.date" type="date" :min="today" required @change="invalidateTrips" />
            </label>
            <label v-if="filters.mode === 'roundTrip'" class="auth-field">
              {{ t('booking.returnDate') }}
              <input v-model="filters.returnDate" type="date" :min="filters.date" required @change="invalidateTrips" />
            </label>
            <label class="auth-field">
              {{ t('booking.passengerCount') }}
              <input v-model.number="filters.passengerCount" type="number" min="1" max="10" required @input="invalidateTrips" />
            </label>
            <label class="auth-field">
              {{ t('booking.vehicleCount') }}
              <input v-model.number="filters.vehicleCount" type="number" min="0" max="4" required @input="invalidateTrips" />
            </label>
            <button class="auth-primary" type="submit">{{ t('booking.search') }}</button>
          </fieldset>
        </form>
        <section v-for="(leg, index) in results" :key="index" class="booking-card">
          <h2>
            {{ t(index ? 'booking.return' : 'booking.outbound') }}
            · {{ portName(leg[0].from) }} → {{ portName(leg[0].to) }}
          </h2>
          <div class="mypage-table">
            <table>
              <thead>
                <tr>
                  <th scope="col">{{ t('booking.select') }}</th>
                  <th scope="col">{{ t('booking.departure') }}</th>
                  <th scope="col">{{ t('booking.arrival') }}</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="trip in leg" :key="trip.id" :class="{ 'booking-selected': selections[index] === trip.id }">
                  <td>
                    <input
                      v-model="selections[index]"
                      type="radio"
                      :value="trip.id"
                      :name="`trip-${index}`"
                      :aria-label="`${trip.departure} → ${trip.arrival}`"
                    />
                  </td>
                  <td>{{ trip.departure }}</td>
                  <td>{{ trip.arrival }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>
        <div v-if="results.length" class="booking-actions">
          <button class="auth-primary booking-button" type="button" :disabled="!canContinue" @click="openDetails">
            {{ t('booking.details') }}
          </button>
        </div>
      </template>

      <form v-else-if="step === 1" class="booking-layout" @submit.prevent="reviewBooking">
        <section v-if="demo" class="booking-card">
          <h2>{{ t('booking.fareConditions') }}</h2>
          <label v-for="trip in trips" :key="trip.id" class="auth-check">
            <input v-model="surchargeLegs" type="checkbox" :value="trip.id" />
            {{ portName(trip.from) }} → {{ portName(trip.to) }} · {{ t('booking.demoSurcharge') }}
          </label>
        </section>
        <section class="booking-card">
          <h2>{{ t('booking.booker') }}</h2>
          <div class="booking-fields">
            <label class="auth-field">
              {{ t('auth.name') }}
              <input v-model.trim="booker.name" autocomplete="name" maxlength="50" required />
            </label>
            <label class="auth-field">
              {{ t('auth.phone') }}
              <input v-model.trim="booker.phone" type="tel" autocomplete="tel" maxlength="20" required />
            </label>
          </div>
          <div v-if="!auth.loginId" class="booking-fields">
            <label class="auth-field">
              {{ t('auth.email') }}
              <input v-model.trim="booker.email" type="email" autocomplete="email" required />
            </label>
            <button class="auth-outline" type="button" @click="sendCode">{{ t('booking.sendCode') }}</button>
            <template v-if="otpSent">
              <label class="auth-field">
                {{ t('booking.code') }} · {{ demoCode }}
                <input v-model.trim="otp" inputmode="numeric" maxlength="6" />
              </label>
              <button class="auth-outline" type="button" @click="verifyCode">{{ t('booking.verifyCode') }}</button>
            </template>
            <p v-if="guestVerified" role="status">{{ t('booking.verified') }}</p>
          </div>
        </section>
        <section v-for="(passenger, index) in passengers" :key="index" class="booking-card">
          <h2>{{ t('booking.passenger', { number: index + 1 }) }}</h2>
          <div class="booking-fields">
            <label class="auth-field">
              {{ t('auth.name') }}
              <input v-model.trim="passenger.name" maxlength="50" required />
            </label>
            <label class="auth-field">
              {{ t('booking.birthDate') }}
              <input v-model="passenger.birthDate" type="date" :max="today" required />
            </label>
            <div class="auth-field">
              {{ t('booking.passengerFare') }}
              <UiDropdown
                v-model="passenger.type"
                :label="passengerTypes[passenger.type].label"
                :options="passengerTypes"
              />
            </div>
          </div>
        </section>
        <section v-for="(vehicle, index) in vehicles" :key="index" class="booking-card">
          <h2>{{ t('booking.vehicle', { number: index + 1 }) }}</h2>
          <p v-if="demo" class="notices-muted">{{ t('booking.demoPlates') }}</p>
          <div class="booking-fields">
            <label class="auth-field">
              {{ t('mypage.plate') }}
              <input
                v-model="vehicle.plate"
                maxlength="20"
                required
                @input="scheduleVehicleLookup(vehicle)"
                @keydown.enter.prevent="lookupVehicle(vehicle)"
              />
            </label>
            <button class="auth-outline" type="button" @click="lookupVehicle(vehicle)">
              {{ t('booking.lookupVehicle') }}
            </button>
            <label class="auth-field">
              {{ t('booking.driver') }}
              <select v-model.number="vehicle.driver">
                <option v-for="(passenger, number) in passengers" :key="number" :value="number">
                  {{ passenger.name || t('booking.passenger', { number: number + 1 }) }}
                </option>
              </select>
            </label>
            <div v-if="vehicle.match" class="auth-field">
              {{ t('booking.vehicleFare') }}
              <UiDropdown
                :model-value="vehicle.rate"
                :label="vehicleRates[vehicle.rate].label"
                :options="vehicleRates"
                @update:model-value="vehicle.rate = $event; priceVehicle(vehicle)"
              />
            </div>
          </div>
          <p v-if="vehicle.status" role="status">{{ t(`booking.${vehicle.status}`) }}</p>
          <p v-if="vehicle.match" class="booking-vehicle-result" role="status">
            {{ vehicle.match.model }} · {{ t(VEHICLE_CLASSES[vehicle.match.fareClassId - 1].detail) }}
            <strong v-if="vehicle.fare !== null">{{ currency(vehicle.fare) }}</strong>
          </p>
        </section>
        <div class="booking-actions">
          <button class="auth-outline" type="button" @click="moveTo(0)">{{ t('auth.back') }}</button>
          <button class="auth-primary booking-button" type="submit" :disabled="pending">
            {{ t('booking.payment') }}
          </button>
        </div>
      </form>

      <template v-else>
        <section class="booking-card">
          <h2>{{ t(step === 2 ? 'booking.payment' : 'booking.complete') }}</h2>
          <p v-if="reservationNumber">{{ t('mypage.bookingNumber') }} · {{ reservationNumber }}</p>
          <ul class="booking-summary">
            <li v-for="trip in trips" :key="trip.id">
              {{ portName(trip.from) }} → {{ portName(trip.to) }} · {{ trip.date }} {{ trip.departure }}
            </li>
          </ul>
          <dl class="booking-totals">
            <div>
              <dt>{{ t('booking.passengerFare') }}</dt>
              <dd>{{ currency(quote.passengers) }}</dd>
            </div>
            <div>
              <dt>{{ t('booking.vehicleFare') }}</dt>
              <dd>{{ currency(quote.vehicles) }}</dd>
            </div>
            <div>
              <dt>{{ t('booking.total') }}</dt>
              <dd>{{ currency(quote.total) }}</dd>
            </div>
          </dl>
          <p v-if="step === 2" class="notices-muted">{{ t('booking.tossPending') }}</p>
          <div v-if="step === 2" class="booking-actions">
            <button class="auth-outline" type="button" @click="moveTo(1)">{{ t('auth.back') }}</button>
            <button
              v-if="demo"
              class="auth-primary booking-button"
              type="button"
              :disabled="pending"
              @click="completeDemo"
            >
              {{ t('booking.simulatePayment') }}
            </button>
          </div>
          <div v-else class="booking-actions">
            <RouterLink class="auth-outline mypage-action" :to="bookingLookupRoute">
              {{ t('action.lookup') }}
            </RouterLink>
            <RouterLink class="auth-outline mypage-action" :to="{ name: 'home' }">{{ t('nav.home') }}</RouterLink>
          </div>
        </section>
      </template>
      <p v-if="status" class="booking-status" role="status">{{ t(`booking.${status}`) }}</p>
    </div>
  </section>
</template>
