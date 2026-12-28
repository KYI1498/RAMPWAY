import { computed, ref, watch } from 'vue'
import { http } from '../services/http'

const BOARDING_CALL_PHASES = new Set(['CALLED', 'REMINDER_1', 'REMINDER_2', 'REMINDER_3'])
const REFRESH_INTERVAL_MS = 5000

// 기항지나 안내 종류가 바뀌면 이전 요청과 갱신 예약을 취소한다.
export function usePublicVehicleGuidance(getStopId, getKind, onBoardingUpdate) {
  const data = ref(null)
  const failed = ref(false)
  const entryPhase = computed(() => BOARDING_CALL_PHASES.has(data.value?.phase))

  watch(() => [getStopId(), getKind()], ([stop, kind], _, cleanup) => {
    const controller = new AbortController()
    let timer
    cleanup(() => {
      controller.abort()
      clearTimeout(timer)
      if (kind === 'boarding') onBoardingUpdate({ stop, phase: 'UNAVAILABLE' })
    })

    data.value = null
    failed.value = false

    async function refresh() {
      try {
        const path = kind === 'boarding' ? 'boarding-call' : 'alighting-plan'
        const response = await http.get(`/guidance/voyage-stops/${encodeURIComponent(stop)}/${path}`, {
          signal: controller.signal,
        })
        if (controller.signal.aborted) return
        data.value = response.data
        failed.value = false
        if (kind === 'boarding') onBoardingUpdate({ stop, ...response.data })
      } catch {
        if (controller.signal.aborted) return
        data.value = null
        failed.value = true
        if (kind === 'boarding') onBoardingUpdate({ stop, phase: 'UNAVAILABLE' })
      }
      // 응답이 끝난 뒤 다음 조회를 예약해 요청이 겹치지 않게 한다.
      if (!controller.signal.aborted) timer = setTimeout(refresh, REFRESH_INTERVAL_MS)
    }

    if (stop) void refresh()
  }, { immediate: true })

  return { data, failed, entryPhase }
}
