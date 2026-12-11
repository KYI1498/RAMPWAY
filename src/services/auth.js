export async function login(credentials) {
  if (!import.meta.env.DEV) return { status: 'loginPending' }

  const { mockLogin } = await import('../mocks/auth')
  const member = mockLogin(credentials)
  return member ? { member } : { status: 'invalidDemoLogin' }
}

export async function recoverAccount(request) {
  if (!import.meta.env.DEV) return { status: 'recoveryPending' }

  const { mockRecoverAccount } = await import('../mocks/auth')
  return { status: 'recoveryAccepted', ...mockRecoverAccount(request) }
}

export async function resetPassword(request) {
  if (!import.meta.env.DEV) return { status: 'recoveryPending' }

  const { mockResetPassword } = await import('../mocks/auth')
  return mockResetPassword(request)
}
