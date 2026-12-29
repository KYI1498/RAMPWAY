// 예약이 없는 항차는 전체 운항 순서를 유지한다. 선택 중인 기항지는 항상 표시한다.
export function bookedRouteStops(stops, lastBookedOrder, selectedStopId) {
  if (!Array.isArray(stops)) return []
  const last = Number(lastBookedOrder)
  if (!Number.isInteger(last) || last < 1) return stops
  return stops.filter(stop => Number(stop.stopOrder) <= last
    || String(stop.id) === String(selectedStopId))
}

// 이전 백엔드 응답에는 범위 필드가 없으므로 DB에서 받은 차량의 도착 순서를 사용한다.
export function bookedStopOrder(scene) {
  if (!scene) return null
  if (Object.hasOwn(scene, 'lastBookedStopOrder')) return scene.lastBookedStopOrder
  const orders = (scene.vehicles ?? [])
    .map(vehicle => Number(vehicle.alightingStopOrder))
    .filter(order => Number.isInteger(order) && order > 0)
  return orders.length ? Math.max(...orders) : null
}
