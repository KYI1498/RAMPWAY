import test from 'node:test'
import assert from 'node:assert/strict'
import { runConfirmedVehicleOperation } from '../src/views/admin/operationalRamp.js'

test('승하선 이동을 재생한 뒤 완료를 저장한다', async () => {
  const events = []
  let finish
  const movement = new Promise(resolve => { finish = resolve })
  const operation = runConfirmedVehicleOperation({
    held: { complete: () => { events.push('animate'); return movement }, cancel: () => events.push('cancel') },
    request: async () => events.push('request'), onConfirmed: () => events.push('confirmed'),
    onPlaybackError: () => events.push('error'), refresh: async () => events.push('refresh'),
  })
  assert.deepEqual(events, ['animate'])
  finish(true)
  await operation
  assert.deepEqual(events, ['animate', 'request', 'confirmed', 'refresh'])
})

test('경로가 없으면 완료 API를 호출하지 않는다', async () => {
  const events = []
  await assert.rejects(runConfirmedVehicleOperation({
    held: { complete: async () => false, cancel: () => events.push('cancel') },
    request: async () => events.push('request'), onConfirmed: () => events.push('confirmed'),
    onPlaybackError: error => events.push(error.message), refresh: async () => events.push('refresh'),
  }), /PLAYBACK_UNAVAILABLE/)
  assert.deepEqual(events, ['cancel', 'PLAYBACK_UNAVAILABLE'])
})

test('저장 실패 시 서버 상태를 다시 조회한다', async () => {
  const events = []
  await assert.rejects(runConfirmedVehicleOperation({
    held: { complete: async () => true },
    request: async () => { throw Error('failed') }, onConfirmed: () => events.push('confirmed'),
    onPlaybackError: () => events.push('error'), refresh: async () => events.push('refresh'),
  }), /failed/)
  assert.deepEqual(events, ['refresh'])
})


test('하선은 서버 검증 후 반환된 경로로 재생한다', async () => {
  const calls = []
  const response = { transitEvent: { action: 'UNLOAD' } }
  await runConfirmedVehicleOperation({
    requestFirst: true,
    request: async () => { calls.push('request'); return response },
    held: { complete: async result => { assert.equal(result, response); calls.push('play'); return true } },
    onConfirmed: () => calls.push('confirmed'),
    onPlaybackError: () => calls.push('playback-error'),
    refresh: async () => calls.push('refresh'),
  })
  assert.deepEqual(calls, ['request', 'confirmed', 'play', 'refresh'])
})

test('하선 검증이 실패하면 애니메이션을 시작하지 않는다', async () => {
  let played = false
  await assert.rejects(runConfirmedVehicleOperation({
    requestFirst: true,
    request: async () => { throw new Error('blocked') },
    held: { complete: async () => { played = true }, cancel() {} },
    onConfirmed() {}, onPlaybackError() {}, refresh: async () => {},
  }), /blocked/)
  assert.equal(played, false)
})
