import test from 'node:test'
import assert from 'node:assert/strict'
import { createBoardingPoller } from '../src/views/admin/boardingPoller.js'

const flush = () => new Promise(resolve => setImmediate(resolve))
test('403 stops polling until explicitly restarted', async () => {
  let calls = 0, denied = 0, timer
  const poller = createBoardingPoller({
    request: async () => { calls++; throw { response: { status: 403 } } },
    onData: () => assert.fail('unexpected data'), onDenied: () => denied++, interval: 2000,
    timers: { setTimeout: fn => { timer = fn; return 1 }, clearTimeout: () => {} },
  })
  poller.start(); await flush()
  assert.equal(calls, 1); assert.equal(denied, 1); assert.equal(timer, undefined)
  poller.start(); await flush()
  assert.equal(calls, 2); assert.equal(denied, 2)
  poller.stop()
})

test('successful and transient failures continue polling; stop ignores late responses', async () => {
  let calls = 0, timer, resolveLate, errors = 0, received = []
  const poller = createBoardingPoller({
    request: async () => {
      calls++
      if (calls === 1) return ['ok']
      if (calls === 2) throw { response: { status: 500 } }
      return new Promise(resolve => { resolveLate = resolve })
    },
    onData: (data, initial) => received.push([data, initial]), onError: () => errors++,
    onDenied: () => assert.fail('unexpected denial'), interval: 2000,
    timers: { setTimeout: fn => { timer = fn; return 1 }, clearTimeout: () => { timer = undefined } },
  })
  poller.start(); await flush()
  assert.deepEqual(received, [[['ok'], true]])
  await timer(); assert.equal(errors, 1)
  void timer(); await flush(); poller.stop(); resolveLate(['late']); await flush()
  assert.equal(received.length, 1); assert.equal(timer, undefined)
})
