// 1. 항구와 운항 기준 목록 API 연결
import { http } from './http'

async function read(path, params, signal) {
  const { data } = await http.get(path, { params, signal })
  return data
}

const item = (path, id) => path + '/' + encodeURIComponent(id)
export const listPorts = (page = 0, signal) => read('/ports', { page, size: 10 }, signal)
export const getPort = (id, signal) => read(item('/ports', id), undefined, signal)
export const listVessels = (page = 0, signal) => read('/vessels', { page, size: 10 }, signal)
export const getVessel = (id, signal) => read(item('/vessels', id), undefined, signal)
export const listVehicleModels = (page = 0, signal) => read('/vehicle-models', { page, size: 10 }, signal)
export const getVehicleModel = (id, signal) => read(item('/vehicle-models', id), undefined, signal)
export const listFares = (page = 0, signal) => read('/fares', { page, size: 10 }, signal)
export const getFare = (id, signal) => read(item('/fares', id), undefined, signal)
export const listVoyageStops = (id, page = 0, signal) => read(item('/voyages', id) + '/stops', { page, size: 10 }, signal)
export const listVoyageSegments = (id, page = 0, signal) => read(item('/voyages', id) + '/segments', { page, size: 10 }, signal)
export const getVoyageAvailability = (id, boardingStopId, alightingStopId, signal) =>
  read(item('/voyages', id) + '/availability', { boardingStopId, alightingStopId }, signal)
export const listVoyageStatus = (params, signal) => read('/voyages/status', params, signal)
export const listVoyageTimetables = (params, signal) => read('/voyages/timetables', params, signal)
export const getReferenceTimetable = (page, signal) => read('/voyages/timetables/reference', { page }, signal)
export const listVesselFares = (params, signal) => read('/fares', params, signal)
