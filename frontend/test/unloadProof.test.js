import { sternDeckContract } from './fixtures/sternDeckContract.js'
import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveUnloadProofs } from '../src/views/admin/unloadProof.js'
import { revalidateBoardingProof } from '../src/views/admin/revalidateBoardingProof.js'

const deck = { id: 1, lengthMm: 50200, widthMm: 12800,
  layoutData: { ...sternDeckContract(), profile: 'STERN_40', v74: { geometryFingerprint: 'geometry' } } }
const position = { deckId: 1, xMm: 3990, yMm: 33530, rotationDeg: 0 }
const vehicle = { id: 1878, status: 'LOADED', alightingStopOrder: 3, onboardPositionVerified: true,
  actualPosition: position, onboardPosition: position, lengthMm: 4910, widthMm: 1900, heightMm: 1800 }
const event = { reservationVehicleId: 1878, stopId: 623, stopOrder: 3, action: 'UNLOAD',
  eventSequence: 5, verified: true, policy: 'GEOMETRIC_MONOTONE_V722/STERN_40/geometry',
  rotationDeg: 0, lengthMm: 4910, widthMm: 1900, heightMm: 1800, xMm: 3990, yMm: 33530,
  gateMinXMm: 600, gateMaxXMm: 12200, gateYmm: 0,
  waypoints: [{ xMm: 3990, yMm: 33530 }, { xMm: 3990, yMm: -2455 }] }
const proof = { planId: 28, planRevision: 1, events: [event] }
const detail = { revision: 1, placements: [{ reservationVehicleId: 1878, vesselDeckId: 1, ...position }],
  inputSnapshot: { decks: [deck] }, validationResult: { valid: true, routeProof: proof } }
const scene = { plan: { id: 29 }, route: [{ id: 622, stopOrder: 2 }, { id: 623, stopOrder: 3 }],
  vehicles: [vehicle] }

test('resolves an older approved plan using actual position and unload stop', async () => {
  const result = await resolveUnloadProofs(scene, 623, null,
    async id => ({ content: id === 622 ? [{ id: 28, status: 'SUPERSEDED', approvedAt: '2026-12-28' }] : [] }),
    async () => detail)
  const lookup = result.vehicles[0].unloadRoute
  assert.equal(lookup.currentPlanId, 29)
  assert.equal(lookup.source.planId, 28)
  assert.equal(lookup.source.event.eventSequence, 5)
  const checked = revalidateBoardingProof({ plan: { id: 28, revision: 1, status: 'SUPERSEDED' },
    proof, context: { saved: { decks: [deck] }, currentDecks: [deck], validation: detail.validationResult },
    vehicle, vehicles: [vehicle], unload: true, stopId: 623 })
  assert.equal(checked.ok, true)
  assert.deepEqual(checked.report.rows.filter(r => r.included), [])
})

test('missing or unbound events never become a source', async () => {
  for (const validationResult of [
    { valid: true, routeProof: { ...proof, events: [] } },
    { valid: true, routeProof: { ...proof, planId: 99 } },
  ]) {
    const result = await resolveUnloadProofs(scene, 623, null,
      async id => ({ content: id === 622 ? [{ id: 28, status: 'APPROVED', approvedAt: '2026-12-28' }] : [] }),
      async () => ({ ...detail, validationResult }))
    assert.equal(result.vehicles[0].unloadRoute.source, null)
  }
})
