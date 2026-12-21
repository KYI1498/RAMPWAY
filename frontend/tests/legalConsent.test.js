import test from 'node:test'
import assert from 'node:assert/strict'
import { allRequiredAgreed, toggleAllRequired, isConsentMismatch } from '../src/services/consentState.js'

test('필수 동의 누락 및 전체 해제', () => {
  assert.equal(allRequiredAgreed([]), false)
  assert.equal(allRequiredAgreed(['TERMS']), false)
  assert.equal(allRequiredAgreed(toggleAllRequired(true)), true)
  assert.deepEqual(toggleAllRequired(false), [])
  assert.equal(allRequiredAgreed(['PRIVACY']), false)
})
test('서버 버전 불일치는 코드로 구분', () => {
  assert.equal(isConsentMismatch({ response: { data: { code: 'CONSENT_VERSION_MISMATCH' } } }), true)
  assert.equal(isConsentMismatch({ response: { status: 409, data: { message: '다른 오류' } } }), false)
  assert.equal(isConsentMismatch(null), false)
})
