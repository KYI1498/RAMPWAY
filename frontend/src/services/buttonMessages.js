// 1. 서버 요청 및 응답 · buttonMessages
import { shallowReactive } from 'vue'
import { http } from './http'

export const buttonMessages = shallowReactive(new Map())
const requests = new Map()

export function loadButtonMessages(locale) {
  if (buttonMessages.has(locale)) return Promise.resolve()
  if (requests.has(locale)) return requests.get(locale)

  // 요청을 시작한 언어에만 저장한다. 현재 언어가 달라져도 다른 카탈로그는 바뀌지 않는다.
  const request = http.get('/public/messages', { params: { locale } })
    .then(({ data }) => {
      if (data?.locale !== locale || !data.buttons || typeof data.buttons !== 'object' || Array.isArray(data.buttons)) return

      const entries = Object.entries(data.buttons).filter(([, value]) =>
        typeof value === 'string' && value.trim(),
      )
      buttonMessages.set(locale, new Map(entries))
    })
    .catch(() => {
      // 카탈로그 연결 전에는 화면의 기존 번역을 사용하고 다음 언어 전환 때 재시도한다.
    })
    .finally(() => requests.delete(locale))

  requests.set(locale, request)
  return request
}
