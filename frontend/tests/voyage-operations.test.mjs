import test from 'node:test'
import assert from 'node:assert/strict'
import { placementWorkflowGuide, placementWorkflowSteps, vehicleActions, voyageActions } from '../src/views/admin/voyageOperationActions.js'

const stops = [{ id: 6218, stopOrder: 1 }, { id: 6219, stopOrder: 2 }, { id: 6220, stopOrder: 3 }]
const vehicles = [
  { id: 11801, status: 'LOADED', boardingStopOrder: 1, alightingStopOrder: 3 },
  { id: 11802, status: 'LOADED', boardingStopOrder: 1, alightingStopOrder: 2, liveUnloadingOrder: 1 },
  { id: 11803, status: 'CHECKED_IN', boardingStopOrder: 2, alightingStopOrder: 3, actualWeightKg: 1900 },
]
const approved = { status: 'APPROVED', voyageStopId: 6219, placements: [{ reservationVehicleId: 11803 }] }
const jauol = { status: 'BOARDING', currentStop: { id: 6219, status: 'BOARDING', boardingAllowed: true }, nextStop: { id: 6220 } }

test('승인 전에는 선적 완료를 허용하지 않고 하선 대상만 구분한다', () => {
  assert.deepEqual(vehicleActions(jauol, 6219, stops, vehicles, { status: 'DRAFT' }), [
    { id: 11802, action: 'unload', unloadingOrder: 1, enabled: true },
    { id: 11803, action: 'load', enabled: false },
  ])
})
test('잔류 LOADED는 재선적 대상이 아니고 승인된 신규 차량만 선적 가능하다', () => {
  assert.deepEqual(vehicleActions(jauol, 6219, stops, vehicles, approved), [
    { id: 11802, action: 'unload', unloadingOrder: 1, enabled: true },
    { id: 11803, action: 'load', enabled: true },
  ])
})
test('실측 중량 누락과 임시 출차는 선적을 차단한다', () => {
  for (const change of [{ actualWeightKg: null }, { yardState: 'TEMP_EXIT' }]) {
    const rows = vehicleActions(jauol, 6219, stops, [{ ...vehicles[2], ...change }], approved)
    assert.equal(rows[0].enabled, false)
  }
})
test('선택 기항지와 실제 기항지가 다르면 차량 처리를 표시하지 않는다', () => {
  assert.deepEqual(vehicleActions(jauol, 6218, stops, vehicles, approved), [])
})
test('운항 상태에 따라 시작·도착·개방·출항을 구분한다', () => {
  assert.equal(voyageActions({ status: 'SCHEDULED', nextStop: { id: 6218 } }, 6218)[0].action, 'START')
  assert.equal(voyageActions({ status: 'SAILING', nextStop: { id: 6219 } }, 6218)[0].action, 'ARRIVE')
  assert.equal(voyageActions({ currentStop: { id: 6219, status: 'ARRIVED', boardingAllowed: true }, nextStop: { id: 6220 } }, 6219)[0].action, 'OPEN_BOARDING')
  assert.equal(voyageActions(jauol, 6219)[0].action, 'DEPART')
  assert.deepEqual(voyageActions(jauol, 6218), [])
})
test('마지막 기항지는 하선 후 종료할 수 있다', () => {
  assert.equal(voyageActions({ currentStop: { id: 6220, status: 'ARRIVED' }, nextStop: null }, 6220)[0].action, 'FINISH')
})
test('승인 직후 다음 기항지 선택 시 현재 항차 진행을 먼저 안내한다', () => {
  const named = [{ id: 6218, portName: '인천' }, { id: 6219, portName: '자월' }]
  const scheduled = { status: 'SCHEDULED', nextStop: { id: 6218 } }
  assert.equal(placementWorkflowSteps.length, 8)
  assert.deepEqual(placementWorkflowGuide(scheduled, 6219, named, { status: 'DRAFT' }, []), {
    index: null, current: '운항 시작 전', nextAction: '인천 선택 후 배치 상태 확인',
  })
  assert.equal(placementWorkflowGuide(scheduled, 6218, named, { status: 'APPROVED' }, []).index, 2)
})
test('출항 이후 도착·하선·다음 배치 단계를 구분한다', () => {
  const sailing = { status: 'SAILING', nextStop: { id: 6219 } }
  assert.equal(placementWorkflowGuide(sailing, 6218, stops, null, []).index, 5)
  const arrived = { status: 'BOARDING', currentStop: { id: 6219, status: 'ARRIVED', boardingAllowed: true } }
  assert.equal(placementWorkflowGuide(arrived, 6219, stops, null, [{ action: 'unload' }]).index, 6)
  assert.equal(placementWorkflowGuide(arrived, 6219, stops, null, []).index, 7)
  assert.equal(placementWorkflowGuide(jauol, 6219, stops, approved, [{ action: 'load' }]).index, 3)
})
test('이전 기항지 미승선 상태에서는 다음 배치 확정을 안내하지 않는다', () => {
  const guide = placementWorkflowGuide(jauol, 6219, stops, { status: 'DRAFT' }, [],
    [{ id: 11801, status: 'CHECKED_IN', boardingStopOrder: 1 }])
  assert.equal(guide.index, null)
  assert.match(guide.nextAction, /이전 기항지/)
})
