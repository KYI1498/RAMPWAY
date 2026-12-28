// 1. 화면 · voyageOperationActions
export function voyageActions(progress, selectedStopId) {
  if (!progress) return []
  const current = progress.currentStop
  const next = progress.nextStop
  if (progress.status === 'SCHEDULED' && next) return [{ action: 'START', stopId: next.id, label: '운항 시작' }]
  if (progress.status === 'SAILING' && next) return [{ action: 'ARRIVE', stopId: next.id, label: '다음 기항지 도착' }]
  if (!current || String(current.id) !== String(selectedStopId)) return []
  if (current.status === 'ARRIVED' && !next) return [{ action: 'FINISH', stopId: current.id, label: '운항 종료' }]
  if (current.status === 'ARRIVED' && current.boardingAllowed)
    return [{ action: 'OPEN_BOARDING', stopId: current.id, label: '승선 개방' }]
  if (current.status === 'BOARDING' && next)
    return [{ action: 'DEPART', stopId: current.id, label: '출항' }]
  if (current.status === 'BOARDING' && !next)
    return [{ action: 'FINISH', stopId: current.id, label: '운항 종료' }]
  return []
}

export function vehicleActions(progress, selectedStopId, stops, vehicles, plan) {
  const current = progress?.currentStop
  if (!current || String(current.id) !== String(selectedStopId)) return []
  const stop = stops.find(item => String(item.id) === String(current.id))
  if (!stop) return []
  const approved = plan?.status === 'APPROVED' && String(plan.voyageStopId) === String(current.id)
  const placed = new Set((plan?.placements ?? []).map(row => String(row.reservationVehicleId)))
  return vehicles.flatMap(vehicle => {
    if (vehicle.status === 'LOADED' && Number(vehicle.alightingStopOrder) === Number(stop.stopOrder)
      && ['ARRIVED', 'BOARDING'].includes(current.status))
      return [{ id: vehicle.id, action: 'unload', enabled: current.alightingAllowed !== false }]
    if (vehicle.status === 'CHECKED_IN' && Number(vehicle.boardingStopOrder) === Number(stop.stopOrder)
      && current.status === 'BOARDING' && current.boardingAllowed)
      return [{ id: vehicle.id, action: 'load', enabled: approved && placed.has(String(vehicle.id))
        && vehicle.actualWeightKg != null && vehicle.yardState !== 'TEMP_EXIT' }]
    return []
  })
}
// 실제 램프와 하선 완료를 확인한 뒤에만 다음 차량 작업을 허용한다.
export function canProcessVehicle(item, rampOpen, rows) {
  return Boolean(item?.enabled && rampOpen
    && (item.action === 'unload' || !rows.some(row => row.action === 'unload')))
}

// 하선 순서는 현재 기항지의 새 계획이 없을 때도 이전 승인 좌표에서 읽는다.
export function operationOrder(vehicle, action, placement) {
  const position = action === 'unload' ? vehicle?.onboardPosition : null
  const value = action === 'load'
    ? placement?.loadingOrder
    : position?.unloadProofOrder ?? position?.unloadingOrder ?? placement?.unloadingOrder
  return value == null || !Number.isFinite(Number(value)) ? Number.MAX_SAFE_INTEGER : Number(value)
}

