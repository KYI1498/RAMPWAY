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
  let acceptedPlanId = null

  function cancelRequest() {
    if (activeRequest) {
      activeRequest.abort()
      activeRequest = null
      loadingScene.value = false
    }
  }

  async function loadScene(id) {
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
      let detail = null
      let detailError = null
      const targetPlanId = data.plan?.id ?? planId
      if (targetPlanId) {
        try { detail = await getPlan(targetPlanId, request.signal) }
        catch (error) { detailError = error }
      }
      if (request.signal.aborted) return false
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
        loadingScene.value = false
      }
    }
  }

  watch([isLoadingPage, signedIn, stopId, selectedPlanId, selectedPlanStopId, plansLoadedStopId, reloadScene], ([loading, authenticated, id], _, onCleanup) => {
    onCleanup(cancelRequest)
    const requestStop = loading && authenticated && id ? String(id) : null
    if (requestStop !== lastRequestedStopId) {
      lastRequestedStopId = requestStop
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
    acceptSavedPlan(id) {
      loadedPlanId = id
      acceptedPlanId = id
    },
    refresh() {
      if (!isLoadingPage.value || !signedIn.value || !stopId.value) return Promise.resolve(false)
      return loadScene(stopId.value)
    },
  }
}
