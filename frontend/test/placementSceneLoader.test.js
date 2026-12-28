import test from 'node:test'
import assert from 'node:assert/strict'
import { nextTick, ref } from 'vue'
import { watchPlacementScene } from '../src/views/admin/placementSceneLoader.js'

test('uses embedded plan detail and shares concurrent scene refreshes', async () => {
  const stopId = ref(622)
  const selectedPlanId = ref(4)
  let sceneCalls = 0
  let detailCalls = 0
  let finish
  const livePlanDetail = ref(null)
  const loader = watchPlacementScene({
    isLoadingPage: ref(true), signedIn: ref(true), stopId, selectedPlanId,
    selectedPlanStopId: ref(622), plansLoadedStopId: ref(622), reloadScene: ref(0),
    liveScene: ref(null), livePlanDetail, loadedSceneStopId: ref(null), loadingScene: ref(false),
    getScene: () => {
      sceneCalls++
      return new Promise(resolve => { finish = resolve })
    },
    getPlan: async () => { detailCalls++; return null },
    onReset() {}, onSuccess() {}, onError(error) { throw error },
  })
  const first = loader.refresh()
  const second = loader.refresh()
  finish({ plan: { id: 4 }, planDetail: { id: 4, placements: [] } })
  assert.equal(await first, true)
  assert.equal(await second, true)
  assert.equal(sceneCalls, 1)
  assert.equal(detailCalls, 0)
  assert.equal(livePlanDetail.value.id, 4)
})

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

test('reuses a selected plan scene and reloads after explicit refresh or save', async () => {
  const selectedPlanId = ref(1)
  const calls = []
  const liveScene = ref(null)
  const loader = watchPlacementScene({
    isLoadingPage: ref(true), signedIn: ref(true), stopId: ref(10), selectedPlanId,
    selectedPlanStopId: ref(10), plansLoadedStopId: ref(10), reloadScene: ref(0),
    liveScene, livePlanDetail: ref(null), loadedSceneStopId: ref(null), loadingScene: ref(false),
    getScene: async (stop, signal, id) => {
      calls.push(id)
      return { plan: { id }, planDetail: { id, placements: [] } }
    },
    getPlan: async () => { throw new Error('unexpected detail request') },
    onReset() {}, onSuccess() {}, onError(error) { throw error },
  })
  const settle = async () => { await nextTick(); await new Promise(resolve => setImmediate(resolve)) }
  await settle()
  selectedPlanId.value = 2
  await settle()
  selectedPlanId.value = 1
  await settle()
  assert.deepEqual(calls, [1, 2])
  assert.equal(liveScene.value.plan.id, 1)
  await loader.refresh()
  assert.deepEqual(calls, [1, 2, 1])
  loader.invalidate()
  selectedPlanId.value = 2
  await settle()
  assert.deepEqual(calls, [1, 2, 1, 2])
})
