const demoProfile = { loginId: 'test', name: 'Demo', email: 'demo@example.test', phone: '', birthDate: '', gender: '' }

export function getMockProfile() {
  return { ...demoProfile }
}
