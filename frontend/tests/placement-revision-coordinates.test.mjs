import test from 'node:test'
import assert from 'node:assert/strict'
import { placementRevisionRows } from '../src/views/admin/placementRevisionCoordinates.js'
import { resolveScenePosition } from '../src/views/admin/vesselDeckModels.js'

for (const stern40 of [true, false]) {
  test(`deck coordinate round trip preserves fractional mm (stern40=${stern40})`, () => {
    const dimensions = { stern40, deckLengthMm: 50200, deckWidthMm: 12800 }
    const position = resolveScenePosition(dimensions, 3310.125, 9167.25)
    const [row] = placementRevisionRows([{ id: '42', ...position, loadingOrder: 2 }], dimensions, 3)
    assert.equal(row.xMm, 3310.125)
    assert.equal(row.yMm, 9167.25)
    assert.equal(row.loadingOrder, 2)
    assert.equal(row.deckId, 3)
  })
}

test('centered and edge-origin STERN_40 layouts share the same scene center', () => {
  for (const offset of [0, -6400]) {
    const dimensions = {
      stern40: true, deckLengthMm: 50200, deckWidthMm: 12800,
      layout: { boundary: [[offset, 0], [offset + 12800, 0], [offset + 12800, 50200], [offset, 50200]] },
    }
    const position = resolveScenePosition(dimensions, offset + 6400, 46400)
    assert.deepEqual(position, { xMm: -21300, zMm: 0 })
    const [row] = placementRevisionRows([{ id: '42', ...position }], dimensions, 3)
    assert.equal(row.xMm, offset + 6400)
    assert.equal(row.yMm, 46400)
  }
})
