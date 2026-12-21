import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveSceneDimensions } from '../src/views/admin/vesselDeckModels.js'

test('DB parking boundary drives the 30120 mm stern zone even without fixed lanes', () => {
  const layoutData = { profile:'STERN_40', unit:'mm', coordinate_system:{origin:[0,0,0],x_axis:'TRANSVERSE',y_axis:'HEIGHT',z_axis:'BOW_TO_STERN'},
    boundary:[[-6400,0],[6400,0],[6400,50200],[-6400,50200]],
    parking_boundary:[[-5800,6600],[5800,6600],[5800,49600],[-5800,49600]], lanes:[],
    height_zones:[{id:'STERN_RESTRICTED',z_min_mm:30120,z_max_mm:50200,max_height_mm:3000}] }
  const d=resolveSceneDimensions({lengthMm:65000,widthMm:14000},
    {lengthMm:50200,widthMm:12800,heightMm:4500,layoutData})
  assert.equal(d.heightZones.length,2)
  assert.equal(d.heightZones[0].z_min_mm,6600)
  assert.equal(d.heightZones[0].z_max_mm,30120)
  assert.equal(d.heightZones[1].z_min_mm,30120)
  assert.equal(d.heightZones[1].z_max_mm,49600)
  assert.equal(d.heightZones[1].max_height_mm,3000)
  assert.equal(d.heightZones[1].share_percent,19480/43000*100)
})

