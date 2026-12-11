const demoCredentials = {
  loginId: 'test',
  password: 'password1!',
}

const demoProfile = { name: 'Demo', email: 'demo@example.test', phone: '', birthDate: '', gender: '' }
let resetRequest = null
let withdrawn = false

export function getMockProfile() {
  return { ...demoProfile }
}

export function updateMockProfile(profile) {
  Object.assign(demoProfile, profile)
  resetRequest = null
  return getMockProfile()
}

export function changeMockPassword(currentPassword, newPassword) {
  if (withdrawn || currentPassword !== demoCredentials.password) return false

  demoCredentials.password = newPassword
  resetRequest = null
  return true
}

export function withdrawMockMember() {
  withdrawn = true
  resetRequest = null
}

export function mockRecoverAccount({ kind, identifier, email }) {
  const expected = kind === 'id' ? demoProfile.name : demoCredentials.loginId
  if (withdrawn || identifier !== expected || email.toLowerCase() !== demoProfile.email) return {}

  if (kind === 'id') return { loginId: demoCredentials.loginId }

  const token = crypto.randomUUID()
  resetRequest = { token, expiresAt: Date.now() + 15 * 60 * 1000 }
  return { token }
}

export function mockResetPassword({ token, newPassword }) {
  if (!resetRequest || resetRequest.token !== token || resetRequest.expiresAt <= Date.now()) {
    return { status: 'resetExpired' }
  }

  demoCredentials.password = newPassword
  resetRequest = null
  return { status: 'resetComplete' }
}

export function mockLogin({ loginId, password }) {
  if (withdrawn || loginId !== demoCredentials.loginId || password !== demoCredentials.password) {
    return null
  }

  return { loginId: demoCredentials.loginId }
}
