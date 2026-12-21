import test from 'node:test'
import assert from 'node:assert/strict'
import { calculateDeckMoments } from '../src/views/admin/deckMoments.js'
import {
  createVehicleWeightSurface, updateVehicleWeightSurfacePosition, updateVehicleWeightSurface,
  disposeVehicleWeightSurface,
} from '../src/views/admin/vesselDeckModels.js'

test('solid vehicle footprint preserves dimensions, rotation and measured weight', () => {
  const car = { id: 1, xMm: 1000, zMm: 2000, lengthMm: 4000, widthMm: 2000, rotationDeg: 90, actualWeightKg: 6000 }
  const surface = createVehicleWeightSurface(car)
  assert.ok(surface)
  assert.equal(surface.userData.areaM2, 8)
  assert.equal(surface.userData.color, '#60A5FA')
  assert.ok(Math.abs(surface.rotation.y - Math.PI / 2) < 1e-8)
  updateVehicleWeightSurfacePosition(surface, { ...car, xMm: 3000 })
  assert.equal(surface.position.x, 3)
  updateVehicleWeightSurface(surface, 12000)
  assert.equal(surface.userData.color, '#2563EB')
  disposeVehicleWeightSurface(surface)
})

test('moments remain available without a visible table', () => {
  const dims = { stern40: true, deckLengthMm: 50200, deckWidthMm: 12800 }
  const car = { xMm: -3000, zMm: 1000, actualWeightKg: 2200 }
  assert.deepEqual(calculateDeckMoments([car], dims), { transverse: 2200, longitudinal: 0 })
  assert.deepEqual(calculateDeckMoments([{ ...car, xMm: -2000, zMm: 2000 }], dims),
    { transverse: 4400, longitudinal: -2200 })
  assert.equal(calculateDeckMoments([{ ...car, actualWeightKg: null }], dims), null)
})
