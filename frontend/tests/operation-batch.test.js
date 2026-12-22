import test from 'node:test'
import assert from 'node:assert/strict'
import { executeOperationBatch } from '../src/views/admin/operationBatch.js'

test('successful batches report progress in order', async () => {
  const calls = [], progress = []
  const ids = Array.from({ length: 103 }, (_, i) => i + 1)
  const result = await executeOperationBatch(ids, async chunk => {
    calls.push(chunk.length)
    return { results: chunk.map(id => ({ id, status: 'DONE' })) }
  }, rows => progress.push(rows.length))
  assert.deepEqual(calls, [100, 3])
  assert.deepEqual(progress, [100, 103])
  assert.equal(result.length, 103)
})

test('HTTP success with a failed or missing item remains visible and stops later batches', async () => {
  let calls = 0
  const result = await executeOperationBatch(Array.from({ length: 101 }, (_, i) => i + 1), async chunk => {
    calls++
    return { results: chunk.slice(0, 99).map(id => ({ id, status: id === 2 ? 'FAILED' : 'DONE', message: id === 2 ? 'STOP_NOT_OPERATING' : null })) }
  })
  assert.equal(calls, 1)
  assert.equal(result.find(row => row.id === 2).message, 'STOP_NOT_OPERATING')
  assert.equal(result.find(row => row.id === 100).status, 'FAILED')
})

test('network errors propagate to the caller', async () => {
  await assert.rejects(executeOperationBatch([1], async () => { throw new Error('network') }), /network/)
})
