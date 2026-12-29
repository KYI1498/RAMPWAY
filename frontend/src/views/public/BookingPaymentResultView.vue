<script setup>
// 1. 화면 · BookingPaymentResultView
// 토스 성공 복귀에서도 서버 /payments/{id}/confirm 응답이 PAID여야 완료 화면을 표시한다.
// 인증 정리 → 승인 요청 → 영수증 저장 순서이며, 실패/취소 복귀에서는 자동 승인하지 않는다.
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useI18n } from 'vue-i18n'
import { bookingLookupRoute } from '../../constants/booking'
import {
  CheckoutError, checkoutFailureStatus, checkoutReturnUrl, confirmBookingPayment,
  readCheckout, retryBookingCheckout, saveCheckoutReceipt, refreshCheckoutToken,
} from '../../services/bookingPayment'
import { apiErrorMessage } from '../../services/http'
import { getReservationOrder } from '../../services/reservations'
import { formatDisplayDate } from '../../utils/displayDate'
import { useButtonText } from '../../composables/useButtonText'

import { useAuthStore } from '../../stores/auth'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const { t, locale } = useI18n()
const buttonText = useButtonText()
const checkoutId = typeof route.query.checkout === 'string' ? route.query.checkout : ''
const context = readCheckout(checkoutId)
const successReturn = route.params.outcome === 'success'
const paid = ref(context?.receipt ?? null)
const status = ref(
  paid.value ? 'paymentCompleted'
    : !context ? 'paymentContextMissing'
      : successReturn ? 'paymentConfirming' : checkoutFailureStatus(context, route.query),
)
const busy = ref(false)
const failure = ref(null)
const receiptError = ref(null)
const reservations = ref(context?.receipt?.reservations ?? [])
const retryAllowed = ref(Boolean(context && !paid.value && status.value !== 'paymentInvalidOrder'))

async function complete(payment) {
  paid.value = payment
  status.value = 'paymentCompleted'
  retryAllowed.value = false
  if (context.isRoundTrip && context.purpose !== 'ADDITIONAL') {
    try {
      const order = await getReservationOrder(context.token, payment.orderId)
      reservations.value = order.reservations.map(({ reservationNumber, boarding, alighting }) => ({
        reservationNumber, from: boarding?.portName, to: alighting?.portName, departure: boarding?.scheduledAt,
      }))
    } catch (error) {
      receiptError.value = error
    }
  }
  saveCheckoutReceipt(context, payment, reservations.value)
  // PC 토스 오버레이 안에서 승인된 경우 원래 화면이 결과 페이지로 이동하도록 알린다.
  if (window.top !== window) {
    window.top.postMessage({ type: 'rampway-checkout-complete', checkoutId }, window.location.origin)
    return
  }
  // URL에는 탭의 영수증 요약 ID만 유지하고, 토스 응답 파라미터는 지운다.
  void router.replace({ name: 'booking-payment-result', params: { outcome: 'success' }, query: { checkout: checkoutId } })
}

// 토스 인증 결과가 성공이어도 백엔드 승인 응답이 PAID일 때만 결제 완료를 표시한다.
async function confirmPayment() {
  if (!context || busy.value || !retryAllowed.value) return
  busy.value = true
  status.value = 'paymentConfirming'
  failure.value = null
  try {
    // 토스 인증 성공만으로 확정하지 않는다. 최신 회원 토큰 또는 비회원 MANAGE 토큰으로 승인한다.
    await refreshCheckoutToken(context, auth)
    const payment = await confirmBookingPayment(context, route.query)
    if (payment.paymentStatus !== 'PAID') {
      retryAllowed.value = payment.paymentStatus === 'PENDING'
      status.value = 'paymentResultUncertain'
      return
    }
    await complete(payment)
  } catch (error) {
    if (error instanceof CheckoutError) {
      retryAllowed.value = false
      status.value = error.status
    } else {
      failure.value = error
      const { status: httpStatus, data } = error.response ?? {}
      const rejected = httpStatus === 422 || data?.code === 'PAYMENT_CONFIRMATION_REJECTED'
      retryAllowed.value = !rejected && ![401, 403, 404].includes(httpStatus)
        && !['PAYMENT_ORDER_MISMATCH', 'PAYMENT_KEY_CONFLICT', 'PAYMENT_PROVIDER_MISMATCH'].includes(data?.code)
      status.value = rejected ? 'paymentApprovalRejected' : 'paymentResultUncertain'
    }
  } finally {
    busy.value = false
  }
}

// 결제창에서 취소하거나 인증이 실패한 경우, 서버에 남은 동일 주문만 다시 연다.
async function retryCheckout() {
  if (!context || busy.value || !retryAllowed.value) return
  busy.value = true
  failure.value = null
  try {
    // 실패 복귀 후 결제 재개도 동일한 인증 구분을 적용하고 기존 서버 주문을 재사용한다.
    await refreshCheckoutToken(context, auth)
    const payment = await retryBookingCheckout(context, (outcome, id) => checkoutReturnUrl(router, outcome, id))
    if (payment) await complete(payment)
  } catch (error) {
    status.value = error instanceof CheckoutError ? error.status : 'paymentNotOpened'
    failure.value = error
    if ([401, 403, 404].includes(error.response?.status)
        || ['paymentExpired', 'paymentInvalidOrder', 'paymentOrderClosed'].includes(status.value)) {
      retryAllowed.value = false
    }
  } finally {
    busy.value = false
  }
}

onMounted(() => {
  // 현재 탭의 성공 복귀에서 직접 승인한다. 실패·취소 복귀에서는 자동 승인하지 않는다.
  if (successReturn && retryAllowed.value) void confirmPayment()
})
</script>

<template>
  <section class="booking-page">
    <div class="shell booking-layout">
      <section class="booking-card">
        <h1>{{ t('booking.payment') }}</h1>
        <p role="status">{{ apiErrorMessage(failure, t(`booking.${status}`)) }}</p>
        <p v-if="context">{{ t('booking.createdNumber', { number: context.reservationNumber }) }}</p>
        <p v-if="paid">{{ t('booking.total') }} ·
          {{ new Intl.NumberFormat(locale, { style: 'currency', currency: 'KRW' }).format(paid.amount) }}
        </p>
        <ul v-if="reservations.length">
          <li v-for="entry in reservations" :key="entry.reservationNumber">
            {{ entry.reservationNumber }} · {{ entry.from }} → {{ entry.to }} ·
            {{ formatDisplayDate(entry.departure, locale, { dateStyle: 'medium', timeStyle: 'short' }) }}
          </li>
        </ul>
        <p v-if="receiptError" role="alert">{{ apiErrorMessage(receiptError, t('bookingLookup.error')) }}</p>
        <div class="booking-actions">
          <button v-if="retryAllowed && !busy" class="auth-primary booking-button" type="button"
            @click="successReturn ? confirmPayment() : retryCheckout()">
            {{ t(successReturn ? 'booking.paymentCheckAgain' : 'booking.paymentRetry') }}
          </button>
          <RouterLink class="auth-outline mypage-action" :to="bookingLookupRoute">
            {{ buttonText('lookupBooking', 'action.lookup') }}
          </RouterLink>
        </div>
      </section>
    </div>
  </section>
</template>
