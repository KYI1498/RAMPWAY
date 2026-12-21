import test from 'node:test'
import assert from 'node:assert/strict'
import { isOperationalRampOpen } from '../src/views/admin/operationalRamp.js'
import { resolvePlacementPosition } from '../src/views/admin/vesselDeckModels.js'

test('도착부터 하선 및 승선 중 현재 기항지 램프를 연다', () => {
  for (const status of ['ARRIVED', 'BOARDING']) {
    assert.equal(isOperationalRampOpen({ status: 'IN_PORT', currentStop: { id: 12, status } }, '12'), true)
  }
})
test('출항·종료·다른 기항지 및 상태 미확인 시 닫는다', () => {
  for (const status of ['SAILING', 'COMPLETED', 'CANCELLED']) {
    assert.equal(isOperationalRampOpen({ status, currentStop: { id: 12, status: 'BOARDING' } }, 12), false)
  }
  assert.equal(isOperationalRampOpen({ currentStop: { id: 12, status: 'ARRIVED' } }, 13), false)
  assert.equal(isOperationalRampOpen(null, 12), false)
  assert.equal(isOperationalRampOpen({ currentStop: { id: 12, status: 'DEPARTED' } }, 12), false)
})
test('조회 중 null 좌표 객체는 오류 없이 제외한다', () => {
  assert.equal(resolvePlacementPosition(null), null)
  assert.equal(resolvePlacementPosition(undefined), null)
  assert.equal(resolvePlacementPosition({ xMm: null, zMm: 0 }), null)
  assert.ok(resolvePlacementPosition({ xMm: 1000, zMm: 2000 }))
})
