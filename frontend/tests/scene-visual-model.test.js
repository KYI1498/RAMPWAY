import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveSceneVisualModel } from '../src/views/admin/sceneVisualModel.js'
import { createVehicleModel, disposeVehicleModel } from '../src/views/admin/vehicleFactory.js'

test('DB visual key takes precedence over IDs and whitelist display', () => {
  const resolved = resolveSceneVisualModel(' tractor ')
  assert.deepEqual(resolved, { modelKey: 'tractor', issue: null })
  const model = createVehicleModel({ ...resolved, visualModelKey: 'tractor', modelKey: 'sedan', vehicleModelId: 999,
    vehicleType: 'TRUCK', displayWhitelistEligible: true,
    lengthMm: 4855, widthMm: 2310, heightMm: 2915 })
  assert.equal(model.name, 'tractor')
  disposeVehicleModel(model)
})

test('missing and unknown keys fall back with diagnostics', () => {
  assert.equal(resolveSceneVisualModel(null).modelKey, 'generic_equipment')
  assert.ok(resolveSceneVisualModel(null).issue)
  assert.ok(resolveSceneVisualModel('unregistered').issue)
})
