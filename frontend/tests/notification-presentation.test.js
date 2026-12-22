import test from 'node:test'
import assert from 'node:assert/strict'
import { presentBoardingAlerts, presentPendingRefunds } from '../src/views/admin/notificationPresentation.js'

test('현장 알림은 번호판 진입과 재안내 종료를 구분하고 해당 기항지로 이동한다', () => {
  const results = presentBoardingAlerts([
    { stopId: 1, current: { vehicleId: 7, plateNumber: '81고5020', loadingOrder: 1, phase: 'ENTERED', calledAt: '2026-12-22T00:00:00Z' } },
    { stopId: 2, current: { vehicleId: 8, plateNumber: '12가3456', loadingOrder: 2, phase: 'NO_SHOW_ALERTED' } },
    { stopId: 3, current: null },
    { stopId: 4, current: { plateNumber: '12가3456', phase: 'CALLED' } },
  ])
  assert.equal(results.length, 2)
  assert.match(results[0].title, /번호판 인식/)
  assert.match(results[1].title, /재안내 종료/)
  assert.deepEqual(results[0].to.query, { section: 'boarding', stopId: '1' })
})

test('환불 알림은 백엔드의 REQUESTED 상태만 표시한다', () => {
  const results = presentPendingRefunds([
    { id: 1, paymentId: 22, refundStatus: 'REQUESTED', requestedAt: '2026-12-22T00:00:00Z' },
    { id: 2, paymentId: 23, refundStatus: 'COMPLETED' },
  ])
  assert.equal(results.length, 1)
  assert.equal(results[0].title, '환불 처리 대기')
  assert.equal(results[0].detail, '결제 22')
})
