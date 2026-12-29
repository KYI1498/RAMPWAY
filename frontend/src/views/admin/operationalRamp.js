// 1. 화면 · operationalRamp
// Only the selected active stop may show its ramp open.
export function isOperationalRampOpen(progress, selectedStopId) {
  if (!progress?.currentStop || selectedStopId == null) return false
  return String(progress.currentStop.id) === String(selectedStopId)
    && ['ARRIVED', 'BOARDING'].includes(progress.currentStop.status)
    && !['SAILING', 'COMPLETED', 'CANCELLED'].includes(progress.status)
}

// 하선은 서버의 최신 경로 검증 결과를 받은 뒤 그 경로만 재생한다.
export async function runConfirmedVehicleOperation({ request, held, onConfirmed, onPlaybackError, refresh, requestFirst = false }) {
  if (requestFirst) {
    try {
      const result = await request()
      onConfirmed(result)
      try {
        if (typeof held?.complete === 'function' && await held.complete(result) === false)
          throw new Error('PLAYBACK_UNAVAILABLE')
      } catch (error) {
        held?.cancel?.()
        onPlaybackError(error)
      }
      return result
    } catch (error) {
      held?.cancel?.()
      throw error
    } finally {
      await refresh()
    }
  }
  try {
    const played = typeof held?.complete === 'function' ? await held.complete() : false
    if (played === false) throw new Error('PLAYBACK_UNAVAILABLE')
  } catch (error) {
    held?.cancel?.()
    onPlaybackError(error)
    throw error
  }
  try {
    await request()
    onConfirmed()
  } catch (error) {
    held?.cancel?.()
    throw error
  } finally {
    await refresh()
  }
}
