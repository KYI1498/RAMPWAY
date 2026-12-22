import test from 'node:test'
import assert from 'node:assert/strict'
import { isValidPassword } from '../src/utils/passwordPolicy.js'

test('비밀번호 정책: 8자 이상, 영문·숫자·특수문자 포함, UTF-8 72바이트 이하', () => {
  assert.equal(isValidPassword('Rampway1!'), true)
  assert.equal(isValidPassword('test1234@'), true)
  assert.equal(isValidPassword('a1!' + 'x'.repeat(69)), true)
  assert.equal(isValidPassword('Ab1!def'), false)
  assert.equal(isValidPassword('abcdefgh1'), false)
  assert.equal(isValidPassword('abcdefgh!'), false)
  assert.equal(isValidPassword('12345678!'), false)
  assert.equal(isValidPassword('abcdefg 1'), false)
  assert.equal(isValidPassword('a1!' + 'x'.repeat(70)), false)
  assert.equal(isValidPassword('a1!' + '가'.repeat(24)), false)
})
