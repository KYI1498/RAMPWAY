import { ISLAND_FARE_TIERS, PASSENGER_FARES, VEHICLE_FARES } from '../constants/fares'
import { TIMETABLE } from '../constants/timetable'

const vehicles = {
  '12가3456': { model: '현대 아반떼', fareClassId: 2 },
  '34나5678': { model: '기아 모닝', fareClassId: 1 },
  '56다9012': { model: '2.5톤 트럭', fareClassId: 7 },
}

export function searchMockTrips({ from, to, date }) {
  const direction = TIMETABLE.find(({ ports }) => {
    const departure = ports.indexOf(from)
    return departure >= 0 && ports.indexOf(to) > departure
  })
  if (!direction) return []

  const boarding = direction.ports.indexOf(from)
  const alighting = direction.ports.indexOf(to)
  return direction.trips.map((stops, index) => ({
    id: `${date}-${direction.id}-${index + 1}`,
    from,
    to,
    date,
    departure: stops[boarding][1],
    arrival: stops[alighting][0],
  }))
}

export function lookupMockVehicle(plate) {
  return vehicles[plate] ?? null
}

export function quoteMockBooking({ trips, passengerTypes, vehicles: selectedVehicles }) {
  // 왕복은 구간별 운임과 할증을 각각 계산한 뒤 합산한다.
  const legs = trips.map(({ from, to, surcharge }) => {
    const touchesMainland = from === 'incheon' || to === 'incheon'
    const island = from === 'incheon' ? to : from
    const direction = from === 'incheon' ? 'outbound' : 'inbound'
    const passengerFares = touchesMainland
      ? PASSENGER_FARES[ISLAND_FARE_TIERS[island]][direction]
      : PASSENGER_FARES.island
    const vehicleFares = VEHICLE_FARES[touchesMainland ? 'mainland' : 'island']
    const passengerAmounts = passengerTypes.map((type) =>
      surcharge && type < 4 ? passengerFares.surcharge[type] : passengerFares.basic[type],
    )
    const vehicleAmounts = selectedVehicles.map((vehicle) =>
      vehicleFares[vehicle.fareClassId - 1]?.[vehicle.rate ?? 0],
    )

    // 운임표에 없는 조합은 무료로 계산하지 않고 견적을 중단한다.
    if ([...passengerAmounts, ...vehicleAmounts].some(amount => !Number.isFinite(amount))) {
      return null
    }

    return {
      passengers: passengerAmounts.reduce((sum, amount) => sum + amount, 0),
      vehicles: vehicleAmounts.reduce((sum, amount) => sum + amount, 0),
      vehicleAmounts,
    }
  })
  if (legs.some(leg => !leg)) return null

  const passengers = legs.reduce((sum, leg) => sum + leg.passengers, 0)
  const vehiclesTotal = legs.reduce((sum, leg) => sum + leg.vehicles, 0)
  return { passengers, vehicles: vehiclesTotal, total: passengers + vehiclesTotal, legs }
}
