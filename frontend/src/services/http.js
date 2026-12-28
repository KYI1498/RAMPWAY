// 1. HTTP 요청과 서버 오류 처리
import axios from 'axios'
import i18n from '../plugins/i18n'

export const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 10000,
  headers: { Accept: 'application/json' },
})

// 1. 모든 API 요청에 현재 화면의 언어를 전달한다.
http.interceptors.request.use((request) => {
  request.headers.set('Accept-Language', i18n.global.locale.value)
  return request
}, undefined, { synchronous: true })

// 2. 파일 다운로드 오류가 JSON이면 오류 메시지를 읽을 수 있게 변환한다.
http.interceptors.response.use(undefined, async (error) => {
  const response = error?.response
  if (response?.data instanceof Blob && /json/i.test(response.data.type)) {
    try {
      response.data = JSON.parse(await response.data.text())
    } catch {
      // 원래 HTTP 상태를 유지한다.
    }
  }
  throw error
})

// 3. 서버 메시지가 없으면 HTTP 상태로 사용자 안내를 구성한다.
export function apiErrorMessage(error, fallback) {
  const response = error?.response
  if (!response) return fallback
  const message = response.data?.message || response.data?.detail
  return typeof message === 'string' && message.trim() ? message : `HTTP ${response.status}`
}
