import { watch } from 'vue'

// Keep the last successful scene mounted while refreshing the same stop.
export function watchPlacementScene({
  isLoadingPage, signedIn, stopId, selectedPlanId, selectedPlanStopId, reloadScene,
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
    if (!sameSelection) {
      liveScene.value = null
      livePlanDetail.value = null
    }
    loadingScene.value = true
    try {
      const data = await getScene(id, request.signal, planId)
      if (request.signal.aborted) return false
      if (planId != null && String(data.plan?.id) !== String(planId)) {
        throw new Error('선택한 배치안의 2.5D 상세를 불러오지 못했습니다.')
      }
      let detail = null
      let detailError = null
      if (data.plan?.id) {
        try { detail = await getPlan(data.plan.id, request.signal) }
        catch (error) { detailError = error }
      }
      if (request.signal.aborted) return false
      liveScene.value = data
      livePlanDetail.value = detail
      loadedSceneStopId.value = String(id)
      loadedPlanId = planId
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

  watch([isLoadingPage, signedIn, stopId, selectedPlanId, selectedPlanStopId, reloadScene], ([loading, authenticated, id], _, onCleanup) => {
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
      // 새 버전 선택에 따른 한 번의 장면 재조회를 건너뛴다.
      acceptedPlanId = id
    },
    refresh() {
      if (!isLoadingPage.value || !signedIn.value || !stopId.value) return Promise.resolve(false)
      return loadScene(stopId.value)
    },
  }
}
