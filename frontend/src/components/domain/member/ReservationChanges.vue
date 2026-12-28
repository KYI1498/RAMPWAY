<script setup>
// 1. 화면 구성 요소 · ReservationChanges
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import PaginationBar from '../../ui/PaginationBar.vue'
import { usePagination } from '../../../composables/usePagination'
import { BookingSubmissionError, searchBookingTrips } from '../../../services/booking'
import { CheckoutError, checkoutReturnUrl, openTossCheckout, saveCheckout, startAdditionalPayment } from '../../../services/bookingPayment'
import { listVehicleModels } from '../../../services/catalogs'
import { apiErrorMessage } from '../../../services/http'
import { addReservationPassengers, changeReservationSchedule, confirmReplacement, previewReplacement, reduceReservationPassengers } from '../../../services/reservationChanges'
import { listReservationPassengers, listReservationVehicles } from '../../../services/reservations'
import { formatDisplayDate } from '../../../utils/displayDate'

const props = defineProps({
  leg: { type: Object, required: true },
  order: { type: Object, default: null },
  getToken: { type: Function, required: true },
  // 비회원 예약 변경에서도 MANAGE 토큰을 유지하도록 부모의 인증 종류를 받는다.
  authMode: { type: String, default: 'member' },
})
const emit = defineEmits(['applied'])
const router = useRouter()
const { t, locale } = useI18n()
const vehicles = usePagination(async ({ page }, signal) =>
  listReservationVehicles(await props.getToken(), props.leg.id, page, signal))
const hasVehicle = computed(() => props.leg.fareSnapshot
  ? Boolean(props.leg.fareSnapshot.vehicle)
  : vehicles.totalElements.value > 0)
onMounted(() => {
  if (!props.leg.fareSnapshot) void vehicles.load()
})
const roundTrip = computed(() => props.order?.reservations.length > 1)
const kind = ref('schedule')
const date = ref('')
const appliedDate = ref('')
const selectedTrip = ref(null)
const plate = ref('')
const modelId = ref(null)
const modelName = ref('')
const passenger = ref({ name: '', birthDate: '', passengerType: 0 })
const removed = ref([])
const replacementDriver = ref(null)
const passengerTypes = [
  ['general', 'adult'], ['general', 'student'], ['general', 'discounted'], ['general', 'child'],
  ['residents', 'adult'], ['residents', 'discount'], ['incheon', 'standard'], ['incheon', 'child'],
]
const result = ref(null)
const busy = ref(false)
const error = ref(null)
let attempt
const trips = usePagination(({ page }, signal) => searchBookingTrips({
  date: appliedDate.value, from: props.leg.boarding.portCode, to: props.leg.alighting.portCode,
}, page, signal))
const models = usePagination(({ page }, signal) => listVehicleModels(page, signal))
const passengers = usePagination(async ({ page }, signal) =>
  listReservationPassengers(await props.getToken(), props.leg.id, page, signal))
const money = amount => new Intl.NumberFormat(locale.value, { style: 'currency', currency: 'KRW' }).format(amount)
const refundAmount = computed(() => result.value?.status === 'APPLIED'
  ? result.value.refundAmount ?? Math.max(0, (result.value.previousAmount ?? 0) - (result.value.newAmount ?? 0))
  : 0)

function searchTrips() {
  appliedDate.value = date.value
  selectedTrip.value = null
  return trips.resetAndLoad()
}

function chooseKind() {
  error.value = null
  if (kind.value === 'vehicle' && !models.content.value.length) void models.resetAndLoad()
  if (kind.value === 'reduce' && !passengers.content.value.length) void passengers.resetAndLoad()
}

async function run(action) {
  if (busy.value) return
  error.value = null
  busy.value = true
  try {
    const token = await props.getToken()
    if (!token) throw new CheckoutError('paymentContextMissing')
    await action(token)
  } catch (reason) {
    error.value = reason
  } finally {
    busy.value = false
  }
}

