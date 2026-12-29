/** Bind a server-confirmed transit event to the original approved plan and pose. */
export function bindConfirmedTransit(proof, event, plan, vehicleId, stopId, action) {
  if (!proof) return null
  if (event == null) return proof
  if (event.planId !== plan?.id || event.planRevision !== plan?.revision
    || String(event.reservationVehicleId) !== String(vehicleId)
    || String(event.stopId) !== String(stopId) || event.action !== action || event.verified !== true) return null
  const matches = row => String(row.reservationVehicleId) === String(vehicleId)
    && String(row.stopId) === String(stopId) && row.action === action
  const originals = (proof.events ?? []).filter(matches)
  const original = originals[0]
  if (originals.length !== 1 || !original.verified
    || ['xMm', 'yMm', 'rotationDeg', 'lengthMm', 'widthMm', 'heightMm', 'policy']
      .some(key => original[key] !== event[key])) return null
  return { ...proof, events: proof.events.map(row => matches(row) ? event : row) }
}

// The backend verifies the straight ramp extension together with the deck path.
export function confirmedTransitWaypoints(event) {
  if (event?.transitCurvePolicy === 'CUBIC_RAMP_SWEEP_V1') {
    const points=event.waypoints
    return Array.isArray(points) && points.length>=2 &&
      points.every(p=>[p.xMm,p.yMm,p.headingRad].every(Number.isFinite)) ? points : null
  }
  const points = event?.waypoints, a = event?.rampApproach
  if (!Array.isArray(points) || points.length < 2 || !Number.isFinite(a?.xMm) || !Number.isFinite(a?.yMm)) return null
  if (event.transitCurvePolicy && (event.transitCurvePolicy !== 'CUBIC_HERMITE_V1'
    || ![a, ...points].every(p => Number.isFinite(p.headingRad)))) return null
  const board = event.action === 'BOARD'
  if (!board && event.action !== 'UNLOAD') return null
  const gate = board ? points[0] : points.at(-1)
  if (a.xMm !== gate.xMm || !Number.isFinite(event.lengthMm) || a.yMm >= -event.lengthMm / 2
    || gate.yMm !== -event.lengthMm / 2) return null
  return board ? [a, ...points] : [...points, a]
}

// Vehicle models face scene +X while parked. Boarding reverses into the slot.
export function confirmedTransitYaw(a, b, flow) {
  const direction = flow === 'BOARDING' ? -1 : 1
  return Math.atan2(-direction * (b.zMm - a.zMm), direction * (b.xMm - a.xMm))
}

// Match the backend's cubic Hermite curve in the STERN_40 scene frame.
export function confirmedTransitPose(a, b, t) {
  if (![a.headingRad, b.headingRad].every(Number.isFinite) || a.xMm === b.xMm) return null
  const dx = b.xMm - a.xMm, m0 = -dx * Math.tan(a.headingRad), m1 = -dx * Math.tan(b.headingRad)
  const t2 = t * t, t3 = t2 * t
  const zMm = (2*t3-3*t2+1)*a.zMm + (t3-2*t2+t)*m0 + (-2*t3+3*t2)*b.zMm + (t3-t2)*m1
  const dz = (6*t2-6*t)*a.zMm + (3*t2-4*t+1)*m0 + (-6*t2+6*t)*b.zMm + (3*t2-2*t)*m1
  return { xMm: a.xMm + dx*t, zMm, rotationY: Math.atan(-dz/dx) }
}
