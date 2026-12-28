import { resolveScenePosition } from './sceneDimensions.js'
import { deckCoordinateCenter, placementLayoutCoordinates } from './placementRevisionCoordinates.js'
import { boardingOccupancyReport } from './boardingOccupancy.js'

// The saved proof ends with the vehicle footprint at the deck gate. The visual
// approach and ramp are schematic. Connect only through their centered corridor.
export function virtualUnloadRoute({ event, dimensions, ramp, vehicles, deckId, vehicleId }) {
  const fail = reason => ({ ok: false, reason })
  const points = event?.waypoints
  if (!dimensions?.stern40 || !Array.isArray(points) || points.length < 2
    || !points.every(p => Number.isFinite(p.xMm) && Number.isFinite(p.yMm)))
    return fail('UNLOAD_WAYPOINTS_MISSING')
  const r = ramp?.userData
  if (!r || ![r.hingeX, r.lengthMm, r.widthMm, r.openRotationZ].every(Number.isFinite)
    || r.lengthMm <= 0 || r.widthMm <= 0) return fail('VIRTUAL_RAMP_GEOMETRY_MISSING')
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
    || Math.abs(last.zMm) + event.widthMm / 2 > r.widthMm / 2)
    return fail('VIRTUAL_RAMP_NOT_CONNECTED')
  const center = deckCoordinateCenter(dimensions)
  const exitPoint = { xMm: 6400 + last.zMm, yMm: center.second - exit }
  const extended = { ...event, waypoints: [...points, exitPoint] }
  const clearance = boardingOccupancyReport({ vehicleId, event: extended, vehicles, deckId,
    target: { xMm: event.xMm, yMm: event.yMm } })
  if (!clearance.ok) return fail('VIRTUAL_RAMP_CLEARANCE: ' + clearance.reason)
  return { ok: true, route: [...route, { xMm: exit, zMm: last.zMm }],
    surface: { hingeMm: hinge, angle: r.openRotationZ }, exitMm: exit }
}