function submit() {
  if (kind.value === 'schedule' && (!selectedTrip.value || appliedDate.value !== date.value)) return
  if (kind.value === 'vehicle' && !modelId.value) return
  if (kind.value === 'reduce' && !removed.value.length) return
  const trip = selectedTrip.value
  const destination = trip && { voyageId: trip.id, boardingStopId: trip.boardingStopId, alightingStopId: trip.alightingStopId }
  const vehicle = { vehicleModelId: modelId.value, plateNumber: plate.value.trim() }
  const additionalPassengers = [{ ...passenger.value }]
  const signature = JSON.stringify([kind.value, destination, vehicle, additionalPassengers, removed.value, replacementDriver.value])
  if (attempt?.signature !== signature) attempt = { signature, key: crypto.randomUUID() }
  return run(async (token) => {
    // 재시도는 같은 변경 키와 이미 제출한 AI 판정을 사용한다.
    if (kind.value === 'schedule') {
      result.value = await changeReservationSchedule({
        leg: props.leg, destination, hasVehicle: hasVehicle.value, order: roundTrip.value ? props.order : null,
        token, key: attempt.key, attempt,
      })
    } else if (kind.value === 'vehicle') {
      attempt.replacement ??= await previewReplacement(props.leg, vehicle, token)
      result.value = await confirmReplacement(props.leg.id, attempt.replacement, token)
    } else if (kind.value === 'reduce') {
      const output = await reduceReservationPassengers(props.leg.id, removed.value, replacementDriver.value, token, attempt.key)
      result.value = { ...output, status: 'APPLIED' }
    } else {
      result.value = await addReservationPassengers(props.leg.id, additionalPassengers, token, attempt.key)
    }
    if (result.value.status === 'APPLIED') emit('applied')
  })
}

function pay() {
  // 기존 예약 변경 로직은 유지하고, 차액 결제 복귀에 필요한 인증 구분만 함께 보관한다.
  return run(async (token) => {
    const change = { ...result.value, reservationId: result.value.reservationId ?? props.leg.id }
    const order = await startAdditionalPayment(change, token)
    const reference = roundTrip.value ? props.order.reservations[0] : props.leg
    // 차액 결제도 최초 결제와 같은 인증 복귀 규칙을 사용한다.
    const checkout = saveCheckout({ ...reference, id: change.reservationId, expiresAt: change.expiresAt }, order, token, props.authMode)
    await openTossCheckout(checkout, (outcome, id) => checkoutReturnUrl(router, outcome, id))
  })
}
</script>

