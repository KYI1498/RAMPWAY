// 1. 화면 · operationStepNavigation
// 완료 단계는 조회할 수 있지만 실제 상태 전이는 서버가 허용한 작업만 실행한다.
export function stepNavigation({ flow, index, canRestart, canRevise }) {
  if (!flow || !Number.isInteger(index) || index < 0 || index >= flow.steps.length) return null
  if (index === flow.index) return { kind: 'current' }
  if (index > flow.index) return null
  if (['배치 생성', '재배치'].includes(flow.steps[index]) && canRestart) return { kind: 'generate' }
  if (flow.steps[index] === '배치 확정' && canRevise) return { kind: 'revise' }
  return { kind: 'review' }
}
