import test from 'node:test'
import assert from 'node:assert/strict'
import { loginErrorPresentation, systemErrorKey, errorDialog, showErrorDialog, closeErrorDialog } from '../src/services/errorPresentation.js'

const response = (status, code, message = 'internal details') => ({ response: { status, data: { code, message } } })

test('login credentials use one safe inline message', () => {
  for (const code of ['UNAUTHORIZED', 'INVALID_CREDENTIALS', 'HTTP_401']) {
    assert.deepEqual(loginErrorPresentation(response(401, code)), { inline: 'invalidCredentials' })
  }
})

test('system errors use safe localized keys', () => {
  for (const [status, key] of [[403, 'forbidden'], [404, 'notFound'], [429, 'rateLimited'], [500, 'server'], [502, 'unavailable'], [503, 'unavailable'], [504, 'unavailable']]) {
    assert.deepEqual(loginErrorPresentation(response(status, 'OTHER')), { dialog: key })
  }
  assert.equal(systemErrorKey({ isAxiosError: true }), 'network')
  assert.equal(systemErrorKey(response(401, 'SOCIAL_SESSION_INVALID')), 'socialSession')
  assert.equal(systemErrorKey(response(502, 'SOCIAL_PROVIDER_ERROR')), 'unavailable')
})

test('repeated errors do not stack dialogs', () => {
  closeErrorDialog()
  showErrorDialog('server')
  showErrorDialog('server')
  showErrorDialog('network')
  assert.equal(errorDialog.value, 'server')
  closeErrorDialog()
  assert.equal(errorDialog.value, null)
})
