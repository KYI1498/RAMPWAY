// 1. 서버 요청 및 응답 · bookingPayment
// 흐름: 서버 주문 생성 → PC 결제 오버레이 또는 모바일 이동 → 서버 승인.
// 회원 세션 갱신은 refreshCheckoutToken에서 처리하며 비회원 MANAGE 토큰과 혼용하지 않는다.
// 토스 인증 성공과 결제 승인은 다르다. 최종 PAID 판단·금액 검증은 기존 백엔드가 담당한다.
import { http } from './http'

const clientKey = import.meta.env.VITE_TOSS_PAYMENTS_CLIENT_KEY
const storageKey = 'rampway-booking-checkout'
let sdkPromise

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

// 3. 예약 변경 추가금은 원래 예약과 금액이 일치하는지 확인한다.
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
export function saveCheckout(reservation, order, token, authMode = 'member') {
  // 신규 예약·내역에서 결제 재개·예약 변경 추가 결제의 공통 저장소다.
  // 비회원 호출자는 반드시 authMode='guest'를 전달해야 로그인 토큰 갱신을 시도하지 않는다.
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
    // 복귀 후 사용할 인증을 구분한다. member는 최신 로그인 토큰, guest는 예약 MANAGE 토큰이다.
    authMode,
    expiresAt: Date.now() + 30 * 60 * 1000,
  }
  sessionStorage.setItem(storageKey, JSON.stringify(context))
  return context
}

// 토스에서 돌아오면 앱 초기화의 restoreSession이 회원 세션을 회전시켜 저장된 이전 토큰이 무효가 된다.
// 회원은 갱신된 토큰을 승인·재시도에 사용한다. 비회원은 해당 예약의 MANAGE 토큰을 그대로 유지한다.
export async function refreshCheckoutToken(context, auth) {
  if (context.authMode === 'guest') return
  context.token = await auth.ensureMemberAccessToken()
  // 승인 재시도에도 갱신된 토큰을 사용한다. 다른 결제 컨텍스트를 덮어쓰지는 않는다.
  if (readCheckout(context.id)) sessionStorage.setItem(storageKey, JSON.stringify(context))
}

// 4. 같은 탭에 저장한 결제 정보가 만료되었는지 확인한다.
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
// 5. 토스 SDK 로딩 요청을 공유해 스크립트를 중복 삽입하지 않는다.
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

// 점포의 공개 키와 서버가 발급한 주문 정보만 사용해 카드 결제창을 연다.
// 6. 저장된 주문 정보로 토스 인증 화면을 연다.
export async function openTossCheckout(context, returnUrl) {
  requireCheckoutConfig()
  if ((context.reservationExpiresAt || context.purpose !== 'ADDITIONAL')
      && !(Date.parse(context.reservationExpiresAt) > Date.now())) throw new CheckoutError('paymentExpired')
  const TossPayments = await loadTossPayments()
  // PC는 토스 결제 오버레이를 사용한다. 모바일과 이미 열린 프레임에서는 현재 화면으로 이동한다.
  const windowTarget = window.top === window && window.matchMedia('(min-width: 768px)').matches ? 'iframe' : 'self'
  if (windowTarget === 'iframe') listenForCheckoutResult(context.id, returnUrl)
  if (/^(test|live)_gck_/.test(clientKey)) {
    const widgets = TossPayments(clientKey).widgets({ customerKey: context.id })
    await widgets.setAmount({ currency: 'KRW', value: context.amount })
    await openWidgetCheckout(widgets, context, returnUrl, windowTarget)
    return
  }
  const payment = TossPayments(clientKey).payment({ customerKey: context.id })
  await payment.requestPayment({
    method: 'CARD',
    amount: { currency: 'KRW', value: context.amount },
    orderId: context.orderId,
    orderName: context.orderName,
    successUrl: returnUrl('success', context.id),
    failUrl: returnUrl('fail', context.id),
    windowTarget,
  })
}

let checkoutListener
function listenForCheckoutResult(id, returnUrl) {
  if (checkoutListener) window.removeEventListener('message', checkoutListener)
  checkoutListener = event => {
    if (event.origin !== window.location.origin || event.data?.type !== 'rampway-checkout-complete'
        || event.data.checkoutId !== id || !readCheckout(id)?.receipt) return
    window.removeEventListener('message', checkoutListener)
    checkoutListener = null
    window.location.assign(returnUrl('success', id))
  }
  window.addEventListener('message', checkoutListener)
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
// 7. 복귀한 주문 정보를 대조하고 백엔드에 최종 승인을 요청한다.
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