// 서로 다른 승인 계획의 actionOrder는 직접 비교할 수 없다.
export function orderUnloadBatch(rows, vehicles) {
  const byId = new Map(vehicles.map(v => [String(v.id), v.onboardPosition]))
  const orders = rows.map(row => ({ row, proof: byId.get(String(row.id)) }))
  if (orders.some(({ proof }) => !Number.isInteger(proof?.unloadProofOrder)
    || proof.unloadProofOrder < 1 || !Number.isInteger(proof?.unloadProofPlanId)))
    return { error: '일부 차량의 승인 하선 proof 순서를 확인할 수 없습니다. 실제 좌표와 승인 계획을 확인해 주세요.' }
  if (new Set(orders.map(({ proof }) => proof.unloadProofPlanId)).size > 1)
    return { error: '하선 proof 원본 계획이 여러 개입니다. 계획별 순번을 직접 비교할 수 없어 전체 하선을 중단합니다.' }
  if (new Set(orders.map(({ proof }) => proof.unloadProofOrder)).size !== orders.length)
    return { error: '승인 하선 proof 순번이 중복됩니다. 계획을 확인해 주세요.' }
  return { rows: orders.sort((a, b) => a.proof.unloadProofOrder - b.proof.unloadProofOrder).map(x => x.row) }
}
export const placementWorkflowSteps = [
  '배치 생성', '배치 확정', '운항 시작', '승선 완료', '출항',
  '다음 기항지 도착', '하선 처리', '다음 배치 생성',
]

// 안내만 계산하며 운영 요청이나 상태 변경은 실행하지 않는다.
export function placementWorkflowGuide(progress, selectedStopId, stops, plan, rows, vehicles = []) {
  if (!progress) return null
  const current = progress.currentStop
  const next = progress.nextStop
  const name = id => stops.find(stop => String(stop.id) === String(id))?.portName ?? '해당 기항지'
  const result = (index, nextAction) => ({ index, current: placementWorkflowSteps[index], nextAction })
  if (progress.status === 'SCHEDULED' && next) {
    if (String(selectedStopId) !== String(next.id))
      return { index: null, current: '운항 시작 전', nextAction: name(next.id) + ' 선택 후 배치 상태 확인' }
    if (plan?.status === 'APPROVED') return result(2, '운항 시작 후 차량별 승선 완료')
    if (plan?.status === 'DRAFT') return result(1, '배치 확정')
    return result(0, '배치 생성')
  }
  if (progress.status === 'SAILING' && next) return result(5, name(next.id) + ' 도착 처리')
  if (!current) return null
  if (String(current.id) !== String(selectedStopId))
    return { index: null, current: name(current.id) + ' 체류 중', nextAction: '현재 기항지 선택' }
  const stop = stops.find(item => String(item.id) === String(selectedStopId))
  if (stop && vehicles.some(v => v.status === 'CHECKED_IN' && Number(v.boardingStopOrder) < Number(stop.stopOrder)))
    return { index: null, current: '이전 기항지 승선 상태 확인', nextAction: '이전 기항지의 승선·운항 처리 내역 확인' }
  if (rows.some(row => row.action === 'unload')) return result(6, '하선 대상 차량 처리')
  if (current.status === 'ARRIVED')
    return result(7, current.boardingAllowed ? '승선 개방 후 다음 배치 상태 확인' : '마지막 기항지 처리 확인')
  if (current.status === 'BOARDING') {
    if (plan?.status === 'DRAFT') return result(1, '현재 기항지 배치 확정')
    if (rows.some(row => row.action === 'load')) {
      if (plan?.status !== 'APPROVED') return result(current.id === stops[0]?.id ? 0 : 7, '현재 입력으로 배치 생성')
      return result(3, '신규 차량별 승선 완료')
    }
    return next ? result(4, '출항 처리') : { index: null, current: '마지막 기항지', nextAction: '운항 종료 확인' }
  }
  return null
}


// 예정 항차의 첫 기항지는 운항 시작 전에 배치안을 준비한다.
export function scheduledPlacementControls(progress, stop, plan, ready) {
  if (!progress || progress.status !== 'SCHEDULED' || !stop || Number(stop.stopOrder) !== 1
    || String(progress.nextStop?.id) !== String(stop.id)) return null
  const selectedPlan = plan && String(plan.voyageStopId) === String(stop.id) ? plan : null
  return {
    canGenerate: Boolean(ready && !plan),
    canApprove: Boolean(ready && selectedPlan?.status === 'DRAFT'),
    planStatus: selectedPlan?.status ?? null,
  }
}
