<script setup>
// 1. 화면 · LiveBookingLookup
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import PaginationBar from '../../components/ui/PaginationBar.vue'
import ReservationChanges from '../../components/domain/member/ReservationChanges.vue'
import { useButtonText } from '../../composables/useButtonText'
import { usePagination } from '../../composables/usePagination'
import { verifyBookingEmailCode } from '../../services/booking'
import { apiErrorMessage } from '../../services/http'
import { cancelOrderLeg } from '../../services/reservationChanges'
import {
  cancelReservation, cancelReservationOrder, endGuestSession, getGuestReservation, getRefund, getReservation, getReservationOrder,
  listMyReservations, listPaymentRefunds, listReservationPassengers, listReservationVehicles,
  requestGuestPlateCode, requestRefund,
} from '../../services/reservations'
import { useAuthStore } from '../../stores/auth'
import { formatDisplayDate } from '../../utils/displayDate'
import { CheckoutError, checkoutReturnUrl, openTossCheckout, saveCheckout, startBookingPayment } from '../../services/bookingPayment'

const { t, locale } = useI18n()
const buttonText = useButtonText()
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const mode = computed(() => auth.loginId ? 'member' : 'guest')
const lookupNumber = ref('')
const lookupDate = ref('')
const managementEmail = ref(null)
const email = ref('')
const code = ref('')
const challenge = ref(null)
const guest = ref(null)
const guestResult = ref(null)
const detail = ref(null)
const activeOrder = ref(null)
const showChanges = ref(false)
const legOnly = ref(false)
const error = ref(null)
const busy = ref(false)
const activeDetailList = ref('')
const refundAmount = ref(null)
const refundReason = ref('')
const refundReceipt = ref(null)
const paymentId = ref(null)
const refundDetail = ref(null)
const showRefundForm = ref(false)
const checkoutStatus = ref('')
const paymentKeys = new Map()
const refundPager = usePagination(async ({ page }, signal) => {
  const id = paymentId.value
  return listPaymentRefunds(await activeToken(), id, page, signal)
})
let refundAttempt
const cancellationKeys = new Map()
let version = 0
const { content, page, totalPages, first, last, isLoading, error: listError, resetAndLoad, changePage } =
  usePagination(async ({ page: index }, signal) => listMyReservations(await auth.ensureMemberAccessToken(), index, signal), 10)
const entries = computed(() => mode.value === 'member' ? content.value : guestResult.value?.reservations ?? [])
const money = amount => new Intl.NumberFormat(locale.value, { style: 'currency', currency: 'KRW' }).format(amount)
const routeLabel = entry => [entry.boarding?.portName, entry.alighting?.portName].filter(Boolean).join(' → ')
const dateLabel = entry => formatDisplayDate(entry.boarding?.scheduledAt, locale.value, { dateStyle: 'medium', timeStyle: 'short' })
const statusTone = value => ({
  CONFIRMED: 'success', PAID: 'success', COMPLETED: 'success', REFUNDED: 'success',
  PENDING: 'pending', REQUESTED: 'pending', PROCESSING: 'pending', PARTIALLY_CANCELLED: 'pending',
  PARTIALLY_REFUNDED: 'pending', CANCELLED: 'cancelled', EXPIRED: 'cancelled',
  FAILED: 'cancelled', REJECTED: 'cancelled',
})[value] ?? 'neutral'
function statusText(kind, value) {
  if (!value) return '—'
  const key = kind === 'reservation'
    ? `personalBoarding.reservationStatus.${value}`
    : `bookingLookup.statusLabels.${kind}.${value}`
  return t(key, value)
}
const activeToken = () => mode.value === 'member' ? auth.ensureMemberAccessToken() : guest.value?.accessToken
const roundTrip = computed(() => Boolean(detail.value?.roundTripRootId || (activeOrder.value?.reservations.length ?? 0) > 1))
const refundablePayment = computed(() => !roundTrip.value && detail.value?.payments?.find(payment =>
  ['PAID', 'PARTIALLY_REFUNDED'].includes(payment.paymentStatus),
))
const paymentRefunds = computed(() => (detail.value?.refunds ?? [])
  .filter(refund => refund.paymentId === refundablePayment.value?.id))
const refundInProgress = computed(() => paymentRefunds.value.some(refund =>
  ['REQUESTED', 'PROCESSING'].includes(refund.refundStatus)))
