import test from 'node:test'
import assert from 'node:assert/strict'
import { isBoardingPlaybackCandidate, isUnloadingPlaybackCandidate } from '../src/views/admin/vehiclePlaybackState.js'

test('잔류 및 이미 승선한 차량은 다시 승선하지 않는다', () => {
  const state = { sample: false, stopOrder: 2, demo: true, boarded: new Set(['2']) }
  assert.equal(isBoardingPlaybackCandidate({ id: '1', status: 'LOADED', boardingStopOrder: 1 }, state), false)
  assert.equal(isBoardingPlaybackCandidate({ id: '2', status: 'CHECKED_IN', boardingStopOrder: 2 }, state), false)
  assert.equal(isBoardingPlaybackCandidate({ id: '3', status: 'CHECKED_IN', boardingStopOrder: 2 }, state), true)
  assert.equal(isBoardingPlaybackCandidate({ id: '4', status: 'CHECKED_IN', boardingStopOrder: 3 }, state), false)
})

test('하선은 현재 기항지의 승선 차량에 한 번만 허용한다', () => {
  const state = { sample: false, stopOrder: 3, demo: true, boarded: new Set(['1', '2']), unloaded: new Set(['2']) }
  assert.equal(isUnloadingPlaybackCandidate({ id: '1', status: 'LOADED', alightingStopOrder: 3 }, state), true)
  assert.equal(isUnloadingPlaybackCandidate({ id: '2', status: 'LOADED', alightingStopOrder: 3 }, state), false)
  assert.equal(isUnloadingPlaybackCandidate({ id: '1', status: 'UNLOADED', alightingStopOrder: 3 }, state), false)
  assert.equal(isUnloadingPlaybackCandidate({ id: '1', status: 'LOADED', alightingStopOrder: 4 }, state), false)
})
