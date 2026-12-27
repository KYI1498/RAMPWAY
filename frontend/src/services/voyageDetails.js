// 1. 서버 요청 및 응답 · voyageDetails
import { http } from './http'

// 2. 운항 상세 조회
export async function getVoyageDetails({ id, demo = false, signal } = {}) {
  if (!/^\d+$/.test(id ?? '')) return null
  const { data } = await http.get('/voyages/' + encodeURIComponent(id), { signal })
  return data
}
