// 1. 예시 데이터 · guidance
/* 고객용 실시간 안내 시세틈 개발 및 시연 전용 Mock 데이터 */

export const MOCK_PORTS = [
  {
    id: 'INCHEON',
    name: '인천',
    displayName: '인천항',
  },
  {
    id: 'JAWOL',
    name: '자월',
    displayName: '자월도',
  },
  {
    id: 'SEUNGBONG',
    name: '승봉',
    displayName: '승봉도',
  },
  {
    id: 'DAEIJAK',
    name: '대이작',
    displayName: '대이작도',
  },
  {
    id: 'SOIJAK',
    name: '소이작',
    displayName: '소이작도',
  },
]

export const MOCK_OPERATION_STATUS = {
  SCHEDULED: '출항 예정',
  BOARDING: '승선 진행 중',
  READY: '출항 준비 중',
  SAILING: '운항 중',
  ARRIVED: '기항지 도착',
  UNLOADING: '하선 진행 중',
  DELAYED: '운항 지연',
  CANCELLED: '운항 취소',
  COMPLETED: '운항 종료',
}

export const MOCK_VEHICLE_STATUS = {
  RESERVED: '예약 완료',
  ARRIVED: '현장 도착',
  PLATE_VERIFIED: '번호판 확인',
  WEIGHED: '계근 완료',
  WAITING: '승선 대기',
  LOADING: '승선 호출',
  LOADED: '승선 완료',
  SAILING: '운항 중',
  UNLOADING: '하선 호출',
  UNLOADED: '하선 완료',
}

export function createMockGuidanceState() {
  const operationDate = new Date().toLocaleDateString(
    'sv-SE',
    { timeZone: 'Asia/Seoul' },
  )

  const stops = [
    {
      id: 'MOCK-STOP-01',
      portId: 'INCHEON',
      portName: '인천',
      sequence: 1,
      scheduledArrivalAt: null,
      scheduledDepartureAt: `${operationDate}T07:50:00+09:00`,
    },
    {
      id: 'MOCK-STOP-02',
      portId: 'JAWOL',
      portName: '자월',
      sequence: 2,
      scheduledArrivalAt: `${operationDate}T08:35:00+09:00`,
      scheduledDepartureAt: `${operationDate}T08:40:00+09:00`,
    },
    {
      id: 'MOCK-STOP-03',
      portId: 'SEUNGBONG',
      portName: '승봉',
      sequence: 3,
      scheduledArrivalAt: `${operationDate}T09:10:00+09:00`,
      scheduledDepartureAt: `${operationDate}T09:15:00+09:00`,
    },
    {
      id: 'MOCK-STOP-04',
      portId: 'DAEIJAK',
      portName: '대이작',
      sequence: 4,
      scheduledArrivalAt: `${operationDate}T09:35:00+09:00`,
      scheduledDepartureAt: `${operationDate}T09:40:00+09:00`,
    },
    {
      id: 'MOCK-STOP-05',
      portId: 'SOIJAK',
      portName: '소이작',
      sequence: 5,
      scheduledArrivalAt: `${operationDate}T10:00:00+09:00`,
      scheduledDepartureAt: null,
    },
  ].map((stop, index) => ({
    ...stop,
    status: index === 0 ? 'CURRENT' : 'PENDING',
    actualArrivalAt: null,
    actualDepartureAt: null,
  }))

  const vehicles = Array.from(
    { length: 12 },
    (_, index) => ({
      id: `MOCK-VEHICLE-${index + 1}`,
      reservationId: `MOCK-RES-${index + 1}`,
      reservationNumber: `RW-DEMO-${1001 + index}`,
      plateNumber: `12가 ${1001 + index}`,
      callNumber: String(index + 1).padStart(3, '0'),

      status: 'RESERVED',

      boardingStopId: stops[0].id,
      unloadingStopId: stops[1 + (index % 4)].id,

      loadingOrder: null,
      unloadingOrder: null,

      gateName: null,
      placement: null,
    }),
  )

  return {
    mode: 'mock',

    voyage: {
      id: 'MOCK-VOYAGE-01',
      operationDate,
      vesselId: 'MOCK-VESSEL-01',
      vesselName: '대부고속페리호',

      departurePortName: '인천',
      destinationPortName: '소이작',

      status: 'SCHEDULED',

      scheduledDepartureAt: stops[0].scheduledDepartureAt,
      scheduledArrivalAt: stops[4].scheduledArrivalAt,

      actualDepartureAt: null,
      actualArrivalAt: null,

      currentStopId: stops[0].id,
      nextStopId: stops[1].id,

      delayMinutes: 0,
      isDelayed: false,
    },

    stops,
    vehicles,

    boardingCall: {
      current: null,
      next: null,
      phase: 'IDLE',
    },

    placementPlan: {
      id: null,
      version: 0,
      status: 'UNCONFIRMED',
      confirmedAt: null,
    },

    movement: {
      fromStopId: null,
      toStopId: null,
      startedAt: null,
      estimatedArrivalAt: null,
      arrivedAt: null,
    },

    notices: [
      {
        id: 'MOCK-NOTICE-01',
        type: 'INFO',
        title: '차량 승선 안내',
        message: '차량은 현장 관리자의 안내에 따라 이동해 주세요.',
        active: true,
      },
    ],

    connection: {
      connected: true,
      lastUpdatedAt: new Date().toISOString(),
      error: null,
    },

    simulation: {
      step: 0,
      running: false,
    },
  }
}
