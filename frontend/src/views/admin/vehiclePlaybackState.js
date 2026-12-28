// 1. 화면 · vehiclePlaybackState
// 실제 운항에서는 현재 기항지의 미승선 차량만 승선시킨다.
export function isBoardingPlaybackCandidate(vehicle, { stopOrder }) {
  if (['LOADED', 'UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(vehicle.status)) return false
  return stopOrder != null && vehicle.boardingStopOrder != null
    && Number(vehicle.boardingStopOrder) === Number(stopOrder)
}

export function isUnloadingPlaybackCandidate(vehicle, { stopOrder }) {
  if (['UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(vehicle.status)) return false
  return vehicle.status === 'LOADED' && stopOrder != null && vehicle.alightingStopOrder != null
    && Number(vehicle.alightingStopOrder) === Number(stopOrder)
}
