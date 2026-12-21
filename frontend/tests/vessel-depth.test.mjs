import test from 'node:test'
import assert from 'node:assert/strict'
import { resolveSceneDimensions } from '../src/views/admin/vesselDeckModels.js'
test('hull depth comes from vessel and remains distinct from deck height', () => {
 const layoutData={profile:'STERN_40',unit:'mm',coordinate_system:{origin:[0,0,0],x_axis:'TRANSVERSE',y_axis:'HEIGHT',z_axis:'BOW_TO_STERN'},boundary:[[-6400,0],[6400,0],[6400,50200],[-6400,50200]]}
 const deck={lengthMm:50200,widthMm:12800,heightMm:4500,layoutData}
 const scene=resolveSceneDimensions({lengthMm:56470,widthMm:13500,depthMm:3000},deck)
 assert.equal(scene.hullDepthMm,3000)
 assert.equal(scene.deckHeightMm,4500)
 assert.equal(resolveSceneDimensions({lengthMm:56470,widthMm:13500},deck).hullDepthMm,null)
})
