// Continuous conservative footprint check for the server's piecewise cubic ramp curve.
const finite = Number.isFinite
function rectangle(x,z,hw,hl,a=0) {
  const s=Math.sin(a), c=Math.cos(a)
  return [[-1,-1],[1,-1],[1,1],[-1,1]].map(([u,v]) => [x+u*hw*c+v*hl*s,z-u*hw*s+v*hl*c])
}
function clip(p,z,above) {
  const out=[]
  for(let i=0;i<p.length;i++) {
    const a=p[i],b=p[(i+1)%p.length],aa=above?a[1]>=z:a[1]<=z,bb=above?b[1]>=z:b[1]<=z
    if(aa) out.push(a)
    if(aa!==bb) {const t=(z-a[1])/(b[1]-a[1]);out.push([a[0]+t*(b[0]-a[0]),z])}
  }
  return out
}
function separation(a,b) {
  let max=-Infinity
  for(const p of [a,b]) for(let i=0;i<2;i++) {
    const dx=p[i+1][0]-p[i][0],dz=p[i+1][1]-p[i][1],n=Math.hypot(dx,dz),ax=-dz/n,az=dx/n
    const pa=a.map(q=>q[0]*ax+q[1]*az),pb=b.map(q=>q[0]*ax+q[1]*az)
    max=Math.max(max,Math.min(...pa)-Math.max(...pb),Math.min(...pb)-Math.max(...pa))
  }
  return max
}
export function validateRampCurve({event,layout,vehicles=[],deckId}) {
  const fail=reason=>({ok:false,reason}), ramp=layout?.ramps?.[0], casing=layout?.obstacles?.[0]
  if(event?.transitCurvePolicy!=='CUBIC_RAMP_SWEEP_V1' || event.transitClearancePolicy!=='GEOMETRY_ONLY_V1'
    || layout?.profile!=='STERN_40' || ramp?.id!=='BOW_RAMP' || casing?.type!=='CASING'
    || ![ramp.x_center_mm,ramp.z_mm,ramp.width_mm,ramp.length_mm,event.lengthMm,event.widthMm,event.heightMm,
      casing.x_min_mm,casing.x_max_mm,casing.z_min_mm,casing.z_max_mm].every(finite)
    || ramp.z_mm!==0 || ramp.width_mm<=0 || ramp.length_mm<=0 || event.lengthMm<=0 || event.widthMm<=0
    || event.heightMm<=0 || event.heightMm>4500 || casing.x_min_mm!==-800 || casing.x_max_mm!==800
    || casing.z_min_mm!==42900 || casing.z_max_mm!==49900) return fail('CURVE_INVALID')
  const points=event.waypoints
  if(!Array.isArray(points) || points.length<2 || points.length>128
    || !points.every(p=>p && [p.xMm,p.yMm,p.headingRad].every(finite))) return fail('CURVE_INVALID')
  if(!['BOARD','UNLOAD'].includes(event.action)) return fail('CURVE_INVALID')
  const path=(event.action==='BOARD'?points:[...points].reverse()).map(p=>({x:p.xMm-6400,z:p.yMm,a:p.headingRad}))
  const hw=event.widthMm/2,hl=event.lengthMm/2,first=path[0],last=path.at(-1)
  if(first.z!==-ramp.length_mm-hl || first.a!==0 || last.x!==event.xMm-6400 || last.z!==event.yMm || Math.abs(last.a)>1e-12)
    return fail('CURVE_ENDPOINT')
  if(last.x-hw< -5800 || last.x+hw>5800 || last.z-hl<6600 || last.z+hl>49600
    || (event.heightMm>3000 && last.z+hl>30120) || (last.x+hw> -1400 && last.x-hw<1400 && last.z+hl>41900))
    return fail('PARK_CONSTRAINT')
  const others=[],rows=[]
  if(!Array.isArray(vehicles)) return fail('LIVE_OCCUPANCY_UNAVAILABLE')
  for(const v of vehicles) {
    if(String(v.id)===String(event.reservationVehicleId) || v.status!=='LOADED') continue
    const p=v.onboardPosition
    if(!v.onboardPositionVerified || !p || p.deckId==null || ![p.xMm,p.yMm,v.widthMm,v.lengthMm].every(finite))
      return fail('LIVE_OCCUPANCY_UNAVAILABLE')
    if(String(p.deckId)!==String(deckId)) continue
    const o={id:v.id,x:p.xMm-6400,z:p.yMm,hw:v.widthMm/2,hl:v.lengthMm/2}
    if(Math.max(Math.abs(last.x-o.x)-hw-o.hw,Math.abs(last.z-o.z)-hl-o.hl)<600) return fail('PARK_VEHICLE_CLEARANCE')
    others.push(o);rows.push({id:v.id,included:true,reason:'실제 승선 차량'})
  }
  for(let i=1;i<path.length;i++) {
    const a=path[i-1],b=path[i],dz=b.z-a.z
    if(dz<=0 || Math.abs(a.a)>=Math.PI/2 || Math.abs(b.a)>=Math.PI/2) return fail('CURVE_INVALID')
    const x=[a.x,a.x+dz*Math.tan(a.a)/3,b.x-dz*Math.tan(b.a)/3,b.x]
    const d0=3*(x[1]-x[0])/dz,d1=3*(x[2]-x[1])/dz,d2=3*(x[3]-x[2])/dz
    const rate=Math.max(Math.abs(d0),Math.abs(d1),Math.abs(d2)),second=2*Math.max(Math.abs(d1-d0),Math.abs(d2-d1))/dz
    const n=Math.max(1,Math.ceil(dz/20))
    if(n>10000) return fail('CURVE_INVALID')
    const eps=(Math.hypot(1,rate)+Math.hypot(hw,hl)*second)*dz/n/2+1e-6
    for(let j=0;j<n;j++) {
      const t=(j+.5)/n,u=1-t,z=a.z+dz*t,cx=u*u*u*x[0]+3*u*u*t*x[1]+3*u*t*t*x[2]+t*t*t*x[3]
      const slope=u*u*d0+2*u*t*d1+t*t*d2,p=rectangle(cx,z,hw,hl,Math.atan(slope))
      const rampPart=clip(clip(p,-ramp.length_mm-eps,true),eps,false)
      if(rampPart.some(q=>q[0]<ramp.x_center_mm-ramp.width_mm/2+eps || q[0]>ramp.x_center_mm+ramp.width_mm/2-eps))
        return fail('RAMP_GATE_PATH_OUTSIDE')
      if(clip(p,-eps,true).some(q=>q[0]<-6400+eps || q[0]>6400-eps)) return fail('WALL')
      if(p.some(q=>q[1]>50200-eps || (event.heightMm>3000 && q[1]>30120-eps))) return fail('HEIGHT_OR_STERN')
      if(separation(p,rectangle(0,46400,800,3500))<=eps) return fail('CASING')
      for(const o of others) if(separation(p,rectangle(o.x,o.z,o.hw,o.hl))<=eps) return fail('VEHICLE_COLLISION:'+o.id)
    }
  }
  return {ok:true,report:{vehicleId:event.reservationVehicleId,requiredGapMm:0,parkingGapMm:600,rows,ok:true,reason:null}}
}
