import { checkDeckRampCrossing } from './deckRampGeometry.js'
import { resolveScenePosition } from './sceneDimensions.js'
import { deckCoordinateCenter, placementLayoutCoordinates } from './placementRevisionCoordinates.js'
import { boardingOccupancyReport } from './boardingOccupancy.js'

// The gate is a virtual deck contract, never a measured physical ramp.
// Playback uses the registered ramp width without expanding it to the virtual gate.
export function resolveVirtualGateRamp(event, dimensions, ramp) {
  const r = ramp?.userData
  const min = event?.gateMinXMm, max = event?.gateMaxXMm
  if (!dimensions?.stern40 || !r || ![min, max, event?.gateYmm, r.hingeX,
    r.lengthMm, r.widthMm, r.openRotationZ, dimensions.deckWidthMm].every(Number.isFinite)
    || event.gateYmm !== 0 || min < 0 || max > dimensions.deckWidthMm || max <= min
    || r.lengthMm <= 0 || r.widthMm <= 0) return null
  // Only a registered ramp may be used for connected playback.
  if (r.geometrySource?.widthSource !== 'DB' || r.geometrySource?.lengthSource !== 'DB') return null
  return { userData: { ...r, visualOnly: !r.geometrySource.physicalVerified } }
}

// The saved proof ends with the vehicle footprint at the deck gate. The visual
// approach and ramp are schematic. Connect only through their centered corridor.
export function virtualUnloadRoute({ event, dimensions, ramp, vehicles, deckId, vehicleId }) {
  const fail = reason => ({ ok: false, reason })
  const rampCheck = checkDeckRampCrossing(event, dimensions)
  if (!rampCheck.ok) return fail(rampCheck.reason)
  const points = event?.waypoints
  if (!dimensions?.stern40 || !Array.isArray(points) || points.length < 2
    || !points.every(p => Number.isFinite(p.xMm) && Number.isFinite(p.yMm)))
    return fail('UNLOAD_WAYPOINTS_MISSING')
  const r = resolveVirtualGateRamp(event, dimensions, ramp)?.userData
  if (!r) return fail('VIRTUAL_RAMP_GEOMETRY_MISSING')
  const route = points.map(p => resolveScenePosition(dimensions,
    ...placementLayoutCoordinates(dimensions, p.xMm, p.yMm)))
  const last = route.at(-1), before = route.at(-2)
  const deckBow = dimensions.deckLengthMm / 2
  const hinge = r.hingeX * 1000
  const exit = hinge + r.lengthMm * Math.cos(r.openRotationZ)
  if (![event.lengthMm, event.widthMm, exit].every(Number.isFinite)
    || event.lengthMm <= 0 || event.widthMm <= 0
    || Math.abs(points.at(-1).yMm + event.lengthMm / 2) > 0.01
    || Math.abs(last.xMm - (deckBow + event.lengthMm / 2)) > 0.01
    || last.xMm <= before.xMm || Math.abs(last.zMm - before.zMm) > 0.01
    || hinge < deckBow || exit < last.xMm
    || Math.abs(last.zMm - (r.centerZMm ?? 0)) + event.widthMm / 2 > r.widthMm / 2)
    return fail('VIRTUAL_RAMP_NOT_CONNECTED')
  const center = deckCoordinateCenter(dimensions)
  const exitPoint = { xMm: points.at(-1).xMm, yMm: center.second - exit }
  const extended = { ...event, waypoints: [...points, exitPoint] }
  const clearance = boardingOccupancyReport({ vehicleId, event: extended, vehicles, deckId,
    target: { xMm: event.xMm, yMm: event.yMm } })
  if (!clearance.ok) return fail('VIRTUAL_RAMP_CLEARANCE: ' + clearance.reason)
  return { ok: true, route: [...route, { xMm: exit, zMm: last.zMm }],
    surface: { hingeMm: hinge, angle: r.openRotationZ, widthMm: r.widthMm, centerZMm: r.centerZMm }, exitMm: exit }
}
