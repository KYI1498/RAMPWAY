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
