import test from 'node:test'
import assert from 'node:assert/strict'
import { findVehicleByPlate, normalizeVehiclePlate } from '../src/utils/vehiclePlateSearch.js'

test('차량번호는 공백과 하이픈을 제외하고 전체 일치로 검색한다', () => {
  const vehicles = [{ id: 1, plateNumber: '67바 1727' }, { id: 2, plateNumber: '67바 1728' }]
  assert.equal(normalizeVehiclePlate(' 67바-1727 '), '67바1727')
  assert.deepEqual(findVehicleByPlate(vehicles, '67바1727').map(v => v.id), [1])
  assert.deepEqual(findVehicleByPlate(vehicles, '1727'), [])
  assert.deepEqual(findVehicleByPlate(vehicles, ''), [])
})