const refundableAmount = computed(() => Math.max(0, (refundablePayment.value?.amount ?? 0)
  - paymentRefunds.value.filter(refund => ['REQUESTED', 'PROCESSING', 'COMPLETED'].includes(refund.refundStatus))
    .reduce((sum, refund) => sum + refund.cancellationAmount, 0)))

function toggleRefundForm() {
  showRefundForm.value = !showRefundForm.value
  if (showRefundForm.value) refundAmount.value = refundableAmount.value
}
const detailPager = usePagination(async ({ page: index }, signal) => {
  const fetch = activeDetailList.value === 'passengers' ? listReservationPassengers : listReservationVehicles
  const id = detail.value.id
  return fetch(await activeToken(), id, index, signal)
})

watch(() => detail.value?.id, () => {
  activeDetailList.value = ''
  refundAmount.value = null
  refundReason.value = ''
  refundReceipt.value = null
  paymentId.value = null
  refundDetail.value = null
  refundAttempt = undefined
  showRefundForm.value = false
})

function reset() {
  version++
  cancellationKeys.clear()
  if (guest.value) void endGuestSession(guest.value.accessToken).catch(() => {})
  guest.value = null
  challenge.value = null
  code.value = ''
  guestResult.value = null
  detail.value = null
  activeOrder.value = null
  showChanges.value = false
  error.value = null
  busy.value = false
}

watch(lookupNumber, reset, { flush: 'sync' })
// 인증 이메일을 바꿔도 공개 조회 결과는 유지한다.
watch(email, () => {
  version++
  busy.value = false
  challenge.value = null
  code.value = ''
}, { flush: 'sync' })
watch(lookupDate, () => {
  challenge.value = null
  code.value = ''
}, { flush: 'sync' })
watch(() => auth.loginId, (login) => {
  reset()
  if (login) void resetAndLoad()
}, { immediate: true, flush: 'sync' })
onBeforeUnmount(reset)

async function run(task) {
  if (busy.value) return
  const current = ++version
  busy.value = true
  error.value = null
  const active = () => version === current
  try {
    await task(active)
  } catch (reason) {
    if (active()) error.value = reason
  } finally {
    if (active()) busy.value = false
  }
}

function sendCode() {
  return run(async (active) => {
    if (!managementEmail.value?.reportValidity()) return
    const result = await requestGuestPlateCode(
      lookupNumber.value.trim(), email.value.trim(), lookupDate.value, challenge.value?.challengeId,
    )
    if (active()) {
      challenge.value = result
    }
  })
}

function verify() {
  return run(async (active) => {
    const session = guest.value && Date.parse(guest.value.session?.expiresAt) > Date.now()
      ? guest.value
      : await verifyBookingEmailCode(challenge.value.challengeId, code.value.trim())
    if (!active()) {
      void endGuestSession(session.accessToken).catch(() => {})
      return
    }
    if (session.session?.purpose !== 'MANAGE') throw Error('Unexpected guest scope')
    guest.value = session
    const result = { reservations: [await getGuestReservation(session.accessToken)] }
    if (active()) guestResult.value = result
  })
}

function select(entry) {
  return run(async (active) => {
    const token = await activeToken()
    const result = mode.value === 'guest' ? entry : await getReservation(token, entry.id)
    const orderNumber = result.payments?.find(payment => payment.purpose === 'INITIAL')?.orderId
    const order = guestResult.value?.orderNumber ? guestResult.value
      : orderNumber && (mode.value === 'member' || !result.roundTripRootId)
        ? await getReservationOrder(token, orderNumber) : null
    if (!active()) return
    showChanges.value = false
    activeOrder.value = order
    detail.value = result
  })
}

onMounted(() => {
  if (mode.value === 'member' && typeof route.query.reservationId === 'string' && /^\d+$/.test(route.query.reservationId)) {
    void select({ id: Number(route.query.reservationId) })
  }
})

