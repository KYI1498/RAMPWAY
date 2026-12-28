// 1. 서버 요청 및 응답 · legal
import { legalDocuments } from '../content/legalDocuments'

export const legalVersions = {
  TERMS: import.meta.env.VITE_SOCIAL_TERMS_VERSION?.trim() || '',
  PRIVACY: import.meta.env.VITE_SOCIAL_PRIVACY_VERSION?.trim() || '',
}
export const legalLinks = {
  TERMS: import.meta.env.VITE_SOCIAL_TERMS_URL?.trim() || '/terms',
  PRIVACY: import.meta.env.VITE_SOCIAL_PRIVACY_URL?.trim() || '/privacy',
}
export function safeLegalLink(value, fallback) {
  try {
    const url = new URL(value, window.location.origin)
    return url.origin === window.location.origin && ['http:', 'https:'].includes(url.protocol)
      ? url.pathname + url.search + url.hash : fallback
  } catch { return fallback }
}
export function getLegalVersion(documentKey) {
  const doc = legalDocuments[documentKey]
  if (doc?.version?.trim()) return doc.version.trim()
  if (documentKey === 'terms') return legalVersions.TERMS
  if (documentKey === 'privacy' || documentKey === 'privacyConsent') return legalVersions.PRIVACY
  return ''
}
// .env에 설정된 약관 버전과 필수 문서 본문이 있으면 동의를 활성화합니다.
export const legalReady = Boolean(
  legalVersions.TERMS && legalVersions.PRIVACY &&
  legalDocuments.terms.body?.trim() &&
  legalDocuments.privacy.body?.trim() &&
  ['purpose', 'items', 'retention', 'refusalRight', 'refusalEffect']
    .every(key => legalDocuments.privacyConsent[key]?.trim())
)
export const requiredConsents = () => Object.entries(legalVersions)
  .map(([documentType, documentVersion]) => ({ documentType, documentVersion }))
export { isConsentMismatch } from './consentState'
