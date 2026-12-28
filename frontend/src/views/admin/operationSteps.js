// 1. 화면 · operationSteps
// Derive the next action from server state and the existing operation guards.
export function operationStepLabels(stop) {
  return Number(stop?.stopOrder ?? 1) === 1
    ? ['배치 생성', '배치 확정', '운항 시작', '램프 개방', '승선 개방', '승선 완료', '램프 폐쇄', '출항']
    : ['기항지 도착', '램프 개방', '하선 처리', '승선 개방', '재배치', '배치 확정', '승선 완료', '램프 폐쇄', '출항']
}

// 조회가 끝나기 전에도 단계는 표시하고 실행할 작업은 지정하지 않는다.
export function operationPlaceholder(stop, hint) {
  return { steps: operationStepLabels(stop), index: -1, action: null, hint }
}

export function operationSteps({ progress, stopId, stop, plan, rows, rampOpen, rampFinalized }) {
  if (!progress || !stop) return null
  const first = Number(stop.stopOrder) === 1
  const steps = operationStepLabels(stop)
  const result = (index, action, hint) => ({ steps, index, action, hint })
  const current = progress.currentStop
  const next = progress.nextStop
  if (current && !next) steps[steps.length - 1] = '운항 종료'
  const samePlan = String(plan?.voyageStopId ?? '') === String(stopId)
  const status = samePlan ? plan?.status : null
  if (progress.status === 'SCHEDULED' && first)
    return status === 'APPROVED' ? result(2, 'START', '운항을 시작하세요.')
      : status === 'DRAFT' ? result(1, 'approve', '배치안을 확정하세요.')
        : result(0, 'generate', '첫 기항지 배치안을 생성하세요.')
  if (progress.status === 'SAILING' && next) {
    if (String(next.id) !== String(stopId)) return null
    return result(0, 'ARRIVE', '다음 기항지 도착을 처리하세요.')
  }
  if (!current || String(current.id) !== String(stopId)) return null
  if (current.status === 'ARRIVED') {
    if (!rampOpen && !rampFinalized) return result(first ? 3 : 1, 'ramp-open', '램프를 개방하세요.')
    if (rows.some(r => r.action === 'unload')) return result(first ? 5 : 2, 'unload', '하선 차량을 먼저 처리하세요.')
    if (!next && !rampFinalized) return result(steps.length - 2, 'ramp-close', '마지막 기항지의 램프를 폐쇄하세요.')
    if (next && current.boardingAllowed) return result(first ? 4 : 3, 'OPEN_BOARDING', first ? '승선을 개방하세요.' : '승선을 개방하면 재배치가 실행됩니다.')
    return result(steps.length - 1, 'FINISH', '마지막 기항지 처리를 확인하세요.')
  }
  if (current.status !== 'BOARDING') return null
  if (rows.some(r => r.action === 'unload')) return result(first ? 5 : 2, 'unload', '하선 차량을 먼저 처리하세요.')
  if (!rampFinalized && status === 'DRAFT') return result(first ? 1 : 5, 'approve', '새 배치안을 확정하세요.')
  if (!rampFinalized && !status) return result(first ? 0 : 4, 'generate', '현재 기항지 배치안을 생성하세요.')
  if (!rampOpen && !rampFinalized) return result(first ? 3 : 1, 'ramp-open', '램프를 개방하세요.')
  if (rows.some(r => r.action === 'load')) return result(first ? 5 : 6, 'load', '승선 순서에 따라 차량을 처리하세요.')
  if (!rampFinalized) return result(first ? 6 : 7, 'ramp-close', '승선 완료 후 램프를 폐쇄하세요.')
  return result(steps.length - 1, next ? 'DEPART' : 'FINISH', next ? '출항을 처리하세요.' : '운항을 종료하세요.')
}
