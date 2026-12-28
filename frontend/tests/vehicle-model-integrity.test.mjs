import { DEMO_VEHICLE_MODEL_KEYS } from '../src/views/admin/vehicleDbCatalog.js'
import test from 'node:test'
import assert from 'node:assert/strict'
import {
  VEHICLE_MODEL_DEFINITIONS,
  VEHICLE_MODEL_LIST,
  resolveVehicleModel,
} from '../src/views/admin/vehicleModelDefinitions.js'
import { createVehicleModel, disposeVehicleModel, getVehicleModelSize } from '../src/views/admin/vehicleFactory.js'

test('all 29 standard and 4 whitelist vehicle models create Three.js geometry', () => {
  const definitions = Object.values(VEHICLE_MODEL_DEFINITIONS)
  const whitelistKeys = ['ambulance', 'police_car', 'postal_van', 'parcel_truck']
  const standardCount = definitions.filter(item => !whitelistKeys.includes(item.key)).length

  assert.equal(VEHICLE_MODEL_LIST.length, 33)
  assert.equal(standardCount, 29)
  assert.equal(whitelistKeys.length, 4)

  for (const definition of definitions) {
    const model = createVehicleModel({
      id: definition.key,
      modelKey: definition.key,
      lengthMm: 5000,
      widthMm: 2000,
      heightMm: 2000,
    }, { preview: true })

    assert.ok(model, `${definition.key} should create a model`)
    assert.equal(model.name, definition.key)
    assert.ok(model.children.length > 0, `${definition.key} should contain geometry`)
    disposeVehicleModel(model)
  }
})

test('visual keys select models without inferring geometry from database IDs', () => {
  for (const modelKey of Object.values(DEMO_VEHICLE_MODEL_KEYS)) {
    assert.equal(resolveVehicleModel({ modelKey }).key, modelKey)
  }
  assert.equal(resolveVehicleModel({ vehicleModelId: 4 }).key, 'generic_equipment')
  assert.equal(resolveVehicleModel({ modelKey: 'tractor', vehicleModelId: 999 }).key, 'tractor')
})

test('the supplied DB dimensions render under the matching model ids', () => {
  const databaseRows = [
    [1, 5460, 1900, 1495], [2, 8660, 2420, 2660], [3, 5135, 1740, 1970],
    [4, 4855, 2310, 2915], [5, 11395, 2500, 3780], [6, 12610, 2490, 2870],
    [7, 12630, 2495, 2980], [8, 8315, 2490, 3835], [9, 13815, 2495, 3950],
    [10, 8990, 2490, 3200], [11, 11110, 3340, 4300], [12, 16700, 2490, 3455],
    [13, 9835, 2490, 3195],
  ]

  for (const [vehicleModelId, lengthMm, widthMm, heightMm] of databaseRows) {
    const model = createVehicleModel({ vehicleModelId, lengthMm, widthMm, heightMm }, { preview: true })
    assert.ok(model, `DB vehicle model ${vehicleModelId} should render`)
    const size = getVehicleModelSize(model)
    assert.deepEqual(
      [size.length, size.width, size.height].map(value => Math.round(value * 1000)),
      [lengthMm, widthMm, heightMm],
      `DB vehicle model ${vehicleModelId} should preserve API dimensions`,
    )
    disposeVehicleModel(model)
  }
})

test('whitelist eligibility does not replace the selected vehicle model', () => {
  const model = createVehicleModel({
    modelKey: 'sedan',
    vehicleModelId: 1,
    vehicleType: 'TRUCK_CARGO',
    displayWhitelistEligible: true,
    lengthMm: 5000,
    widthMm: 2000,
    heightMm: 2000,
  }, { preview: true })

  assert.equal(model.name, 'sedan')
  disposeVehicleModel(model)
})
