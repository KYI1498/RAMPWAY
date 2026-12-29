// 현장 확인 대상은 서버가 반환한 호출 단계와 차량·기항지가 일치해야 한다.
export function fieldDecisionFor(vehicle, stopId, alerts) {
  if (vehicle?.status !== 'CHECKED_IN' || stopId == null) return null
  return (alerts ?? []).find(alert =>
    String(alert.stopId) === String(stopId)
    && String(alert.current?.vehicleId) === String(vehicle.reservationVehicleId)
    && ['REMINDER_2', 'NO_SHOW_ALERTED', 'ENTERED'].includes(alert.current?.phase)
  ) ?? null
}

export function canMarkNoShow(alert) {
  return ['REMINDER_2', 'NO_SHOW_ALERTED'].includes(alert?.current?.phase)
}
