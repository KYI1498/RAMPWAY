// 1. 서버 요청 및 응답 · bookingPayment
import { http } from './http'

const clientKey = import.meta.env.VITE_TOSS_PAYMENTS_CLIENT_KEY
const storageKey = 'rampway-booking-checkout'
let sdkPromise
let stopCheckoutReturnListener

export class CheckoutError extends Error {
  constructor(status) {
    super(status)
    this.status = status
  }
}

// 실제 결제 요청 전에 공개 클라이언트 키 설정을 확인한다.
export function requireCheckoutConfig() {
  if (!/^(test|live)_(gck|ck)_/.test(clientKey ?? '')) throw new CheckoutError('paymentSetupMissing')
}

// 2. 예약 결제 시작
export async function startBookingPayment(reservation, token, idempotencyKey, allowCombinedAmount = false) {
  requireCheckoutConfig()
  const { data } = await http.post(`/reservations/${reservation.id}/payments`, { paymentMethod: 'CARD' }, {
    headers: { Authorization: `Bearer ${token}`, ...(idempotencyKey ? { 'Idempotency-Key': idempotencyKey } : {}) },
  })
  if (!data?.id || !data.orderId || !data.orderName || data.reservationId !== reservation.id
      || data.paymentStatus !== 'PENDING' || !Number.isSafeInteger(data.amount)
      || data.amount <= 0 || (allowCombinedAmount ? data.amount < reservation.totalAmount : data.amount !== reservation.totalAmount)) {
    throw new CheckoutError('paymentInvalidOrder')
  }
  return data
}

export async function startAdditionalPayment(change, token) {
  requireCheckoutConfig()
  const { data } = await http.post(`/reservations/${change.reservationId}/additional-payments`,
    { changeId: change.changeId }, { headers: { Authorization: `Bearer ${token}` } })
  if (!data?.id || !data.orderId || !data.orderName || data.reservationId !== change.reservationId
      || data.purpose !== 'ADDITIONAL' || data.paymentStatus !== 'PENDING'
      || data.amount !== change.additionalAmount || !Number.isSafeInteger(data.amount) || data.amount <= 0) {
    throw new CheckoutError('paymentInvalidOrder')
  }
  return data
}

// 새 페이지로 돌아오는 결제 인증을 위해 현재 결제에 필요한 정보만 같은 탭에 잠시 보관한다.
export function saveCheckout(reservation, order, token) {
  const previous = readCheckout()
  const context = {
    id: previous?.orderId === order.orderId ? previous.id : crypto.randomUUID(),
    paymentId: order.id,
    reservationId: reservation.id,
    reservationNumber: reservation.reservationNumber,
    isRoundTrip: Boolean(reservation.roundTripRootId),
    reservationExpiresAt: reservation.expiresAt,
    purpose: order.purpose,
    orderId: order.orderId,
    orderName: order.orderName,
    amount: order.amount,
    token,
    expiresAt: Date.now() + 30 * 60 * 1000,
  }
  sessionStorage.setItem(storageKey, JSON.stringify(context))
  return context
}

export function readCheckout(id) {
  try {
    const context = JSON.parse(sessionStorage.getItem(storageKey))
    if (!context) return null
    if (context.expiresAt <= Date.now()) {
      sessionStorage.removeItem(storageKey)
      return null
    }
    return id === undefined || context.id === id ? context : null
  } catch {
    return null
  }
}

export function clearCheckout(id) {
  if (readCheckout(id)) sessionStorage.removeItem(storageKey)
}

// 완료 후 새로고침해도 영수증 요약은 보여주고 승인에 사용한 토큰은 제거한다.
export function saveCheckoutReceipt(context, payment, reservations = []) {
  if (!readCheckout(context.id)) return
  try {
    sessionStorage.setItem(storageKey, JSON.stringify({
      id: context.id,
      reservationNumber: context.reservationNumber,
      receipt: { amount: payment.amount, reservations },
      expiresAt: context.expiresAt,
    }))
  } catch {
    clearCheckout(context.id)
  }
}

