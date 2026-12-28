// 명시적으로 선택한 기항지를 우선하고, 없으면 운영 중인 기항지를 선택한다.
export function preferredBoardingStop(stops, requestedId = null) {
  const requested = requestedId == null || requestedId === '' ? null
    : stops.find(stop => String(stop.voyageStopId ?? stop.id) === String(requestedId))
  return requested
    ?? stops.find(stop => stop.stopStatus === 'BOARDING' || stop.status === 'BOARDING')
    ?? stops.find(stop => stop.stopStatus === 'ARRIVED' || stop.status === 'ARRIVED')
    ?? stops[0]
    ?? null
}

// 실제 입항 여부와 최종 권한은 서버가 확인한다.
export function canRequestBoarding(stop) {
  return Boolean(stop && stop.stopStatus === 'BOARDING' && !stop.actualDepartureAt)
}
