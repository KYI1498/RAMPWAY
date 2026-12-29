import test from 'node:test'
import assert from 'node:assert/strict'
import { fieldDecisionFor, canMarkNoShow } from '../src/views/admin/fieldBoardingDecision.js'

const vehicle = { reservationVehicleId: 12, status: 'CHECKED_IN' }
const alert = { stopId: 42, current: { vehicleId: 12, phase: 'REMINDER_2' } }

test('only the matching stop, vehicle and actionable phase can be decided', () => {
  assert.equal(fieldDecisionFor(vehicle, '42', [alert]), alert)
  assert.equal(fieldDecisionFor(vehicle, 43, [alert]), null)
  assert.equal(fieldDecisionFor({ ...vehicle, reservationVehicleId: 13 }, 42, [alert]), null)
  assert.equal(fieldDecisionFor({ ...vehicle, status: 'LOADED' }, 42, [alert]), null)
  assert.equal(fieldDecisionFor(vehicle, 42, [{ ...alert, current: { ...alert.current, phase: 'CALLED' } }]), null)
})

test('entered vehicles cannot be marked no-show', () => {
  assert.equal(canMarkNoShow(alert), true)
  assert.equal(canMarkNoShow({ current: { phase: 'ENTERED' } }), false)
  assert.equal(canMarkNoShow(null), false)
})
