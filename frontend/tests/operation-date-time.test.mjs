import test from 'node:test'
import assert from 'node:assert/strict'
import { koreaDate, koreaTime } from '../src/views/admin/operationDateTime.js'

test('관리자 운항 날짜와 시간은 한국 시간 기준으로 표시한다', () => {
  assert.equal(koreaDate('2026-12-31T15:00:00Z'), '2027-01-01')
  assert.equal(koreaTime('2026-12-31T15:00:00Z'), '00:00')
  assert.equal(koreaTime('2026-12-30T05:00:00Z'), '14:00')
  assert.equal(koreaTime(null), '')
  assert.equal(koreaTime('invalid'), '')
})
