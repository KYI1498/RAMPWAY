export async function getReservationLookupDemo(demo) {
  if (!import.meta.env.DEV || !demo) return null
  return import('../mocks/reservationLookup')
}
