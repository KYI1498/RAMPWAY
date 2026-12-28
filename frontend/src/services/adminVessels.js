// 1. 서버 요청 및 응답 · adminVessels
import { adminRequest } from './adminData'

export const listAdminVessels = page => adminRequest('get', '/vessels', { params: { page, size: 20 } })
export const getAdminVessel = id => adminRequest('get', `/vessels/${id}`)
export const saveAdminVessel = (id, body) => id
  ? adminRequest('patch', `/vessels/${id}`, { data: body })
  : adminRequest('post', '/vessels', { data: body })

// 빈 값은 미등록으로 저장하고 소수, 음수, 지수 표기는 허용하지 않는다.
export function parseOptionalDepth(value) {
  if (value == null || String(value).trim() === '') return null
  const text = String(value).trim()
  const number = Number(text)
  if (!/^\d+$/.test(text) || !Number.isSafeInteger(number) || number < 1 || number > 2147483647) {
    throw new Error('선체 깊이는 양의 정수(mm)로 입력해 주세요.')
  }
  return number
}
