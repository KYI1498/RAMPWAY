import test from 'node:test'
import assert from 'node:assert/strict'
import vm from 'node:vm'
import { readFileSync } from 'node:fs'

// HTTP를 모의 처리하는 회귀 테스트: 0대/1대 기존 분기와 5대 전체 판정·실패 시 저장 차단을 확인한다.
// 실제 DB 예약 생성이나 토스 결제를 수행하지 않으므로 전체 시연 성공의 근거로 사용하지 않는다.
function load(http) {
  const sandbox = { http }
  const source = readFileSync(new URL('../src/services/booking.js', import.meta.url), 'utf8')
    .replace(/^import .*$/gm, '').replace(/export /g, '')
  vm.runInNewContext(source + '\napi = { checkBookingPlacement, submitBookingReservation };', sandbox)
  return sandbox.api
}
const leg = { voyageId: 1, boardingStopId: 2, alightingStopId: 3 }
const vehicles = ['12루7324', '12서8652', '81고5020', '05더4721', '43거2362']
  .map((plateNumber, driverPassengerIndex) => ({ plateNumber, vehicleModelId: 28, driverPassengerIndex, rate: 0 }))

test('five vehicles use one batch verdict binding every plate and driver', async () => {
  const calls = []
  const api = load({ post: async (...args) => { calls.push(args); return { data: { available: true, previewId: 'batch-5' } } } })
  const result = await api.checkBookingPlacement([leg], vehicles, 5, 'token')
  assert.equal(calls.length, 1)
  assert.equal(calls[0][0], '/reservations/placement-preview/batch')
  assert.equal(calls[0][1].vehicles.length, 5)
  assert.deepEqual(calls[0][1].vehicles.map(v => v.driverPassengerIndex), [0, 1, 2, 3, 4])
  assert.equal(result[0].previewId, 'batch-5')
})

test('missing preview is generated for all vehicles before reservation submission', async () => {
  const calls = []
  const api = load({ post: async (...args) => {
    calls.push(args)
    return { data: calls.length === 1 ? { available: true, previewId: 'batch-5' } : { id: 42, reservationNumber: 'RW-42' } }
  } })
  await api.submitBookingReservation({ leg, vehicles, passengers: Array(5).fill({ name: 'test' }) }, 'token')
  assert.equal(calls[0][0], '/reservations/placement-preview/batch')
  assert.equal(calls[1][0], '/reservations')
  assert.equal(calls[1][1].previewId, 'batch-5')
  assert.equal(calls[1][1].vehicles.length, 5)
})

test('no vehicles still bypass placement', async () => {
  const api = load({ post: async () => assert.fail('passenger-only reservation must bypass placement') })
  assert.equal((await api.checkBookingPlacement([leg], [], 1, 'token')).length, 0)
})

test('single vehicle keeps the existing availability and single-preview APIs', async () => {
  const calls = []
  const api = load({ post: async (...args) => {
    calls.push(args)
    return { data: calls.length === 1
      ? { available: true, previewContext: { allowedSpacePools: ['GENERAL'], inputFingerprint: 'fingerprint' } }
      : { available: true, previewId: 'single-1' } }
  } })
  await api.checkBookingPlacement([leg], [vehicles[0]], 1, 'token')
  assert.equal(calls[0][0], '/reservations/availability')
  assert.equal(calls[1][0], '/reservations/placement-preview')
})

test('rejected batch never creates a reservation', async () => {
  let count = 0
  const api = load({ post: async () => { count++; return { data: { available: false } } } })
  await assert.rejects(api.submitBookingReservation({ leg, vehicles, passengers: Array(5).fill({}) }, 'token'),
    error => error.status === 'placementUnavailable')
  assert.equal(count, 1)
})
