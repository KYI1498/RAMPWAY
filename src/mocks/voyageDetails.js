// Design sample only. Remove this module once the real data adapter is connected.
export const mockVoyageDetails = {
  date: '2026-12-20',
  originKey: 'island.incheon',
  destinationKey: 'island.soijak',
  distanceKm: 46,
  durationMinutes: 100,
  passengers: 500,
  vehicles: 120,
  departures: [
    { id: 1, departure: '09:00', arrival: '10:40' },
    { id: 2, departure: '14:00', arrival: '15:40' },
    { id: 3, departure: '17:30', arrival: '19:10' },
  ],
  fares: [
    { id: 'adult', fare: 15000, remark: 'adultAge' },
    { id: 'youth', fare: 12000, remark: 'youthAge' },
    { id: 'child', fare: 7000, remark: 'childAge' },
    { id: 'compact', fare: 25000, remark: 'perVehicle' },
    { id: 'car', fare: 35000, remark: 'perVehicle' },
    { id: 'suv', fare: 45000, remark: 'perVehicle' },
    { id: 'truck', fare: 60000, remark: 'perVehicle' },
  ],
}
