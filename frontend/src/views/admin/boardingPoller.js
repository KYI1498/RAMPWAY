// Stop polling after a permission denial until the caller explicitly starts a new session.
export function createBoardingPoller({ request, onData, onError, onDenied, interval, timers = globalThis }) {
  let generation = 0
  let timer
  function stop() {
    generation++
    timers.clearTimeout(timer)
  }
  async function poll(version, initial) {
    try {
      const data = await request()
      if (version !== generation) return
      onData(data, initial)
    } catch (error) {
      if (version !== generation) return
      if (error.response?.status === 403) {
        onDenied()
        return
      }
      onError?.(error)
      if (error.response?.status === 404) return
    }
    if (version === generation) timer = timers.setTimeout(() => poll(version, false), interval)
  }
  return {
    start() { stop(); void poll(generation, true) },
    stop,
  }
}
