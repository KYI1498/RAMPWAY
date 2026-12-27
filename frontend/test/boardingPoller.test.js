import test from 'node:test'
import assert from 'node:assert/strict'
import { createBoardingPoller } from '../src/views/admin/boardingPoller.js'

test('403 marks boarding updates as unavailable and stops recurring requests', async () => {
  let requestCount = 0
  let deniedCount = 0
  let scheduledCount = 0
  const poller = createBoardingPoller({
    request: async () => {
      requestCount += 1
      throw { response: { status: 403 } }
    },
    onDenied: () => { deniedCount += 1 },
    interval: 3000,
    timers: {
      setTimeout() { scheduledCount += 1; return scheduledCount },
      clearTimeout() {},
    },
  })

  poller.start()
  await new Promise(resolve => setImmediate(resolve))

  assert.equal(requestCount, 1)
  assert.equal(deniedCount, 1)
  assert.equal(scheduledCount, 0)
})
