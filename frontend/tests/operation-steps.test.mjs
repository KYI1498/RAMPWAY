import test from 'node:test'
import assert from 'node:assert/strict'
import { operationSteps } from '../src/views/admin/operationSteps.js'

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
