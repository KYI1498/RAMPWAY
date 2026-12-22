import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveSceneDimensions, resolveScenePosition, resolveLayoutRectangle } from '../src/views/admin/vesselDeckModels.js'
import { placementLayoutCoordinates } from '../src/views/admin/placementRevisionCoordinates.js'
for (const [name, start, end, casingMin, casingMax] of [
  ['centered', -6400, 6400, -800, 800], ['port-origin', 0, 12800, 5600, 7200],
]) {
  test(`STERN_40 ${name} layout and port-origin placements align`, () => {
    const layoutData = { profile: 'STERN_40', unit: 'mm',
      coordinate_system: {origin: [0,0,0], x_axis:'TRANSVERSE', y_axis:'HEIGHT', z_axis:'BOW_TO_STERN'},
      boundary: [[start,0],[end,0],[end,50200],[start,50200]], lanes: [], height_zones: [] }
    const dimensions = resolveSceneDimensions({lengthMm:65000,widthMm:14000},
      {lengthMm:50200,widthMm:12800,heightMm:4500,layoutData})
    assert.deepEqual(dimensions.boundary, [[25.1,-6.4],[25.1,6.4],[-25.1,6.4],[-25.1,-6.4]])
    assert.deepEqual(resolveScenePosition(dimensions, ...placementLayoutCoordinates(dimensions, 6400, 25100)), {xMm:0,zMm:0})
    assert.deepEqual(resolveLayoutRectangle(dimensions, {x_min_mm:casingMin,x_max_mm:casingMax,z_min_mm:42900,z_max_mm:49900}),
      {minX:-24800,maxX:-17800,minZ:-800,maxZ:800})
  })
}
