import test from 'node:test'
import assert from 'node:assert/strict'
import { placementAreaTrack } from '../src/views/admin/placementAreaTrack.js'

const pool = (pool, reservedAreaMm2, usedAreaMm2, remainingAreaMm2, releasedToGeneralAreaMm2 = 0, transferredInAreaMm2 = 0) =>
  ({ pool, reservedAreaMm2, usedAreaMm2, remainingAreaMm2, releasedToGeneralAreaMm2, transferredInAreaMm2 })
const widths = row => Object.fromEntries(row.parts.map(p => [p.kind, p.width]))

test('zero usage stays light; released area stays in its original segment', () => {
  const rows = placementAreaTrack([
    pool('GENERAL', 70, 30, 50, 0, 10),
    pool('ISLAND_RESIDENT', 20, 0, 20),
    pool('WHITELIST', 10, 0, 0, 10),
  ])
  assert.deepEqual(widths(rows[0]), { used: 100 * 30 / 70, remaining: 100 * 40 / 70 })
  assert.deepEqual(widths(rows[1]), { remaining: 100 })
  assert.deepEqual(widths(rows[2]), { transferFree: 100 })
})

test('general usage above its base consumes released area once', () => {
  const rows = placementAreaTrack([
    pool('GENERAL', 70, 82, 18, 0, 30),
    pool('ISLAND_RESIDENT', 20, 0, 0, 20),
    pool('WHITELIST', 10, 0, 0, 10),
  ])
  assert.deepEqual(widths(rows[0]), { used: 100 })
  assert.deepEqual(widths(rows[1]), { transferUsed: 60, transferFree: 40 })
  assert.deepEqual(widths(rows[2]), { transferFree: 100 })
  assert.equal(rows.flatMap(r => r.parts).reduce((sum, p) => sum + p.area, 0), 100)
})

test('protected usage and remaining use the reserved area', () => {
  const rows = placementAreaTrack([
    pool('GENERAL', 70, 70, 0),
    pool('ISLAND_RESIDENT', 20, 5, 10, 5),
    pool('WHITELIST', 10, 0, 10),
  ])
  assert.deepEqual(widths(rows[1]), { used: 25, remaining: 50, transferFree: 25 })
  assert.deepEqual(widths(rows[2]), { remaining: 100 })
})
