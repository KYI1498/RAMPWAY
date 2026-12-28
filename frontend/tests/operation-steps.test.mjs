import test from 'node:test'
import assert from 'node:assert/strict'
import { operationSteps, operationPlaceholder } from '../src/views/admin/operationSteps.js'

test('마지막 기항지는 하선과 램프 폐쇄 후 운항 종료를 안내한다', () => {
  const final = {
    progress: { status: 'BOARDING', currentStop: { id: 2, status: 'ARRIVED' }, nextStop: null },
    stopId: 2, stop: { id: 2, stopOrder: 2 }, plan: null, rows: [], rampOpen: true, rampFinalized: false,
  }
  assert.equal(operationSteps({ ...final, rows: [{ action: 'unload' }] }).action, 'unload')
  assert.equal(operationSteps(final).action, 'ramp-close')
  const finished = operationSteps({ ...final, rampOpen: false, rampFinalized: true })
  assert.equal(finished.action, 'FINISH')
  assert.equal(finished.steps.at(-1), '운항 종료')
})

const base = { stopId: 2, stop: { id: 2, stopOrder: 2 }, rows: [],
  progress: { status: 'ARRIVED', currentStop: { id: 2, status: 'ARRIVED', boardingAllowed: true }, nextStop: { id: 3 } } }
test('중간 기항지는 램프 개방과 하선을 먼저 안내한다', () => {
  assert.equal(operationSteps(base).action, 'ramp-open')
  assert.equal(operationSteps({ ...base, rampOpen: true, rows: [{ action: 'unload' }] }).action, 'unload')
  assert.equal(operationSteps({ ...base, rampOpen: true }).action, 'OPEN_BOARDING')
})
test('배치 확정 후 승선과 램프 폐쇄, 출항을 안내한다', () => {
  const boarding = { ...base, rampOpen: true,
    progress: { ...base.progress, status: 'BOARDING', currentStop: { id: 2, status: 'BOARDING' } } }
  assert.equal(operationSteps({ ...boarding, plan: { voyageStopId: 2, status: 'DRAFT' } }).action, 'approve')
  const approved = { ...boarding, plan: { voyageStopId: 2, status: 'APPROVED' } }
  assert.equal(operationSteps({ ...approved, rows: [{ action: 'load' }] }).action, 'load')
  assert.equal(operationSteps(approved).action, 'ramp-close')
  assert.equal(operationSteps({ ...approved, rampOpen: false, rampFinalized: true }).action, 'DEPART')
})

test('조회 전과 다른 기항지 선택 시에도 단계는 보이고 실행은 막는다', () => {
  const first = operationPlaceholder(null, '조회하세요')
  assert.equal(first.steps[0], '배치 생성')
  assert.equal(first.action, null)
  assert.equal(first.index, -1)
  const next = operationPlaceholder({ stopOrder: 2 }, '기항지 확인')
  assert.ok(next.steps.includes('재배치'))
  assert.equal(next.action, null)
  assert.equal(operationSteps({ ...base, stopId: 99 }), null)
})
