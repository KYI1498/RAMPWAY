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

test('unchanged notifications back off and changed notifications reset the interval', async () => {
  let value = [], timer, delay
  const poller = createBoardingPoller({
    request: async () => value,
    onData() {}, onDenied() {},
    interval: 10000, maxInterval: 30000,
    timers: {
      setTimeout(fn, ms) { timer = fn; delay = ms; return 1 },
      clearTimeout() {},
    },
  })
  poller.start()
  await new Promise(resolve => setImmediate(resolve))
  assert.equal(delay, 10000)
  await timer()
  assert.equal(delay, 20000)
  await timer()
  assert.equal(delay, 30000)
  value = [{ id: 1 }]
  await timer()
  assert.equal(delay, 10000)
  poller.stop()
})
