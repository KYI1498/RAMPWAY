import { watch } from 'vue'

// Keep the last successful scene mounted while refreshing the same stop.
export function watchPlacementScene({
  isLoadingPage, signedIn, stopId, selectedPlanId, selectedPlanStopId, reloadScene,
  liveScene, livePlanDetail, loadedSceneStopId, loadingScene,
  getScene, getPlan, onReset, onSuccess, onError,
}) {
  let lastRequestedStopId = null
  let activeRequest = null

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
    loadingScene.value = true
    try {
      const planId = String(selectedPlanStopId.value) === String(id) ? selectedPlanId.value : null
      const data = await getScene(id, request.signal, planId)
      if (request.signal.aborted) return false
      const detail = data.plan?.id ? await getPlan(data.plan.id, request.signal) : null
      if (request.signal.aborted) return false
      liveScene.value = data
      livePlanDetail.value = detail
      loadedSceneStopId.value = String(id)
      onSuccess(data, sameStop)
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

  watch([isLoadingPage, signedIn, stopId, selectedPlanId, reloadScene], ([loading, authenticated, id], _, onCleanup) => {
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
    if (requestStop) void loadScene(id)
  }, { immediate: true })

  return {
    refresh() {
      if (!isLoadingPage.value || !signedIn.value || !stopId.value) return Promise.resolve(false)
      return loadScene(stopId.value)
    },
  }
}

export function watchPlacementScenePolling({ isLoadingPage, signedIn, stopId, deckEditing, loadingScene, reloadScene }, timers = globalThis) {
  return watch([isLoadingPage, signedIn, stopId, deckEditing, loadingScene], ([loading, authenticated, id, editing, fetching], _, onCleanup) => {
    if (!loading || !authenticated || !id || editing || fetching) return
    const timer = timers.setTimeout(() => {
      if (!loadingScene.value && !deckEditing.value) reloadScene.value += 1
    }, 2000)
    onCleanup(() => timers.clearTimeout(timer))
  }, { immediate: true })
}
