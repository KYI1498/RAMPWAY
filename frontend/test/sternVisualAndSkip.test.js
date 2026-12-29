import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveSternTintZone } from '../src/views/admin/sceneDimensions.js'
import { runConfirmedVehicleOperation } from '../src/views/admin/operationalRamp.js'
import { virtualUnloadRoute } from '../src/views/admin/virtualUnloadRoute.js'
test('선미 색상은 전체 갑판 40%이며 검증 데이터를 변경하지 않는다', () => {
  const d = { stern40: true, layout: { boundary: [[0,0],[12800,0],[12800,50200],[0,50200]], ramps: [{ id: "BOW_RAMP", x_center_mm: 6400, z_mm: 0, width_mm: 5800, length_mm: 4600 }] } }
  const original = structuredClone(d)
  assert.equal(resolveSternTintZone(d).z_min_mm, 30120)
  assert.equal(resolveSternTintZone(d).z_max_mm, 50200)
  assert.deepEqual(d, original)
})
test('gate 밖과 잘못된 방향은 거부한다', () => {
  const dimensions = { stern40: true, deckWidthMm: 12800, deckLengthMm: 50200, layout: { boundary: [[0,0],[12800,0],[12800,50200],[0,50200]], ramps: [{ id: "BOW_RAMP", x_center_mm: 6400, z_mm: 0, width_mm: 5800, length_mm: 4600 }] } }
  const ramp = { userData: { hingeX: 28.235, lengthMm: 4600, widthMm: 5800, centerZMm: 0, geometrySource: { widthSource: "DB", lengthSource: "DB" }, openRotationZ: -0.18 } }
  const event = { xMm: 11000, yMm: 12000, lengthMm: 4000, widthMm: 1600, gateMinXMm: 600, gateMaxXMm: 12200, gateYmm: 0, waypoints: [{xMm:11000,yMm:12000},{xMm:11000,yMm:-2000}] }
  const args = { dimensions, ramp, event, vehicles: [], deckId: 1, vehicleId: 1 }
  assert.equal(virtualUnloadRoute(args).ok, false)
  const centered = { ...event, xMm: 6400, waypoints: event.waypoints.map(p => ({ ...p, xMm: 6400 })) }
  assert.equal(virtualUnloadRoute({ ...args, event: centered }).ok, true)
  assert.equal(virtualUnloadRoute({ ...args, event: centered }).surface.widthMm, 5800)
  assert.equal(virtualUnloadRoute({ ...args, event: { ...event, gateMaxXMm: 13000 } }).ok, false)
  assert.equal(virtualUnloadRoute({ ...args, event: { ...event, waypoints: [...event.waypoints].reverse() } }).ok, false)
})
test('생략 시 서버 요청과 갱신은 한 번씩 실행한다', async () => {
  const calls = []
  await runConfirmedVehicleOperation({ request: async () => calls.push('request'),
    held: { complete: async () => calls.push('play'), cancel: () => calls.push('cancel') },
    skipPlayback: () => true, onConfirmed: () => calls.push('confirmed'),
    onPlaybackError: () => calls.push('error'), refresh: async () => calls.push('refresh') })
  assert.deepEqual(calls, ['request','confirmed','cancel','refresh'])
})
test('생략 시 서버 실패는 완료로 처리하지 않는다', async () => {
  const calls = []
  await assert.rejects(runConfirmedVehicleOperation({ request: async () => { throw Error('failed') },
    held: { cancel: () => calls.push('cancel') }, skipPlayback: () => true,
    onConfirmed: () => calls.push('confirmed'), onPlaybackError: () => calls.push('error'),
    refresh: async () => calls.push('refresh') }), /failed/)
  assert.deepEqual(calls, ['cancel'])
})

for (const action of ['load', 'unload']) {
  test(action + ': 생략 해제 후 남은 차량만 재생하고 요청은 중복하지 않는다', async () => {
    let skip = false
    const calls = []
    for (const id of [1, 2, 3]) {
      if (id === 1) skip = true
      if (id === 3) skip = false
      await runConfirmedVehicleOperation({
        request: async () => { calls.push('request:' + id) },
        held: { complete: async () => { calls.push('play:' + id); return true },
          cancel: () => calls.push('cancel:' + id) },
        skipPlayback: () => skip,
        onConfirmed: () => calls.push('confirmed:' + id),
        onPlaybackError: () => calls.push('error:' + id),
        refresh: async () => calls.push('refresh:' + id),
      })
    }
    assert.deepEqual(calls.filter(c => c.startsWith('request:')), ['request:1','request:2','request:3'])
    assert.deepEqual(calls.filter(c => c.startsWith('play:')), ['play:3'])
    assert.equal(calls.filter(c => c.startsWith('refresh:')).length, 3)
  })
}
