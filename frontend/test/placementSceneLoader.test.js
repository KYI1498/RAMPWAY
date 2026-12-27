import test from 'node:test'
import assert from 'node:assert/strict'
import { nextTick, ref } from 'vue'
import { watchPlacementScene } from '../src/views/admin/placementSceneLoader.js'

test('date-only selection waits for the final stop and plan before loading one scene', async () => {
  const isLoadingPage = ref(true)
  const signedIn = ref(true)
  const stopId = ref(null)
  const selectedPlanId = ref(null)
  const selectedPlanStopId = ref(null)
  const plansLoadedStopId = ref(null)
  const reloadScene = ref(0)
  const liveScene = ref(null)
  const livePlanDetail = ref(null)
  const loadedSceneStopId = ref(null)
  const loadingScene = ref(false)
  const calls = []

  watchPlacementScene({
    isLoadingPage,
    signedIn,
    stopId,
    selectedPlanId,
    selectedPlanStopId,
    plansLoadedStopId,
    reloadScene,
    liveScene,
    livePlanDetail,
    loadedSceneStopId,
    loadingScene,
    getScene: async (id, signal, planId) => {
      calls.push({ id, signal, planId })
      return { plan: planId == null ? null : { id: planId }, vehicles: [] }
    },
    getPlan: async id => ({ id }),
    onReset() {},
    onSuccess() {},
    onError(error) { throw error },
  })

  await nextTick()
  assert.equal(calls.length, 0, 'date selection alone has no stop scene to request')
  stopId.value = 6217
  await nextTick()
  assert.equal(calls.length, 0, 'scene waits while the stop plan list is pending')

  selectedPlanId.value = 500
  selectedPlanStopId.value = 6217
  plansLoadedStopId.value = 6217
  await nextTick()
  await new Promise(resolve => setImmediate(resolve))

  assert.equal(calls.length, 1)
  assert.equal(calls[0].id, 6217)
  assert.equal(calls[0].planId, 500)
  assert.equal(liveScene.value.plan.id, 500)
  assert.equal(loadedSceneStopId.value, '6217')
})

test('cancels an in-flight scene when the stop changes and only loads the final stop', async () => {
  const stopId = ref(null)
  const plansLoadedStopId = ref(null)
  const selectedPlanId = ref(null)
  const selectedPlanStopId = ref(null)
  const liveScene = ref(null)
  const livePlanDetail = ref(null)
  const loadedSceneStopId = ref(null)
  const loadingScene = ref(false)
  const calls = []

  watchPlacementScene({
    isLoadingPage: ref(true),
    signedIn: ref(true),
    stopId,
    selectedPlanId,
    selectedPlanStopId,
    plansLoadedStopId,
    reloadScene: ref(0),
    liveScene,
    livePlanDetail,
    loadedSceneStopId,
    loadingScene,
    getScene: (id, signal, planId) => new Promise(resolve => calls.push({ id, signal, planId, resolve })),
    getPlan: async id => ({ id }),
    onReset() {},
    onSuccess() {},
    onError(error) { throw error },
  })

  await nextTick()
  stopId.value = 6217
  plansLoadedStopId.value = 6217
  await nextTick()
  assert.equal(calls.length, 1)

  stopId.value = 6224
  plansLoadedStopId.value = null
  await nextTick()
  assert.equal(calls[0].signal.aborted, true)
  assert.equal(calls.length, 1)

  plansLoadedStopId.value = 6224
  await nextTick()
  assert.equal(calls.length, 2)
  assert.equal(calls[1].id, 6224)
  assert.equal(calls[1].signal.aborted, false)
})
