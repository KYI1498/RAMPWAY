import { sternDeckContract } from './fixtures/sternDeckContract.js'
import test from 'node:test'
import assert from 'node:assert/strict'
import { revalidateBoardingProof } from '../src/views/admin/revalidateBoardingProof.js'

function fixture() {
  const deck = { id: 1, lengthMm: 50200, widthMm: 12800,
    layoutData: { ...sternDeckContract(), profile: 'STERN_40', v74: { geometryFingerprint: 'geometry' } } }
  const vehicle = { id: 1880, boardingStopOrder: 1, lengthMm: 4910, widthMm: 1900, heightMm: 1800,
    scenePosition: { deckId: 1, xMm: 3990, yMm: 33530 } }
  const event = { reservationVehicleId: 1880, action: 'BOARD', stopOrder: 1, verified: true,
    policy: 'GEOMETRIC_MONOTONE_V722/STERN_40/geometry', rotationDeg: 0,
    lengthMm: 4910, widthMm: 1900, heightMm: 1800, xMm: 3990, yMm: 33530,
    gateMinXMm: 600, gateMaxXMm: 12200, gateYmm: 0,
    waypoints: [{ xMm: 3990, yMm: -2455 }, { xMm: 3990, yMm: 33530 }] }
  return { plan: { id: 27, revision: 1, status: 'APPROVED' },
    proof: { planId: 27, planRevision: 1, events: [event] },
    context: { saved: { decks: [structuredClone(deck)] }, currentDecks: [deck], validation: { valid: true } },
    vehicle, vehicles: [
      { id: 1880, status: 'LOADED' },
      { id: 1881, status: 'CHECKED_IN', onboardPosition: { deckId: 1, xMm: 3990, yMm: 10000 } },
      { id: 1872, status: 'LOADED', onboardPositionVerified: true,
        lengthMm: 4000, widthMm: 1800, onboardPosition: { deckId: 1, xMm: 10000, yMm: 10000 } },
    ] }
}

test('revalidates current geometry and excludes target and pending vehicles', () => {
  const result = revalidateBoardingProof(fixture())
  assert.equal(result.ok, true)
  assert.deepEqual(result.report.rows.filter(r => r.included).map(r => r.id), [1872])
})
test('rejects changed deck, revision, target, ramp and unverified occupancy', () => {
  for (const change of [
    f => { f.context.currentDecks[0].widthMm++ },
    f => { f.proof.planRevision++ },
    f => { f.vehicle.scenePosition.yMm++ },
    f => { f.proof.events[0].waypoints[0].yMm++ },
    f => { f.vehicles[2].onboardPositionVerified = false },
    f => { f.vehicles[2].onboardPosition.xMm = 3990 },
  ]) {
    const f = fixture(); change(f)
    assert.equal(revalidateBoardingProof(f).ok, false)
  }
})


test('다른 기항지의 승선 이벤트와 점유 정보 누락을 거부한다', () => {
  const f = fixture()
  f.proof.events[0].stopId = 621
  assert.equal(revalidateBoardingProof({ ...f, stopId: 622 }).reason, 'ROUTE_PROOF_EVENT_MISSING')
  assert.equal(revalidateBoardingProof({ ...f, stopId: 621, vehicles: null }).reason, 'LIVE_OCCUPANCY_UNAVAILABLE')
})

test('missing or changed DB safety geometry is rejected even with a matching fingerprint', () => {
  for (const change of [
    d => { delete d.clearance },
    d => { d.height_zones[1].max_height_mm = 4000 },
    d => { d.obstacles[0].exclusion_zone.x_max_mm = 0 },
  ]) {
    const f = fixture()
    change(f.context.currentDecks[0].layoutData)
    f.context.saved.decks = structuredClone(f.context.currentDecks)
    assert.equal(revalidateBoardingProof(f).reason, 'DECK_CONTRACT_UNAVAILABLE')
  }
})
