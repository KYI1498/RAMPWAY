// Revalidate an approved virtual boarding path against unchanged deck geometry and live occupancy.
import { boardingOccupancyReport } from './boardingOccupancy.js'
import { validateTransitGeometry } from './transitGeometry.js'
import { validateRampCurve } from './rampCurveTransit.js'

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

// Resolve the certified STERN_40 geometry from the current deck layout.
function proofDeckGeometry(deck) {
  const layout = deck?.layoutData
  const boundary = layout?.boundary, parking = layout?.parking_boundary
  const zones = layout?.height_zones, clearance = layout?.clearance
  const casing = Array.isArray(layout?.obstacles) ? layout.obstacles.find(o => o.type === 'CASING')?.exclusion_zone : null
  const rect = points => {
    if (!Array.isArray(points) || points.length !== 4 || !points.every(p => Array.isArray(p) && finite(p[0]) && finite(p[1]))) return null
    const xs = points.map(p => p[0]), ys = points.map(p => p[1])
    const r = { x0: Math.min(...xs), x1: Math.max(...xs), y0: Math.min(...ys), y1: Math.max(...ys) }
    return new Set(points.map(p => p[0] + ',' + p[1])).size === 4
      && points.every(([x,y]) => [r.x0,r.x1].includes(x) && [r.y0,r.y1].includes(y))
      && r.x1 > r.x0 && r.y1 > r.y0 ? r : null
  }
  const b = rect(boundary), p = rect(parking)
  const bow = Array.isArray(zones) ? zones.find(z => z.id === 'BOW_OPEN') : null
  const stern = Array.isArray(zones) ? zones.find(z => z.id === 'STERN_RESTRICTED') : null
  if (!b || !p || !bow || !stern || !casing || !clearance
    || ![bow.max_height_mm, bow.z_min_mm, bow.z_max_mm, stern.max_height_mm, stern.z_min_mm, stern.z_max_mm,
      casing.x_min_mm, casing.x_max_mm, casing.z_min_mm, casing.z_max_mm, clearance.vehicle_mm, clearance.wall_mm].every(finite)) return null
  // Reject a changed or incomplete certified contract before using its values.
  if (b.x0 !== -6400 || b.x1 !== 6400 || b.y0 !== 0 || b.y1 !== 50200
    || p.x0 !== -5800 || p.x1 !== 5800 || p.y0 !== 6600 || p.y1 !== 49600
    || bow.max_height_mm !== 4500 || bow.z_min_mm !== p.y0 || bow.z_max_mm !== stern.z_min_mm
    || stern.max_height_mm !== 3000 || stern.z_min_mm !== 30120 || stern.z_max_mm !== b.y1
    || casing.x_min_mm !== -1400 || casing.x_max_mm !== 1400 || casing.z_min_mm !== 41900 || casing.z_max_mm !== 50200
    || clearance.vehicle_mm !== 600 || clearance.wall_mm !== 600) return null
  return { parking: { ...p, x0: p.x0 - b.x0, x1: p.x1 - b.x0 }, maxHeight: bow.max_height_mm,
    sternHeight: stern.max_height_mm, sternStart: stern.z_min_mm,
    casing: { x0: casing.x_min_mm - b.x0, x1: casing.x_max_mm - b.x0,
      y0: casing.z_min_mm, y1: casing.z_max_mm } }
}

