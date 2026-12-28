import test from 'node:test'
import assert from 'node:assert/strict'
import { preferredBoardingStop, canRequestBoarding } from '../src/views/admin/boardingSelection.js'

test('명시한 기항지를 유지하고 없으면 운영 중인 기항지를 선택한다', () => {
  const stops = [
    { voyageStopId: 1, stopStatus: 'DEPARTED' },
    { voyageStopId: 2, stopStatus: 'BOARDING' },
    { voyageStopId: 3, stopStatus: 'SCHEDULED' },
  ]
  assert.equal(preferredBoardingStop(stops)?.voyageStopId, 2)
  assert.equal(preferredBoardingStop(stops, '3')?.voyageStopId, 3)
  assert.equal(preferredBoardingStop(stops, '999')?.voyageStopId, 2)
  assert.equal(preferredBoardingStop([]), null)
})

test('승선 운영 중이고 출항하지 않은 기항지만 요청할 수 있다', () => {
  assert.equal(canRequestBoarding({ stopStatus: 'BOARDING' }), true)
  assert.equal(canRequestBoarding({ stopStatus: 'BOARDING', actualDepartureAt: '2026-12-28' }), false)
  for (const stopStatus of ['SCHEDULED', 'ARRIVED', 'DEPARTED']) {
    assert.equal(canRequestBoarding({ stopStatus }), false)
  }
  assert.equal(canRequestBoarding(null), false)
})
