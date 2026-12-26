// 1. 공유 상태 · guidance

import { defineStore } from 'pinia'

import {
  fetchGuidancePorts,
  fetchGuidanceVessels,
  fetchGuidanceVoyages,
  getOperationDate,
} from '../services/guidance'

import {
  createMockGuidanceState,
} from '../mocks/guidance'

let activeVoyageRequest = null


/**
 * Spring Boot 페이지 응답 처리
 */
function getContent(response) {
  const data = response?.data ?? response

  if (Array.isArray(data)) {
    return data
  }

  if (Array.isArray(data?.content)) {
    return data.content
  }

  throw new Error('지원하지 않는 API 응답 형식입니다.')
}


/**
 * 한국 시간 표시
 */
export function formatGuidanceTime(value) {
  if (!value) {
    return '--:--'
  }

  const date = new Date(value)

  if (Number.isNaN(date.getTime())) {
    return '--:--'
  }

  return new Intl.DateTimeFormat('ko-KR', {
    timeZone: 'Asia/Seoul',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(date)
}


/**
 * 실제 API에서 확인된 상태만 변환한다.
 * 추가 상태값은 백엔드 확인 후 등록한다.
 */
export function getVoyageStatusLabel(status) {
  const labels = {
    SCHEDULED: '출항 예정',
  }

  return labels[status] ?? '운항 상태 확인 중'
}


export const useGuidanceStore = defineStore('guidance', {
  state: () => ({
    mode: 'live',

    operationDate: getOperationDate(),

    ports: [],
    vessels: [],
    voyages: [],

    selectedPortId: null,
    selectedVesselId: null,
    selectedVoyageId: null,

    mock: null,

    loading: false,
    connected: false,
    lastUpdatedAt: null,
    error: null,

    requestVersion: 0,
  }),


  getters: {
    /**
     * 선택한 항구
     */
    selectedPort(state) {
      return state.ports.find(
        port =>
          String(port.id) ===
          String(state.selectedPortId),
      ) ?? null
    },


    /**
     * 선택한 선박
     */
    selectedVessel(state) {
      return state.vessels.find(
        vessel =>
          String(vessel.id) ===
          String(state.selectedVesselId),
      ) ?? null
    },


    /**
     * 선택한 항차
     */
    selectedVoyage(state) {
      if (state.mode === 'mock') {
        return state.mock?.voyage ?? null
      }

      return state.voyages.find(
        voyage =>
          String(voyage.voyageId) ===
          String(state.selectedVoyageId),
      ) ?? null
    },


    /**
     * 기항 순서 기준 항로
     *
     * 같은 항구에 재방문하는 경우에도
     * 각각 별도의 기항지로 표시한다.
     */
    routeStops() {
      if (this.mode === 'mock') {
        return [...(this.mock?.stops ?? [])]
          .sort(
            (a, b) => a.sequence - b.sequence,
          )
      }

      const stops = this.selectedVoyage?.stops ?? []

      return [...stops].sort(
        (a, b) =>
          a.stopSequence - b.stopSequence,
      )
    },


    /**
     * 선택한 항구를 경유하는 항차
     */
    portVoyages(state) {
      if (state.selectedPortId == null) {
        return []
      }

      return state.voyages.filter(voyage =>
        (voyage.stops ?? []).some(
          stop =>
            String(stop.portId) ===
            String(state.selectedPortId),
        ),
      )
    },


    /**
     * 선택한 선박의 항차
     */
    vesselVoyages(state) {
      if (state.selectedVesselId == null) {
        return []
      }

      return state.voyages.filter(
        voyage =>
          String(voyage.vesselId) ===
          String(state.selectedVesselId),
      )
    },


    departureTime() {
      const voyage = this.selectedVoyage

      return formatGuidanceTime(
        voyage?.departureAt ??
        voyage?.scheduledDepartureAt,
      )
    },


    arrivalTime() {
      const voyage = this.selectedVoyage

      return formatGuidanceTime(
        voyage?.arrivalAt ??
        voyage?.scheduledArrivalAt,
      )
    },


    hasVoyages(state) {
      return state.voyages.length > 0
    },
  },


  actions: {
    /**
     * 실제 항구 및 선박 기준정보 조회
     */
    async loadCatalogs() {
      const version = this.requestVersion

      try {
        const [ports, vessels] = await Promise.all([
          fetchGuidancePorts(),
          fetchGuidanceVessels(),
        ])

        if (version !== this.requestVersion) {
          return
        }

        this.ports = getContent(ports)
        this.vessels = getContent(vessels)

        if (
          !this.ports.some(
            port =>
              String(port.id) ===
              String(this.selectedPortId),
          )
        ) {
          this.selectedPortId =
            this.ports.find(
              port => port.portCode === 'IC',
            )?.id ??
            this.ports[0]?.id ??
            null
        }

        if (
          !this.vessels.some(
            vessel =>
              String(vessel.id) ===
              String(this.selectedVesselId),
          )
        ) {
          this.selectedVesselId =
            this.vessels[0]?.id ?? null
        }

      } catch (error) {
        if (version === this.requestVersion) {
          this.connected = false
          this.error =
            error.message ?? '기준정보 조회 실패'
        }

        throw error
      }
    },


    /**
     * 날짜별 실제 운항 현황 조회
     */
    async loadVoyages(
      date = this.operationDate,
    ) {
      if (this.mode !== 'live') {
        return
      }

      activeVoyageRequest?.abort()
      const controller = new AbortController()
      activeVoyageRequest = controller
      const version = ++this.requestVersion

      this.loading = true
      this.error = null

      if (date !== this.operationDate) {
        this.voyages = []
        this.selectedVoyageId = null
        this.lastUpdatedAt = null
        this.connected = false
      }

      this.operationDate = date

      try {
        const voyages = await fetchGuidanceVoyages(date, controller.signal)

        if (version !== this.requestVersion) {
          return
        }

        this.voyages = voyages

        const selectedExists = this.voyages.some(
          voyage =>
            String(voyage.voyageId) ===
            String(this.selectedVoyageId),
        )

        if (!selectedExists) {
          this.selectedVoyageId =
            this.voyages[0]?.voyageId ?? null
        }

        this.connected = true
        this.lastUpdatedAt =
          new Date().toISOString()

      } catch (error) {
        if (version !== this.requestVersion) {
          return
        }

        if (error?.name === 'AbortError' || error?.code === 'ERR_CANCELED') return
        this.connected = false
        this.error =
          error.message ?? '운항 정보 조회 실패'

      } finally {
        if (version === this.requestVersion) {
          this.loading = false
          if (activeVoyageRequest === controller) activeVoyageRequest = null
        }
      }
    },


    /**
     * 최초 화면 진입 시 실행
     */
    async initialize({
      date = this.operationDate,
    } = {}) {
      if (this.mode === 'mock') {
        if (!this.mock) {
          this.mock = createMockGuidanceState()
        }

        return
      }

      await this.loadCatalogs()
      await this.loadVoyages(date)
    },


    /**
     * 항구 선택
     */
    selectPort(portId) {
      this.selectedPortId = portId
    },


    /**
     * 선박 선택
     */
    selectVessel(vesselId) {
      this.selectedVesselId = vesselId
    },


    /**
     * 항차 선택
     */
    selectVoyage(voyageId) {
      this.selectedVoyageId = voyageId
    },


    /**
     * 조회 날짜 변경
     */
    async selectDate(date) {
      await this.loadVoyages(date)
    },


    /**
     * 운항 현황 갱신
     */
    async refresh() {
      if (
        this.mode !== 'live' ||
        this.loading
      ) {
        return
      }

      await this.loadVoyages(
        this.operationDate,
      )
    },


    /**
     * 실제 API / Mock 모드 전환
     *
     * 운영 빌드에서는 Mock 사용을 차단한다.
     */
    async setMode(mode) {
      if (!['live', 'mock'].includes(mode)) {
        throw new Error('지원하지 않는 모드입니다.')
      }

      if (
        mode === 'mock' &&
        !import.meta.env.DEV
      ) {
        throw new Error(
          '운영 환경에서는 Mock 모드를 사용할 수 없습니다.',
        )
      }

      this.requestVersion += 1

      this.mode = mode
      this.loading = false
      this.connected = false
      this.error = null
      this.lastUpdatedAt = null

      if (mode === 'mock') {
        this.mock = createMockGuidanceState()
        return
      }

      this.mock = null

      await this.initialize()
    },


    /**
     * Mock 데이터 초기화
     */
    resetMock() {
      if (
        !import.meta.env.DEV ||
        this.mode !== 'mock'
      ) {
        return
      }

      this.mock = createMockGuidanceState()
    },
  },
})
