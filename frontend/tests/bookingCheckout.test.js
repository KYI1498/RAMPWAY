import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import { webcrypto } from 'node:crypto'

// 토스·서버를 모의 처리하여 토큰 회전, 비회원 토큰 유지, 승인 응답별 화면 전환을 검증한다.
// 실제 토스 결제나 이메일 인증 전체 시연을 대신하는 테스트는 아니다.
const source = readFileSync(new URL('../src/services/bookingPayment.js', import.meta.url), 'utf8')
const view = readFileSync(new URL('../src/views/public/BookingPaymentResultView.vue', import.meta.url), 'utf8')
const returnUrl = (outcome, id) => `https://rampway.test/booking/payment/${outcome}?checkout=${id}`

function load(http, options = {}) {
  const storage = new Map()
  let paymentRequest
  const sandbox = {
    http, URL, Date, crypto: webcrypto,
    window: { TossPayments: options.sdk ?? (() => ({ payment: () => ({ requestPayment: async input => { paymentRequest = input } }) })) },
    document: options.document,
    sessionStorage: { getItem: key => storage.get(key) ?? null, setItem: (key, value) => storage.set(key, value), removeItem: key => storage.delete(key) },
  }
  vm.runInNewContext(source.replace(/import \{ http \} from '.\/http'/, '')
    .replace('import.meta.env.VITE_TOSS_PAYMENTS_CLIENT_KEY', JSON.stringify(options.clientKey ?? 'test_ck_example'))
    .replace(/export /g, '') + '\napi = { saveCheckout, readCheckout, openTossCheckout, refreshCheckoutToken, confirmBookingPayment, retryBookingCheckout, startAdditionalPayment, clearCheckout, saveCheckoutReceipt };', sandbox)
  return { ...sandbox.api, getRequest: () => paymentRequest }
}

