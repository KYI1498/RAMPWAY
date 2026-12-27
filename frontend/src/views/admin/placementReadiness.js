// 저장된 갑판과 좌표가 있는 차량이 하나라도 있어야 검증을 시작할 수 있다.
export function hasStoredPlacementCoordinates(plan) {
  return Array.isArray(plan?.placements) && plan.placements.some(row => row && (
    (row.vesselDeckId ?? row.deckId) != null
    && row.xMm != null && row.yMm != null
    && Number.isFinite(Number(row.xMm)) && Number.isFinite(Number(row.yMm))
  ))
}
