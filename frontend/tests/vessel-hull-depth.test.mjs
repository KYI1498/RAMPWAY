import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveSceneDimensions, resolveHullEnvelope } from '../src/views/admin/vesselDeckModels.js'

test('선체 깊이는 갑판 높이와 경계를 변경하지 않는다', () => {
  const vessel = { lengthMm: 56470, widthMm: 13500, depthMm: 3000 }
  const deck = { lengthMm: 50200, widthMm: 12800, heightMm: 4500,
    layoutData: { boundary: [[-6400, 0], [6400, 0], [6400, 50200], [-6400, 50200]] } }
  const scene = resolveSceneDimensions(vessel, deck)
  const missing = resolveSceneDimensions({ ...vessel, depthMm: null }, deck)
  assert.equal(scene.hullDepthMm, 3000)
  assert.equal(missing.hullDepthMm, null)
  assert.equal(scene.deckHeightMm, 4500)
  assert.deepEqual(scene.boundary, missing.boundary)
  assert.deepEqual(scene.heightZones, missing.heightZones)
  const hull = resolveHullEnvelope(scene, true)
  assert.equal(Math.round((hull.bowX - hull.sternX) * 1000), 56470)
})
