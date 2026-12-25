
import {
  ref,
  computed,
  watch,
  onMounted,
  onUnmounted,
  unref,
} from 'vue'

import {
  fetchVoyageTracking,
} from '../services/guidance'

import {
  formatGuidanceTime,
} from '../stores/guidance'


/**
 * API 응답 데이터 추출
 */
function unwrapResponse(response) {
  return response?.data ?? response
}


/**
 * 페이지 응답 목록 추출
 */
function extractList(response) {
  const data = unwrapResponse(response)

  if (Array.isArray(data)) {
    return data
  }

  if (Array.isArray(data?.content)) {
    return data.content
  }

  throw new Error('운항 목록 응답 형식이 올바르지 않습니다.')
}


/**
 * 고객용 실시간 항차 조회
 */
export function useLiveVoyage(
  voyageId,
  {
    interval = 5000,
  } = {},
) {
  const voyage = ref(null)
  const stops = ref([])
  const segments = ref([])

  const loading = ref(false)
  const connected = ref(false)
  const error = ref(null)
  const lastUpdatedAt = ref(null)

  let timer = null
  let controller = null
  let active = false
  let requestVersion = 0


  /**
   * 기항지 순서 정렬
   */
  const orderedStops = computed(() =>
    [...stops.value].sort(
      (a, b) => a.stopOrder - b.stopOrder,
    ),
  )


  /**
   * 운항 구간 순서 정렬
   */
  const orderedSegments = computed(() =>
    [...segments.value].sort(
      (a, b) => a.segmentOrder - b.segmentOrder,
    ),
  )


  /**
   * 출발 기항지
   */
  const departureStop = computed(() =>
    orderedStops.value[0] ?? null,
  )


  /**
   * 최종 기항지
   */
  const destinationStop = computed(() =>
    orderedStops.value.at(-1) ?? null,
  )


  /**
   * 전체 항로 문구
   */
  const routeName = computed(() =>
    orderedStops.value
      .map(stop => stop.portName)
      .join(' → '),
  )


  /**
   * 출항 예정 시간
   */
  const departureTime = computed(() =>
    formatGuidanceTime(
      voyage.value?.scheduledDepartureAt,
    ),
  )


  /**
   * 항차 전체 도착 예정 시간
   */
  const arrivalTime = computed(() =>
    formatGuidanceTime(
      voyage.value?.scheduledArrivalAt,
    ),
  )


  /**
   * 기항지별 고객 표시 정보
   */
  const routeStops = computed(() =>
    orderedStops.value.map(stop => ({
      id: stop.id,

      portId: stop.portId,
      portName: stop.portName,

      sequence: stop.stopOrder,

      arrivalAt: stop.arrivalAt,
      departureAt: stop.departureAt,

      arrivalTime: formatGuidanceTime(
        stop.arrivalAt,
      ),

      departureTime: formatGuidanceTime(
        stop.departureAt,
      ),

      boardingAllowed: stop.boardingAllowed,
      alightingAllowed: stop.alightingAllowed,

      status: stop.status,
    })),
  )


  /**
   * 운항 구간에 기항지 정보 연결
   */
  const routeSegments = computed(() => {
    const stopMap = new Map(
      orderedStops.value.map(
        stop => [String(stop.id), stop],
      ),
    )

    return orderedSegments.value.map(segment => ({
      ...segment,

      departureStop: stopMap.get(
        String(segment.departureStopId),
      ) ?? null,

      arrivalStop: stopMap.get(
        String(segment.arrivalStopId),
      ) ?? null,
    }))
  })


  /**
   * 현재 확인된 운항 상태만 표시
   */
  const statusLabel = computed(() => {
    const labels = {
      SCHEDULED: '출항 예정',
    }

    return labels[voyage.value?.status]
      ?? '운항 상태 확인 중'
  })


  /**
   * 출항 예정 항차의 첫 도착 기항지
   *
   * 실제 운항 중 다음 기항지는
   * 운영 상태 API 확인 후 구현한다.
   */
  const nextStop = computed(() => {
    if (voyage.value?.status !== 'SCHEDULED') {
      return null
    }

    return orderedStops.value[1] ?? null
  })


  const nextArrivalTime = computed(() =>
    formatGuidanceTime(
      nextStop.value?.arrivalAt,
    ),
  )


  /**
   * 기존 요청 취소
   */
  function cancelRequest() {
    requestVersion += 1

    controller?.abort()
    controller = null

    loading.value = false
  }


  /**
   * 항차 상세 조회
   */
  async function refresh() {
    const id = unref(voyageId)

    if (
      !active ||
      !id ||
      loading.value
    ) {
      return
    }

    const version = ++requestVersion

    controller = new AbortController()

    loading.value = true
    error.value = null

    try {
      const response = await fetchVoyageTracking(
        id,
        controller.signal,
      )

      if (
        !active ||
        version !== requestVersion
      ) {
        return
      }

      const detail = unwrapResponse(
        response.voyage,
      )

      const stopList = extractList(
        response.stops,
      )

      const segmentList = extractList(
        response.segments,
      )

      if (
        !detail ||
        String(detail.id) !== String(id)
      ) {
        throw new Error(
          '항차 상세 정보가 일치하지 않습니다.',
        )
      }

      voyage.value = detail
      stops.value = stopList
      segments.value = segmentList

      connected.value = true

      lastUpdatedAt.value =
        new Date().toISOString()

    } catch (err) {
      if (
        version !== requestVersion ||
        err?.name === 'AbortError' ||
        err?.code === 'ERR_CANCELED'
      ) {
        return
      }

      connected.value = false

      error.value =
        err?.message ?? '운항 정보 조회 실패'

    } finally {
      if (version === requestVersion) {
        loading.value = false
        controller = null
      }
    }
  }


  /**
   * 조회 대상 변경 시 기존 데이터 제거
   */
  function clearData() {
    voyage.value = null
    stops.value = []
    segments.value = []

    connected.value = false
    lastUpdatedAt.value = null
    error.value = null
  }


  /**
   * Polling 시작
   */
  function startPolling() {
    if (active) {
      return
    }

    active = true

    refresh()

    timer = window.setInterval(
      refresh,
      Math.max(interval, 3000),
    )
  }


  /**
   * Polling 종료
   */
  function stopPolling() {
    active = false

    if (timer !== null) {
      window.clearInterval(timer)
      timer = null
    }

    cancelRequest()
  }


  /**
   * 조회 항차 변경 감지
   */
  watch(
    () => unref(voyageId),

    () => {
      cancelRequest()
      clearData()

      if (active) {
        refresh()
      }
    },
  )


  onMounted(startPolling)
  onUnmounted(stopPolling)


  return {
    voyage,
    stops,
    segments,

    loading,
    connected,
    error,
    lastUpdatedAt,

    orderedStops,
    orderedSegments,

    departureStop,
    destinationStop,

    routeName,
    routeStops,
    routeSegments,

    departureTime,
    arrivalTime,

    statusLabel,
    nextStop,
    nextArrivalTime,

    refresh,
    startPolling,
    stopPolling,
  }
}
