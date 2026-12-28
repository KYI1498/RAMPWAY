// 1. 공통 도우미 · passwordPolicy
const utf8Encoder = new TextEncoder()

export function isValidPassword(value) {
  if (typeof value !== 'string') return false
  return value.length >= 8
    && utf8Encoder.encode(value).length <= 72
    && /[A-Za-z]/.test(value)
    && /\d/.test(value)
    && /[^A-Za-z0-9\s]/.test(value)
}
