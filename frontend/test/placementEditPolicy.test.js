import test from 'node:test'
import assert from 'node:assert/strict'
import { placementEditRestriction } from '../src/views/admin/placementEditPolicy.js'

const draft = { id: 28, status: 'DRAFT', executionMode: 'FINAL' }
const approved = { ...draft, status: 'APPROVED' }

test('draft revisions can be edited with an open or closed ramp', () => {
  for (const rampState of ['OPEN', 'CLOSED']) {
    assert.equal(placementEditRestriction({ plan: draft, rampState }), '')
  }
})

test('approved plans require a closed, non-finalized ramp', () => {
  assert.equal(placementEditRestriction({ plan: approved, rampState: 'CLOSED' }), '')
  assert.match(placementEditRestriction({ plan: approved, rampState: 'OPEN' }), /승인 계획/)
  assert.match(placementEditRestriction({ plan: approved, rampState: 'CLOSED', rampFinalized: true }), /최종 폐쇄/)
  assert.match(placementEditRestriction({ plan: { ...approved, executionMode: 'VIRTUAL' }, rampState: 'CLOSED' }), /가상 승인/)
})

test('missing, historical, busy and transitional states explain the restriction', () => {
  for (const options of [
    { plan: null }, { plan: draft, readOnly: true }, { plan: draft, busy: true },
    { plan: { ...draft, status: 'SUPERSEDED' } }, { plan: draft, rampState: 'OPENING' },
  ]) assert.ok(placementEditRestriction(options))
})
