// 1. 예약 화면의 전화번호 형식과 운항 구간 키 구성
// 1. 입력한 전화번호에서 숫자만 추출해 지역번호와 나머지 번호를 구분한다.
export function formatPhoneNumber(value) {
  const digits = String(value ?? '').replace(/\D/g, '').slice(0, 11)
  if (digits.startsWith('02')) {
    if (digits.length <= 2) return digits
    if (digits.length <= 6) return `02-${digits.slice(2)}`
    return `02-${digits.slice(2, -4)}-${digits.slice(-4)}`
  }
  if (digits.length <= 3) return digits
  if (digits.length <= 7) return `${digits.slice(0, 3)}-${digits.slice(3)}`
  return `${digits.slice(0, 3)}-${digits.slice(3, -4)}-${digits.slice(-4)}`
}

// 2. 같은 항차에서도 승하선 구간이 다르면 수용량 조회 키를 구분한다.
export function tripKey(trip) {
  return `${trip.id}:${trip.boardingStopId}:${trip.alightingStopId}`
}

// 백엔드의 구간별 수용량과 현재 예약 인원을 함께 확인한다.
export function bookingCapacityState(capacity, passengerCount, vehicleCount) {
  const enoughPassengers = Number(capacity.remainingPassengers) >= Number(passengerCount)
  const enoughVehicles = Number(capacity.remainingVehicles) >= Number(vehicleCount)
  return {
    state: capacity.available === true && enoughPassengers && enoughVehicles ? 'available' : 'unavailable',
    reason: capacity.failureReason,
    remainingPassengers: capacity.remainingPassengers,
    remainingVehicles: capacity.remainingVehicles,
  }
}
