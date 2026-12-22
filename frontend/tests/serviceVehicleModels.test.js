import test from 'node:test'
import assert from 'node:assert/strict'
import { Box3, Vector3 } from 'three'
import { createVehicleModel, disposeVehicleModel, updateVehicleWeight } from '../src/views/admin/vehicleFactory.js'
import { resolveVehicleModel } from '../src/views/admin/vehicleModelDefinitions.js'

for (const key of ['ambulance', 'police_car', 'postal_van', 'parcel_truck', 'sedan']) {
  test(key + ' fits supplied dimensions and supports weight updates', () => {
    const model = createVehicleModel({ modelKey: key, lengthMm: 5200, widthMm: 2000, heightMm: 2600, actualWeightKg: 2200 })
    assert.equal(resolveVehicleModel({ modelKey: key }).key, key)
    assert.ok(model)
    const bounds = new Box3().setFromObject(model, true)
    const size = bounds.getSize(new Vector3())
    for (const [actual, expected] of [[size.x, 5.2], [size.y, 2.6], [size.z, 2]]) {
      assert.ok(Math.abs(actual - expected) < 1e-5)
    }
    assert.ok(updateVehicleWeight(model, 3000))
    disposeVehicleModel(model)
  })
}

test('unknown models and missing dimensions retain existing fallback behavior', () => {
  assert.equal(resolveVehicleModel({ modelKey: 'unknown' }).key, 'generic_equipment')
  assert.equal(createVehicleModel({ modelKey: 'ambulance' }), null)
})

test('whitelist marking is independent of vehicle shape and weight', () => {
  const spec = { modelKey: 'sedan', lengthMm: 5200, widthMm: 2000, heightMm: 2600 }
  const normal = createVehicleModel(spec)
  const marked = createVehicleModel({ ...spec, allocatedSpacePool: 'WHITELIST' })
  assert.equal(marked.name, normal.name)
  assert.equal(marked.children[0].children.length, normal.children[0].children.length + 6)
  assert.ok(updateVehicleWeight(marked, 3200))
  disposeVehicleModel(normal)
  disposeVehicleModel(marked)
})
