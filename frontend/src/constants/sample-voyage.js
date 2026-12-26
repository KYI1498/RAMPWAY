// 1. 공통 상수 · sample-voyage
export const sampleVoyage = {
  vessel: '대부고속페리호',
  date: '2026-12-20',
  from: '인천',
  to: '소이작도',
  duration: '1시간 40분',
  capacity: '정원 500명 · 차량 120대',
  distance: '약 46km',
  sailings: [
    { id: 1, departure: '09:00', arrival: '10:40' },
    { id: 2, departure: '14:00', arrival: '15:40' },
    { id: 3, departure: '17:30', arrival: '19:10' },
  ],
  fares: [
    { id: 'adult', type: '성인', amount: 15000, note: '만 13세 이상' },
    { id: 'teen', type: '청소년', amount: 12000, note: '만 7세~12세' },
    { id: 'child', type: '어린이', amount: 7000, note: '만 6세 이하' },
    { id: 'compact', type: '경차', amount: 25000, note: '차량 1대 기준' },
    { id: 'car', type: '승용차', amount: 35000, note: '차량 1대 기준' },
    { id: 'suv', type: 'SUV·승합차', amount: 45000, note: '차량 1대 기준' },
    { id: 'truck', type: '화물차 (1톤 이하)', amount: 60000, note: '차량 1대 기준' },
  ],
}
