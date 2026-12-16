import { http } from './http'

export async function getVoyageDetails({ id, demo = false, signal } = {}) {
  if (!/^\d+$/.test(id ?? '')) return null
  const { data } = await http.get('/voyages/' + encodeURIComponent(id), { signal })
  return data
}
