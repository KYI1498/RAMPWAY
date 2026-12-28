// 1. 화면 · boardingPoller
// Stop polling after a permission denial until the caller explicitly starts a new session.
export function createBoardingPoller({ request, onData, onError, onDenied, interval, maxInterval = interval, timers = globalThis }) {
  let generation = 0
  let timer
  let delay = interval
  let previous
  function stop() {
    generation++
    delay = interval
    previous = undefined
    timers.clearTimeout(timer)
  }
  async function poll(version, initial) {
    try {
      const data = await request()
      if (version !== generation) return
      // 변경이 없으면 조회 간격을 늘리고 새 알림이 오면 기본 간격으로 돌아간다.
      const fingerprint = JSON.stringify(data)
      delay = fingerprint === previous ? Math.min(maxInterval, delay * 2) : interval
      previous = fingerprint
      onData(data, initial)
    } catch (error) {
      if (version !== generation) return
      if (error.response?.status === 403) {
        onDenied()
        return
      }
      onError?.(error)
      if (error.response?.status === 404 || error.response?.status === 401) return
      delay = Math.min(maxInterval, delay * 2)
    }
    if (version === generation) timer = timers.setTimeout(() => poll(version, false), delay)
  }
  return {
    start() { stop(); void poll(generation, true) },
    stop,
  }
}
