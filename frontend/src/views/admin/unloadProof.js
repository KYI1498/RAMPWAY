// Resolve historical approved evidence by actual position and destination stop.
export async function resolveUnloadProofs(scene, stopId, signal, getPlans, getPlan, requestedPlanId = null) {
  const stop = (scene.route ?? []).find(s => String(s.id) === String(stopId))
  if (!stop) return scene
  const due = (scene.vehicles ?? []).filter(v => v.status === 'LOADED'
    && Number(v.alightingStopOrder) === Number(stop.stopOrder))
  if (!due.length) return scene
  const results = new Map(due.map(v => [String(v.id), {
    currentPlanId: scene.plan?.id ?? null, stopId: stop.id, vehicleId: v.id,
    requestedPlanId, checkedPlans: [], reason: requestedPlanId ? 'REQUESTED_PLAN_NOT_FOUND' : 'NO_APPROVED_POSITION', source: null,
  }]))
  const visits = (scene.route ?? []).filter(s => Number(s.stopOrder) <= Number(stop.stopOrder))
    .sort((a, b) => Number(b.stopOrder) - Number(a.stopOrder))
  if (requestedPlanId != null) {
    try {
      const requested = await getPlan(requestedPlanId, signal)
      const visit = visits.find(s => String(s.id) === String(requested.voyageStopId))
      for (const result of results.values()) {
        result.requestedPlanStatus = requested.status
        result.requestedPlanStopId = requested.voyageStopId
        if (!visit) result.reason = 'REQUESTED_PLAN_OUTSIDE_VISITED_STOPS'
        else if (!requested.approvedAt || !['APPROVED', 'SUPERSEDED'].includes(requested.status))
          result.reason = 'REQUESTED_PLAN_NOT_APPROVED'
      }
      if (!visit || !requested.approvedAt || !['APPROVED', 'SUPERSEDED'].includes(requested.status))
        return { ...scene, vehicles: scene.vehicles.map(v => results.has(String(v.id))
          ? { ...v, unloadRoute: results.get(String(v.id)) } : v) }
    } catch (error) {
      if (signal?.aborted) throw error
      for (const result of results.values()) result.reason = error.response?.status === 404
        ? 'REQUESTED_PLAN_NOT_FOUND' : 'REQUESTED_PLAN_LOOKUP_FAILED'
      return { ...scene, vehicles: scene.vehicles.map(v => results.has(String(v.id))
        ? { ...v, unloadRoute: results.get(String(v.id)) } : v) }
    }
  }
  for (const visit of visits) {
    if ([...results.values()].every(r => r.source)) break
    try {
      const page = await getPlans(visit.id, signal, 0)
      const entries = [...(page.content ?? [])]
      for (let index = 1; index < Number(page.totalPages ?? 1); index++) {
        const next = await getPlans(visit.id, signal, index)
        entries.push(...(next.content ?? []))
      }
      const plans = entries.filter(p => p.approvedAt && ['APPROVED', 'SUPERSEDED'].includes(p.status)
        && (requestedPlanId == null || String(p.id) === String(requestedPlanId)))
        .sort((a, b) => String(b.approvedAt).localeCompare(String(a.approvedAt)) || Number(b.version) - Number(a.version))
      for (const plan of plans) {
        if ([...results.values()].every(r => r.source)) break
        const detail = await getPlan(plan.id, signal)
        for (const vehicle of due) {
          const result = results.get(String(vehicle.id))
          if (result.source) continue
          const a = vehicle.actualPosition
          const row = (detail.placements ?? []).find(p => String(p.reservationVehicleId) === String(vehicle.id))
          const matches = row && a && a.deckId != null && a.xMm != null && a.yMm != null
            && a.rotationDeg != null && Number(row.vesselDeckId) === Number(a.deckId)
            && Number(row.xMm) === Number(a.xMm) && Number(row.yMm) === Number(a.yMm)
            && Number(row.rotationDeg ?? 0) === Number(a.rotationDeg)
          const validation = detail.validationResult
          const proof = validation?.routeProof
          const event = proof?.events?.find(e => String(e.reservationVehicleId) === String(vehicle.id)
            && String(e.stopId) === String(stopId) && e.action === 'UNLOAD')
          const bound = validation?.valid === true && proof && String(proof.planId) === String(plan.id)
            && Number(proof.planRevision) === Number(detail.revision)
          const eventMatches = event?.verified === true && matches && Number(event.xMm) === Number(a.xMm)
            && Number(event.yMm) === Number(a.yMm) && Number(event.rotationDeg) === Number(a.rotationDeg)
          const reason = !matches ? 'POSITION_MISMATCH_OR_ABSENT' : !bound ? 'PROOF_INVALID_OR_UNBOUND'
            : !event ? 'UNLOAD_EVENT_MISSING' : !eventMatches ? 'UNLOAD_EVENT_MISMATCH' : 'FOUND'
          result.checkedPlans.push({ planId: plan.id, stopId: visit.id, eventSequence: event?.eventSequence ?? null, reason })
          if (matches) result.reason = reason
          if (reason === 'FOUND') result.source = {
            planId: plan.id, revision: detail.revision, status: plan.status, proof, event,
            savedDecks: detail.inputSnapshot?.decks, validation,
          }
        }
      }
    } catch (error) {
      if (signal?.aborted) throw error
      for (const result of results.values()) if (!result.source) {
        result.reason = 'PROOF_LOOKUP_FAILED'
        result.checkedPlans.push({ stopId: visit.id, reason: 'PROOF_LOOKUP_FAILED' })
      }
    }
  }
  return { ...scene, vehicles: (scene.vehicles ?? []).map(v => {
    const result = results.get(String(v.id))
    return result ? { ...v, unloadRoute: result } : v
  }) }
}
