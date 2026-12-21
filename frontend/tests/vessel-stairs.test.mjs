import test from 'node:test'
import assert from 'node:assert/strict'
import { createFerry, disposeFerry } from '../src/views/admin/vesselDeckModels.js'

test('actual placement preview excludes decorative stern stairs', () => {
  const ferry = createFerry({ showSternSideStairs: false })
  assert.equal(ferry.getObjectByName('STERN_SIDE_STAIRS'), undefined)
  assert.ok(ferry.getObjectByName('VEHICLE_LOADING_DECK'))
  disposeFerry(ferry)
})

test('legacy display can retain its decorative stairs', () => {
  const ferry = createFerry()
  assert.ok(ferry.getObjectByName('STERN_SIDE_STAIRS'))
  disposeFerry(ferry)
})
