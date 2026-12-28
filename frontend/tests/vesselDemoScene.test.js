import test from 'node:test'
import assert from 'node:assert/strict'
import { createPlacementPlayback } from '../src/views/admin/placementPlayback.js'
import { adaptPlacementCandidate } from '../src/views/admin/placementPreviewAdapter.js'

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

test('시연용 소형·중형 DB 모델은 ID가 달라도 실제 배치 결과에 표시한다', () => {
  const input = {
    vessel: { id: 1, lengthMm: 56470, widthMm: 13500 },
    decks: [{ id: 1, vesselId: 1, lengthMm: 50200, widthMm: 12800, heightMm: 4500,
      layoutData: { v74: { coordinateContract: 'X_FROM_PORT_6400_Y_FROM_BOW' } } }],
    vehicles: [{ id: 88, vehicleModelId: 1001, plateNumber: '98시2901', vehicleType: 'PASSENGER_CAR' }],
  }
  const models = [{ id: 1001, manufacturer: 'RAMPWAY DEMO', modelName: '시연 소형 승용차',
    vehicleType: 'PASSENGER_CAR', visualModelKey: 'compact_car', lengthMm: 3595, widthMm: 1595, heightMm: 1460 }]
  const candidate = { placements: [{ reservationVehicleId: 88, vesselDeckId: 1,
    xMm: 3000, yMm: 10000, rotationDeg: 0, loadingOrder: 1,
    lengthMm: 3595, widthMm: 1595, heightMm: 1460, weightKg: 1300 }] }

  const result = adaptPlacementCandidate(candidate, input, models, 1)
  assert.equal(result.placements.length, 1)
  assert.equal(result.placements[0].modelKey, 'compact_car')
  assert.deepEqual(result.excluded, [])
})

test('차종과 제원이 일치하지 않는 신규 DB 모델은 추정해 렌더링하지 않는다', () => {
  const input = {
    vessel: { id: 1, lengthMm: 56470, widthMm: 13500 },
    decks: [{ id: 1, vesselId: 1, lengthMm: 50200, widthMm: 12800, heightMm: 4500,
      layoutData: { v74: { coordinateContract: 'X_FROM_PORT_6400_Y_FROM_BOW' } } }],
    vehicles: [{ id: 88, vehicleModelId: 1001, plateNumber: '98시2901', vehicleType: 'PASSENGER_CAR' }],
  }
  const models = [{ id: 1001, manufacturer: 'RAMPWAY DEMO', modelName: '기타 차량',
    vehicleType: 'PASSENGER_CAR', lengthMm: 4000, widthMm: 1700, heightMm: 1500 }]
  const candidate = { placements: [{ reservationVehicleId: 88, vesselDeckId: 1,
    xMm: 3000, yMm: 10000, rotationDeg: 0, loadingOrder: 1,
    lengthMm: 4000, widthMm: 1700, heightMm: 1500, weightKg: 1300 }] }

  const result = adaptPlacementCandidate(candidate, input, models, 1)
  assert.equal(result.placements.length, 1)
  assert.equal(result.placements[0].modelKey, 'generic_equipment')
})
