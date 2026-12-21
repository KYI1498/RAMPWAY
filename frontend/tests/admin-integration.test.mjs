import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { parse, compileScript } from '@vue/compiler-sfc'
import { adminReturnTarget } from '../src/utils/adminNavigation.js'
import { comparePlacementVehicleInputs } from '../src/views/admin/placementInputComparison.js'

test('administrator return routes retain plan and stop and reject external or wrong-role routes', () => {
  const route = '/admin/vessel?section=loading&stopId=1&planId=99'
  assert.equal(adminReturnTarget(route, 'VESSEL_MANAGER'), route)
  assert.equal(adminReturnTarget(route, 'ADMIN'), null)
  assert.equal(adminReturnTarget('//example.com/admin/vessel', 'VESSEL_MANAGER'), null)
  assert.equal(adminReturnTarget('/admin/vessel/../../login', 'VESSEL_MANAGER'), null)
})

test('login imports are compiled into the setup scope', () => {
  const source = readFileSync(new URL('../src/views/auth/LoginView.vue', import.meta.url), 'utf8')
  const { descriptor } = parse(source)
  const script = compileScript(descriptor, { id: 'login-test' })
  assert.ok(script.bindings.adminReturnTarget)
  assert.ok(script.bindings.useAdminAuthStore)
})

test('saved FINAL input detects newly eligible vehicles', () => {
  const vehicle = { id: 1, status: 'CHECKED_IN', boardingStopOrder: 1, alightingStopOrder: 2, actualWeightKg: 1000 }
  const saved = { vehicles: [vehicle] }
  const current = { currentStopOrder: 1, vehicles: [vehicle, { ...vehicle, id: 2 }] }
  const comparison = comparePlacementVehicleInputs(current, saved, 'FINAL')
  assert.equal(comparison.stale, true)
  assert.deepEqual(comparison.addedVehicleIds, ['2'])
})
