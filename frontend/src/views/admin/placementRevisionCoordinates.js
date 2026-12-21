// Convert Three.js deck coordinates back to the API's deck-local millimetres.
export function placementRevisionRows(items, dimensions, deckId) {
  return items.map(item => ({
    reservationVehicleId: Number(item.id),
    deckId: Number(deckId),
    xMm: dimensions.stern40 ? item.zMm + dimensions.deckWidthMm / 2 : item.xMm + dimensions.deckLengthMm / 2,
    yMm: dimensions.stern40 ? dimensions.deckLengthMm / 2 - item.xMm : item.zMm + dimensions.deckWidthMm / 2,
    rotationDeg: 0,
    isFixed: item.status === 'LOADED' || Boolean(item.locked),
    loadingOrder: item.loadingOrder ?? null,
    unloadingOrder: item.unloadingOrder ?? null,
  }))
}
