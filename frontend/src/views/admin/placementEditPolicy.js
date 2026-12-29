// Editing creates a validated revision. An open ramp permits draft editing only.
export function placementEditRestriction({ plan, rampState, rampFinalized, readOnly = false, busy = false }) {
  if (readOnly) return '선적 현황은 조회 전용입니다. 배치안 화면을 선택해 주세요.'
  if (busy) return '배치 처리 중입니다. 완료 후 수정해 주세요.'
  if (!plan?.id) return '수정할 배치안을 먼저 선택해 주세요.'
  if (rampFinalized) return '램프가 최종 폐쇄되어 이 기항지의 배치를 수정할 수 없습니다.'
  if (plan.status === 'APPROVED' && plan.executionMode === 'VIRTUAL') return '가상 승인 계획은 운영 배치 수정 대상이 아닙니다.'
  if (plan.status === 'APPROVED') return rampState === 'CLOSED'
    ? '' : '승인 계획은 램프 폐쇄 후에만 원본을 보존한 새 초안으로 수정할 수 있습니다.'
  if (plan.status !== 'DRAFT') return '초안 또는 수정 가능한 승인 계획만 편집할 수 있습니다.'
  if (!['OPEN', 'CLOSED'].includes(rampState)) return '램프 동작이 끝난 후 초안을 수정해 주세요.'
  return ''
}
