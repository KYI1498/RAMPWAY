import test from 'node:test'
import assert from 'node:assert/strict'
import { buildSceneVehicles } from '../src/views/admin/sceneVehicles.js'

test('하선 전 차량은 실제 선내 좌표로 한 번만 표시한다', () => {
  const dimensions = { stern40: false, deckLengthMm: 10000, deckWidthMm: 6000 }
  const position = { deckId: 3, xMm: 1000, yMm: 1000 }
  const scene = { vehicles: [
    { id: 1, status: 'LOADED', alightingStopOrder: 2, plannedPosition: { ...position, xMm: 4000 }, onboardPosition: position, onboardPositionVerified: true },
    { id: 2, status: 'CHECKED_IN', boardingStopOrder: 2, alightingStopOrder: 3, plannedPosition: position },
  ] }
  const args = { dimensions, scene, currentStop: { stopOrder: 2 }, deckId: 3, plan: {}, historical: false, canShowOnboard: true }
  const planned = buildSceneVehicles({ ...args, showingOnboard: false, sceneMode: 'plan' })
  assert.deepEqual(planned.map(v => v.id), ['1', '2'])
  assert.deepEqual(planned[0].scenePosition, position)
  assert.deepEqual(buildSceneVehicles({ ...args, showingOnboard: true, sceneMode: 'onboard' }).map(v => v.id), ['1'])
})
