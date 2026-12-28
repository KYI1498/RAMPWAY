// 1. 서버 요청 및 응답 · guidance

import {
  listPorts,
  listVessels,
  getVessel,
  getPort,
  listVoyageStatus,
  listVoyageSegments,
  listVoyageTimetables,
} from './catalogs'

import {
  getVoyageDetails,
} from './voyageDetails'

import {
  getReservation,
  listReservationVehicles,
  getGuestReservation,
} from './reservations'


/**
 * 한국 기준 현재 날짜
 */
export function getOperationDate() {
  return new Date().toLocaleDateString('sv-SE', {
    timeZone: 'Asia/Seoul',
  })
}


/**
 * 항구 목록 조회
 */
export async function fetchGuidancePorts({
  page = 0,
  signal,
} = {}) {
  return listPorts(page, signal)
}


/**
 * 선박 목록 조회
 */
export async function fetchGuidanceVessels({
  page = 0,
  signal,
} = {}) {
  return listVessels(page, signal)
}


/**
 * 항구 상세 조회
 */
export async function fetchGuidancePort(
  portId,
  signal,
) {
  return getPort(portId, signal)
}


/**
 * 선박 상세 조회
 */
export async function fetchGuidanceVessel(
  vesselId,
  signal,
) {
  return getVessel(vesselId, signal)
}


/**
 * 날짜별 운항 현황 조회
 */
export async function fetchLiveVoyages({
  date = getOperationDate(),
  page = 0,
  signal,
} = {}) {
  return listVoyageStatus(
    {
      date,
      page,
    },
    signal,
  )
}

function pageContent(response) {
  const data = response?.data ?? response
  if (Array.isArray(data)) return data
  if (Array.isArray(data?.content)) return data.content
  throw new Error('운항 목록 응답 형식이 올바르지 않습니다.')
}

async function fetchAllPages(fetchPage, signal) {
  const first = await fetchPage(0)
  const pages = Math.max(1, Number(first?.totalPages ?? 1))
  const all = [...pageContent(first)]
  for (let page = 1; page < pages; page += 1) {
    if (signal?.aborted) throw new DOMException('요청이 취소되었습니다.', 'AbortError')
    all.push(...pageContent(await fetchPage(page)))
  }
  return all
}


/**
 * 항차 상세 및 기항지, 운항 구간 조회
 */
export async function fetchVoyageTracking(
  voyageId,
  signal,
) {
  if (!/^\d+$/.test(String(voyageId ?? ''))) {
    throw new Error('유효한 항차 ID가 필요합니다.')
  }

  const [voyage, segments] = await Promise.all([
    getVoyageDetails({
      id: voyageId,
      signal,
    }),
    fetchAllPages(page => listVoyageSegments(voyageId, page, signal), signal),
  ])

  return {
    voyage,
    stops: voyage?.stops ?? [],
    segments,
    lastUpdatedAt: new Date().toISOString(),
  }
}

/**
 * Public status board plus public voyage detail. Detailed stop IDs and stop
 * statuses are required because a port may occur more than once in a route.
 */
export async function fetchGuidanceVoyages(date = getOperationDate(), signal, { portId = null, vesselId = null } = {}) {
  const allSummaries = await fetchAllPages(
    page => fetchLiveVoyages({ date, page, signal }),
    signal,
  )
  const summaries = allSummaries.filter(row =>
    (vesselId == null || String(row.vesselId) === String(vesselId))
      && (portId == null || (row.stops ?? []).some(stop => String(stop.portId) === String(portId))))
  const voyages = []
  for (let offset = 0; offset < summaries.length; offset += 4) {
    if (signal?.aborted) throw new DOMException('요청이 취소되었습니다.', 'AbortError')
    const batch = summaries.slice(offset, offset + 4)
    const details = await Promise.all(batch.map(row => fetchVoyageTracking(row.voyageId, signal)))
    voyages.push(...details.map(({ voyage, stops, segments }, index) => ({
      ...batch[index],
      ...voyage,
      voyageId: batch[index].voyageId,
      operationDate: batch[index].operationDate,
      departureAt: voyage?.scheduledDepartureAt ?? batch[index].departureAt,
      arrivalAt: voyage?.scheduledArrivalAt ?? batch[index].arrivalAt,
      departurePortId: batch[index].departurePortId,
      departurePortName: batch[index].departurePortName,
      arrivalPortId: batch[index].arrivalPortId,
      arrivalPortName: batch[index].arrivalPortName,
      stops,
      segments,
    })))
  }
  return voyages
}

export async function fetchGuidanceBoardVoyages({ date = getOperationDate(), portId = null, vesselId = null, signal } = {}) {
  return fetchGuidanceVoyages(date, signal, { portId, vesselId })
}


/**
 * 운항 시간표 조회
 */
export async function fetchGuidanceTimetables(
  params = {},
  signal,
) {
  return listVoyageTimetables(
    params,
    signal,
  )
}


/**
 * 회원 개인 예약 및 차량 정보 조회
 *
 * 반드시 고객 인증 토큰을 사용한다.
 */
export async function fetchPersonalBoarding({
  token,
  reservationId,
  signal,
}) {
  if (!token) {
    throw new Error('고객 인증 정보가 필요합니다.')
  }

  if (!reservationId) {
    throw new Error('예약 ID가 필요합니다.')
  }

  const [reservation, vehicles] = await Promise.all([
    getReservation(
      token,
      reservationId,
      signal,
    ),

    listReservationVehicles(
      token,
      reservationId,
      0,
      signal,
    ),
  ])

  return {
    reservation,
    vehicles,
    lastUpdatedAt: new Date().toISOString(),
  }
}


/**
 * 인증된 비회원 예약 조회
 */
export async function fetchGuestBoarding({
  token,
  signal,
}) {
  if (!token) {
    throw new Error('비회원 인증 정보가 필요합니다.')
  }

  const reservation = await getGuestReservation(
    token,
    signal,
  )

  return {
    reservation,
    lastUpdatedAt: new Date().toISOString(),
  }
}
