import test from 'node:test'
import assert from 'node:assert/strict'
import { scheduledPlacementControls } from '../src/views/admin/voyageOperationActions.js'

const progress = { status: 'SCHEDULED', nextStop: { id: 6217 } }
const stop = { id: 6217, stopOrder: 1 }

test('scheduled first stop offers generation only when the plan list is ready and empty', () => {
  assert.equal(scheduledPlacementControls(progress, stop, null, true).canGenerate, true)
  assert.equal(scheduledPlacementControls(progress, stop, null, false).canGenerate, false)
  assert.equal(scheduledPlacementControls(progress, stop, { voyageStopId: 999, status: 'DRAFT' }, true).canGenerate, false)
})

test('existing draft offers approval without creating another plan', () => {
  const state = scheduledPlacementControls(progress, stop, { voyageStopId: 6217, status: 'DRAFT' }, true)
  assert.equal(state.canGenerate, false)
  assert.equal(state.canApprove, true)
  assert.equal(scheduledPlacementControls(progress, stop, { voyageStopId: 6217, status: 'APPROVED' }, true).canApprove, false)
})

test('other stops and operating voyages do not use scheduled controls', () => {
  assert.equal(scheduledPlacementControls(progress, { id: 6218, stopOrder: 2 }, null, true), null)
  assert.equal(scheduledPlacementControls({ ...progress, status: 'COMPLETED' }, stop, null, true), null)
})