// SPA 배포 경로를 포함한 절대 복귀 URL을 만들고 토큰은 넣지 않는다.
export function checkoutReturnUrl(router, outcome, checkout) {
  return new URL(router.resolve({
    name: 'booking-payment-result', params: { outcome }, query: { checkout },
  }).href, window.location.origin).href
}

// 토스 SDK는 결제 화면을 여는 시점에 한 번만 불러오고, 실패하면 다시 시도할 수 있다.
function loadTossPayments() {
  if (window.TossPayments) return Promise.resolve(window.TossPayments)
  sdkPromise ??= new Promise((resolve, reject) => {
    const script = document.createElement('script')
    script.src = 'https://js.tosspayments.com/v2/standard'
    script.onload = () => {
      if (typeof window.TossPayments === 'function') resolve(window.TossPayments)
      else reject(new CheckoutError('paymentNotOpened'))
    }
    script.onerror = () => {
      script.remove()
      reject(new CheckoutError('paymentNotOpened'))
    }
    document.head.append(script)
  }).catch(error => {
    sdkPromise = null
    throw error
  })
  return sdkPromise
}

// 토스 iframe 결제는 PC에서만 사용하고 모바일은 앱 인증을 위해 현재 페이지로 이동한다.
function checkoutWindowTarget() {
  const mobile = /Android|iPhone|iPad|iPod|Mobile/i.test(navigator.userAgent)
    || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
  return mobile ? 'self' : 'iframe'
}

// iframe의 복귀 페이지가 보낸 결과를 확인한 뒤 기존 승인 화면으로 이동한다.
function listenForCheckoutReturn(context, returnUrl) {
  stopCheckoutReturnListener?.()
  const expected = ['success', 'fail'].map(outcome => new URL(returnUrl(outcome, context.id)))
  const stop = () => {
    window.removeEventListener('message', receive)
    if (stopCheckoutReturnListener === stop) stopCheckoutReturnListener = undefined
  }
  function receive(event) {
    if (event.origin !== window.location.origin || event.data?.type !== 'rampway-checkout-return'
        || event.data.checkout !== context.id || typeof event.data.href !== 'string') return
    let destination
    try { destination = new URL(event.data.href) } catch { return }
    if (!expected.some(url => url.origin === destination.origin && url.pathname === destination.pathname)
        || destination.searchParams.get('checkout') !== context.id) return
    stop()
    window.location.assign(destination.href)
  }
  window.addEventListener('message', receive)
  stopCheckoutReturnListener = stop
  return stop
}

// 점포의 공개 키와 서버가 발급한 주문 정보만 사용해 카드 결제창을 연다.
export async function openTossCheckout(context, returnUrl) {
  requireCheckoutConfig()
  if ((context.reservationExpiresAt || context.purpose !== 'ADDITIONAL')
      && !(Date.parse(context.reservationExpiresAt) > Date.now())) throw new CheckoutError('paymentExpired')
  const TossPayments = await loadTossPayments()
  const windowTarget = checkoutWindowTarget()
  const stopListening = windowTarget === 'iframe' ? listenForCheckoutReturn(context, returnUrl) : () => {}
  if (/^(test|live)_gck_/.test(clientKey)) {
    const widgets = TossPayments(clientKey).widgets({ customerKey: context.id })
    await widgets.setAmount({ currency: 'KRW', value: context.amount })
    try {
      await openWidgetCheckout(widgets, context, returnUrl, windowTarget)
    } catch (error) {
      stopListening()
      throw error
    }
    return
  }
  const payment = TossPayments(clientKey).payment({ customerKey: context.id })
  try {
    await payment.requestPayment({
      method: 'CARD',
      amount: { currency: 'KRW', value: context.amount },
      orderId: context.orderId,
      orderName: context.orderName,
      successUrl: returnUrl('success', context.id),
      failUrl: returnUrl('fail', context.id),
      windowTarget,
    })
  } catch (error) {
    stopListening()
    throw error
  }
}

