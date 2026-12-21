import test from 'node:test'
import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { effectScope, nextTick, ref } from 'vue'
import { runExclusiveAction } from '../src/views/admin/placementActions.js'
import { watchPlacementScene, watchPlacementScenePolling } from '../src/views/admin/placementSceneLoader.js'

const flush = async () => { await nextTick(); await new Promise(resolve => setImmediate(resolve)); await nextTick() }
function deferred() {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}

function setup() {
  const state = Object.fromEntries(Object.entries({
    isLoadingPage: true, signedIn: true, stopId: 1, selectedPlanId: 99, selectedPlanStopId: 1,
    reloadScene: 0, liveScene: null, livePlanDetail: null, loadedSceneStopId: null,
    loadingScene: false, deckEditing: false, refreshing: false, creating: false, error: '',
  }).map(([key, value]) => [key, ref(value)]))
  const requests = [], timers = new Map()
  let timerId = 0
  const scope = effectScope()
  let loader
  scope.run(() => {
    loader = watchPlacementScene({ ...state,
      getScene: (_, signal) => { const request = { ...deferred(), signal }; requests.push(request); return request.promise },
      getPlan: async id => ({ id }),
      onReset: () => { state.error.value = '' },
      onSuccess: () => { state.error.value = '' },
      onError: error => { state.error.value = error.message },
    })
    watchPlacementScenePolling(state, {
      setTimeout: fn => { timers.set(++timerId, fn); return timerId },
      clearTimeout: id => timers.delete(id),
    })
  })
  const poll = () => {
    assert.equal(timers.size, 1)
    const [id, fn] = timers.entries().next().value
    timers.delete(id); fn()
  }
  const refresh = () => runExclusiveAction(state.refreshing, () => loader.refresh())
  return { state, requests, scope, poll, refresh }
}
const scene = { plan: { id: 99 }, vehicles: [] }

test('automatic polling never activates either manual button', async () => {
  const t = setup()
  try {
    t.requests[0].resolve(scene); await flush()
    for (let i = 1; i <= 3; i++) {
      t.poll(); await flush()
      assert.equal(t.state.loadingScene.value, true)
      assert.equal(t.state.refreshing.value, false)
      assert.equal(t.state.creating.value, false)
      t.requests[i].resolve(scene); await flush()
    }
  } finally { t.scope.stop() }
})

test('manual refresh supersedes a poll, locks only its own button, and restores on success', async () => {
  const t = setup()
  try {
    t.requests[0].resolve(scene); await flush(); t.poll(); await flush()
    const first = t.refresh(), duplicate = t.refresh()
    assert.equal(t.requests[1].signal.aborted, true)
    assert.equal(t.requests.length, 3)
    assert.equal(t.state.refreshing.value, true)
    assert.equal(t.state.creating.value, false)
    t.requests[2].resolve(scene)
    await Promise.all([first, duplicate]); await flush()
    assert.equal(t.state.refreshing.value, false)
  } finally { t.scope.stop() }
})

test('manual refresh failure is visible and unlocks the button', async () => {
  const t = setup()
  try {
    t.requests[0].resolve(scene); await flush()
    const request = t.refresh()
    t.requests[1].reject(new Error('조회 실패'))
    await request; await flush()
    assert.equal(t.state.error.value, '조회 실패')
    assert.equal(t.state.liveScene.value.plan.id, 99)
    assert.equal(t.state.refreshing.value, false)
  } finally { t.scope.stop() }
})

for (const fails of [false, true]) {
  test(`placement action ${fails ? 'failure' : 'success'} rejects rapid duplicate clicks and restores state`, async () => {
    const busy = ref(false), pending = deferred()
    let calls = 0, error = ''
    const click = () => runExclusiveAction(busy, async () => {
      calls++
      try { await pending.promise } catch (e) { error = e.message }
    })
    const first = click(), second = click(), third = click()
    assert.equal(busy.value, true)
    assert.equal(calls, 1)
    if (fails) pending.reject(new Error('배치 실패')); else pending.resolve()
    await Promise.all([first, second, third])
    assert.equal(busy.value, false)
    assert.equal(error, fails ? '배치 실패' : '')
  })
}

test('button bindings do not depend on background scene loading', async () => {
  const view = await readFile(new URL('../src/views/admin/VesselAdminView.vue', import.meta.url), 'utf8')
  assert.match(view, /:disabled="!stopId \|\| refreshingScene" :aria-busy="refreshingScene" @click="refreshPlacementScene"/)
  assert.match(view, /:disabled="!stopId \|\| creatingPlacement" :aria-busy="creatingPlacement" @click="runPlacement\(\)"/)
  assert.match(view, /:disabled="!stopId \|\| creatingPlacement" @click="runPlacement\(true\)"/)
})
