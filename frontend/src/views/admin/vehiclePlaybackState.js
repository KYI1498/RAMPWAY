// 1. 화면 · vehiclePlaybackState
// 실제 운항에서는 현재 기항지의 미승선 차량만 승선시킨다.
export function isBoardingPlaybackCandidate(vehicle, { sample, stopOrder, boarded, demo }) {
  if (['LOADED', 'UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(vehicle.status)) return false
  if (!sample && (stopOrder == null || vehicle.boardingStopOrder == null
    || Number(vehicle.boardingStopOrder) !== stopOrder)) return false
  return !demo || !boarded.has(vehicle.id)
}

export function isUnloadingPlaybackCandidate(vehicle, { sample, stopOrder, boarded, unloaded, demo }) {
  if (['UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(vehicle.status)) return false
  if (!sample && (stopOrder == null || vehicle.alightingStopOrder == null
    || Number(vehicle.alightingStopOrder) !== stopOrder)) return false
  return demo ? boarded.has(vehicle.id) && !unloaded.has(vehicle.id) : vehicle.status === 'LOADED'
}
