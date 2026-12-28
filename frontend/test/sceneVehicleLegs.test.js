import test from 'node:test'
import assert from 'node:assert/strict'
import { buildSceneVehicles } from '../src/views/admin/sceneVehicles.js'

test('현재 기항지 하선 차량은 이후 배치와 중복 표시하지 않는다', () => {
  const dimensions = { stern40: false, deckLengthMm: 10000, deckWidthMm: 6000 }
  const position = { deckId: 3, xMm: 1000, yMm: 1000 }
  const scene = { vehicles: [
    { id: 1, status: 'LOADED', alightingStopOrder: 2, plannedPosition: position, onboardPosition: position, onboardPositionVerified: true },
    { id: 2, status: 'CHECKED_IN', boardingStopOrder: 2, alightingStopOrder: 3, plannedPosition: position },
  ] }
  const args = { dimensions, scene, currentStop: { stopOrder: 2 }, deckId: 3, plan: {}, historical: false, canShowOnboard: true }
  assert.deepEqual(buildSceneVehicles({ ...args, showingOnboard: false, sceneMode: 'plan' }).map(v => v.id), ['2'])
  assert.deepEqual(buildSceneVehicles({ ...args, showingOnboard: true, sceneMode: 'onboard' }).map(v => v.id), ['1'])
})
