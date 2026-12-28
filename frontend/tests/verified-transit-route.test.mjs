import test from 'node:test'
import assert from 'node:assert/strict'
import { verifiedTransitRoute } from '../src/views/admin/verifiedTransitRoute.js'

const plan = { id: 23, revision: 4, routeProofCurrent: true, animationEligible: true }
const proof = {
  planId: 23,
  planRevision: 4,
  animationEligible: true,
  physicalRampStatus: 'VERIFIED',
  events: [{
    reservationVehicleId: 12077,
    action: 'UNLOAD',
    stopOrder: 2,
    verified: true,
    waypoints: [{ xMm: 6400, yMm: 15000 }, { xMm: 6400, yMm: -2000 }],
  }],
}

test('verified unload uses backend waypoint order and the declared deck coordinate transform', () => {
  const result = verifiedTransitRoute({
    proof, plan, vehicleId: 12077, action: 'UNLOAD', stopOrder: 2,
    dimensions: { deckLengthMm: 50200, deckWidthMm: 12800 },
  })
  assert.equal(result.ok, true)
  assert.deepEqual(result.route, [
    { xMm: 10100, zMm: 0 },
    { xMm: 27100, zMm: 0 },
  ])
})

test('virtual inspection requires an approved current virtual proof and cannot authorize physical playback', () => {
  const virtualProof = { ...proof, physicalRampStatus: 'UNVERIFIED', animationEligible: false,
    virtualPathStatus: 'VERIFIED', virtualPlaybackEligible: true }
  const virtualPlan = { ...plan, status: 'APPROVED', animationEligible: false }
  const args = { proof: virtualProof, plan: virtualPlan, vehicleId: 12077, action: 'UNLOAD', stopOrder: 2,
    dimensions: { deckLengthMm: 50200, deckWidthMm: 12800 } }
  assert.equal(verifiedTransitRoute(args).ok, false)
  assert.equal(verifiedTransitRoute({ ...args, virtualInspection: true }).ok, true)
  assert.equal(verifiedTransitRoute({ ...args, virtualInspection: true,
    plan: { ...virtualPlan, status: 'DRAFT' } }).ok, false)
  assert.equal(verifiedTransitRoute({ ...args, virtualInspection: true,
    plan: { ...virtualPlan, routeProofCurrent: false } }).ok, false)
})

test('missing or stale proof is rejected without constructing a local fallback route', () => {
  const unavailable = verifiedTransitRoute({
    proof: { ...proof, physicalRampStatus: 'UNVERIFIED', animationEligible: false },
    plan: { ...plan, animationEligible: false },
    vehicleId: 12077, action: 'UNLOAD', stopOrder: 2,
    dimensions: { deckLengthMm: 50200, deckWidthMm: 12800 },
  })
  assert.deepEqual(unavailable, { ok: false, reason: 'PHYSICAL_RAMP_GEOMETRY_UNVERIFIED' })

  const stale = verifiedTransitRoute({
    proof, plan: { ...plan, revision: 5 }, vehicleId: 12077, action: 'UNLOAD', stopOrder: 2,
    dimensions: { deckLengthMm: 50200, deckWidthMm: 12800 },
  })
  assert.deepEqual(stale, { ok: false, reason: 'ROUTE_PROOF_NOT_CURRENT' })
})

test('missing event, plan input changes, and coordinate contract failures stay distinct', () => {
  const base = { proof, plan, vehicleId: 5, action: 'UNLOAD', stopOrder: 2 }
  assert.equal(verifiedTransitRoute({ ...base, dimensions: { deckLengthMm: 1, deckWidthMm: 1 } }).reason,
    'ROUTE_PROOF_EVENT_MISSING')
  assert.equal(verifiedTransitRoute({ ...base, vehicleId: 12077, dimensions: {} }).reason,
    'COORDINATE_CONTRACT_UNAVAILABLE')
})

test('virtual preview uses current verified events without granting physical eligibility', () => {
  const args = {
    proof: { ...proof, physicalRampStatus: 'UNVERIFIED', animationEligible: false },
    plan: { ...plan, animationEligible: false, virtualPlaybackEligible: true },
    vehicleId: 12077, action: 'UNLOAD', stopOrder: 2,
    dimensions: { deckLengthMm: 50200, deckWidthMm: 12800 }, virtualPlayback: true,
  }
  assert.equal(verifiedTransitRoute(args).ok, true)
  assert.equal(verifiedTransitRoute({ ...args, virtualPlayback: false }).ok, false)
  assert.equal(verifiedTransitRoute({ ...args, plan: { ...args.plan, routeProofCurrent: false } }).ok, false)
  assert.equal(verifiedTransitRoute({ ...args, vehicleId: 999 }).ok, false)
})
