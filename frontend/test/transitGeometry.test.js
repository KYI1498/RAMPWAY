import test from 'node:test'
import assert from 'node:assert/strict'
import { validateTransitGeometry } from '../src/views/admin/transitGeometry.js'

const layout={ ramps:[{id:'BOW_RAMP',x_center_mm:0,z_mm:0,width_mm:5800,length_mm:4600}],
  obstacles:[{type:'CASING',x_min_mm:-800,x_max_mm:800,z_min_mm:42900,z_max_mm:49900}] }
const event={ action:'BOARD',transitCurvePolicy:'CUBIC_HERMITE_V1',transitClearancePolicy:'GEOMETRY_ONLY_V1',
  reservationVehicleId:1877,lengthMm:5135,widthMm:1740,heightMm:1970,
  rampApproach:{xMm:6400,yMm:-7167.5,headingRad:0},
  waypoints:[{xMm:6400,yMm:-2567.5,headingRad:0},{xMm:6400,yMm:2567.5,headingRad:0},
    {xMm:6400,yMm:15000,headingRad:0}] }
const check=(e=event,vehicles=[]) => validateTransitGeometry({event:e,layout,vehicles,deckId:3})
test('transit permits a non-overlapping vehicle inside the parking clearance, while parking still requires 600 mm', () => {
  const near={id:1872,status:'LOADED',onboardPositionVerified:true,lengthMm:3595,widthMm:1595,
    onboardPosition:{deckId:3,xMm:8420,yMm:8000}}
  assert.equal(check(event,[near]).ok,true)
  const parkedNear={...near,onboardPosition:{deckId:3,xMm:8420,yMm:15000}}
  assert.equal(check(event,[parkedNear]).reason,'PARK_VEHICLE_CLEARANCE')
  const collision={...near,onboardPosition:{deckId:3,xMm:6400,yMm:8000}}
  assert.equal(check(event,[collision]).reason,'VEHICLE_COLLISION:1872')
})
test('rejects an unregistered curve, ramp overflow and physical wall overflow', () => {
  assert.equal(check({...event,transitClearancePolicy:'UNKNOWN'}).ok,false)
  const shifted=x=>({...event,rampApproach:{...event.rampApproach,xMm:x},
    waypoints:event.waypoints.map(p=>({...p,xMm:x}))})
  assert.equal(check(shifted(3000)).reason,'RAMP_GATE_PATH_OUTSIDE')
  assert.equal(check(shifted(500)).reason,'PARK_CONSTRAINT')
})
