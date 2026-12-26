// 1. 화면 · notificationPresentation
export function presentBoardingAlerts(value) {
  if (!Array.isArray(value)) return []
  return value.flatMap(alert => {
    const call = alert?.current
    const stop = Number(alert?.stopId)
    if (!call || !Number.isSafeInteger(stop) || stop <= 0 || !call.plateNumber) return []
    const titles = {
      ENTERED: '번호판 인식 · 승선 확인 필요',
      REMINDER_2: '승선 3회 안내 · 현장 확인 필요',
      NO_SHOW_ALERTED: '재안내 종료 · 현장 확인 필요',
    }
    if (!titles[call.phase]) return []
    return [{
      id: `boarding-${stop}-${call.vehicleId}-${call.calledAt ?? ''}`,
      title: titles[call.phase],
      detail: `${call.plateNumber} · 기항지 ${stop} · 승선 순서 ${call.loadingOrder}번`,
      time: call.calledAt,
      timeLabel: '호출 시각',
      to: { name: 'field-admin', query: { section: 'boarding', stopId: String(stop) } },
    }]
  })
}

export function presentPendingRefunds(refunds) {
  if (!Array.isArray(refunds)) return []
  return refunds.filter(row => row.refundStatus === 'REQUESTED').map(row => ({
    id: `refund-${row.id}`,
    title: '환불 처리 대기',
    detail: `결제 ${row.paymentId}`,
    time: row.requestedAt,
    timeLabel: '요청 시각',
    to: { name: 'super-admin', query: { section: 'payments', filter: '처리 대기' } },
  }))
}
