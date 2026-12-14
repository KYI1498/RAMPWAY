import { http } from './http'

export async function searchBookingTrips(request, demo) {
  if (!import.meta.env.DEV || !demo) return null

  const { searchMockTrips } = await import('../mocks/booking')
  return searchMockTrips(request)
}

export async function lookupBookingVehicle(plateNumber, demo) {
  if (import.meta.env.DEV && demo) {
    const { lookupMockVehicle } = await import('../mocks/booking')
    return lookupMockVehicle(plateNumber)
  }

  // 명세의 번호판 매칭 API는 내부 AI 전용이므로 고객 화면에서 호출하지 않는다.
  return null
}

export async function quoteBooking(request, demo) {
  if (import.meta.env.DEV && demo) {
    const { quoteMockBooking } = await import('../mocks/booking')
    return quoteMockBooking(request)
  }

  const { data } = await http.post('/reservations/quote', request)
  return data
}
