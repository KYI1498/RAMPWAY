import test from 'node:test'
import assert from 'node:assert/strict'
import { ttsApiBase } from '../src/services/ttsService.js'

test('TTS uses the AI origin unless explicitly overridden', () => {
  assert.equal(ttsApiBase({ VITE_AI_API_BASE_URL: 'http://ai:8001/' }), 'http://ai:8001')
  assert.equal(ttsApiBase({ VITE_AI_API_BASE_URL: 'http://ai', VITE_TTS_API_BASE_URL: 'http://voice/' }), 'http://voice')
  assert.equal(ttsApiBase({}), 'http://localhost:8001')
})
