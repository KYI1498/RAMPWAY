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
// 서버가 요구하는 PRIVACY 동의는 공개 방침과 별도 승인된 안내가 있어야 활성화합니다.
export const legalReady = Boolean(
  legalDocuments.approved && legalVersions.TERMS && legalVersions.PRIVACY &&
  legalDocuments.terms.body && legalDocuments.terms.effectiveDate &&
  legalDocuments.terms.version === legalVersions.TERMS &&
  legalDocuments.privacy.body && legalDocuments.privacy.effectiveDate &&
  legalDocuments.privacy.version === legalVersions.PRIVACY &&
  legalDocuments.privacyConsent.version === legalVersions.PRIVACY &&
  ['purpose', 'items', 'retention', 'refusalRight', 'refusalEffect']
    .every(key => legalDocuments.privacyConsent[key]?.trim())
)
export const requiredConsents = () => Object.entries(legalVersions)
  .map(([documentType, documentVersion]) => ({ documentType, documentVersion }))
export { isConsentMismatch } from './consentState'
