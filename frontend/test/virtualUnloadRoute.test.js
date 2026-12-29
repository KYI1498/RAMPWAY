import { sternDeckContract } from './fixtures/sternDeckContract.js'
import test from 'node:test'
import assert from 'node:assert/strict'
import { virtualUnloadRoute } from '../src/views/admin/virtualUnloadRoute.js'
import { revalidateBoardingProof } from '../src/views/admin/revalidateBoardingProof.js'

function fixture() {
  return {
    dimensions: { stern40: true, deckLengthMm: 50200, deckWidthMm: 12800,
      layout: { boundary: [[0, 0], [12800, 50200]], ramps: [{ id: "BOW_RAMP", x_center_mm: 6400, z_mm: 0, width_mm: 5800, length_mm: 4600 }] } },
    ramp: { userData: { hingeX: 32, lengthMm: 4600, widthMm: 5800, centerZMm: 0, geometrySource: { widthSource: "DB", lengthSource: "DB" }, openRotationZ: -0.18 } },
    event: { xMm: 6345, yMm: 20635, lengthMm: 8660, widthMm: 2500, gateMinXMm: 600, gateMaxXMm: 12200, gateYmm: 0,
      waypoints: [{ xMm: 6345, yMm: 20635 }, { xMm: 6345, yMm: 4330 }, { xMm: 6345, yMm: -4330 }] },
    vehicleId: 1878, deckId: 1, vehicles: [],
  }
}

test('preserves proof points and extends along the visual ramp to its exit', () => {
  const result = virtualUnloadRoute(fixture())
  assert.equal(result.ok, true)
  assert.deepEqual(result.route.slice(0, 3), [
    { xMm: 4465, zMm: -55 }, { xMm: 20770, zMm: -55 }, { xMm: 29430, zMm: -55 },
  ])
  assert.equal(result.route.at(-1).zMm, -55)
  assert.equal(result.route.at(-1).xMm, 32000 + 4600 * Math.cos(-0.18))
})

test('rejects missing points, disconnected gates and blocked occupancy', () => {
  for (const change of [
    f => { f.event.waypoints = [] },
    f => { f.event.waypoints.at(-1).yMm++ },
    f => { f.ramp.userData.widthMm = 0 },
    f => { f.ramp.userData.hingeX = 20 },
    f => { f.vehicles = [{ id: 2, status: 'LOADED', onboardPositionVerified: true,
      lengthMm: 4000, widthMm: 1900, onboardPosition: { deckId: 1, xMm: 6345, yMm: 10000 } }] },
  ]) {
    const f = fixture(); change(f)
    assert.equal(virtualUnloadRoute(f).ok, false)
  }
})

test('unload checks geometry while allowing changes to unrelated model catalogs', () => {
  const deck = { id: 3, lengthMm: 50200, widthMm: 12800,
    layoutData: { ...sternDeckContract(), profile: 'STERN_40', v74: { geometryFingerprint: 'g',
      vehicleTypes: { 5: 'CAR' }, vehicleDimensions: { 5: { lengthMm: 4000 } } } } }
  const current = structuredClone(deck)
  delete current.layoutData.v74.vehicleTypes[5]
  delete current.layoutData.v74.vehicleDimensions[5]
  const position = { deckId: 3, xMm: 6345, yMm: 20635 }
  const vehicle = { id: 1878, onboardPositionVerified: true, onboardPosition: position,
    lengthMm: 8660, widthMm: 2500, heightMm: 2660 }
  const event = { reservationVehicleId: 1878, action: 'UNLOAD', stopId: 623, verified: true,
    policy: 'GEOMETRIC_MONOTONE_V722/STERN_40/g', rotationDeg: 0,
    xMm: 6345, yMm: 20635, lengthMm: 8660, widthMm: 2500, heightMm: 2660,
    gateMinXMm: 600, gateMaxXMm: 12200, gateYmm: 0,
    waypoints: [{ xMm: 6345, yMm: 20635 }, { xMm: 6345, yMm: 4330 }, { xMm: 6345, yMm: -4330 }] }
  const args = { plan: { id: 27, revision: 1, status: 'APPROVED' },
    proof: { planId: 27, planRevision: 1, events: [event] },
    context: { saved: { decks: [deck] }, currentDecks: [current], validation: { valid: true } },
    vehicle, vehicles: [], unload: true, stopId: 623 }
  assert.equal(revalidateBoardingProof(args).ok, true)
  current.layoutData.v74.geometryFingerprint = 'changed'
  assert.equal(revalidateBoardingProof(args).reason, 'DECK_GEOMETRY_CHANGED')
})
