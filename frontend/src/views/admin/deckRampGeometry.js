// A partial DB ramp is not a certified physical ramp. Keep each fallback visible.
import { placementLayoutCoordinates } from './placementRevisionCoordinates.js'
import { resolveScenePosition } from './sceneDimensions.js'
import { validateRampCurve } from './rampCurveTransit.js'

export function resolveDeckRamp(dimensions) {
  const rows = dimensions?.layout?.ramps
  const row = Array.isArray(rows) ? rows.find(r => r.id === 'BOW_RAMP') : null
  const positive = n => typeof n === 'number' && Number.isFinite(n) && n > 0
  const widthDb = positive(row?.width_mm)
  const lengthDb = positive(row?.length_mm)
  const slopeDb = typeof row?.slope_deg === 'number' && Number.isFinite(row.slope_deg)
    && row.slope_deg >= 0 && row.slope_deg < 90
  const positionDb = Boolean(dimensions?.stern40 && Number.isFinite(row?.x_center_mm)
    && row?.z_mm === 0)
  const position = positionDb ? resolveScenePosition(dimensions, row.x_center_mm, row.z_mm) : null
  return { widthMm: widthDb ? row.width_mm : null,
    lengthMm: lengthDb ? row.length_mm : null,
    // Flat schematic when slope is unknown. This is never a physical slope.
    openRotationZ: slopeDb ? -row.slope_deg * Math.PI / 180 : 0,
    centerZMm: position?.zMm ?? null, hingeXmm: position?.xMm ?? null,
    widthSource: widthDb ? 'DB' : 'UNREGISTERED', lengthSource: lengthDb ? 'DB' : 'UNREGISTERED',
    slopeSource: slopeDb ? 'DB' : 'UNREGISTERED', positionSource: positionDb ? 'DB_GATE' : 'UNREGISTERED',
    physicalVerified: row?.physical_verified === true && widthDb && lengthDb && slopeDb
      && positionDb && positive(row?.max_load_kg) }
}

// Check the vehicle footprint where the recorded path crosses the DB gate.
// A visual default never constitutes a physical width check.
export function checkDeckRampCrossing(event, dimensions) {
  if (event?.transitCurvePolicy === 'CUBIC_RAMP_SWEEP_V1') {
    const checked=validateRampCurve({event,layout:dimensions?.layout})
    return checked.ok ? {ok:true,physicalVerified:resolveDeckRamp(dimensions).physicalVerified} : checked
  }
  const spec = resolveDeckRamp(dimensions)
  if (spec.widthSource !== 'DB' || spec.lengthSource !== 'DB') return { ok: false, reason: 'RAMP_GEOMETRY_REQUIRED' }
  if (spec.widthMm > dimensions.deckWidthMm) return { ok: false, reason: 'RAMP_GEOMETRY_INVALID' }
  const points = event?.waypoints
  if (!Array.isArray(points) || !Number.isFinite(event.widthMm) || event.widthMm <= 0
    || spec.positionSource !== 'DB_GATE') return { ok: false, reason: 'RAMP_GATE_POSITION_UNAVAILABLE' }
  const length = event.lengthMm
  if (!Number.isFinite(length) || length <= 0) return { ok: false, reason: 'RAMP_VEHICLE_SPEC_REQUIRED' }
  let crossed = false
  for (let i = 1; i < points.length; i++) {
    const a = points[i - 1], b = points[i]
    if (![a.xMm, a.yMm, b.xMm, b.yMm].every(Number.isFinite)) return { ok: false, reason: 'RAMP_PATH_INVALID' }
    if (a.yMm !== b.yMm && Math.min(a.yMm, b.yMm) <= 0 && Math.max(a.yMm, b.yMm) >= 0) crossed = true
    const low = -spec.lengthMm - length / 2, high = length / 2
    if (Math.max(a.yMm, b.yMm) < low || Math.min(a.yMm, b.yMm) > high) continue
    let t0 = 0, t1 = 1
    if (a.yMm !== b.yMm) {
      const u = (low - a.yMm) / (b.yMm - a.yMm), v = (high - a.yMm) / (b.yMm - a.yMm)
      t0 = Math.max(0, Math.min(u, v)); t1 = Math.min(1, Math.max(u, v))
    }
    for (const t of [t0, t1]) {
      const x = a.xMm + (b.xMm - a.xMm) * t
      const scene = resolveScenePosition(dimensions, ...placementLayoutCoordinates(dimensions, x, 0))
      if (Math.abs(scene.zMm - spec.centerZMm) + event.widthMm / 2 > spec.widthMm / 2)
        return { ok: false, reason: 'RAMP_GATE_WIDTH_EXCEEDED' }
    }
  }
  return crossed ? { ok: true, physicalVerified: spec.physicalVerified } : { ok: false, reason: 'RAMP_GATE_NOT_CROSSED' }
}
