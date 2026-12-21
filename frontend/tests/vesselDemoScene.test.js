import test from 'node:test'
import assert from 'node:assert/strict'
import { createPlacementPlayback } from '../src/views/admin/placementPlayback.js'

const vehicle = (id, type, lengthMm, widthMm, heightMm, xMm, zMm) => ({
  id, type, lengthMm, widthMm, heightMm, loadingOrder: id, unloadingOrder: 3-id,
  placement: { xMm, zMm, rotationDeg: 0 }, status: 'LOADED',
})
const input = () => ({
  dimensions: { deckLengthMm: 50200 }, plan: { id: 9 }, scenePlan: { id: 9 }, selectedPlanId: 9,
  vehicles: [vehicle(1, 'BUS', 12000, 2500, 3300, 1000, 2000), vehicle(2, 'TRUCK', 7000, 2400, 3200, -8000, -2000)],
})
test('다른 차종의 실제 좌표와 제원을 보존하고 운영 상태는 변경하지 않는다', () => {
  const data = input()
  const result = createPlacementPlayback(data)
  assert.deepEqual(result.scene.vehicles.map(v => [v.type, v.lengthMm, v.widthMm, v.placement]), data.vehicles.map(v => [v.type, v.lengthMm, v.widthMm, v.placement]))
  assert.equal(data.vehicles[0].status, 'LOADED')
  assert.equal(result.scene.vehicles[0].status, 'CHECKED_IN')
})
test('배치안 또는 차량 정보가 없으면 임의 데이터로 대체하지 않는다', () => {
  assert.ok(createPlacementPlayback({ ...input(), plan: null }).error)
  const data = input()
  data.vehicles[0].widthMm = null
  assert.ok(createPlacementPlayback(data).error)
  data.vehicles[0].widthMm = 2500
  data.vehicles[0].loadingOrder = null
  assert.ok(createPlacementPlayback(data).error)
})
