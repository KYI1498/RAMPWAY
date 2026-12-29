import test from 'node:test'
import assert from 'node:assert/strict'
import { bindConfirmedTransit, confirmedTransitYaw, confirmedTransitPose } from '../src/views/admin/confirmedTransit.js'
const plan = { id: 28, revision: 1 }
const original = { reservationVehicleId: 1872, stopId: 621, action: 'BOARD', verified: true,
  xMm: 3737.5, yMm: 38382.5, rotationDeg: 0, lengthMm: 3595, widthMm: 1595, heightMm: 1485, policy: 'p' }
const proof = { planId: 28, planRevision: 1, events: [original] }
const confirmed = { ...original, planId: 28, planRevision: 1, waypoints: [{ xMm: 4297.5, yMm: -1797.5 }] }
test('confirmed cubic pose is reversible and tangent-aligned', () => {
  const a = { xMm: 100, zMm: 20, headingRad: 0.1 }
  const b = { xMm: -900, zMm: 120, headingRad: 0 }
  const forward = confirmedTransitPose(a, b, 0.3), reverse = confirmedTransitPose(b, a, 0.7)
  for (const key of ['xMm', 'zMm', 'rotationY']) assert.ok(Math.abs(forward[key] - reverse[key]) < 1e-9)
  assert.equal(confirmedTransitPose({ ...a, headingRad: undefined }, b, 0.5), null)
})
test('confirmed vehicle heading follows the same path in either direction', () => {
  const a = { xMm: 0, zMm: 0 }, b = { xMm: -10, zMm: 5 }
  assert.equal(confirmedTransitYaw(a, b, 'BOARDING'), confirmedTransitYaw(b, a, 'UNLOADING'))
  assert.equal(confirmedTransitYaw(a, { xMm: -10, zMm: 0 }, 'BOARDING'), 0)
})
test('uses the server confirmed route only for the same approved pose', () => {
  assert.equal(bindConfirmedTransit(proof, confirmed, plan, 1872, 621, 'BOARD').events[0], confirmed)
  for (const patch of [{ planId: 29 }, { planRevision: 2 }, { stopId: 623 }, { xMm: 4000 }, { verified: false }])
    assert.equal(bindConfirmedTransit(proof, { ...confirmed, ...patch }, plan, 1872, 621, 'BOARD'), null)
})

test('uses the server ramp approach in both directions', async () => {
  const { confirmedTransitWaypoints } = await import('../src/views/admin/confirmedTransit.js')
  const gate = { xMm: 4297.5, yMm: -1797.5 }, approach = { xMm: 4297.5, yMm: -6397.5 }
  const end = { xMm: 3737.5, yMm: 38382.5 }
  assert.deepEqual(confirmedTransitWaypoints({ action: 'BOARD', lengthMm: 3595,
    rampApproach: approach, waypoints: [gate, end] }), [approach, gate, end])
  assert.deepEqual(confirmedTransitWaypoints({ action: 'UNLOAD', lengthMm: 3595,
    rampApproach: approach, waypoints: [end, gate] }), [end, gate, approach])
  assert.equal(confirmedTransitWaypoints({ action: 'BOARD', lengthMm: 3595,
    rampApproach: { ...approach, xMm: 4000 }, waypoints: [gate, end] }), null)
})

test('passes the confirmed server result to playback only after a successful request', async () => {
  const { runConfirmedVehicleOperation } = await import('../src/views/admin/operationalRamp.js')
  const calls = []
  const response = { status: 'LOADED', transitEvent: confirmed }
  await runConfirmedVehicleOperation({
    request: async () => { calls.push('request'); return response },
    held: { complete: async result => { calls.push(result); return true }, cancel: () => calls.push('cancel') },
    onConfirmed: result => calls.push(result.status),
    onPlaybackError: () => calls.push('error'),
    refresh: async () => calls.push('refresh'),
  })
  assert.deepEqual(calls, ['request', 'LOADED', response, 'refresh'])
})