// 위젯 키는 결제 수단과 약관을 렌더링한 뒤 사용자가 결제를 요청합니다.
async function openWidgetCheckout(widgets, context, returnUrl, windowTarget) {
  const dialog = document.createElement('dialog')
  const suffix = crypto.randomUUID()
  dialog.className = 'booking-widget-dialog'
  dialog.setAttribute('aria-label', '토스 결제')
  dialog.innerHTML = `
    <h2>결제 수단 선택</h2>
    <div id="toss-method-${suffix}"></div>
    <div id="toss-agreement-${suffix}"></div>
    <div class="booking-widget-actions">
      <button type="button" class="auth-outline" data-close>닫기</button>
      <button type="button" class="auth-primary" data-pay disabled>결제 진행</button>
    </div>
  `
  document.body.append(dialog)
  const pay = dialog.querySelector('[data-pay]')
  try {
    dialog.showModal()
    await widgets.renderPaymentMethods({ selector: `#toss-method-${suffix}`, variantKey: 'DEFAULT' })
    await widgets.renderAgreement({ selector: `#toss-agreement-${suffix}`, variantKey: 'AGREEMENT' })
    pay.disabled = false
    await new Promise((resolve, reject) => {
      let requesting = false
      const cancel = () => {
        if (!requesting) reject(new CheckoutError('paymentCanceled'))
      }
      dialog.addEventListener('cancel', event => {
        event.preventDefault()
        cancel()
      })
      dialog.querySelector('[data-close]').addEventListener('click', cancel)
      pay.addEventListener('click', async () => {
        if (requesting) return
        requesting = true
        pay.disabled = true
        // 토스 인증창이 브라우저 최상위 레이어를 사용할 수 있도록 닫습니다.
        dialog.close()
        try {
          await widgets.requestPayment({
            orderId: context.orderId,
            orderName: context.orderName,
            successUrl: returnUrl('success', context.id),
            failUrl: returnUrl('fail', context.id),
            windowTarget,
          })
          resolve()
        } catch (error) {
          reject(error)
        }
      })
    })
  } finally {
    dialog.close()
    dialog.remove()
  }
}

// 토스 복귀 정보가 현재 탭에서 발급한 주문과 일치할 때만 서버 승인 API로 보낸다.
export async function confirmBookingPayment(context, query) {
  if (query.orderId !== context.orderId || typeof query.amount !== 'string' || !/^\d+$/.test(query.amount)
      || Number(query.amount) !== context.amount || typeof query.paymentKey !== 'string'
      || !query.paymentKey.trim() || query.paymentKey.length > 200) {
    throw new CheckoutError('paymentInvalidOrder')
  }
  const { data } = await http.post(`/payments/${context.paymentId}/confirm`, {
    paymentKey: query.paymentKey, orderId: context.orderId, amount: context.amount,
  }, { headers: { Authorization: `Bearer ${context.token}` } })
  requireMatchingOrder(context, data)
  return data
}

// 취소 복귀에는 토스 주문번호가 없을 수 있으므로 같은 탭의 결제 기록으로 식별한다.
export function checkoutFailureStatus(context, query) {
  if (query.orderId != null && query.orderId !== context.orderId) return 'paymentInvalidOrder'
  return query.code === 'PAY_PROCESS_CANCELED' ? 'paymentCanceled' : 'paymentAuthenticationFailed'
}

// 실패 복귀에서는 새 주문을 발급하지 않고 서버가 여전히 대기 중이라고 확인한 같은 주문만 연다.
export async function retryBookingCheckout(context, returnUrl) {
  const { data } = await http.get(`/payments/${context.paymentId}`, {
    headers: { Authorization: `Bearer ${context.token}` },
  })
  requireMatchingOrder(context, data)
  if (data.paymentStatus === 'PAID') return data
  if (data.paymentStatus !== 'PENDING') throw new CheckoutError('paymentOrderClosed')
  await openTossCheckout(context, returnUrl)
  return null
}

// 승인 응답과 재시도 전 조회 응답이 원래 주문의 결제인지 대조한다.
function requireMatchingOrder(context, data) {
  if (data?.id !== context.paymentId || data.orderId !== context.orderId || data.amount !== context.amount
      || (context.reservationId != null && data.reservationId !== context.reservationId)) {
    throw new CheckoutError('paymentInvalidOrder')
  }
}
