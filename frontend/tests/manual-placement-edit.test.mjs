import test from 'node:test'
import assert from 'node:assert/strict'
import { draggedVehicleCoordinates } from '../src/views/admin/vehicleDragCoordinates.js'
import { manualPlacementFeedback } from '../src/views/admin/placementFeedback.js'

test('dragging preserves the grabbed offset and fractional coordinates', () => {
  const position = { xMm: 1234.5, zMm: -224.25 }
  const grab = { x: 2, z: 1 }
  assert.deepEqual(draggedVehicleCoordinates(position, grab, grab), position)
  assert.deepEqual(draggedVehicleCoordinates(position, grab, { x: 2.125, z: 0.5 }),
    { xMm: 1359.5, zMm: -724.25 })
})

test('manual path rejection identifies the vehicle without treating other conflicts as path failures', () => {
  const error = { response: { status: 409, data: {
    code: 'PLACEMENT_INVALID', detail: 'Manual placement failed safety validation: BOARDING_PATH_UNVERIFIED:1877',
  } } }
  assert.equal(manualPlacementFeedback(error).vehicleId, '1877')
  assert.match(manualPlacementFeedback(error).message, /승선/)
  assert.equal(manualPlacementFeedback({ response: { status: 409, data: { code: 'STALE_PLACEMENT_REVISION' } } }), null)
  assert.match(manualPlacementFeedback({ response: { status: 409, data: {
    code: 'PLACEMENT_INVALID', detail: 'VEHICLE_CLEARANCE',
  } } }).message, /600mm/)
})

test('edited coordinates survive revision serialization and scene reload', async () => {
  const { placementLayoutCoordinates, placementRevisionRows } = await import('../src/views/admin/placementRevisionCoordinates.js')
  const { resolveScenePosition } = await import('../src/views/admin/sceneDimensions.js')
  const dimensions = { stern40: true, deckLengthMm: 50200, deckWidthMm: 12800,
    layout: { boundary: [[-6400, 0], [6400, 0], [6400, 50200], [-6400, 50200]] } }
  const initial = resolveScenePosition(dimensions, ...placementLayoutCoordinates(dimensions, 6400, 20635))
  const moved = draggedVehicleCoordinates(initial, { x: 1, z: 2 }, { x: 1.125, z: 2.25 })
  const payload = JSON.parse(JSON.stringify({ revision: 1,
    placements: placementRevisionRows([{ id: '1878', ...moved, loadingOrder: 16 }], dimensions, 3) }))
  const row = payload.placements[0]
  assert.equal(row.xMm, 6650)
  assert.equal(row.yMm, 20510)
  const reloaded = resolveScenePosition(dimensions, ...placementLayoutCoordinates(dimensions, row.xMm, row.yMm))
  assert.deepEqual(reloaded, moved)
})
