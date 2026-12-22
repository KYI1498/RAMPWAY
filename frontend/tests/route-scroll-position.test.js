import test from 'node:test'
import assert from 'node:assert/strict'
import { routeScrollPosition } from '../src/router/scrollPosition.js'

const loading = { path: '/admin/vessel', hash: '', query: { section: 'loading', planId: '483' } }

test('selection and refresh query changes keep the current viewport', () => {
  assert.equal(routeScrollPosition({ ...loading, query: { section: 'loading', planId: '484' } }, loading), false)
  assert.equal(routeScrollPosition({ ...loading, query: { ...loading.query, stopId: '2' } }, loading), false)
  assert.equal(routeScrollPosition(loading, loading), false)
})

test('different pages and admin sections start at the top', () => {
  assert.deepEqual(routeScrollPosition({ ...loading, query: { section: 'schedule' } }, loading), { top: 0 })
  assert.deepEqual(routeScrollPosition({ path: '/other', query: {}, hash: '' }, loading), { top: 0 })
})

test('new anchors and history restoration remain supported', () => {
  assert.deepEqual(routeScrollPosition({ ...loading, hash: '#details' }, loading), { el: '#details', top: 88 })
  const saved = { left: 0, top: 850 }
  assert.deepEqual(routeScrollPosition(loading, loading, saved), saved)
})
