import { http } from './http'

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

export async function resetPassword(request) {
  // 메일 링크의 토큰은 요청 본문으로만 전송한다.
  await http.post('/auth/recovery/password/reset', request)
  return { status: 'passwordChanged' }
}
