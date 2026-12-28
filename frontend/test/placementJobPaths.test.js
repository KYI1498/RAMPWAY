import test from 'node:test'
import assert from 'node:assert/strict'
import { placementJobPaths } from '../src/services/placementJobPaths.js'

test('placement generation uses the manager-authorized controller route', () => {
  assert.equal(placementJobPaths.create(6315), '/voyage-stops/6315/placement-jobs')
})

test('placement job progress and result use registered job endpoints', () => {
  assert.equal(placementJobPaths.status(104), '/placement-jobs/104')
  assert.equal(placementJobPaths.result(104), '/placement-jobs/104/result')
})

test('placement identifiers are encoded as path segments', () => {
  assert.equal(placementJobPaths.create('stop/1'), '/voyage-stops/stop%2F1/placement-jobs')
})
