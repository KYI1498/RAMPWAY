import test from 'node:test'
import assert from 'node:assert/strict'
import { effectScope, nextTick, ref } from 'vue'
import { watchPlacementScene } from '../src/views/admin/placementSceneLoader.js'

const flush = async () => { await nextTick(); await new Promise(resolve => setImmediate(resolve)); await nextTick() }
test('배치 조회는 진입과 명시적 새로고침 및 선택 변경 때만 실행한다', async () => {
  const state = Object.fromEntries(Object.entries({
    isLoadingPage: true, signedIn: true, stopId: 1, selectedPlanId: 99, selectedPlanStopId: 1, plansLoadedStopId: 1,
    reloadScene: 0, liveScene: null, livePlanDetail: null, loadedSceneStopId: null, loadingScene: false,
  }).map(([key, value]) => [key, ref(value)]))
  let count = 0, loader
  const scope = effectScope()
  scope.run(() => {
    loader = watchPlacementScene({ ...state,
      getScene: async () => ({ plan: { id: 99 }, count: ++count }),
      getPlan: async id => ({ id }), onReset() {}, onSuccess() {}, onError(error) { throw error },
    })
  })
  try {
    await flush()
    assert.equal(count, 1)
    const first = state.liveScene.value
    await new Promise(resolve => setTimeout(resolve, 2200))
    assert.equal(count, 1)
    assert.equal(state.liveScene.value, first)
    await loader.refresh()
    assert.equal(count, 2)
    state.reloadScene.value++
    await flush()
    assert.equal(count, 3)
  } finally { scope.stop() }
})

test('저장 버전 반영은 장면을 재조회하지 않고 명시적 조회는 유지한다', async () => {
  const state = Object.fromEntries(Object.entries({
    isLoadingPage: true, signedIn: true, stopId: 1, selectedPlanId: 99, selectedPlanStopId: 1, plansLoadedStopId: 1,
    reloadScene: 0, liveScene: null, livePlanDetail: null, loadedSceneStopId: null, loadingScene: false,
  }).map(([key, value]) => [key, ref(value)]))
  let count = 0, loader
  const scope = effectScope()
  scope.run(() => {
    loader = watchPlacementScene({ ...state,
      getScene: async () => ({ plan: { id: state.selectedPlanId.value }, count: ++count }),
      getPlan: async id => ({ id }), onReset() {}, onSuccess() {}, onError(error) { throw error },
    })
  })
  try {
    await flush()
    loader.acceptSavedPlan(100)
    state.selectedPlanId.value = 100
    await flush()
    assert.equal(count, 1)
    await loader.refresh()
    assert.equal(count, 2)
    state.selectedPlanId.value = 101
    await flush()
    assert.equal(count, 3)
  } finally { scope.stop() }
})

test('같은 기항지에서 배치안 버전 변경 시 장면을 비우지 않고 유지한다', async () => {
  const state = Object.fromEntries(Object.entries({
    isLoadingPage: true, signedIn: true, stopId: 1, selectedPlanId: 99, selectedPlanStopId: 1, plansLoadedStopId: 1,
    reloadScene: 0, liveScene: null, livePlanDetail: null, loadedSceneStopId: null, loadingScene: false,
  }).map(([key, value]) => [key, ref(value)]))
  let releaseNext
  const observedDuringLoad = []
  const scope = effectScope()
  scope.run(() => {
    watchPlacementScene({ ...state,
      getScene: (_id, _signal, planId) => planId === 99
        ? Promise.resolve({ plan: { id: 99 } })
        : new Promise(resolve => {
          observedDuringLoad.push(state.liveScene.value?.plan?.id ?? null)
          releaseNext = () => resolve({ plan: { id: planId } })
        }),
      getPlan: async id => ({ id }), onReset() {}, onSuccess() {}, onError(error) { throw error },
    })
  })
  try {
    await flush()
    assert.equal(state.liveScene.value?.plan?.id, 99)
    state.selectedPlanId.value = 100
    await nextTick()
    assert.deepEqual(observedDuringLoad, [99])
    assert.equal(state.liveScene.value?.plan?.id, 99)
    releaseNext()
    await flush()
    assert.equal(state.liveScene.value?.plan?.id, 100)
  } finally { scope.stop() }
})
