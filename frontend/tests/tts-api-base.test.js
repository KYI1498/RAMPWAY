import test from 'node:test'
import assert from 'node:assert/strict'
import { boardingAnnouncementText, spokenVehiclePlate, ttsApiBase } from '../src/services/ttsService.js'

test('TTS uses the AI origin unless explicitly overridden', () => {
  assert.equal(ttsApiBase({ VITE_AI_API_BASE_URL: 'http://ai:8001/' }), 'http://ai:8001')
  assert.equal(ttsApiBase({ VITE_AI_API_BASE_URL: 'http://ai', VITE_TTS_API_BASE_URL: 'http://voice/' }), 'http://voice')
  assert.equal(ttsApiBase({ DEV: true }), 'http://localhost:8001')
  assert.equal(ttsApiBase({}), '')
})

test('vehicle plate digits are read individually in Korean', () => {
  assert.equal(spokenVehiclePlate('12가3456'), '일 이 가 삼 사 오 육')
  assert.equal(boardingAnnouncementText('12가3456'), '차량번호 일 이 가 삼 사 오 육님, 지금 승선해 주세요.')
  assert.equal(boardingAnnouncementText('12가3456', true), '차량번호 일 이 가 삼 사 오 육님, 다시 안내드립니다. 지금 승선해 주세요.')
})
