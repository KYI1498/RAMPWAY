import test from 'node:test'
import assert from 'node:assert/strict'
import { ref } from 'vue'
import { runExclusiveAction } from '../src/views/admin/placementActions.js'

test('중복 실행 방지 및 오류 후 잠금 해제', async () => {
  const busy = ref(false)
  let finish, count = 0
  const pending = new Promise(resolve => { finish = resolve })
  const action = () => runExclusiveAction(busy, async () => { count++; await pending })
  const first = action(), second = action()
  assert.equal(count, 1)
  finish()
  await Promise.all([first, second])
  assert.equal(busy.value, false)
  await assert.rejects(runExclusiveAction(busy, async () => { throw new Error('failure') }))
  assert.equal(busy.value, false)
})
