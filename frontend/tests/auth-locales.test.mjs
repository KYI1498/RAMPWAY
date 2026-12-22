import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { createI18n } from 'vue-i18n'

for (const locale of ['ko', 'en', 'ja', 'zh']) {
  test(`${locale} 회원가입과 이메일 안내 번역을 렌더링한다`, () => {
    const read = name => JSON.parse(readFileSync(new URL(`../src/locales/${locale}/${name}.json`, import.meta.url), 'utf8'))
    const auth = read('auth').auth
    const lookup = read('booking-lookup')['booking-lookup'] ?? read('booking-lookup')['bookingLookup'] ?? read('booking-lookup')
    const i18n = createI18n({ legacy: false, locale, messages: { [locale]: { auth, lookup } } })
    const translate = (value, path) => {
      if (typeof value === 'string') assert.equal(typeof i18n.global.t(path), 'string')
      else if (value && typeof value === 'object') {
        for (const [key, child] of Object.entries(value)) translate(child, path ? path + '.' + key : key)
      }
    }
    translate(auth, 'auth')
    translate(lookup, 'lookup')
  })
}
