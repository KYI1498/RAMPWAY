import test from 'node:test'
import assert from 'node:assert/strict'
import { stepNavigation } from '../src/views/admin/operationStepNavigation.js'

const flow = {
  steps: ['배치 생성', '배치 확정', '운항 시작', '램프 개방', '승선 개방', '승선 완료', '램프 폐쇄', '출항'],
  index: 3,
}

test('완료된 확정 단계는 서버 조건에 따라 새 초안 또는 조회로 이동한다', () => {
  assert.deepEqual(stepNavigation({ flow, index: 1, canRevise: true }), { kind: 'revise' })
  assert.deepEqual(stepNavigation({ flow, index: 1, canRevise: false }), { kind: 'review' })
})

test('승선 중 열린 램프 단계는 중복 개방 없이 조회한다', () => {
  assert.deepEqual(stepNavigation({ flow: { ...flow, index: 5 }, index: 3 }), { kind: 'review' })
})

test('미래 단계는 건너뛸 수 없고 현재 단계만 실행할 수 있다', () => {
  assert.equal(stepNavigation({ flow: { ...flow, index: 5 }, index: 7 }), null)
  assert.deepEqual(stepNavigation({ flow, index: 3 }), { kind: 'current' })
})

test('완료된 생성 단계는 허용된 경우에만 새 생성으로 이동한다', () => {
  assert.deepEqual(stepNavigation({ flow, index: 0, canRestart: true }), { kind: 'generate' })
  assert.deepEqual(stepNavigation({ flow, index: 0, canRestart: false }), { kind: 'review' })
})
