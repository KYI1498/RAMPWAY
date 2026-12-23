import test from 'node:test'
import assert from 'node:assert/strict'
import { Box3, Vector3 } from 'three'
import { isWhitelistCargoDisplay } from '../src/views/admin/vehicleModelDefinitions.js'
import { createVehicleModel, disposeVehicleModel, updateVehicleWeight } from '../src/views/admin/vehicleFactory.js'

const truck = { vehicleType: 'TRUCK', vehicleModelId: 3, modelKey: 'truck_small',
  lengthMm: 5135, widthMm: 1740, heightMm: 1970, actualWeightKg: 2200 }

test('verified whitelist cargo retains its mapped geometry and original dimensions and weight', () => {
  const vehicle = { ...truck, displayWhitelistEligible: true, allocatedSpacePool: 'GENERAL' }
  const model = createVehicleModel(vehicle)
  const normal = createVehicleModel(truck)
  assert.equal(model.name, 'truck_small')
  assert.equal(normal.name, 'truck_small')
  assert.equal(model.children[0].children.length > 0, true)
  const size = new Box3().setFromObject(model, true).getSize(new Vector3())
  for (const [actual, expected] of [[size.x, 5.135], [size.y, 1.970], [size.z, 1.740]]) {
    assert.ok(Math.abs(actual - expected) < 1e-5)
  }
  assert.equal(model.userData.actualWeightKg, 2200)
  assert.ok(updateVehicleWeight(model, 3000))
  assert.equal(vehicle.modelKey, 'truck_small')
  disposeVehicleModel(model)
  disposeVehicleModel(normal)
})

test('passenger cars and unverified trucks retain their model', () => {
  assert.equal(isWhitelistCargoDisplay({ ...truck, displayWhitelistEligible: false, allocatedSpacePool: 'WHITELIST' }), false)
  assert.equal(isWhitelistCargoDisplay({ vehicleType: 'PASSENGER_CAR', displayWhitelistEligible: true }), false)
  assert.equal(isWhitelistCargoDisplay({ type: 'CARGO_TRUCK', displayWhitelistEligible: true }), true)
})
