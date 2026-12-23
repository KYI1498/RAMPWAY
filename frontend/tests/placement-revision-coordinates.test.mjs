import test from 'node:test'
import assert from 'node:assert/strict'
import {
  mergePlacementRevisionRows,
  placementLayoutCoordinates,
  placementRevisionRows,
} from '../src/views/admin/placementRevisionCoordinates.js'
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
    const position = resolveScenePosition(dimensions, ...placementLayoutCoordinates(dimensions, 6400, 46400))
    assert.deepEqual(position, { xMm: -21300, zMm: 0 })
    const [row] = placementRevisionRows([{ id: '42', ...position }], dimensions, 3)
    assert.equal(row.xMm, 6400)
    assert.equal(row.yMm, 46400)
  }
})

test('V7.4 차량 횡좌표와 갑판 중심 좌표가 일치한다', () => {
  const dimensions = {
    stern40: true, deckLengthMm: 50200, deckWidthMm: 12800,
    layout: { boundary: [[-6400, 0], [6400, 0], [6400, 50200], [-6400, 50200]] },
  }
  for (const x of [1000.5, 6400, 11800.25]) {
    const position = resolveScenePosition(dimensions, ...placementLayoutCoordinates(dimensions, x, 20000))
    assert.equal(position.zMm, x - 6400)
    const [row] = placementRevisionRows([{ id: '42', ...position }], dimensions, 3)
    assert.equal(row.xMm, x)
    assert.equal(row.yMm, 20000)
  }
})

test('editing one deck keeps every other deck placement in the revision payload', () => {
  const dimensions = { stern40: false, deckLengthMm: 50000, deckWidthMm: 12800 }
  const originalRows = [
    { reservationVehicleId: 41, vesselDeckId: 3, xMm: 1200, yMm: 2400, rotationDeg: 0,
      isFixed: false, loadingOrder: 1, unloadingOrder: 1 },
    { reservationVehicleId: 42, vesselDeckId: 4, xMm: 5300, yMm: 6400, rotationDeg: 0,
      isFixed: true, loadingOrder: 2, unloadingOrder: 2 },
  ]
  const edited = resolveScenePosition(dimensions, 1400, 2600)
  const rows = mergePlacementRevisionRows([
    { id: '41', ...edited, loadingOrder: 1, unloadingOrder: 1 },
  ], dimensions, 3, originalRows)

  assert.deepEqual(rows, [
    { reservationVehicleId: 41, deckId: 3, xMm: 1400, yMm: 2600, rotationDeg: 0,
      isFixed: false, loadingOrder: 1, unloadingOrder: 1 },
    { reservationVehicleId: 42, deckId: 4, xMm: 5300, yMm: 6400, rotationDeg: 0,
      isFixed: true, loadingOrder: 2, unloadingOrder: 2 },
  ])
})
