import axios from 'axios'
import i18n from '../plugins/i18n'

export const http = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  timeout: 10000,
  headers: { Accept: 'application/json' },
})

http.interceptors.request.use((request) => {
  request.headers.set('Accept-Language', i18n.global.locale.value)
  return request
}, undefined, { synchronous: true })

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

export function apiErrorMessage(error, fallback) {
  const response = error?.response
  if (!response) return fallback
  const message = response.data?.message || response.data?.detail
  return typeof message === 'string' && message.trim() ? message : `HTTP ${response.status}`
}
