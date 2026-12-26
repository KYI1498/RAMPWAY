// 1. 공통 도우미 · adminNavigation
// Only return to an administrator route authorized for this role.
const paths = Object.freeze({
  ADMIN: '/admin', FIELD_MANAGER: '/admin/field', VESSEL_MANAGER: '/admin/vessel', SUPER_ADMIN: '/admin/super',
})
export function adminReturnTarget(value, role) {
  if (typeof value !== 'string' || !paths[role] || !value.startsWith('/') || value.startsWith('//')) return null
  try {
    const url = new URL(value, 'https://local.invalid')
    if (url.origin !== 'https://local.invalid' || url.pathname !== paths[role]) return null
    return url.pathname + url.search + url.hash
  } catch { return null }
}
