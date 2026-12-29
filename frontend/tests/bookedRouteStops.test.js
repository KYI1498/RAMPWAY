import test from 'node:test'
import assert from 'node:assert/strict'
import { bookedRouteStops, bookedStopOrder } from '../src/views/admin/bookedRouteStops.js'

const stops = [1, 2, 3, 4, 5].map(id => ({ id, stopOrder: id }))

test('유효 예약 도착 범위까지만 표시한다', () => {
  assert.deepEqual(bookedRouteStops(stops, 3, 2).map(s => s.id), [1, 2, 3])
})
test('예약이 없으면 전체 노선을 표시한다', () => {
  assert.deepEqual(bookedRouteStops(stops, null, 1), stops)
})
test('범위 밖에서 선택한 기항지도 유지한다', () => {
  assert.deepEqual(bookedRouteStops(stops, 3, 4).map(s => s.id), [1, 2, 3, 4])
})
test('이전 API 응답은 차량의 DB 하선 순서를 사용한다', () => {
  assert.equal(bookedStopOrder({ vehicles: [{ alightingStopOrder: 2 }, { alightingStopOrder: 3 }] }), 3)
  assert.equal(bookedStopOrder({ lastBookedStopOrder: null, vehicles: [{ alightingStopOrder: 3 }] }), null)
})
