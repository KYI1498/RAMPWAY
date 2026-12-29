// 수동 저장의 경로 오류는 해당 차량을 선택해 수정할 수 있도록 안내한다.
export function manualPlacementFeedback(error) {
  const response = error?.response
  if (response?.status !== 409 || response.data?.code !== 'PLACEMENT_INVALID') return null

  const detail = response.data.detail ?? ''
  const match = detail.match(/(BOARDING|UNLOADING)_PATH_UNVERIFIED:(\d+)/)
  if (match) {
    const action = match[1] === 'BOARDING' ? '승선' : '하선'
    return {
      vehicleId: match[2],
      message: `차량 ${match[2]}의 ${action} 경로를 검증하지 못했습니다. 다른 차량과 600mm 간격 및 통로를 확인해 위치를 조정한 뒤 다시 저장해 주세요. 원본 계획은 유지됩니다.`,
    }
  }
  const reasons = {
    VEHICLE_CLEARANCE: '차량 간 최소 600mm 간격을 확인해 주세요.',
    BOUNDARY_HEIGHT_OR_CASING: '갑판 경계, 높이 제한과 중앙 케이싱을 확인해 주세요.',
    WEIGHT_OR_GROUP: '갑판 중량과 차량 그룹 제한을 확인해 주세요.',
  }
  const reason = Object.keys(reasons).find(key => detail.includes(key))
  return reason ? { vehicleId: null, message: reasons[reason] + ' 원본 계획은 유지됩니다.' } : null
}

// 1. 배치 API 오류를 사용자 안내로 변환
// 1. 배치 생성 API가 반환한 오류를 화면 안내 문구로 변환한다.
// 물리 램프 검증 차단 원인을 운영자에게 안내한다.
export function placementValidationReason(reason) {
  if (reason === 'PHYSICAL_RAMP_GEOMETRY_UNAVAILABLE') {
    return '물리 램프 제원이 확인되지 않아 운영 배치를 확정할 수 없습니다. 램프 실측값과 경로 검증 상태를 확인해 주세요.'
  }
  return reason || '검증 결과의 오류 항목을 확인한 뒤 다시 저장해 주세요.'
}

export function placementGenerationError(error) {
  const response = error.response
  const code = response?.data?.code

  if (code === 'UNMAPPED_VEHICLE_TYPE') {
    return response.data?.detail || '배치 유형이 등록되지 않은 차량이 있습니다. 차량 모델과 제원을 확인해 주세요.'
  }

  if (code === 'NO_READY_VEHICLES' || code === 'INVALID_VEHICLE_SET') {
    return response.data?.detail || '운영 배치 좌표가 없습니다. 차량 체크인·계근 후 운영 배치를 다시 생성해 주세요.'
  }

  // 2. 탐색 실패는 백엔드가 제공한 진단 내용을 우선 표시한다.
  if (code === 'NO_VALID_PLAN_FOUND') {
    return response.data?.detail
      ?? '현재 조건에서 배치 가능한 해를 찾지 못했습니다. 차량과 갑판 조건을 확인해 주세요.'
  }

  // 3. 확정 차량 목록과 선박 제원 오류는 확인할 항목을 안내한다.
  if (code === 'INCOMPLETE_MANIFEST') {
    return '백엔드에서 완전한 확정 차량 목록을 받지 못해 배치 생성을 중단했습니다. 운항일·항차의 예약 및 차량 상태를 확인해 주세요.'
  }
  if (code?.includes('STERN40') || code === 'SYNTHETIC_VESSEL_MARKER_REQUIRED') {
    return `선박·갑판 제원을 배치 계약과 대조해 주세요. 오류 코드: ${code}`
  }

  // 4. 그 외에는 서버 응답, 요청 오류, 연결 오류 순서로 표시한다.
  return response?.data?.detail
    ?? response?.data?.message
    ?? error.message
    ?? (response ? `배치 실행 실패 · HTTP ${response.status}` : '백엔드에 연결할 수 없습니다.')
}
