export function getMemberDemo() {
  if (!import.meta.env.DEV) return null

  return Promise.all([import('../mocks/auth'), import('../mocks/member')])
    .then(([auth, data]) => ({ auth, data }))
}
