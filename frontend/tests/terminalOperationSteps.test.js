import test from 'node:test'
import assert from 'node:assert/strict'
import { operationSteps } from '../src/views/admin/operationSteps.js'

const currentStop = { id: 3, status: 'ARRIVED' }
const input = { progress: { currentStop, nextStop: null }, stopId: 3,
  stop: { id: 3, stopOrder: 3 }, rows: [], rampOpen: true, rampFinalized: false }

test('실제 마지막 기항지는 하선 후 램프 폐쇄와 운항 종료로 진행한다', () => {
  assert.equal(operationSteps({ ...input, rows: [{ action: 'unload' }] }).action, 'unload')
  assert.equal(operationSteps(input).action, 'ramp-close')
  const done = operationSteps({ ...input, rampOpen: false, rampFinalized: true })
  assert.equal(done.action, 'FINISH')
  assert.deepEqual(done.steps, ['기항지 도착', '램프 개방', '하선 처리', '램프 폐쇄', '운항 종료'])
})
test('다음 기항지가 있으면 종료하지 않는다', () => {
  const flow = operationSteps({ ...input, progress: { currentStop, nextStop: { id: 4 } } })
  assert.notEqual(flow.action, 'FINISH')
})
