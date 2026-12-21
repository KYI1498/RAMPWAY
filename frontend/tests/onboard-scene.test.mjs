import test from 'node:test'
import assert from 'node:assert/strict'
import { onboardScene, onboardSceneVehicles, resolveOnboardPositions } from '../src/views/admin/onboardScene.js'

const vehicles = [
  { id: 1, status: 'LOADED', boardingStopOrder: 1, alightingStopOrder: 2,
    onboardPositionVerified: true, onboardPosition: { deckId: 3, xMm: 12.5, yMm: 44 } },
  { id: 2, status: 'LOADED', boardingStopOrder: 1, alightingStopOrder: 4,
    onboardPositionVerified: true, onboardPosition: { deckId: 3, xMm: 25, yMm: 55 } },
  { id: 3, status: 'CHECKED_IN', boardingStopOrder: 2, alightingStopOrder: 4 },
  { id: 4, status: 'UNLOADED', boardingStopOrder: 1, alightingStopOrder: 2 },
  { id: 5, status: 'LOADED', boardingStopOrder: 1, alightingStopOrder: 4, onboardPositionVerified: false },
]

test('onboard state separates unloading, retained and new vehicles without changing input', () => {
  const before = JSON.stringify(vehicles)
  const state = onboardScene(vehicles, 2)
  assert.deepEqual(state.loaded.map(v => v.onboardAction), ['UNLOAD_HERE', 'STAY_ON_BOARD', 'STAY_ON_BOARD'])
  assert.deepEqual(state.incoming.map(v => v.id), [3])
  assert.deepEqual(onboardSceneVehicles(vehicles, 2).map(v => v.id), [1, 2])
  assert.equal(onboardSceneVehicles(vehicles, 2)[0].onboardPosition.xMm, 12.5)
  assert.equal(JSON.stringify(vehicles), before)
})

test('completed unloading disappears and unverified positions are never rendered', () => {
  const after = vehicles.map(v => v.id === 1 ? { ...v, status: 'UNLOADED' } : v)
  assert.deepEqual(onboardSceneVehicles(after, 2).map(v => v.id), [2])
  assert.deepEqual(onboardScene(after, 2).incoming.map(v => v.id), [3])
})

test('legacy lookup uses approved history only and rejects mismatched actual positions', async () => {
  const scene = {
    route: [{ id: 10, stopOrder: 1 }, { id: 20, stopOrder: 2 }],
    vehicles: [
      { id: 1, status: 'LOADED', actualPosition: { deckId: 3, xMm: 12.5, yMm: 44, rotationDeg: 0 } },
      { id: 2, status: 'LOADED', actualPosition: { deckId: 3, xMm: 25, yMm: 55, rotationDeg: 0 } },
    ],
  }
  const calls = []
  const result = await resolveOnboardPositions(scene, 20, undefined,
    async id => ({ content: id === 20 ? [{ id: 99, status: 'DRAFT' }]
      : [{ id: 5, status: 'APPROVED', approvedAt: '2026-01-01', version: 1 }] }),
    async id => {
      calls.push(id)
      return { placements: [
        { reservationVehicleId: 1, vesselDeckId: 3, xMm: 12.5, yMm: 44, rotationDeg: 0 },
        { reservationVehicleId: 2, vesselDeckId: 3, xMm: 26, yMm: 55, rotationDeg: 0 },
      ] }
    })
  assert.deepEqual(calls, [5])
  assert.equal(result.vehicles[0].onboardPositionVerified, true)
  assert.equal(result.vehicles[1].onboardPositionVerified, false)
  assert.equal(scene.vehicles[0].onboardPosition, undefined)
})