function cancel() {
  const entry = detail.value
  if (!entry) return
  return run(async (active) => {
    const token = await activeToken()
    if (!token || !active()) return
    const order = activeOrder.value
    const orderNumber = order?.orderNumber
    if (!active()) return
    if (order?.reservations.length > 1) {
      if (!cancellationKeys.has(orderNumber)) cancellationKeys.set(orderNumber, crypto.randomUUID())
      if (legOnly.value) await cancelOrderLeg(orderNumber, entry.id, token)
      else await cancelReservationOrder(token, orderNumber, cancellationKeys.get(orderNumber))
      if (!active()) return
      const updated = await getReservationOrder(token, orderNumber)
      if (!active()) return
      detail.value = updated.reservations.find(leg => leg.id === entry.id) ?? null
      activeOrder.value = updated
      if (mode.value === 'guest') guestResult.value = updated
      else await changePage(page.value)
      return
    }
    const result = await cancelReservation(token, entry.id)
    if (!active()) return
    detail.value = result
    if (mode.value === 'guest') {
      guestResult.value = {
        ...guestResult.value,
        reservations: guestResult.value.reservations.map(item => item.id === result.id ? result : item),
      }
    } else {
      await changePage(page.value)
    }
  })
}

function refreshChange() {
  return run(async (active) => {
    const token = await activeToken()
    const updated = activeOrder.value
      ? await getReservationOrder(token, activeOrder.value.orderNumber) : null
    const leg = updated?.reservations.find(item => item.id === detail.value?.id)
      ?? await getReservation(token, detail.value.id)
    if (!active()) return
    if (updated) activeOrder.value = updated
    detail.value = leg
    if (mode.value === 'member') await changePage(page.value)
    else if (updated && guestResult.value?.orderNumber) guestResult.value = updated
    else guestResult.value = { reservations: [leg] }
  })
}

function showManifest(kind) {
  activeDetailList.value = kind
  return detailPager.resetAndLoad()
}

function showRefunds(id) {
  paymentId.value = id
  refundDetail.value = null
  return refundPager.resetAndLoad()
}

function selectRefund(id) {
  const currentPaymentId = paymentId.value
  return run(async (active) => {
    const result = await getRefund(await activeToken(), id)
    if (active() && paymentId.value === currentPaymentId) refundDetail.value = result
  })
}

function submitRefund() {
  const payment = refundablePayment.value
  if (busy.value || !payment || !Number.isSafeInteger(refundAmount.value) || refundAmount.value <= 0) return

  const payload = { cancellationAmount: refundAmount.value, reason: refundReason.value.trim() || undefined }
  const signature = JSON.stringify([payment.id, payload])
  if (refundAttempt?.signature !== signature) refundAttempt = { signature, key: crypto.randomUUID() }
  const key = refundAttempt.key
  const id = detail.value.id
  return run(async (active) => {
    const token = await activeToken()
    if (!token || !active()) return
    const receipt = await requestRefund(token, payment.id, payload, key)
    if (!active()) return
    refundReceipt.value = receipt
    const result = await getReservation(token, id)
    if (active()) {
      detail.value = result
      if (paymentId.value === payment.id) void showRefunds(payment.id)
    }
  })
}

// 최신 예약의 만료 시각과 서버 결제 주문을 확인한 뒤 기존 토스 결제창을 연다.
// 결제 재개의 authMode 전달만 보강했다. 아래 취소·환불 API나 예약 상태 변경 규칙은 그대로다.
function continuePayment(entry) {
  checkoutStatus.value = ''
  return run(async (active) => {
    const token = await activeToken()
    const current = mode.value === 'guest' ? await getGuestReservation(token) : await getReservation(token, entry.id)
    const root = current.roundTripRootId
      ? await getReservation(token, current.roundTripRootId)
      : current
    if (!active()) return
    if (root.reservationStatus !== 'PENDING' || !(Date.parse(root.expiresAt) > Date.now())) {
      checkoutStatus.value = 'paymentExpired'
      return
    }
    try {
      const existing = root.payments?.find(payment =>
        payment.purpose === 'INITIAL' && payment.paymentStatus === 'PENDING')
      // 기존 대기 주문은 서버가 같은 주문을 반환하도록 키 없이 재조회한다.
      if (!paymentKeys.has(root.id)) paymentKeys.set(root.id, crypto.randomUUID())
      const order = await startBookingPayment(root, token, existing ? null : paymentKeys.get(root.id), true)
      // 예매 내역에서 결제를 재개해도 현재 회원/비회원 구분을 결제 복귀까지 전달한다.
      const checkout = saveCheckout({
        ...root,
        roundTripRootId: order.amount > root.totalAmount ? root.id : root.roundTripRootId,
      }, order, token, mode.value)
      await openTossCheckout(checkout, (outcome, id) => checkoutReturnUrl(router, outcome, id))
    } catch (reason) {
      if (reason instanceof CheckoutError) checkoutStatus.value = reason.status
      else throw reason
    }
  })
}
</script>

