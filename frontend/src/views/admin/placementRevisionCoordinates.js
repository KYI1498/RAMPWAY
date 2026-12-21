// DB 경계가 0부터 시작하거나 중심 기준 음수 좌표여도 같은 중심을 사용한다.
export function deckCoordinateCenter(dimensions) {
  const points = dimensions.layout?.boundary
  const midpoint = (axis, fallback) => {
    const values = (points ?? []).map(point => point?.[axis]).filter(Number.isFinite)
    return values.length ? (Math.min(...values) + Math.max(...values)) / 2 : fallback
  }
  return dimensions.stern40
    ? { first: midpoint(0, dimensions.deckWidthMm / 2), second: midpoint(1, dimensions.deckLengthMm / 2) }
    : { first: midpoint(0, dimensions.deckLengthMm / 2), second: midpoint(1, dimensions.deckWidthMm / 2) }
}

// Convert Three.js deck coordinates back to the API's deck-local millimetres.
export function placementRevisionRows(items, dimensions, deckId) {
  const center = deckCoordinateCenter(dimensions)
  return items.map(item => ({
    reservationVehicleId: Number(item.id),
    deckId: Number(deckId),
    xMm: dimensions.stern40 ? item.zMm + center.first : item.xMm + center.first,
    yMm: dimensions.stern40 ? center.second - item.xMm : item.zMm + center.second,
    rotationDeg: 0,
    isFixed: item.status === 'LOADED' || Boolean(item.locked),
    loadingOrder: item.loadingOrder ?? null,
    unloadingOrder: item.unloadingOrder ?? null,
  }))
}
