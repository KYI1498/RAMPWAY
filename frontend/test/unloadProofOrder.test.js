import test from 'node:test'
import assert from 'node:assert/strict'
import { orderUnloadBatch } from '../src/views/admin/voyageOperationActions.js'

test('batch follows approved proof order and can resume with remaining vehicles', () => {
  const vehicles = [3, 1, 2].map(id => ({ id, onboardPosition: {
    unloadProofPlanId: 42, unloadProofOrder: 4 - id,
  } }))
  const rows = vehicles.map(v => ({ id: v.id, action: 'unload' }))
  assert.deepEqual(orderUnloadBatch(rows, vehicles).rows.map(r => r.id), [3, 2, 1])
  assert.deepEqual(orderUnloadBatch(rows.filter(r => r.id !== 3), vehicles.filter(v => v.id !== 3))
    .rows.map(r => r.id), [2, 1])
})

test('missing, duplicate and incomparable proofs stop the batch', () => {
  const rows = [{ id: 1 }, { id: 2 }]
  const vehicle = (id, plan, order) => ({ id, onboardPosition: { unloadProofPlanId: plan, unloadProofOrder: order } })
  assert.ok(orderUnloadBatch(rows, [vehicle(1, 42, 1)]).error)
  assert.ok(orderUnloadBatch(rows, [vehicle(1, 42, 1), vehicle(2, 43, 2)]).error)
  assert.ok(orderUnloadBatch(rows, [vehicle(1, 42, 1), vehicle(2, 42, 1)]).error)
})
