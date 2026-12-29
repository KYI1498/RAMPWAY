// 1. 화면 · verifiedTransitRoute
export function verifiedTransitRoute({ proof, plan, vehicleId, action, stopOrder, dimensions, virtualPlayback = false, virtualInspection = false }) {
  const eligible = virtualInspection
    ? plan?.status === 'APPROVED' && proof?.virtualPathStatus === 'VERIFIED' && proof?.virtualPlaybackEligible === true
    : virtualPlayback ? plan?.virtualPlaybackEligible === true
      : plan?.animationEligible && proof?.animationEligible
  if (!plan || !proof) return { ok: false, reason: 'ROUTE_PROOF_NOT_CURRENT' }
  if (!plan.routeProofCurrent) return { ok: false, reason: plan.routeProofStaleReason || 'ROUTE_PROOF_NOT_CURRENT' }
  if (proof.planId !== plan.id || proof.planRevision !== plan.revision)
    return { ok: false, reason: 'ROUTE_PROOF_NOT_CURRENT' }
  if (!eligible) return { ok: false, reason: virtualPlayback ? 'VIRTUAL_PLAYBACK_NOT_VERIFIED'
    : proof.physicalRampStatus === 'UNVERIFIED' ? 'PHYSICAL_RAMP_GEOMETRY_UNVERIFIED' : 'ROUTE_PROOF_NOT_CURRENT' }
  const event = proof.events?.find(row => Number(row.reservationVehicleId) === Number(vehicleId)
    && row.action === action && Number(row.stopOrder) === Number(stopOrder))
  if (!event?.verified || !Array.isArray(event.waypoints) || event.waypoints.length < 2) {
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
