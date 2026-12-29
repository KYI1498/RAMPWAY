import { sternDeckContract } from './fixtures/sternDeckContract.js'
import test from 'node:test'
import assert from 'node:assert/strict'
import { auditHistoricalUnload, historicalVisualRamp, loadHistoricalUnload } from '../src/views/admin/historicalUnloadReplay.js'

function fixture() {
  const deck = { id: 3, lengthMm: 50200, widthMm: 12800,
    layoutData: { ...sternDeckContract(), profile: 'STERN_40', v74: { geometryFingerprint: 'g' }, ramps: [{ id: "BOW_RAMP", x_center_mm: 0, z_mm: 0, width_mm: 5800, length_mm: 4600 }] } }
  const dimensions = { stern40: true, deckLengthMm: 50200, deckWidthMm: 12800, layout: deck.layoutData }
  const events = [1, 2].map((id, i) => ({ reservationVehicleId: id, action: 'UNLOAD', stopId: 623,
    actionOrder: id, verified: true, rotationDeg: 0, policy: 'GEOMETRIC_MONOTONE_V722/STERN_40/g',
    xMm: 6400, yMm: 9000 + i * 11000, lengthMm: 4000, widthMm: 1800, heightMm: 1500,
    gateYmm: 0, gateMinXMm: 600, gateMaxXMm: 12200,
    waypoints: [{ xMm: 6400, yMm: 9000 + i * 11000 }, { xMm: 6400, yMm: 2000 }, { xMm: 6400, yMm: -2000 }] }))
  const proof = { planId: 28, planRevision: 1, events }
  const vehicles = events.map(e => ({ id: String(e.reservationVehicleId), status: 'HISTORICAL',
    lengthMm: 4000, widthMm: 1800, heightMm: 1500, onboardPositionVerified: true,
    onboardPosition: { deckId: 3, xMm: e.xMm, yMm: e.yMm, rotationDeg: 0 },
    unloadRoute: { source: { planId: 28, revision: 1, status: 'APPROVED', proof, event: e,
      savedDecks: [deck], validation: { valid: true } } } }))
  const history = { stopId: 623, vehicles }
  const ramp = { userData: { hingeX: 28.235, lengthMm: 4600, widthMm: 5800, centerZMm: 0, geometrySource: { widthSource: "DB", lengthSource: "DB" }, openRotationZ: -0.18 } }
  return { history, dimensions, decks: [deck], ramp }
}

test('replays in proof order with only successful predecessors removed', () => {
  const f = fixture()
  f.history.vehicles.reverse()
  const rows = auditHistoricalUnload({ ...f, ramp: historicalVisualRamp(f.ramp, f.history) }).rows
  assert.deepEqual(rows.map(r => r.id), ['1', '2'])
  assert.deepEqual(rows.map(r => r.beforeIds.length), [2, 1])
  assert.ok(rows.every(r => r.route && !r.reason))
  assert.ok(f.history.vehicles.every(v => v.status === 'HISTORICAL'))
})

test('a failed predecessor remains in occupancy and blocks following vehicles', () => {
  const f = fixture()
  f.history.vehicles[0].unloadRoute.source.event.verified = false
  const rows = auditHistoricalUnload({ ...f, ramp: historicalVisualRamp(f.ramp, f.history) }).rows
  assert.equal(rows[0].reason, 'ROUTE_PROOF_EVENT_UNVERIFIED')
  assert.equal(rows[1].reason, '600mm 이격 미달')
  assert.equal(rows[1].beforeIds.length, 2)
})

test('historical loading requires a recorded unload event', async () => {
  await assert.rejects(loadHistoricalUnload({ route: [{ id: 622 }] }, 623, 28, null,
    async () => ({ id: 28, voyageStopId: 622, status: 'APPROVED', approvedAt: '2026-01-01', revision: 1,
      validationResult: { valid: true, routeProof: { planId: 28, planRevision: 1,
        events: [{ action: 'UNLOAD', stopId: 623, reservationVehicleId: 1 }] } },
      inputSnapshot: { vehicles: [{ id: 1 }] }, placements: [{ reservationVehicleId: 1 }] }),
    async () => ({ content: [] })), /하선 이력이 없습니다/)
})
