import test from 'node:test'
import assert from 'node:assert/strict'
import { operationOrder } from '../src/views/admin/voyageOperationActions.js'

test('unload order uses the approved onboard position without a current-stop plan', () => {
  const vehicles = [
    { id: 1861, onboardPosition: { unloadingOrder: 5 } },
    { id: 1862, onboardPosition: { unloadingOrder: 1 } },
    { id: 1865, onboardPosition: { unloadingOrder: 2 } },
  ]
  assert.deepEqual(vehicles.sort((a, b) => operationOrder(a, 'unload') - operationOrder(b, 'unload'))
    .map(v => v.id), [1862, 1865, 1861])
})

test('loading uses the selected plan and missing order sorts last', () => {
  assert.equal(operationOrder({ onboardPosition: { unloadingOrder: 1 } }, 'load', { loadingOrder: 3 }), 3)
  assert.equal(operationOrder({}, 'unload'), Number.MAX_SAFE_INTEGER)
})
