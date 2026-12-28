// 1. 화면 · verifiedTransitRoute
export function verifiedTransitRoute({ proof, plan, vehicleId, action, stopOrder, dimensions, virtualInspection = false }) {
  const virtualReady = virtualInspection && plan?.status === 'APPROVED'
    && proof?.virtualPathStatus === 'VERIFIED' && proof?.virtualPlaybackEligible === true
  const physicalReady = plan?.animationEligible && proof?.animationEligible
    && proof?.physicalRampStatus === 'VERIFIED'
  if (!plan || !plan.routeProofCurrent || !(virtualInspection ? virtualReady : physicalReady)
    || proof?.planId !== plan.id || proof?.planRevision !== plan.revision) {
    return {
      ok: false,
      reason: proof?.physicalRampStatus === 'UNVERIFIED'
        ? 'PHYSICAL_RAMP_GEOMETRY_UNVERIFIED'
        : plan?.routeProofStaleReason || 'ROUTE_PROOF_NOT_CURRENT',
    }
  }
  const event = proof.events?.find(row => Number(row.reservationVehicleId) === Number(vehicleId)
    && row.action === action && Number(row.stopOrder) === Number(stopOrder))
  if (!event?.verified || !Array.isArray(event.waypoints) || event.waypoints.length < 2
    || event.waypoints.some(p => !Number.isFinite(Number(p.xMm)) || !Number.isFinite(Number(p.yMm)))) {
    return { ok: false, reason: 'ROUTE_PROOF_EVENT_MISSING' }
  }
  const deckLengthMm = Number(dimensions?.deckLengthMm)
  const deckWidthMm = Number(dimensions?.deckWidthMm)
  if (!Number.isFinite(deckLengthMm) || !Number.isFinite(deckWidthMm)) {
    return { ok: false, reason: 'COORDINATE_CONTRACT_UNAVAILABLE' }
  }
  return {
    ok: true,
    event,
    route: event.waypoints.map(point => ({
      xMm: deckLengthMm / 2 - Number(point.yMm),
      zMm: Number(point.xMm) - deckWidthMm / 2,
    })),
  }
}
