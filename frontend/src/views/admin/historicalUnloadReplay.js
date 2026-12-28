import { revalidateBoardingProof } from './revalidateBoardingProof.js'
import { virtualUnloadRoute } from './virtualUnloadRoute.js'
import { placementLayoutCoordinates } from './placementRevisionCoordinates.js'
import { resolveScenePosition } from './sceneDimensions.js'
import { resolveSceneVisualModel } from './sceneVisualModel.js'

// A replay uses an isolated snapshot. No operation endpoint is called here.
export async function loadHistoricalUnload(scene, stopId, planId, signal, getPlan, getEvents) {
  const plan = await getPlan(planId, signal)
  const proof = plan.validationResult?.routeProof
  if (!['APPROVED', 'SUPERSEDED'].includes(plan.status) || !plan.approvedAt
    || !scene.route?.some(s => String(s.id) === String(plan.voyageStopId))
    || plan.validationResult?.valid !== true || String(proof?.planId) !== String(plan.id)
    || Number(proof?.planRevision) !== Number(plan.revision))
    throw new Error('해당 항차의 승인 계획과 연결된 proof를 확인할 수 없습니다.')
  const events = (proof.events ?? []).filter(e => e.action === 'UNLOAD' && String(e.stopId) === String(stopId))
  const placements = new Map((plan.placements ?? []).map(p => [String(p.reservationVehicleId), p]))
  const manifest = new Map((plan.inputSnapshot?.vehicles ?? []).map(v => [String(v.id), v]))
  const rows = await Promise.all(events.map(async event => {
    const id = String(event.reservationVehicleId), vehicle = manifest.get(id), p = placements.get(id)
    if (!vehicle || !p) throw new Error(`차량 ${id}의 항차 명세 또는 계획 좌표가 없습니다.`)
    const page = await getEvents(id, 0, signal)
    const records = [...(page.content ?? [])]
    for (let n = 1; n < Number(page.totalPages ?? 1); n++) {
      const next = await getEvents(id, n, signal)
      records.push(...(next.content ?? []))
    }
    const record = records.find(e => e.eventType === 'UNLOAD' && String(e.voyageStopId) === String(stopId))
    if (!record) throw new Error(`차량 ${id}의 하선 이력이 없습니다.`)
    if (records.some(e => e.eventType === 'POSITION' && Date.parse(e.occurredAt) <= Date.parse(record.occurredAt)))
      throw new Error(`차량 ${id}에 위치 변경 이력이 있어 계획 좌표만으로 재생할 수 없습니다.`)
    if (Number(p.xMm) !== event.xMm || Number(p.yMm) !== event.yMm || Number(p.rotationDeg ?? 0) !== event.rotationDeg
      || Number(vehicle.lengthMm) !== event.lengthMm || Number(vehicle.widthMm) !== event.widthMm
      || Number(vehicle.heightMm) !== event.heightMm)
      throw new Error(`차량 ${id}의 계획과 proof 좌표가 다릅니다.`)
    const position = { deckId: p.vesselDeckId, xMm: event.xMm, yMm: event.yMm, rotationDeg: event.rotationDeg }
    return { ...vehicle, id, historicalStatus: vehicle.status, status: 'HISTORICAL',
      lengthMm: event.lengthMm, widthMm: event.widthMm, heightMm: event.heightMm,
      onboardPosition: position, onboardPositionVerified: true, historicalEventId: record.eventId,
      unloadRoute: { stopId, source: { planId: plan.id, revision: plan.revision, status: plan.status,
        proof, event, savedDecks: plan.inputSnapshot?.decks, validation: plan.validationResult } } }
  }))
  return { planId: plan.id, stopId, vehicles: rows }
}

// Use the symmetric gate recorded in the proof for the schematic preview only.
export function historicalVisualRamp(ramp, history) {
  const events = (history?.vehicles ?? []).map(v => v.unloadRoute?.source?.event)
  const first = events[0]
  if (!first || !events.every(e => e && e.gateMinXMm === first.gateMinXMm
    && e.gateMaxXMm === first.gateMaxXMm && e.gateMinXMm + e.gateMaxXMm === 12800)) return null
  const widthMm = first.gateMaxXMm - first.gateMinXMm
  if (!(widthMm > 0) || !ramp?.userData) return null
  return { userData: { ...ramp.userData, widthMm } }
}

export function historicalSceneVehicles(history, dimensions) {
  return (history?.vehicles ?? []).map(v => {
    const p = v.onboardPosition
    const placement = resolveScenePosition(dimensions, ...placementLayoutCoordinates(dimensions, p.xMm, p.yMm))
    const visual = resolveSceneVisualModel(v.visualModelKey)
    return { ...v, ...placement, modelKey: visual.modelKey, placement: { ...placement, rotationDeg: 0 }, scenePosition: p,
      plate: v.plateNumber, type: v.vehicleType, locked: true }
  })
}

// The model's narrow default ramp is a display convention. During historical
// playback the schematic surface is widened to the saved proof gate.
export function auditHistoricalUnload({ history, dimensions, decks, ramp }) {
  const vehicles = history?.vehicles ?? []
  const orders = vehicles.map(v => v.unloadRoute?.source?.event?.actionOrder)
  if (orders.some(n => !Number.isFinite(n) || n <= 0) || new Set(orders).size !== orders.length)
    return { error: 'UNLOAD_PROOF_ORDER_INVALID', rows: [] }
  const ordered = [...vehicles].sort((a, b) => a.unloadRoute.source.event.actionOrder - b.unloadRoute.source.event.actionOrder)
  let remaining = vehicles.map(v => ({ ...v, status: 'LOADED' }))
  const rows = []
  for (const v of ordered) {
    const source = v.unloadRoute.source, event = source.event
    const points = event.waypoints ?? []
    const mapped = points.map(p => resolveScenePosition(dimensions, ...placementLayoutCoordinates(dimensions, p.xMm, p.yMm)))
    const row = { id: v.id, order: event.actionOrder, eventId: v.historicalEventId, planId: source.planId,
      points, mapped, start: mapped[0] ?? null, gate: mapped.at(-1) ?? null,
      end: null, beforeIds: remaining.map(o => o.id), reason: null, route: null }
    const checked = revalidateBoardingProof({ plan: { id: source.planId, revision: source.revision, status: source.status },
      proof: source.proof, context: { saved: { decks: source.savedDecks }, currentDecks: decks, validation: source.validation },
      vehicle: v, vehicles: remaining, unload: true, stopId: history.stopId })
    if (!checked.ok) row.reason = checked.reason
    else {
      const visual = virtualUnloadRoute({ event, dimensions, ramp, vehicles: remaining,
        deckId: v.onboardPosition.deckId, vehicleId: v.id })
      if (!visual.ok) row.reason = visual.reason
      else { row.route = visual.route; row.end = visual.route.at(-1) }
    }
    rows.push(row)
    // A failed proof leaves the vehicle in the simulated occupancy.
    if (row.route) remaining = remaining.filter(o => String(o.id) !== String(v.id))
  }
  return { rows }
}
