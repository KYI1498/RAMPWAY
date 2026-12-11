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

  // The public vehicle lookup endpoint is still a proposal.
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
