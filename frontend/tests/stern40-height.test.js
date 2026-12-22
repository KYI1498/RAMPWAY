import test from 'node:test'
import assert from 'node:assert/strict'
import { validateDeckHeightPlacement } from '../src/views/admin/vesselDeckModels.js'

const dimensions = {
  stern40: true, deckLengthMm: 50200, deckWidthMm: 12800, deckHeightMm: 4500,
  boundary: [[-25.1, -6.4], [25.1, -6.4], [25.1, 6.4], [-25.1, 6.4]],
  layout: {
    boundary: [[-6400, 0], [6400, 0], [6400, 50200], [-6400, 50200]],
    height_zones: [{ id: 'STERN_RESTRICTED', z_min_mm: 32400, z_max_mm: 49600, max_height_mm: 3000 }],
  },
}
const vehicle = { xMm: -6300, zMm: 0, lengthMm: 2000, widthMm: 1000, heightMm: 3001 }
test('높은 차량은 전체 외곽이 Z=32400 경계에 접할 수 있지만 침범할 수 없다', () => {
  assert.equal(validateDeckHeightPlacement(vehicle, dimensions).valid, true)
  assert.equal(validateDeckHeightPlacement({ ...vehicle, xMm: -6301 }, dimensions).valid, false)
  assert.equal(validateDeckHeightPlacement({ ...vehicle, xMm: -9000, heightMm: 3000 }, dimensions).valid, true)
})
test('개방 구역에서도 갑판 최대 높이 4500mm를 초과할 수 없다', () => {
  assert.equal(validateDeckHeightPlacement({ ...vehicle, xMm: 0, heightMm: 4500 }, dimensions).valid, true)
  assert.equal(validateDeckHeightPlacement({ ...vehicle, xMm: 0, heightMm: 4501 }, dimensions).valid, false)
})
