import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveDeckRamp, checkDeckRampCrossing } from '../src/views/admin/deckRampGeometry.js'
const dimensions = { stern40: true, deckWidthMm: 12800, deckLengthMm: 50200,
  layout: { boundary: [[-6400,0],[6400,0],[6400,50200],[-6400,50200]],
    ramps: [{ id: 'BOW_RAMP', x_center_mm: 0, z_mm: 0, width_mm: 4000, length_mm: 7000, slope_deg: 8 }] } }
const event = { lengthMm: 4000, widthMm: 1800, waypoints: [{ xMm: 6400, yMm: -1000 }, { xMm: 6400, yMm: 1000 }] }
test('DB 제원을 우선 사용하고 가상값을 구분한다', () => {
  const spec = resolveDeckRamp(dimensions)
  assert.equal(spec.widthMm, 4000)
  assert.equal(spec.lengthMm, 7000)
  assert.equal(spec.widthSource, 'DB')
  assert.equal(spec.physicalVerified, false)
  const fallback = resolveDeckRamp({ ...dimensions, layout: { ...dimensions.layout, ramps: [] } })
  assert.equal(fallback.widthSource, 'UNREGISTERED')
  assert.equal(fallback.widthMm, null)
  assert.equal(checkDeckRampCrossing(event, { ...dimensions, layout: { ...dimensions.layout, ramps: [] } }).ok, false)
})
test('등록 램프 경계 밖의 경로를 거부한다', () => {
  assert.equal(checkDeckRampCrossing(event, dimensions).ok, true)
  const outside = { ...event, waypoints: event.waypoints.map(p => ({ ...p, xMm: 8500 })) }
  assert.equal(checkDeckRampCrossing(outside, dimensions).reason, 'RAMP_GATE_WIDTH_EXCEEDED')
  assert.equal(checkDeckRampCrossing({ ...event, waypoints: [] }, dimensions).ok, false)
})

test('DB 폭과 위치 변경이 경로 판정에 그대로 반영된다', () => {
  const changed = structuredClone(dimensions)
  changed.layout.ramps[0].width_mm = 2000
  changed.layout.ramps[0].length_mm = 4600
  assert.equal(resolveDeckRamp(changed).lengthMm, 4600)
  assert.equal(checkDeckRampCrossing(event, changed).ok, true)
  changed.layout.ramps[0].width_mm = 1700
  assert.equal(checkDeckRampCrossing(event, changed).reason, 'RAMP_GATE_WIDTH_EXCEEDED')
  changed.layout.ramps[0].width_mm = 4000
  changed.layout.ramps[0].x_center_mm = 2500
  assert.equal(checkDeckRampCrossing(event, changed).reason, 'RAMP_GATE_WIDTH_EXCEEDED')
  delete changed.layout.ramps[0].length_mm
  assert.equal(checkDeckRampCrossing(event, changed).reason, 'RAMP_GEOMETRY_REQUIRED')
})
