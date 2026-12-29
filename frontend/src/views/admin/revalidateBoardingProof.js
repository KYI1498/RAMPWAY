// Revalidate an approved virtual boarding path against unchanged deck geometry and live occupancy.
import { boardingOccupancyReport } from './boardingOccupancy.js'

function canonical(value) {
  if (Array.isArray(value)) return value.map(canonical)
  if (value && typeof value === 'object')
    return Object.fromEntries(Object.keys(value).sort().map(k => [k, canonical(value[k])]))
  return value
}
const same = (a, b) => JSON.stringify(canonical(a)) === JSON.stringify(canonical(b))
const finite = n => typeof n === 'number' && Number.isFinite(n)

// These maps describe the voyage's current vehicle models. Each path's vehicle
// dimensions are checked separately below, and live occupancy is checked again.
function deckGeometry(decks) {
  return decks.map(deck => {
    const contract = deck?.layoutData?.v74
    if (!contract) return deck
    const { vehicleTypes, vehicleDimensions, ...geometry } = contract
    return { ...deck, layoutData: { ...deck.layoutData, v74: geometry } }
  })
}

function crosses(a, b, x0, x1, y0, y1) {
  let lo = 0, hi = 1
  for (const [start, delta, min, max] of [
    [a.xMm, b.xMm - a.xMm, x0, x1], [a.yMm, b.yMm - a.yMm, y0, y1],
  ]) {
    if (delta === 0) { if (start <= min || start >= max) return false }
    else {
      const p = (min - start) / delta, q = (max - start) / delta
      lo = Math.max(lo, Math.min(p, q)); hi = Math.min(hi, Math.max(p, q))
    }
  }
  return lo < hi && hi > 0 && lo < 1
}

export function revalidateBoardingProof({ plan, proof, context, vehicle, vehicles, unload = false, stopId }) {
  const fail = reason => ({ ok: false, reason })
  if (!(plan?.status === 'APPROVED' || (unload && plan?.status === 'SUPERSEDED')) || !proof || proof.planId !== plan.id
    || proof.planRevision !== plan.revision || context?.validation?.valid !== true)
    return fail('APPROVED_PROOF_REQUIRED')
  const savedDecks = context?.saved?.decks, decks = context?.currentDecks
  if (!Array.isArray(savedDecks) || !Array.isArray(decks) || !savedDecks.length
    || !same(unload ? deckGeometry(savedDecks) : savedDecks, unload ? deckGeometry(decks) : decks))
    return fail('DECK_GEOMETRY_CHANGED')
  const target = unload ? vehicle?.onboardPosition : vehicle?.scenePosition
  if (unload && !vehicle?.onboardPositionVerified) return fail('ONBOARD_POSITION_UNVERIFIED')
  const deck = decks.find(d => String(d.id) === String(target?.deckId))
  const contract = deck?.layoutData?.v74
  if (!deck || deck.lengthMm !== 50200 || deck.widthMm !== 12800
    || deck.layoutData?.profile !== 'STERN_40' || !contract?.geometryFingerprint)
    return fail('DECK_CONTRACT_UNAVAILABLE')
  const event = proof.events?.find(e => String(e.reservationVehicleId) === String(vehicle.id)
    && (unload ? e.action === 'UNLOAD' && String(e.stopId) === String(stopId)
      : e.action === 'BOARD' && Number(e.stopOrder) === Number(vehicle.boardingStopOrder)))
  if (!event?.verified || event.rotationDeg !== 0
    || event.policy !== 'GEOMETRIC_MONOTONE_V722/STERN_40/' + contract.geometryFingerprint)
    return fail('ROUTE_PROOF_EVENT_MISSING')
  const { lengthMm: l, widthMm: w, heightMm: h } = event
  if (![l, w, h].every(n => finite(n) && n > 0) || h > 4500
    || Number(vehicle.lengthMm) !== l || Number(vehicle.widthMm) !== w || Number(vehicle.heightMm) !== h
    || !target || target.xMm !== event.xMm || target.yMm !== event.yMm)
    return fail('TARGET_OR_DIMENSIONS_CHANGED')
  const p = unload && Array.isArray(event.waypoints) ? [...event.waypoints].reverse() : event.waypoints
  if (!Array.isArray(p) || p.length < 2 || !p.every(q => finite(q.xMm) && finite(q.yMm))
    || event.gateYmm !== 0 || !finite(event.gateMinXMm) || !finite(event.gateMaxXMm)
    || p[0].yMm !== -l / 2 || p[0].xMm - w / 2 < event.gateMinXMm
    || p[0].xMm + w / 2 > event.gateMaxXMm
    || p.at(-1).xMm !== target.xMm || p.at(-1).yMm !== target.yMm)
    return fail('RAMP_OR_TARGET_MISMATCH')
  for (let i = 1; i < p.length; i++) {
    const a = p[i - 1], b = p[i], dx = Math.abs(b.xMm - a.xMm), dy = b.yMm - a.yMm
    if (dy <= 0 || (i === 1 && dx !== 0) || (dx !== 0 && (a.yMm < l / 2 || dy < Math.max(l, 2 * dx))))
      return fail('TRANSITION_LENGTH')
    if (Math.min(a.xMm, b.xMm) - w / 2 < 600 || Math.max(a.xMm, b.xMm) + w / 2 > 12200
      || b.yMm + l / 2 > 49600 || (i > 1 && a.yMm < l / 2))
      return fail('WALL')
    if (h > 3000 && b.yMm + l / 2 > 30120) return fail('HEIGHT_LIMIT')
    if (crosses(a, b, 5000 - w / 2, 7800 + w / 2, 41900 - l / 2, 50200 + l / 2))
      return fail('CASING')
  }
  const report = boardingOccupancyReport({ vehicleId: vehicle.id, event, vehicles,
    deckId: target.deckId, target: { xMm: target.xMm, yMm: target.yMm } })
  return report.ok ? { ok: true, event, report } : { ok: false, reason: report.reason, report }
}

