import test from 'node:test'
import assert from 'node:assert/strict'
import { effectScope, nextTick, ref } from 'vue'
import { watchPlacementScene, watchPlacementScenePolling } from '../src/views/admin/placementSceneLoader.js'

const flush = async () => {
  await nextTick()
  await new Promise(resolve => setImmediate(resolve))
  await nextTick()
}

function setup() {
  const state = Object.fromEntries(Object.entries({
    isLoadingPage: true, signedIn: true, stopId: 1, selectedPlanId: 99,
    selectedPlanStopId: 1, reloadScene: 0, liveScene: null, livePlanDetail: null,
    loadedSceneStopId: null, loadingScene: false, deckEditing: false, error: '',
  }).map(([key, value]) => [key, ref(value)]))
  const requests = []
  const scheduled = new Map()
  let timerId = 0
  const timers = {
    setTimeout(callback, delay) { assert.equal(delay, 2000); scheduled.set(++timerId, callback); return timerId },
    clearTimeout(id) { scheduled.delete(id) },
  }
  const scope = effectScope()
  scope.run(() => {
    watchPlacementScene({ ...state,
      getScene: (stop, signal, plan) => new Promise((resolve, reject) => requests.push({ stop, signal, plan, resolve, reject })),
      getPlan: async id => ({ id }),
      onReset: () => { state.error.value = '' },
      onSuccess: () => { state.error.value = '' },
      onError: error => { state.error.value = error.message },
    })
    watchPlacementScenePolling(state, timers)
  })
  const poll = () => {
    assert.equal(scheduled.size, 1)
    const [id, callback] = scheduled.entries().next().value
    scheduled.delete(id)
    callback()
  }
  const initialLoading = () => state.loadingScene.value && !state.liveScene.value && !state.error.value
  return { state, requests, scheduled, scope, poll, initialLoading }
}

const scene = id => ({ plan: { id }, decks: [{ id: 1 }], vehicles: [{ id: 12 }] })

test('first entry shows loading; repeated polls retain the displayed scene', async () => {
  const t = setup()
  try {
    assert.equal(t.initialLoading(), true)
    assert.equal(t.requests[0].plan, 99)
    const first = scene(99)
    t.requests[0].resolve(first)
    await flush()
    assert.equal(t.initialLoading(), false)
    assert.equal(t.state.liveScene.value.plan.id, 99)
    for (let i = 1; i <= 3; i++) {
      t.poll()
      await flush()
      assert.equal(t.state.loadingScene.value, true)
      assert.equal(t.initialLoading(), false)
      assert.deepEqual(t.state.liveScene.value, first)
      t.requests[i].resolve(scene(99))
      await flush()
    }
  } finally { t.scope.stop() }
})

test('plan switching retains the last scene until the new plan arrives; stale responses are ignored', async () => {
  const t = setup()
  try {
    t.requests[0].resolve(scene(99))
    await flush()
    t.state.selectedPlanId.value = 100
    await flush()
    assert.equal(t.requests[1].plan, 100)
    assert.equal(t.state.liveScene.value.plan.id, 99)
    assert.equal(t.initialLoading(), false)
    t.state.selectedPlanId.value = 101
    await flush()
    assert.equal(t.requests[1].signal.aborted, true)
    t.requests[2].resolve(scene(101))
    await flush()
    t.requests[1].resolve(scene(100))
    await flush()
    assert.equal(t.state.liveScene.value.plan.id, 101)
    assert.equal(t.state.livePlanDetail.value.id, 101)
  } finally { t.scope.stop() }
})

test('refresh failure preserves the scene and error until a successful retry', async () => {
  const t = setup()
  try {
    t.requests[0].resolve(scene(99))
    await flush()
    t.poll()
    await flush()
    t.requests[1].reject(new Error('조회 실패'))
    await flush()
    assert.equal(t.state.error.value, '조회 실패')
    assert.equal(t.state.liveScene.value.plan.id, 99)
    t.poll()
    await flush()
    assert.equal(t.state.error.value, '조회 실패')
    assert.equal(t.initialLoading(), false)
    t.requests[2].resolve(scene(99))
    await flush()
    assert.equal(t.state.error.value, '')
  } finally { t.scope.stop() }
})

test('initial failure stays visible during retries', async () => {
  const t = setup()
  try {
    t.requests[0].reject(new Error('HTTP 500'))
    await flush()
    t.poll()
    await flush()
    assert.equal(t.state.error.value, 'HTTP 500')
    assert.equal(t.initialLoading(), false)
    t.requests[1].resolve(scene(99))
    await flush()
    assert.equal(t.state.error.value, '')
  } finally { t.scope.stop() }
})
