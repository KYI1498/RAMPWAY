import test from 'node:test'
import assert from 'node:assert/strict'
import { calculateDeckBalance, getMomentAxisPositions } from '../src/views/admin/balanceOffsets.js'

const dimensions = {
  deckWidthMm: 12800,
  deckLengthMm: 50200,
  layout: { boundary: [[-6400, 0], [6400, 0], [6400, 50200], [-6400, 50200]] },
}
const reference = { reference_x_mm: 0, reference_z_mm: 28100 }

test('transverse moments convert port-origin API x to centerline coordinates', () => {
  const result = calculateDeckBalance([
    { actualWeightKg: 10000, xMm: 7400, yMm: 28100 },
    { actualWeightKg: 5000, xMm: 5400, yMm: 18100 },
  ], dimensions, reference)
  assert.equal(result.totalWeightKg, 15000)
  assert.equal(result.transverseKgM, 5000)
  assert.equal(result.transverseOffsetM, 1 / 3)
  assert.deepEqual(result.physicalRange.transverse, { minM: -6.4, maxM: 6.4 })
})

test('24-vehicle moment basis yields the corrected plan 499 offsets', () => {
  const weightEach = 62415 / 24
  const result = calculateDeckBalance(Array.from({ length: 24 }, () => ({
    actualWeightKg: weightEach,
    xMm: 6400 + (15077.43 / 62415) * 1000,
    yMm: 28100 + (-416497.06 / 62415) * 1000,
  })), dimensions, reference)

  assert.equal(result.count, 24)
  assert.ok(Math.abs(result.totalWeightKg - 62415) < 1e-8)
  assert.ok(Math.abs(result.transverseKgM - 15077.43) < 1e-6)
  assert.ok(Math.abs(result.transverseOffsetM - 15077.43 / 62415) < 1e-10)
  assert.ok(Math.abs(result.longitudinalKgM - (-416497.06)) < 1e-6)
  assert.ok(Math.abs(result.longitudinalOffsetM - (-416497.06 / 62415)) < 1e-10)
  assert.ok(Math.abs((reference.reference_z_mm / 1000 + result.longitudinalOffsetM) - 21.43) < 0.005)
  assert.ok(Math.abs(Math.abs(result.longitudinalOffsetM) - 6.67) < 0.005)
  assert.ok(Math.abs(Math.abs(result.longitudinalOffsetM - (dimensions.deckLengthMm / 2 - reference.reference_z_mm) / 1000) - 3.67) < 0.005)
  assert.ok(Math.abs((reference.reference_z_mm - dimensions.deckLengthMm / 2) / 1000 - 3) < 1e-10)
  assert.deepEqual(result.physicalRange.longitudinal, { minM: -28.1, maxM: 22.1 })
})

test('missing measured weight or invalid coordinates suppress calculated offsets', () => {
  assert.equal(calculateDeckBalance([{ actualWeightKg: null, xMm: 6400, yMm: 1000 }], dimensions, reference), null)
  assert.equal(calculateDeckBalance([{ actualWeightKg: 1000, xMm: undefined, yMm: 1000 }], dimensions, reference), null)
})

test('reversed longitudinal chart puts stern left, bow right, and keeps zero aligned with the reference', () => {
  const zeroOffset = getMomentAxisPositions(-28.1, 22.1, 0, true)
  const bowOffset = getMomentAxisPositions(-28.1, 22.1, -6.67, true)
  const deckCenterOffset = (dimensions.deckLengthMm / 2 - reference.reference_z_mm) / 1000
  const deckCenter = getMomentAxisPositions(-28.1, 22.1, deckCenterOffset, true)

  assert.equal(deckCenterOffset, -3)
  assert.ok(Math.abs(zeroOffset.zeroPosition - 44.02390438247012) < 1e-10)
  assert.equal(deckCenter.valuePosition, 50)
  assert.equal(zeroOffset.valuePosition, zeroOffset.zeroPosition)
  assert.ok(Math.abs(bowOffset.zeroPosition - 44.02390438247012) < 1e-10)
  assert.ok(Math.abs(bowOffset.valuePosition - 57.31075697211155) < 1e-10)
  assert.ok(bowOffset.valuePosition > bowOffset.zeroPosition)
})

test('transverse chart retains its centered left-to-right orientation', () => {
  const positions = getMomentAxisPositions(-6.4, 6.4, 0.24)
  assert.equal(positions.zeroPosition, 50)
  assert.ok(positions.valuePosition > positions.zeroPosition)
})
