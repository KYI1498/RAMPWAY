import test from 'node:test'
import assert from 'node:assert/strict'
import { hasStoredPlacementCoordinates } from '../src/views/admin/placementReadiness.js'

// 좌표가 없는 초안과 아직 조회되지 않은 초안은 확정하지 않는다.
test('empty or incomplete plans cannot be approved', () => {
  assert.equal(hasStoredPlacementCoordinates(null), false)
  assert.equal(hasStoredPlacementCoordinates({ placements: [] }), false)
  assert.equal(hasStoredPlacementCoordinates({ placements: [null, { vesselDeckId: 1, xMm: null, yMm: 0 }] }), false)
  assert.equal(hasStoredPlacementCoordinates({ placements: [{ vesselDeckId: 1, xMm: 'invalid', yMm: 0 }] }), false)
})

// 원점 좌표 0도 유효한 좌표로 취급한다.
test('stored deck coordinates permit server validation', () => {
  assert.equal(hasStoredPlacementCoordinates({ placements: [{ vesselDeckId: 1, xMm: 0, yMm: 0 }] }), true)
  assert.equal(hasStoredPlacementCoordinates({ placements: [{ deckId: 2, xMm: 10, yMm: 20 }] }), true)
})
