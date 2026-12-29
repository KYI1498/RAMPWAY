import test from 'node:test'
import assert from 'node:assert/strict'
import { validateRampCurve } from '../src/views/admin/rampCurveTransit.js'
import { confirmedTransitWaypoints, confirmedTransitPose } from '../src/views/admin/confirmedTransit.js'
const rows=[{"id":1872,"x":3737.5,"z":38382.5,"l":3595,"w":1595,"h":1485,"status":"LOADED"},{"id":1879,"x":5932.5,"z":38382.5,"l":3595,"w":1595,"h":1485,"status":"LOADED"},{"id":1883,"x":9862.209030489488,"z":43568.776973390064,"l":5135,"w":1740,"h":1970,"status":"LOADED"},{"id":1871,"x":11277.5,"z":36102.5,"l":3595,"w":1595,"h":1485,"status":"LOADED"},{"id":1877,"x":1470,"z":34637.5,"l":5135,"w":1740,"h":1970,"status":"LOADED"},{"id":1880,"x":3990,"z":33530,"l":4910,"w":1860,"h":1445,"status":"LOADED"},{"id":1881,"x":6450,"z":33530,"l":4910,"w":1860,"h":1445,"status":"LOADED"},{"id":1875,"x":8950,"z":32565,"l":4910,"w":1860,"h":1445,"status":"LOADED"},{"id":1869,"x":11277.5,"z":31907.5,"l":3595,"w":1595,"h":1485,"status":"LOADED"},{"id":1874,"x":1530,"z":29015,"l":4910,"w":1860,"h":1445,"status":"LOADED"},{"id":1870,"x":4030,"z":28020,"l":4910,"w":1860,"h":1445,"status":"LOADED"},{"id":1873,"x":6490,"z":28020,"l":4910,"w":1860,"h":1445,"status":"LOADED"},{"id":1882,"x":9105,"z":26780,"l":5460,"w":1900,"h":1495,"status":"LOADED"},{"id":1876,"x":1550,"z":23230,"l":5460,"w":1900,"h":1495,"status":"LOADED"},{"id":1884,"x":9310,"z":21022.5,"l":4855,"w":2310,"h":2915,"status":"LOADED"},{"id":1878,"x":6345,"z":20635,"l":8660,"w":2420,"h":2660,"status":"LOADED"},{"id":1864,"x":3737.5,"z":18102.5,"l":3595,"w":1595,"h":1485,"status":"LOADED"},{"id":1868,"x":1470,"z":14677.5,"l":5135,"w":1740,"h":1970,"status":"LOADED"},{"id":1861,"x":3737.5,"z":13907.5,"l":3595,"w":1595,"h":1485,"status":"LOADED"},{"id":1863,"x":5932.5,"z":13907.5,"l":3595,"w":1595,"h":1485,"status":"LOADED"},{"id":1867,"x":9650,"z":12297.5,"l":11395,"w":2500,"h":3780,"status":"CHECKED_IN"},{"id":1862,"x":1530,"z":9055,"l":4910,"w":1860,"h":1445,"status":"CHECKED_IN"},{"id":1865,"x":3990,"z":9055,"l":4910,"w":1860,"h":1445,"status":"CHECKED_IN"},{"id":1866,"x":6450,"z":9055,"l":4910,"w":1860,"h":1445,"status":"CHECKED_IN"}]
const layout={profile:'STERN_40',ramps:[{id:'BOW_RAMP',x_center_mm:0,z_mm:0,width_mm:5800,length_mm:4600}],
  obstacles:[{type:'CASING',x_min_mm:-800,x_max_mm:800,z_min_mm:42900,z_max_mm:49900}]}
function fixture(action='BOARD') {
  const v=rows.find(r=>r.id===1867),from=-4600-v.l/2,start=-5499,end=v.z
  const zs=new Set([from,start,end])
  for(let i=1;i<32;i++) zs.add(start+(end-start)*i/32)
  const points=[...zs].sort((a,b)=>a-b).map(z=>{
    const t=Math.max(0,Math.min(1,(z-start)/(end-start))),t2=t*t,t3=t2*t
    const s=10*t3-15*t3*t+6*t3*t2,d=(30*t2-60*t3+30*t2*t2)/(end-start)
    return {xMm:z===end?v.x:6400+(v.x-6400)*s,yMm:z,headingRad:Math.atan((v.x-6400)*d)}
  })
  if(action==='UNLOAD') points.reverse()
  return {reservationVehicleId:v.id,action,xMm:v.x,yMm:v.z,lengthMm:v.l,widthMm:v.w,heightMm:v.h,
    transitCurvePolicy:'CUBIC_RAMP_SWEEP_V1',transitClearancePolicy:'GEOMETRY_ONLY_V1',waypoints:points}
}
const vehicles=rows.filter(r=>r.status==='LOADED').map(r=>({id:r.id,status:'LOADED',lengthMm:r.l,widthMm:r.w,
  onboardPositionVerified:true,onboardPosition:{deckId:3,xMm:r.x,yMm:r.z}}))
test('early ramp turn passes full geometry in both directions',()=>{
  for(const action of ['BOARD','UNLOAD']){
    const event=fixture(action)
    const result=validateRampCurve({event,layout,vehicles,deckId:3}); assert.equal(result.ok,true,JSON.stringify(result))
    assert.equal(confirmedTransitWaypoints(event).length,event.waypoints.length)
  }
})
test('blocked ramp, occupancy, and parking remain rejected',()=>{
  const event=fixture()
  assert.equal(validateRampCurve({event,layout:{...layout,ramps:[{...layout.ramps[0],width_mm:1000}]},vehicles,deckId:3}).ok,false)
  const blocker={id:999,status:'LOADED',lengthMm:4000,widthMm:1800,onboardPositionVerified:true,
    onboardPosition:{deckId:3,xMm:6400,yMm:0}}
  assert.equal(validateRampCurve({event,layout,vehicles:[...vehicles,blocker],deckId:3}).ok,false)
  assert.equal(validateRampCurve({event:{...event,xMm:6400},layout,vehicles,deckId:3}).ok,false)
})
test('rendered cubic follows the same heading in scene coordinates',()=>{
  const a={xMm:100,zMm:200,headingRad:.1},b={xMm:1100,zMm:400,headingRad:.2}
  const p=confirmedTransitPose(a,b,0),q=confirmedTransitPose(a,b,1)
  assert.equal(p.xMm,100);assert.equal(p.zMm,200);assert.ok(Math.abs(p.rotationY-.1)<1e-12)
  assert.equal(q.xMm,1100);assert.equal(q.zMm,400);assert.ok(Math.abs(q.rotationY-.2)<1e-12)
})
