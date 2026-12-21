import { shallowRef } from 'vue'

// 열린 팝업이 있을 때 같은 요청의 반복 실패로 팝업이 쌓이지 않게 한다.
export const errorDialog = shallowRef(null)

export function showErrorDialog(key) {
  if (!errorDialog.value) errorDialog.value = key
}

export function closeErrorDialog() {
  errorDialog.value = null
}

// 서버의 내부 메시지는 표시하지 않고, 공개된 코드와 HTTP 상태로 안내를 선택한다.
export function systemErrorKey(error) {
  const code = error?.response?.data?.code
  const status = error?.response?.status ?? (/^HTTP_\d{3}$/.test(code ?? '') ? Number(code.slice(5)) : undefined)
  if (!error?.response && (error?.isAxiosError || error?.request)) return 'network'
  if (code === 'SOCIAL_SESSION_INVALID') return 'socialSession'
  if (code === 'SOCIAL_PROVIDER_ERROR' || code === 'SOCIAL_PROVIDER_UNAVAILABLE') return 'unavailable'
  if (code === 'FORBIDDEN') return 'forbidden'
  if (code === 'INTERNAL_SERVER_ERROR') return 'server'
  if (status === 403) return 'forbidden'
  if (status === 404) return 'notFound'
  if (status === 429) return 'rateLimited'
  if ([502, 503, 504].includes(status)) return 'unavailable'
  if (status >= 500) return 'server'
  return 'generic'
}

export function loginErrorPresentation(error) {
  const status = error?.response?.status
  const code = error?.response?.data?.code
  // 로그인 요청의 인증 실패는 계정 존재 여부를 드러내지 않는다.
  if (['INVALID_CREDENTIALS', 'UNAUTHORIZED'].includes(code) ||
      (status === 401 && (!code || code === 'HTTP_401'))) {
    return { inline: 'invalidCredentials' }
  }
  return { dialog: systemErrorKey(error) }
}
