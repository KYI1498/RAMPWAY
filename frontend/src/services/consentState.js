// 1. 서버 요청 및 응답 · consentState
export const requiredTypes = Object.freeze(['TERMS', 'PRIVACY'])
export const allRequiredAgreed = values => requiredTypes.every(type => values.includes(type))
export const toggleAllRequired = checked => checked ? [...requiredTypes] : []
export const isConsentMismatch = error => error?.response?.data?.code === 'CONSENT_VERSION_MISMATCH'
