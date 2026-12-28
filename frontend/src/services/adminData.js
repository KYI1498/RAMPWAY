// 1. 서버 요청 및 응답 · adminData
import { http, apiErrorMessage } from './http'
import { useAdminAuthStore } from '../stores/adminAuth'

export function adminRequest(method, path, options = {}) {
  const token = useAdminAuthStore().adminAccessToken()
  if (!token) return Promise.reject(new Error('관리자 로그인이 필요합니다.'))
  return http.request({
    method, url: '/admin' + path, ...options,
    headers: { ...options.headers, Authorization: `Bearer ${token}` },
  }).then(response => response.data)
}

export function adminError(error) {
  // 로컬 응답 형식 검증 오류와 네트워크 오류를 구분한다.
  const fallback = error && !error.response && !error.isAxiosError
    ? error.message : '서버에 연결할 수 없습니다. 다시 시도해 주세요.'
  return apiErrorMessage(error, fallback)
}

// 관리자 요약에도 같은 서버 목록을 사용한다.
export async function adminList(path, params = {}) {
  const first = await adminRequest('get', path, { params: { ...params, page: 0, size: 100 } })
  if (!Array.isArray(first?.content)) throw new Error('목록 응답 형식을 확인해 주세요.')
  const rows = [...first.content]
  for (let page = 1; page < first.totalPages; page++) {
    const result = await adminRequest('get', path, { params: { ...params, page, size: 100 } })
    rows.push(...result.content)
  }
  return rows
}

export const dateLabel = value => value ? String(value).slice(0, 10).replaceAll('-', '.') : '—'