<template>
  <section class="booking-layout">
    <h3>{{ t('reservationChanges.title') }}</h3>
    <p v-if="result" role="status">
      {{ t('reservationChanges.states.' + result.status) }}
      <template v-if="result.additionalAmount > 0"> · {{ money(result.additionalAmount) }}</template>
      <template v-if="refundAmount > 0"> · {{ t('mypage.refundRequested') }} {{ money(refundAmount) }}</template>
    </p>
    <button v-if="result?.status === 'PENDING_PAYMENT'" type="button" class="auth-primary" :disabled="busy" @click="pay">
      {{ t('reservationChanges.pay') }}
    </button>
    <p v-if="vehicles.isLoading.value" role="status">{{ t('supportPages.loading') }}</p>
    <p v-else-if="vehicles.error.value" role="alert">{{ apiErrorMessage(vehicles.error.value, t('supportPages.error')) }}</p>
    <form v-else-if="!result" class="booking-layout" @submit.prevent="submit">
      <fieldset :disabled="busy" class="booking-layout">
        <label class="auth-field">
          {{ t('reservationChanges.title') }}
          <select v-model="kind" @change="chooseKind">
            <option value="schedule">{{ t('reservationChanges.schedule') }}</option>
            <option v-if="!roundTrip && hasVehicle" value="vehicle">{{ t('reservationChanges.vehicle') }}</option>
            <option v-if="!roundTrip" value="passengers">{{ t('reservationChanges.passengers') }}</option>
            <option v-if="!roundTrip" value="reduce">{{ t('reservationChanges.reduce') }}</option>
          </select>
        </label>
        <template v-if="kind === 'schedule'">
          <label class="auth-field">{{ t('booking.departure') }} <input v-model="date" type="date" required /></label>
          <button type="button" class="auth-outline" :disabled="!date" @click="searchTrips">{{ t('booking.search') }}</button>
          <p v-if="trips.isLoading.value" role="status">{{ t('supportPages.loading') }}</p>
          <p v-else-if="trips.error.value" role="alert">{{ apiErrorMessage(trips.error.value, t('supportPages.error')) }}</p>
          <template v-else-if="appliedDate === date && appliedDate">
            <label v-for="trip in trips.content.value.filter(item => item.id !== leg.voyageId)" :key="trip.id">
              <input v-model="selectedTrip" type="radio" :value="trip" />
              {{ formatDisplayDate(trip.departure, locale, { timeStyle: 'short' }) }}
              → {{ formatDisplayDate(trip.arrival, locale, { timeStyle: 'short' }) }}
            </label>
            <p v-if="!trips.content.value.some(item => item.id !== leg.voyageId)">{{ t('booking.noTrips') }}</p>
            <PaginationBar v-if="trips.totalPages.value > 1" :page="trips.page.value" :total-pages="trips.totalPages.value"
              :first="trips.first.value" :last="trips.last.value" @change-page="trips.changePage" />
          </template>
        </template>
        <template v-else-if="kind === 'vehicle'">
          <label class="auth-field">{{ t('mypage.plate') }} <input v-model="plate" required maxlength="30" /></label>
          <p v-if="models.error.value" role="alert">{{ apiErrorMessage(models.error.value, t('supportPages.error')) }}</p>
          <p v-if="modelName">{{ modelName }}</p>
          <label v-for="model in models.content.value" :key="model.id">
            <input :checked="modelId === model.id" type="radio" @change="modelId = model.id; modelName = model.modelName" />
            {{ model.modelName }}
          </label>
          <PaginationBar v-if="models.totalPages.value > 1" :page="models.page.value" :total-pages="models.totalPages.value"
            :first="models.first.value" :last="models.last.value" @change-page="models.changePage" />
        </template>
        <template v-else-if="kind === 'reduce'">
          <p v-if="passengers.isLoading.value" role="status">{{ t('supportPages.loading') }}</p>
          <p v-else-if="passengers.error.value" role="alert">{{ apiErrorMessage(passengers.error.value, t('supportPages.error')) }}</p>
          <div v-for="item in passengers.content.value.filter(item => item.status === 'RESERVED')" :key="item.id">
            <label>
              <input v-model="removed" type="checkbox" :value="item.id" :disabled="replacementDriver === item.id" />
              {{ item.name }}
            </label>
            <label v-if="hasVehicle && !removed.includes(item.id)">
              <input v-model="replacementDriver" type="radio" :value="item.id" />
              {{ t('reservationChanges.driver') }}
            </label>
          </div>
          <button v-if="replacementDriver" class="auth-outline" type="button" @click="replacementDriver = null">{{ t('reservationChanges.clearDriver') }}</button>
          <PaginationBar v-if="passengers.totalPages.value > 1" :page="passengers.page.value" :total-pages="passengers.totalPages.value"
            :first="passengers.first.value" :last="passengers.last.value" @change-page="passengers.changePage" />
        </template>
        <template v-else>
          <label class="auth-field">{{ t('auth.name') }} <input v-model.trim="passenger.name" required maxlength="50" /></label>
          <label class="auth-field">{{ t('booking.birthDate') }} <input v-model="passenger.birthDate" type="date" required /></label>
          <label class="auth-field">
            {{ t('booking.passengerFare') }}
            <select v-model="passenger.passengerType">
              <option v-for="([group, fare], value) in passengerTypes" :key="value" :value="value">
                {{ t('fare.' + group) }} · {{ t('fare.' + fare) }}
              </option>
            </select>
          </label>
        </template>
        <button type="submit" class="auth-primary" :disabled="kind === 'schedule' && (!selectedTrip || date !== appliedDate)">
          {{ t('reservationChanges.submit') }}
        </button>
      </fieldset>
    </form>
    <p v-if="error" role="alert">
      {{ apiErrorMessage(error, error instanceof CheckoutError || error instanceof BookingSubmissionError
        ? t('booking.' + error.status) : t('supportPages.error')) }}
    </p>
  </section>
</template>