<template>
  <section class="booking-page">
    <div class="shell booking-layout">
      <h1>{{ t('bookingLookup.title') }}</h1>
      <section v-if="mode === 'guest' && !guestResult" class="booking-card booking-guest-card">
        <h2>{{ t('bookingLookup.guestLookup') }}</h2>
        <form class="booking-layout" @submit.prevent="challenge ? verify() : sendCode()">
          <label class="auth-field">
            {{ t('personalBoarding.plateSearch') }}
            <input v-model.trim="lookupNumber" maxlength="30" :disabled="!!challenge" required />
          </label>
          <label class="auth-field">
            {{ t('bookingLookup.bookingEmail') }}
            <input ref="managementEmail" v-model.trim="email" type="email" maxlength="255" :disabled="!!challenge" required />
          </label>
          <label v-if="!challenge" class="auth-field">
            {{ t('bookingLookup.departureDateOptional') }}
            <input v-model="lookupDate" type="date" />
          </label>
          <p v-if="challenge">{{ t('bookingLookup.emailHelp') }}</p>
          <label v-if="challenge" class="auth-field">
            {{ t('bookingLookup.code') }}
            <input v-model.trim="code" autocomplete="one-time-code" inputmode="numeric" pattern="[0-9]{6}" maxlength="6" required />
          </label>
          <div class="booking-actions">
            <button class="auth-primary" type="submit" :disabled="busy">
              {{ challenge ? buttonText('lookupBooking', 'action.lookup') : buttonText('sendCode', 'bookingLookup.sendCode') }}
            </button>
            <button v-if="challenge" class="auth-outline" type="button" :disabled="busy" @click="sendCode">
              {{ buttonText('sendCode', 'bookingLookup.sendCode') }}
            </button>
            <button v-if="challenge" class="auth-outline" type="button" :disabled="busy" @click="reset">
              {{ t('bookingLookup.lookupAgain') }}
            </button>
          </div>
        </form>
      </section>
      <section v-if="mode === 'member' || guestResult" class="booking-card">
        <p v-if="mode === 'member' && isLoading">{{ t('supportPages.loading') }}</p>
        <p v-else-if="mode === 'member' && listError" role="alert">{{ apiErrorMessage(listError, t('bookingLookup.error')) }}</p>
        <p v-else-if="!entries.length">{{ t('mypage.empty') }}</p>
        <ul v-else class="booking-lookup-list">
          <li v-for="entry in entries" :key="entry.id" class="booking-lookup-item">
            <div class="booking-lookup-item-info">
              <div class="booking-lookup-item-title">
                <strong>{{ entry.reservationNumber }}</strong>
                <span class="booking-status-tag" :class="'booking-status-tag--' + statusTone(entry.reservationStatus)">
                  {{ statusText('reservation', entry.reservationStatus) }}
                </span>
              </div>
              <span>{{ routeLabel(entry) }} · {{ dateLabel(entry) }}</span>
            </div>
            <div class="booking-lookup-item-actions">
              <button v-if="entry.reservationStatus === 'PENDING'" type="button" class="auth-primary" :disabled="busy"
                @click="continuePayment(entry)">
                {{ t('booking.payNow') }}
              </button>
              <button type="button" class="auth-outline" :disabled="busy" @click="select(entry)">
                {{ buttonText('viewDetails', 'bookingLookup.details') }}
              </button>
            </div>
          </li>
        </ul>
        <PaginationBar v-if="mode === 'member' && totalPages > 1" :page="page" :total-pages="totalPages" :first="first" :last="last" @change-page="changePage" />
        <button v-if="guestResult" type="button" class="auth-outline" @click="reset">{{ buttonText('lookupBooking', 'bookingLookup.lookupAgain') }}</button>
      </section>
      <section v-if="detail" class="booking-card booking-lookup-detail">
        <h2>{{ detail.reservationNumber }}</h2>
        <RouterLink class="auth-outline" :to="{ name: 'personal-boarding', params: { reservationId: detail.id }, query: route.query.guide === 'deck' ? { guide: 'deck' } : {} }">
          {{ route.query.guide === 'deck' ? t('personalBoarding.deck') : t('personalBoarding.open') }}
        </RouterLink>
        <p>{{ routeLabel(detail) }} · {{ dateLabel(detail) }}</p>
        <p>{{ t('booking.total') }} · {{ money(detail.totalAmount) }}</p>
        <dl class="booking-lookup-summary">
          <div v-for="[key, value] in [['reservationStatus', detail.reservationStatus], ['paymentStatus', detail.paymentStatus], ['refundStatus', detail.refundStatus]]" :key="key">
            <dt>{{ t(`bookingLookup.${key}`) }}</dt>
            <dd>
              <span v-if="value" class="booking-status-tag" :class="'booking-status-tag--' + statusTone(value)">
                {{ statusText(key === 'reservationStatus' ? 'reservation' : key === 'paymentStatus' ? 'payment' : 'refund', value) }}
              </span>
              <span v-else>—</span>
            </dd>
          </div>
        </dl>
        <div class="booking-actions booking-lookup-detail-actions">
          <button v-if="detail.reservationStatus === 'PENDING'" type="button" class="auth-primary"
            :disabled="busy" @click="continuePayment(detail)">
            {{ t('booking.payNow') }}
          </button>
          <button v-if="refundablePayment && !refundReceipt && !refundInProgress && refundableAmount > 0"
            type="button" class="auth-outline"
            :aria-expanded="showRefundForm" :disabled="busy" @click="toggleRefundForm">
            {{ t('bookingLookup.requestRefund') }}
          </button>
        </div>
        <div class="booking-actions booking-lookup-detail-actions">
        <button
          v-if="(!roundTrip || activeOrder) && ['PENDING', 'CONFIRMED', 'PARTIALLY_CANCELLED'].includes(detail.reservationStatus)"
          class="auth-outline"
          type="button"
          :disabled="busy"
          @click="legOnly = false; $refs.confirmation.showModal()"
        >
          {{ roundTrip ? t('reservationChanges.cancelOrder') : buttonText('cancel', 'bookingLookup.cancel') }}
        </button>
        <button v-if="roundTrip && activeOrder && activeOrder.payment?.paymentStatus === 'PAID' && detail.reservationStatus === 'CONFIRMED'"
          class="auth-outline" type="button" :disabled="busy" @click="legOnly = true; $refs.confirmation.showModal()">
          {{ t('reservationChanges.cancelLeg') }}
        </button>
        <button v-if="detail.reservationStatus === 'CONFIRMED' && (!roundTrip || activeOrder)"
          class="auth-outline" type="button" :aria-expanded="showChanges" @click="showChanges = !showChanges">
          {{ t('reservationChanges.title') }}
        </button>
        </div>
        <!-- 예약 변경의 추가 결제에도 현재 인증 종류를 전달한다. -->
        <ReservationChanges v-if="showChanges" :key="detail.id" :leg="detail" :order="activeOrder" :get-token="activeToken" :auth-mode="mode"
          @applied="refreshChange" />
        <div class="booking-actions booking-lookup-detail-actions">
          <button type="button" class="auth-outline" @click="showManifest('passengers')">{{ t('bookingLookup.passengerList') }}</button>
          <button type="button" class="auth-outline" @click="showManifest('vehicles')">{{ t('mypage.vehicles') }}</button>
        </div>
        <template v-if="activeDetailList">
          <p v-if="detailPager.isLoading.value">{{ t('supportPages.loading') }}</p>
          <p v-else-if="detailPager.error.value" role="alert">{{ apiErrorMessage(detailPager.error.value, t('bookingLookup.error')) }}</p>
          <p v-else-if="!detailPager.content.value.length">{{ t('mypage.empty') }}</p>
          <ul v-else>
            <li v-for="item in detailPager.content.value" :key="item.id">{{ item.name ?? item.plateNumber }} · {{ item.status }}</li>
          </ul>
          <PaginationBar
            v-if="detailPager.totalPages.value > 1"
            :page="detailPager.page.value"
            :total-pages="detailPager.totalPages.value"
            :first="detailPager.first.value"
            :last="detailPager.last.value"
            @change-page="detailPager.changePage"
          />
        </template>
        <ul v-if="detail.refunds?.length">
          <li v-for="refund in detail.refunds" :key="refund.id">{{ refund.refundStatus }} · {{ money(refund.refundAmount) }}</li>
        </ul>
        <div v-if="detail.payments?.length" class="booking-actions">
          <label class="auth-field">
            {{ t('bookingLookup.paymentRefunds') }}
            <select :value="paymentId ?? ''" @change="$event.target.value ? showRefunds(Number($event.target.value)) : (paymentId = null, refundDetail = null)">
              <option value="">{{ t('auth.select') }}</option>
              <option v-for="payment in detail.payments" :key="payment.id" :value="payment.id">
                {{ payment.orderId }} · {{ money(payment.amount) }}
              </option>
            </select>
          </label>
        </div>
        <template v-if="paymentId">
          <p v-if="refundPager.isLoading.value">{{ t('supportPages.loading') }}</p>
          <p v-else-if="refundPager.error.value" role="alert">{{ apiErrorMessage(refundPager.error.value, t('bookingLookup.error')) }}</p>
          <p v-else-if="!refundPager.content.value.length">{{ t('mypage.empty') }}</p>
          <ul v-else>
            <li v-for="item in refundPager.content.value" :key="item.id" class="mypage-row">
              <span>{{ item.refundStatus }} · {{ money(item.refundAmount) }}</span>
              <button type="button" class="auth-outline" :disabled="busy" @click="selectRefund(item.id)">
                {{ buttonText('viewDetails', 'bookingLookup.details') }}
              </button>
            </li>
          </ul>
          <PaginationBar
            v-if="refundPager.totalPages.value > 1"
            :page="refundPager.page.value"
            :total-pages="refundPager.totalPages.value"
            :first="refundPager.first.value"
            :last="refundPager.last.value"
            @change-page="refundPage => { refundDetail = null; refundPager.changePage(refundPage) }"
          />
          <dl v-if="refundDetail" class="booking-lookup-summary">
            <div><dt>{{ t('bookingLookup.refundStatus') }}</dt><dd>{{ refundDetail.refundStatus }}</dd></div>
            <div><dt>{{ t('bookingLookup.refundAmount') }}</dt><dd>{{ money(refundDetail.refundAmount) }}</dd></div>
            <div><dt>{{ t('bookingLookup.cancellationFee') }}</dt><dd>{{ money(refundDetail.cancellationFee) }}</dd></div>
            <div><dt>{{ t('bookingLookup.refundedAt') }}</dt><dd>{{ formatDisplayDate(refundDetail.refundedAt, locale, { dateStyle: 'medium', timeStyle: 'short' }) || '—' }}</dd></div>
          </dl>
        </template>
        <p v-if="refundReceipt" role="status">{{ t('mypage.refundRequested') }}</p>
        <form v-else-if="refundablePayment && showRefundForm" class="booking-layout" @submit.prevent="submitRefund">
          <label class="auth-field">
            {{ t('bookingLookup.refundAmount') }}
            <input v-model.number="refundAmount" type="number" min="1" :max="refundableAmount" step="1" required />
          </label>
          <label class="auth-field">
            {{ t('bookingLookup.refundReason') }}
            <input v-model="refundReason" maxlength="500" />
          </label>
          <button type="submit" class="auth-outline" :disabled="busy">{{ t('bookingLookup.requestRefund') }}</button>
        </form>
      </section>
      <p v-if="checkoutStatus" role="status">{{ t(`booking.${checkoutStatus}`) }}</p>
      <p v-if="error" role="alert">{{ apiErrorMessage(error, t('bookingLookup.error')) }}</p>
    </div>
    <dialog ref="confirmation" class="mypage-dialog booking-lookup-confirm">
      <p>{{ roundTrip ? t(legOnly ? 'reservationChanges.confirmLeg' : 'reservationChanges.confirmOrder') : t('mypage.cancelBookingConfirm') }}</p>
      <div class="booking-actions">
        <button type="button" class="auth-outline" @click="$refs.confirmation.close()">{{ buttonText('back', 'auth.back') }}</button>
        <button type="button" class="auth-primary" @click="$refs.confirmation.close(); cancel()">{{ buttonText('requestCancellation', 'bookingLookup.request') }}</button>
      </div>
    </dialog>
  </section>
</template>
