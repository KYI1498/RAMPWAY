// 1. 서버 요청 및 응답 · socialAuth
import { http } from './http'

// 제공자 화면으로 이동시켜 서버가 OAuth 인증과 복귀를 처리하게 한다.
export function socialAuthorizeUrl(provider) {
  return http.getUri({ url: `/auth/social/${provider}/authorize` })
}

// 토큰은 복귀 URL이 아닌 임시 세션 쿠키를 이용한 교환 응답에서 받는다.
export async function finishSocialSession(consents) {
  const { data } = await http.post('/auth/social/session', consents ? { consents } : {}, { withCredentials: true })
  return data
}

export async function linkSocialSession(token) {
  await http.post('/auth/social/link', null, {
    withCredentials: true,
    headers: { Authorization: `Bearer ${token}` },
  })
}
