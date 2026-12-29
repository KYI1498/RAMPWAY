import test from 'node:test'
import assert from 'node:assert/strict'
import { canProcessVehicle, vehicleActions } from '../src/views/admin/voyageOperationActions.js'

test('intermediate stop unloads before boarding and requires an open ramp', () => {
  const progress = { currentStop: { id: 2, status: 'BOARDING', boardingAllowed: true } }
  const stops = [{ id: 2, stopOrder: 2 }]
  const vehicles = [
    { id: 10, status: 'LOADED', alightingStopOrder: 2, liveUnloadingOrder: 1 },
    { id: 11, status: 'LOADED', alightingStopOrder: 3 },
    { id: 12, status: 'CHECKED_IN', boardingStopOrder: 2, actualWeightKg: 2000 },
  ]
  const plan = { status: 'APPROVED', voyageStopId: 2, placements: [{ reservationVehicleId: 12 }] }
  const rows = vehicleActions(progress, 2, stops, vehicles, plan)
  const unload = rows.find(row => row.action === 'unload')
  const load = rows.find(row => row.action === 'load')
  assert.equal(canProcessVehicle(unload, false, rows), false)
  assert.equal(canProcessVehicle(unload, true, rows), true)
  assert.equal(canProcessVehicle(load, true, rows), false)
  const after = vehicleActions(progress, 2, stops, vehicles.map(v => v.id === 10 ? { ...v, status: 'UNLOADED' } : v), plan)
  assert.equal(canProcessVehicle(after.find(row => row.action === 'load'), true, after), true)
  assert.equal(after.some(row => row.id === 11), false)
})

test('하선은 승인 proof 순서가 가장 빠른 차량만 허용한다', () => {
  const progress = { currentStop: { id: 2, status: 'ARRIVED' } }
  const stops = [{ id: 2, stopOrder: 2 }]
  const vehicles = [
    { id: 985, status: 'LOADED', alightingStopOrder: 2, liveUnloadingOrder: 6 },
    { id: 990, status: 'LOADED', alightingStopOrder: 2, liveUnloadingOrder: 1 },
    { id: 991, status: 'LOADED', alightingStopOrder: 2 },
  ]
  const rows = vehicleActions(progress, 2, stops, vehicles, null)
  assert.equal(canProcessVehicle(rows[0], true, rows), false)
  assert.equal(canProcessVehicle(rows[1], true, rows), true)
  assert.equal(canProcessVehicle(rows[2], true, rows), false)
})
