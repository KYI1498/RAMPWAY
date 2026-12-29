// 1. 화면 · operationalRamp
// Only the selected active stop may show its ramp open.
export function isOperationalRampOpen(progress, selectedStopId) {
  if (!progress?.currentStop || selectedStopId == null) return false
  return String(progress.currentStop.id) === String(selectedStopId)
    && ['ARRIVED', 'BOARDING'].includes(progress.currentStop.status)
    && !['SAILING', 'COMPLETED', 'CANCELLED'].includes(progress.status)
}

// Never start playback before the server confirms the operation.
export async function runConfirmedVehicleOperation({ request, held, onConfirmed, onPlaybackError, refresh, skipPlayback = () => false }) {
  let response
  try { response = await request() }
  catch (error) { held?.cancel(); throw error }
  onConfirmed(response)
  try {
    if (skipPlayback()) { held?.cancel(); return }
    const played = typeof held?.complete === 'function' ? await held.complete(response) : false
    if (played === false) onPlaybackError(new Error('PLAYBACK_UNAVAILABLE'))
  } catch (error) {
    held?.cancel()
    onPlaybackError(error)
  } finally {
    // Server operation already succeeded. Refresh authoritative state even when animation fails.
    await refresh()
  }
}
