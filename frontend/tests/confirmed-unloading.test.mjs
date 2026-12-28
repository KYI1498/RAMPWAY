import test from 'node:test'
import assert from 'node:assert/strict'
import { runConfirmedVehicleOperation } from '../src/views/admin/operationalRamp.js'

test('하선 성공 응답 이후에만 이동하고 종료 후 재조회한다', async () => {
  const events = []
  let confirm
  const pending = new Promise(resolve => { confirm = resolve })
  const operation = runConfirmedVehicleOperation({
    request: () => pending,
    held: { complete: async () => events.push('animate'), cancel: () => events.push('cancel') },
    onConfirmed: () => events.push('confirmed'), onPlaybackError: () => events.push('error'),
    refresh: async () => events.push('refresh'),
  })
  assert.deepEqual(events, [])
  confirm()
  await operation
  assert.deepEqual(events, ['confirmed', 'animate', 'refresh'])
})
test('하선 실패는 이동과 재조회를 시작하지 않는다', async () => {
  const events = []
  await assert.rejects(runConfirmedVehicleOperation({
    request: async () => { throw Error('failed') },
    held: { complete: () => events.push('animate'), cancel: () => events.push('cancel') },
    onConfirmed: () => events.push('confirmed'), onPlaybackError: () => events.push('error'),
    refresh: () => events.push('refresh'),
  }), /failed/)
  assert.deepEqual(events, ['cancel'])
})
test('재생 실패에도 성공한 서버 상태를 재조회한다', async () => {
  const events = []
  await runConfirmedVehicleOperation({
    request: async () => {}, held: { complete: async () => { throw Error('render') }, cancel: () => events.push('cancel') },
    onConfirmed: () => events.push('confirmed'), onPlaybackError: () => events.push('error'),
    refresh: async () => events.push('refresh'),
  })
  assert.deepEqual(events, ['confirmed', 'cancel', 'error', 'refresh'])
})

test('경로 proof가 없어 재생을 건너뛰어도 가상 완료 처리 없이 실제 상태를 재조회한다', async () => {
  const events = []
  await runConfirmedVehicleOperation({
    request: async () => events.push('request'),
    held: { complete: async () => false, cancel: () => events.push('cancel') },
    onConfirmed: () => events.push('confirmed'),
    onPlaybackError: error => events.push(`playback:${error.message}`),
    refresh: async () => events.push('refresh'),
  })
  assert.deepEqual(events, ['request', 'confirmed', 'playback:PLAYBACK_UNAVAILABLE', 'refresh'])
})
