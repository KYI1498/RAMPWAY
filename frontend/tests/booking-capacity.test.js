import test from 'node:test'
import assert from 'node:assert/strict'
import { bookingCapacityState } from '../src/views/public/bookingPresentation.js'

const capacity = {
  available: true,
  remainingPassengers: 3,
  remainingVehicles: 1,
}

test('남은 여객과 차량 수가 충분하면 예약 가능하다', () => {
  assert.equal(bookingCapacityState(capacity, 3, 1).state, 'available')
})

test('여객 또는 차량 수용량이 부족하면 예약할 수 없다', () => {
  assert.equal(bookingCapacityState(capacity, 4, 1).state, 'unavailable')
  assert.equal(bookingCapacityState(capacity, 3, 2).state, 'unavailable')
})

test('서버가 거절한 경우 사유를 유지한다', () => {
  const result = bookingCapacityState({ ...capacity, available: false, failureReason: 'BOARDING_CLOSED' }, 1, 0)
  assert.equal(result.state, 'unavailable')
  assert.equal(result.reason, 'BOARDING_CLOSED')
})