for (const mode of ['member', 'guest']) {
  for (const outcome of ['PAID', 'PENDING', 'ERROR', 'CANCELED']) {
    test(`${mode}: ${outcome} after vehicle-free checkout`, async () => {
      const calls = []
      const order = { id: 11, reservationId: 42, orderId: 'order-42', orderName: '여객 승선권', amount: 10000 }
      const api = load({ post: async (...args) => {
        calls.push(args)
        if (outcome === 'ERROR') throw new Error('provider unavailable')
        return { data: { ...order, paymentStatus: outcome } }
      } })
      const context = api.saveCheckout({ id: 42, reservationNumber: 'RW-demo', expiresAt: new Date(Date.now() + 600000).toISOString() }, order, 'old-token', mode)
      await api.openTossCheckout(context, returnUrl)
      assert.equal(api.getRequest().windowTarget, 'self')
      assert.equal(api.getRequest().successUrl, returnUrl('success', context.id))
      let mounted
      let receiptCount = 0
      const sandbox = {
        ...api, ref: value => ({ value }), onMounted: callback => { mounted = callback },
        useRoute: () => ({ params: { outcome: outcome === 'CANCELED' ? 'fail' : 'success' }, query: {
          checkout: context.id, paymentKey: 'test-key', orderId: order.orderId, amount: '10000', code: 'PAY_PROCESS_CANCELED',
        } }),
        useRouter: () => ({ replace: async () => {} }), useI18n: () => ({ t: key => key, locale: 'ko' }),
        useButtonText: () => () => '', useAuthStore: () => ({ ensureMemberAccessToken: async () => {
          assert.equal(mode, 'member', 'guest must retain its MANAGE token')
          return 'rotated-member-token'
        } }),
        saveCheckoutReceipt: () => { receiptCount++ }, CheckoutError: class extends Error {},
        checkoutFailureStatus: () => 'paymentCanceled',
      }
      vm.runInNewContext(view.match(/<script setup>([\s\S]*?)<\/script>/)[1]
        .replace(/import[\s\S]*?from '[^']+'\r?\n/g, '') + '\ngetStatus = () => status.value;', sandbox)
      mounted()
      await new Promise(resolve => setImmediate(resolve))
      assert.equal(sandbox.getStatus(), outcome === 'PAID' ? 'paymentCompleted' : outcome === 'CANCELED' ? 'paymentCanceled' : 'paymentResultUncertain')
      assert.equal(receiptCount, outcome === 'PAID' ? 1 : 0)
      assert.equal(calls.length, outcome === 'CANCELED' ? 0 : 1)
      if (calls.length) {
        assert.equal(calls[0][0], '/payments/11/confirm')
        assert.equal(calls[0][2].headers.Authorization, `Bearer ${mode === 'member' ? 'rotated-member-token' : 'old-token'}`)
      }
    })
  }
}

test('return amount mismatch is rejected before approval', async () => {
  let called = false
  const api = load({ post: async () => { called = true } })
  await assert.rejects(api.confirmBookingPayment({ orderId: 'order-42', amount: 10000 }, {
    orderId: 'order-42', amount: '1', paymentKey: 'test-key',
  }), error => error.status === 'paymentInvalidOrder')
  assert.equal(called, false)
})

test('widget keys render payment methods and return to the existing approval screen', async () => {
  let request
  const calls = []
  const button = { addEventListener: (_, callback) => queueMicrotask(callback) }
  const api = load({}, {
    clientKey: 'test_gck_example',
    sdk: () => ({ widgets: () => ({
      setAmount: async amount => calls.push(amount.value),
      renderPaymentMethods: async () => calls.push('methods'),
      renderAgreement: async () => calls.push('agreement'),
      requestPayment: async input => { request = input },
    }) }),
    document: {
      body: { append: () => {} },
      createElement: () => ({
        setAttribute: () => {}, showModal: () => {}, close: () => {}, remove: () => {}, addEventListener: () => {},
        querySelector: selector => selector === '[data-pay]' ? button : { addEventListener: () => {} },
      }),
    },
  })
  await api.openTossCheckout({ id: 'checkout', orderId: 'order-42', orderName: '승선권', amount: 10000,
    reservationExpiresAt: new Date(Date.now() + 600000).toISOString() }, returnUrl)
  assert.deepEqual(calls, [10000, 'methods', 'agreement'])
  assert.equal(request.windowTarget, 'self')
  assert.equal(request.successUrl, returnUrl('success', 'checkout'))
})

// 취소·실패 후 재개는 새 주문을 만들거나 종료된 주문을 다시 결제하지 않아야 한다.
for (const mode of ['member', 'guest']) {
  for (const status of ['PENDING', 'PAID', 'CANCELED', 'FAILED']) {
    test(`${mode}: retry ${status} order preserves identity and never creates another order`, async () => {
      const order = { id: 11, reservationId: 42, orderId: 'order-42', orderName: '승선권', amount: 10000, paymentStatus: status }
      const calls = []
      const api = load({
        get: async (...args) => { calls.push(args); return { data: order } },
        post: async () => { assert.fail('retry must not create a new payment') },
      })
      const context = api.saveCheckout({ id: 42, expiresAt: new Date(Date.now() + 600000).toISOString() }, order, 'guest-manage-token', mode)
      await api.refreshCheckoutToken(context, { ensureMemberAccessToken: async () => {
        assert.equal(mode, 'member')
        return 'current-member-token'
      } })
      if (status === 'CANCELED' || status === 'FAILED') {
        await assert.rejects(api.retryBookingCheckout(context, returnUrl), error => error.status === 'paymentOrderClosed')
      } else {
        const result = await api.retryBookingCheckout(context, returnUrl)
        assert.equal(result?.paymentStatus ?? null, status === 'PAID' ? 'PAID' : null)
      }
      assert.equal(calls.length, 1)
      assert.equal(calls[0][0], '/payments/11')
      assert.equal(calls[0][1].headers.Authorization, `Bearer ${mode === 'member' ? 'current-member-token' : 'guest-manage-token'}`)
      assert.equal(Boolean(api.getRequest()), status === 'PENDING')
    })
  }
}

test('expired reservation cannot reopen checkout', async () => {
  const api = load({})
  await assert.rejects(api.openTossCheckout({ reservationExpiresAt: new Date(Date.now() - 1000).toISOString() }, returnUrl),
    error => error.status === 'paymentExpired')
  assert.equal(api.getRequest(), undefined)
})

test('retry rejects another reservation payment before opening checkout', async () => {
  const api = load({ get: async () => ({ data: { id: 11, orderId: 'order-42', reservationId: 99, amount: 10000, paymentStatus: 'PENDING' } }) })
  await assert.rejects(api.retryBookingCheckout({ paymentId: 11, orderId: 'order-42', reservationId: 42, amount: 10000 }, returnUrl),
    error => error.status === 'paymentInvalidOrder')
  assert.equal(api.getRequest(), undefined)
})

test('additional payment uses the change amount and keeps guest identity across return', async () => {
  const calls = []
  const api = load({ post: async (...args) => {
    calls.push(args)
    return { data: { id: 12, reservationId: 42, orderId: 'additional-42', orderName: '추가 여객', purpose: 'ADDITIONAL', paymentStatus: 'PENDING', amount: 3000 } }
  } })
  const order = await api.startAdditionalPayment({ reservationId: 42, changeId: 7, additionalAmount: 3000 }, 'manage-token')
  assert.equal(calls[0][0], '/reservations/42/additional-payments')
  assert.equal(calls[0][1].changeId, 7)
  const context = api.saveCheckout({ id: 42, totalAmount: 10000 }, order, 'manage-token', 'guest')
  await api.refreshCheckoutToken(context, { ensureMemberAccessToken: async () => assert.fail('guest must not use member credentials') })
  await api.openTossCheckout(context, returnUrl)
  assert.equal(api.getRequest().amount.value, 3000)
  assert.equal(api.getRequest().orderId, 'additional-42')
})

test('receipt reload does not retain approval token and clearing another checkout leaves it intact', () => {
  const api = load({})
  const context = api.saveCheckout({ id: 42, reservationNumber: 'RW-42' }, { id: 11, orderId: 'order-42', amount: 10000 }, 'private-token')
  api.clearCheckout('another-checkout')
  assert.equal(api.readCheckout(context.id).token, 'private-token')
  api.saveCheckoutReceipt(context, { amount: 10000 })
  assert.equal(api.readCheckout(context.id).receipt.amount, 10000)
  assert.equal(api.readCheckout(context.id).token, undefined)
})
