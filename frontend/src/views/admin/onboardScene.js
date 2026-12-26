// 1. 화면 · onboardScene
// Three.js에 전달할 승선 차량만 서버 상태로 고른다. 이 파일은 D3 갑판 렌더러가 아니다.
export function onboardScene(vehicles, stopOrder) {
  const loaded = vehicles.filter(v => v.status === 'LOADED')
  return {
    loaded: loaded.map(v => ({
      ...v,
      onboardAction: Number(v.alightingStopOrder) === Number(stopOrder) ? 'UNLOAD_HERE' : 'STAY_ON_BOARD',
    })),
    incoming: vehicles.filter(v => ['RESERVED', 'CHECKED_IN'].includes(v.status)
      && Number(v.boardingStopOrder) === Number(stopOrder)
      && Number(v.alightingStopOrder) > Number(stopOrder)),
  }
}

export function onboardSceneVehicles(vehicles, stopOrder) {
  return onboardScene(vehicles, stopOrder).loaded.flatMap(v => {
    if (v.onboardPositionVerified === true && v.onboardPosition != null) return [v]
    const fallback = v.onboardPosition ?? v.actualPosition ?? v.plannedPosition
    if (fallback && fallback.xMm != null && fallback.yMm != null) {
      return [{ ...v, onboardPosition: fallback }]
    }
    return []
  })
}

// Older servers may not return onboardPosition. Compare read-only approved plan
// rows with the recorded position before exposing any coordinates to the viewer.
export async function resolveOnboardPositions(scene, stopId, signal, getPlans, getPlan) {
  const loaded = (scene.vehicles ?? []).filter(v => v.status === 'LOADED')
  if (!loaded.some(v => v.onboardPositionVerified == null)) return scene
  const route = scene.route ?? []
  const stop = route.find(s => String(s.id) === String(stopId))
  if (!stop) return scene
  const visits = route.filter(s => Number(s.stopOrder) <= Number(stop.stopOrder))
    .sort((a, b) => Number(b.stopOrder) - Number(a.stopOrder))
  const positions = new Map()
  for (const visit of visits) {
    const response = await getPlans(visit.id, signal)
    const plans = (response.content ?? []).filter(p =>
      ['APPROVED', 'SUPERSEDED'].includes(p.status) && p.approvedAt != null)
      .sort((a, b) => String(b.approvedAt).localeCompare(String(a.approvedAt)) || Number(b.version) - Number(a.version))
    for (const plan of plans) {
      if (loaded.every(v => positions.has(String(v.id)))) break
      const detail = await getPlan(plan.id, signal)
      for (const row of detail.placements ?? []) {
        const key = String(row.reservationVehicleId)
        if (!positions.has(key)) positions.set(key, row)
      }
    }
    if (loaded.every(v => positions.has(String(v.id)))) break
  }
  return {
    ...scene,
    vehicles: (scene.vehicles ?? []).map(vehicle => {
      if (vehicle.status !== 'LOADED' || vehicle.onboardPositionVerified != null) return vehicle
      const row = positions.get(String(vehicle.id))
      const actual = vehicle.actualPosition
      const matches = row && actual && actual.deckId != null && actual.xMm != null && actual.yMm != null
        && actual.rotationDeg != null && Number(actual.deckId) === Number(row.vesselDeckId)
        && Number(actual.xMm) === Number(row.xMm) && Number(actual.yMm) === Number(row.yMm)
        && Number(actual.rotationDeg) === Number(row.rotationDeg)
      const fallbackPos = actual?.xMm != null && actual?.yMm != null
        ? actual
        : row
          ? {
              deckId: row.vesselDeckId,
              xMm: row.xMm,
              yMm: row.yMm,
              rotationDeg: row.rotationDeg,
              loadingOrder: row.loadingOrder,
              unloadingOrder: row.unloadingOrder,
            }
          : null
      return {
        ...vehicle,
        onboardPositionVerified: Boolean(matches),
        onboardPosition: matches
          ? {
              deckId: row.vesselDeckId,
              xMm: row.xMm,
              yMm: row.yMm,
              rotationDeg: row.rotationDeg,
              loadingOrder: row.loadingOrder,
              unloadingOrder: row.unloadingOrder,
            }
          : fallbackPos,
      }
    }),
  }
}
