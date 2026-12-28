// 차량번호의 공백과 하이픈을 제외하고 전체 번호가 일치하는지 확인한다.
export function normalizeVehiclePlate(value) {
  return String(value ?? '').normalize('NFKC').replace(/[\s-]/g, '').toUpperCase()
}

export function findVehicleByPlate(vehicles, plate) {
  const normalized = normalizeVehiclePlate(plate)
  return normalized ? vehicles.filter(vehicle => normalizeVehiclePlate(vehicle.plateNumber) === normalized) : []
}
