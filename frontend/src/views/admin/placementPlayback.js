// 1. 화면 · placementPlayback
import { normalizeVehicleSpec } from './vehicleModelDefinitions.js'

// 시연은 조회된 배치의 복사본만 사용한다. 좌표와 제원을 재배정하지 않는다.
export function createPlacementPlayback({ dimensions, vehicles, plan, scenePlan, selectedPlanId }) {
  if (!dimensions || !selectedPlanId || !plan || !scenePlan
    || String(plan.id) !== String(selectedPlanId) || String(scenePlan.id) !== String(plan.id)) {
    return { error: '조회된 배치안이 없어 시연할 수 없어요. 먼저 실제 배치안을 조회해 주세요.' }
  }
  if (!vehicles?.length) return { error: '이 배치안에 표시할 차량이 없어요.' }
  const rows = []
  for (const vehicle of vehicles) {
    const spec = normalizeVehicleSpec(vehicle)
    const position = vehicle.placement
    if (![spec.lengthMm, spec.widthMm, spec.heightMm].every(value => Number.isFinite(value) && value > 0)
      || !position || ![position.xMm, position.zMm].every(Number.isFinite)
      || !(Number(vehicle.loadingOrder) > 0 && Number(vehicle.unloadingOrder) > 0)) {
      return { error: '차량 제원, 배치 좌표 또는 승하선 순서가 없는 차량이 있어 시연할 수 없어요.' }
    }
    rows.push({ ...spec, placement: { ...position }, status: 'CHECKED_IN', locked: false })
  }
  return {
    scene: JSON.parse(JSON.stringify({ dimensions, vehicles: rows, source: '조회된 배치 데이터' })),
  }
}