export function revalidateBoardingProof({ plan, proof, context, vehicle, vehicles, unload = false, stopId }) {
  const fail = reason => ({ ok: false, reason })
  if (!(plan?.status === 'APPROVED' || (unload && plan?.status === 'SUPERSEDED')) || !proof || proof.planId !== plan.id
    || proof.planRevision !== plan.revision || context?.validation?.valid !== true)
    return fail('APPROVED_PROOF_REQUIRED')
  const savedDecks = context?.saved?.decks, decks = context?.currentDecks
  if (!Array.isArray(savedDecks) || !Array.isArray(decks) || !savedDecks.length
    || !same(deckGeometry(savedDecks), deckGeometry(decks)))
    return fail('DECK_GEOMETRY_CHANGED')
  if (!Array.isArray(vehicles)) return fail('LIVE_OCCUPANCY_UNAVAILABLE')
  const target = unload ? vehicle?.onboardPosition : vehicle?.scenePosition
  if (unload && !vehicle?.onboardPositionVerified) return fail('ONBOARD_POSITION_UNVERIFIED')
  const deck = decks.find(d => String(d.id) === String(target?.deckId))
  const contract = deck?.layoutData?.v74
  if (!deck || deck.lengthMm !== 50200 || deck.widthMm !== 12800
    || deck.layoutData?.profile !== 'STERN_40' || !contract?.geometryFingerprint)
    return fail('DECK_CONTRACT_UNAVAILABLE')
  const geometry = proofDeckGeometry(deck)
  if (!geometry) return fail('DECK_CONTRACT_UNAVAILABLE')
  const event = proof.events?.find(e => String(e.reservationVehicleId) === String(vehicle.id)
    && (unload ? e.action === 'UNLOAD' && String(e.stopId) === String(stopId)
      : e.action === 'BOARD' && Number(e.stopOrder) === Number(vehicle.boardingStopOrder)
        && (stopId == null || String(e.stopId) === String(stopId))))
  if (!event) return fail('ROUTE_PROOF_EVENT_MISSING')
  if (event.verified !== true) return fail('ROUTE_PROOF_EVENT_UNVERIFIED')
  if (event.rotationDeg !== 0 || event.policy !== 'GEOMETRIC_MONOTONE_V722/STERN_40/' + contract.geometryFingerprint)
    return fail('ROUTE_PROOF_POLICY_MISMATCH')
  const { lengthMm: l, widthMm: w, heightMm: h } = event
  if (![l, w, h].every(n => finite(n) && n > 0) || h > geometry.maxHeight
    || Number(vehicle.lengthMm) !== l || Number(vehicle.widthMm) !== w || Number(vehicle.heightMm) !== h
    || !target || target.xMm !== event.xMm || target.yMm !== event.yMm)
    return fail('TARGET_OR_DIMENSIONS_CHANGED')
  if (event.transitCurvePolicy === 'CUBIC_RAMP_SWEEP_V1') {
    const checked=validateRampCurve({event,layout:deck.layoutData,vehicles,deckId:target.deckId})
    return checked.ok ? {...checked,event} : fail(checked.reason)
  }
  const p = unload && Array.isArray(event.waypoints) ? [...event.waypoints].reverse() : event.waypoints
  if (!Array.isArray(p) || p.length < 2 || !p.every(q => finite(q.xMm) && finite(q.yMm))
    || event.gateYmm !== 0 || !finite(event.gateMinXMm) || !finite(event.gateMaxXMm)
    || p[0].yMm !== -l / 2 || p[0].xMm - w / 2 < event.gateMinXMm
    || p[0].xMm + w / 2 > event.gateMaxXMm
    || p.at(-1).xMm !== target.xMm || p.at(-1).yMm !== target.yMm)
    return fail('RAMP_OR_TARGET_MISMATCH')
  if (event.transitClearancePolicy) {
    const checked=validateTransitGeometry({ event, layout:deck.layoutData, vehicles, deckId:target.deckId })
    return checked.ok ? { ...checked, event } : fail(checked.reason)
  }
  for (let i = 1; i < p.length; i++) {
    const a = p[i - 1], b = p[i], dx = Math.abs(b.xMm - a.xMm), dy = b.yMm - a.yMm
    if (dy <= 0 || (i === 1 && dx !== 0) || (dx !== 0 && (a.yMm < l / 2 || dy < Math.max(l, 2 * dx))))
      return fail('TRANSITION_LENGTH')
    if (Math.min(a.xMm, b.xMm) - w / 2 < geometry.parking.x0 || Math.max(a.xMm, b.xMm) + w / 2 > geometry.parking.x1
      || b.yMm + l / 2 > geometry.parking.y1 || (i > 1 && a.yMm < l / 2))
      return fail('WALL')
    if (h > geometry.sternHeight && b.yMm + l / 2 > geometry.sternStart) return fail('HEIGHT_LIMIT')
    if (crosses(a, b, geometry.casing.x0 - w / 2, geometry.casing.x1 + w / 2, geometry.casing.y0 - l / 2, geometry.casing.y1 + l / 2))
      return fail('CASING')
  }
  const report = boardingOccupancyReport({ vehicleId: vehicle.id, event, vehicles,
    deckId: target.deckId, target: { xMm: target.xMm, yMm: target.yMm } })
  return report.ok ? { ok: true, event, report } : { ok: false, reason: report.reason, report }
}

