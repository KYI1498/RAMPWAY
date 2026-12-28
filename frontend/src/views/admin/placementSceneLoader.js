// 1. 화면 · placementSceneLoader
import { watch } from 'vue'

// Keep the last successful scene mounted while refreshing the same stop.
export function watchPlacementScene({
  isLoadingPage, signedIn, stopId, selectedPlanId, selectedPlanStopId, plansLoadedStopId, reloadScene,
  liveScene, livePlanDetail, loadedSceneStopId, loadingScene,
  getScene, getPlan, onReset, onSuccess, onError,
}) {
  let lastRequestedStopId = null
  let loadedPlanId = null
  let activeRequest = null
  let activeKey = null
  let activePromise = null
  let acceptedPlanId = null
  const sceneCache = new Map()

  function cancelRequest() {
    if (activeRequest) {
      activeRequest.abort()
      activeRequest = null
      activeKey = null
      activePromise = null
      loadingScene.value = false
    }
  }

  function loadScene(id, force = false) {
    const key = [id, selectedPlanId.value, reloadScene.value].join(':')
    // 선택 변경과 작업 완료가 동시에 발생해도 같은 장면 요청을 공유한다.
    if (activeRequest && activeKey === key && activePromise) return activePromise
    // 확정·생성·차량 처리 뒤에는 같은 기항지의 이전 장면도 폐기한다.
    if (force) sceneCache.clear()
    const cached = sceneCache.get(key)
    if (cached) {
      cancelRequest()
      const sameSelection = String(loadedSceneStopId.value) === String(id)
        && String(loadedPlanId) === String(cached.data.plan?.id ?? null)
      liveScene.value = cached.data
      livePlanDetail.value = cached.detail
      loadedSceneStopId.value = String(id)
      loadedPlanId = cached.data.plan?.id ?? null
      onSuccess(cached.data, sameSelection)
      return Promise.resolve(true)
    }
    const promise = performLoadScene(id, key)
    activeKey = key
    activePromise = promise
    return promise
  }

  async function performLoadScene(id, key) {
    cancelRequest()
    const request = new AbortController()
    activeRequest = request
    const sameStop = String(loadedSceneStopId.value) === String(id)
    const planId = String(selectedPlanStopId.value) === String(id) ? selectedPlanId.value : null
    const sameSelection = sameStop && String(loadedPlanId) === String(planId)
    if (!sameStop) {
      liveScene.value = null
      livePlanDetail.value = null
    }
    loadingScene.value = true
    try {
      let data = await getScene(id, request.signal, planId)
      if (request.signal.aborted) return false
      if (planId != null && String(data.plan?.id) !== String(planId)) {
        data = await getScene(id, request.signal, null)
        if (request.signal.aborted) return false
      }
      let detail = data.planDetail ?? null
      let detailError = null
      const targetPlanId = data.plan?.id ?? planId
      if (targetPlanId && String(detail?.id) !== String(targetPlanId)) {
        try { detail = await getPlan(targetPlanId, request.signal) }
        catch (error) { detailError = error }
      }
      if (request.signal.aborted) return false
      // 부분 실패한 장면은 캐시하지 않아 다음 조회에서 복구할 수 있게 한다.
      if (!detailError) {
        if (sceneCache.size >= 12) sceneCache.delete(sceneCache.keys().next().value)
        sceneCache.set(key, { data, detail })
      }
      liveScene.value = data
      livePlanDetail.value = detail
      loadedSceneStopId.value = String(id)
      loadedPlanId = data.plan?.id ?? null
      onSuccess(data, sameSelection)
      if (detailError) onError(detailError)
      return true
    } catch (error) {
      if (!request.signal.aborted) onError(error)
      return false
    } finally {
      if (activeRequest === request) {
        activeRequest = null
        activeKey = null
        activePromise = null
        loadingScene.value = false
      }
    }
  }

  watch([isLoadingPage, signedIn, stopId, selectedPlanId, selectedPlanStopId, plansLoadedStopId, reloadScene], ([loading, authenticated, id], _, onCleanup) => {
    onCleanup(cancelRequest)
    const requestStop = loading && authenticated && id ? String(id) : null
    if (requestStop !== lastRequestedStopId) {
      lastRequestedStopId = requestStop
      // 다른 기항지 또는 세션의 데이터를 재사용하지 않는다.
      sceneCache.clear()
      onReset()
    }
    if (!requestStop || String(loadedSceneStopId.value) !== String(id)) {
      liveScene.value = null
      livePlanDetail.value = null
      loadedSceneStopId.value = null
    }
    // Wait until the new stop's plan list has resolved so its selected plan can
    // be included in the first scene request instead of issuing an unplanned
    // request that is immediately aborted when the plan list arrives.
    if (requestStop && String(plansLoadedStopId.value) !== requestStop) {
      loadingScene.value = true
      return
    }
    if (requestStop && acceptedPlanId != null && String(acceptedPlanId) === String(selectedPlanId.value)
      && String(loadedSceneStopId.value) === requestStop) {
      acceptedPlanId = null
      return
    }
    acceptedPlanId = null
    if (requestStop) void loadScene(id)
  }, { immediate: true })

  return {
    invalidate() { sceneCache.clear() },
    acceptSavedPlan(id) {
      sceneCache.clear()
      loadedPlanId = id
      acceptedPlanId = id
    },
    refresh() {
      if (!isLoadingPage.value || !signedIn.value || !stopId.value) return Promise.resolve(false)
      return loadScene(stopId.value, true)
    },
  }
}
