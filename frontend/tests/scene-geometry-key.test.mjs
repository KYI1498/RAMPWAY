import test from 'node:test'
import assert from 'node:assert/strict'
import { reactive, watch } from 'vue'
import { sceneGeometryKey } from '../src/views/admin/sceneGeometryKey.js'

test('polling equal geometry does not trigger a ferry rebuild', () => {
  const scene = reactive({ dimensions: { deckLengthMm: 50200, zones: [{ maxHeightMm: 3000, startMm: 32400 }] }, casing: { width: 1000 } })
  let rebuilds = 0
  const stop = watch(() => sceneGeometryKey(scene.dimensions, scene.casing), () => rebuilds++, { flush: 'sync' })
  scene.dimensions = { zones: [{ startMm: 32400, maxHeightMm: 3000 }], deckLengthMm: 50200 }
  scene.casing = { width: 1000 }
  assert.equal(rebuilds, 0)
  scene.dimensions.zones[0].maxHeightMm = 2900
  assert.equal(rebuilds, 1)
  scene.casing.width = 1100
  assert.equal(rebuilds, 2)
  stop()
})
