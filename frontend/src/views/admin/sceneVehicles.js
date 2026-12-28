// 1. 배치 좌표와 선내 차량을 3D 표시 데이터로 변환
import { resolveSceneVisualModel } from './sceneVisualModel.js'
import { onboardSceneVehicles } from './onboardScene.js'
import { placementLayoutCoordinates } from './placementRevisionCoordinates.js'
import { resolveScenePosition } from './sceneDimensions.js'

// 1. 저장된 배치와 실제 선내 위치를 화면용 차량 데이터로 변환한다.
export function buildSceneVehicles({
  dimensions: current,
  plan,
  scene,
  currentStop,
  deckId,
  historical,
  showingOnboard,
  canShowOnboard,
  sceneMode,
}) {
  // 2. 배치 좌표와 당시 차량 정보를 예약 차량 ID로 연결한다.
  const placements = new Map((plan?.placements ?? []).map(row => [String(row.reservationVehicleId), row]))
  const savedVehicles = new Map((plan?.inputSnapshot?.vehicles ?? []).map(row => [String(row.id), row]))

  // 3. 과거 운항, 선내 위치, 현재 배치 순서로 표시할 데이터를 선택한다.
  let vehicles = scene?.vehicles ?? []
  if (historical && plan) {
    vehicles = [...placements].map(([id, row]) => ({
      ...savedVehicles.get(id),
      ...row,
      id,
      status: savedVehicles.get(id)?.status ?? null,
      actualWeightKg: savedVehicles.get(id)?.actualWeightKg ?? row.weightKg,
      plannedPosition: { ...row, deckId: row.vesselDeckId },
    }))
  } else if (showingOnboard) {
    vehicles = onboardSceneVehicles(vehicles, currentStop?.stopOrder)
  }

  // 4. 자동 보기에서는 실제 선내에 남은 차량도 표시한다.
  const visibleVehicles = [...vehicles]
  if (sceneMode === 'auto' && canShowOnboard && !showingOnboard && !historical) {
    const present = new Set(visibleVehicles.filter(v => v.plannedPosition).map(v => String(v.id)))
    for (const vehicle of onboardSceneVehicles(scene?.vehicles ?? [], currentStop?.stopOrder)) {
      if (!present.has(String(vehicle.id))) {
        visibleVehicles.push({ ...vehicle, useOnboardPosition: true })
      }
    }
  }

  // 5. 좌표와 상태를 확인한 뒤 3D 장면에 필요한 형식으로 변환한다.
  return visibleVehicles.flatMap(vehicle => {
    // 배치 계획은 하선 후 구간이다. 현재 기항지에서 내릴 차량을 신규 승선 차량과 겹쳐 그리지 않는다.
    const dueForUnload = !historical && vehicle.status === 'LOADED'
      && Number(vehicle.alightingStopOrder) <= Number(currentStop?.stopOrder)
    const useOnboardPosition = showingOnboard || dueForUnload || vehicle.useOnboardPosition === true
    const position = useOnboardPosition ? vehicle.onboardPosition : vehicle.plannedPosition
    if (!position || Number(position.deckId) !== Number(deckId) || position.xMm == null || position.yMm == null) {
      return []
    }
    const x = Number(position.xMm)
    const second = Number(position.yMm)
    if (!Number.isFinite(x) || !Number.isFinite(second)) return []

    const rawRotation = position.rotationDeg ?? position.rotation_deg
    const rotation = rawRotation == null ? 0 : Number(rawRotation)
    if (!Number.isFinite(rotation)) return []

    const measured = Number(vehicle.actualWeightKg ?? vehicle.actual_weight_kg)
    const actualWeightKg = Number.isFinite(measured) && measured > 0 ? measured : null
    const status = vehicle.status ?? vehicle.vehicleStatus ?? null
    if (['UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(status)) return []

    const planPlacement = useOnboardPosition ? null : placements.get(String(vehicle.id))
    const visual = resolveSceneVisualModel(vehicle.visualModelKey)
    return [{
      ...vehicle,
      id: String(vehicle.id),
      plate: vehicle.plateNumber,
      type: vehicle.vehicleType,
      visualModelKey: vehicle.visualModelKey ?? null,
      modelKey: visual.modelKey,
      visualModelIssue: visual.issue,
      actualWeightKg,
      status,
      scenePosition: position,
      loadingOrder: planPlacement?.loadingOrder ?? position.loadingOrder ?? vehicle.loadingOrder ?? null,
      unloadingOrder: planPlacement?.unloadingOrder ?? position.unloadingOrder ?? vehicle.unloadingOrder ?? null,
      locked: useOnboardPosition || historical || status === 'LOADED' || Boolean(planPlacement?.isFixed),
      placement: {
        ...resolveScenePosition(current, ...placementLayoutCoordinates(current, x, second)),
        rotationDeg: 0,
      },
      order: position.loadingOrder == null ? undefined : Number(position.loadingOrder),
    }]
  })
}
