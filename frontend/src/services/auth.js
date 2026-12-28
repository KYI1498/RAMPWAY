// 1. 회원 인증 상태 또는 인증 API 관리
import { http } from './http'

export async function checkLoginIdAvailability(loginId) {
  return (await http.get('/auth/availability', { params: { loginId } })).data
}

export async function requestSignupEmailCode(email) {
  return (await http.post('/auth/email-verify', { email })).data
}

export async function verifySignupEmailCode(challengeId, code) {
  return (await http.post('/auth/email-verify/confirm', { challengeId, code })).data
}

export async function signupMember(request) {
  return (await http.post('/auth/signup', request)).data
}

export async function recoverAccount(request) {
  // 계정 복구 경로와 요청 필드는 v4.1에 정의되지 않아 별도 서버 계약을 따른다.
  const { kind, identifier, email } = request
  if (kind === 'id') {
    await http.post('/auth/recovery/login-id', { name: identifier, email })
  } else {
    await http.post('/auth/recovery/password', { loginId: identifier, email })
  }
  return { status: 'recoveryMailAccepted' }
}

// 2. 비밀번호 초기화
export async function resetPassword(request) {
  // 메일 링크의 토큰은 요청 본문으로만 전송한다.
  await http.post('/auth/recovery/password/reset', request)
  return { status: 'passwordChanged' }
}
