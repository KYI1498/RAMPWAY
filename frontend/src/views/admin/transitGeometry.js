// Geometric transit validation for the certified STERN_40 deck. Coordinates are API mm.
const finite = Number.isFinite
const mix = (a, b) => (a + b) / 2
function split(x, z0, z1, depth, visit) {
  if (!depth) return visit(x, z0, z1)
  const a=mix(x[0],x[1]), b=mix(x[1],x[2]), c=mix(x[2],x[3])
  const d=mix(a,b), e=mix(b,c), m=mix(d,e), z=mix(z0,z1)
  return split([x[0],a,d,m],z0,z,depth-1,visit) || split([m,e,c,x[3]],z,z1,depth-1,visit)
}
function projection(base, other, angle) {
  const peak=Math.min(angle,Math.atan2(other,base))
  return base*Math.cos(peak)+other*Math.sin(peak)
}
const intersects = (a,b,c,d) => a < d && b > c

export function validateTransitGeometry({ event, layout, vehicles, deckId }) {
  const fail = reason => ({ ok: false, reason })
  const ramp=layout?.ramps?.find(r => r.id === 'BOW_RAMP'), casing=layout?.obstacles?.find(o => o.type === 'CASING')
  const points=event?.waypoints, approach=event?.rampApproach
  if (event?.transitCurvePolicy !== 'CUBIC_HERMITE_V1' || event?.transitClearancePolicy !== 'GEOMETRY_ONLY_V1'
    || !ramp || !casing || !Array.isArray(points) || points.length<2 || !Array.isArray(vehicles)
    || ![ramp.x_center_mm,ramp.z_mm,ramp.width_mm,ramp.length_mm,casing.x_min_mm,casing.x_max_mm,
      casing.z_min_mm,casing.z_max_mm,event.lengthMm,event.widthMm,event.heightMm].every(finite)
    || ramp.z_mm!==0 || ramp.width_mm<=0 || ramp.length_mm<=0) return fail('TRANSIT_GEOMETRY_UNAVAILABLE')
  const path=[...points,approach]
  if (!path.every(p => p && [p.xMm,p.yMm,p.headingRad].every(finite))) return fail('TRANSIT_CURVE_INVALID')
  if (event.action==='BOARD') path.splice(0,path.length,...[approach,...points])
  else if (event.action==='UNLOAD') path.reverse()
  else return fail('TRANSIT_CURVE_INVALID')
  const hw=event.widthMm/2, hl=event.lengthMm/2
  if (hw<=0 || hl<=0 || event.heightMm<=0 || event.heightMm>4500) return fail('HEIGHT_LIMIT')
  const others=[], rows=[]
  for (const v of vehicles) {
    if (String(v.id)===String(event.reservationVehicleId) || v.status!=='LOADED') continue
    const p=v.onboardPosition
    if (!v.onboardPositionVerified || !p || p.deckId==null || ![p.xMm,p.yMm,v.widthMm,v.lengthMm].every(finite))
      return fail('LIVE_OCCUPANCY_UNAVAILABLE')
    if (String(p.deckId)!==String(deckId)) continue
    others.push({ id:v.id,x:p.xMm,z:p.yMm,hw:v.widthMm/2,hl:v.lengthMm/2 })
    rows.push({ id:v.id,included:true,reason:'실제 승선 차량' })
  }
  const target=points[event.action==='BOARD' ? points.length-1 : 0]
  if (target.xMm-hw<600 || target.xMm+hw>12200 || target.yMm-hl<6600 || target.yMm+hl>49600
    || (event.heightMm>3000 && target.yMm+hl>30120)
    || (target.xMm+hw>5000 && target.xMm-hw<7800 && target.yMm+hl>41900)) return fail('PARK_CONSTRAINT')
  for (const o of others) if (Math.max(Math.abs(target.xMm-o.x)-hw-o.hw,Math.abs(target.yMm-o.z)-hl-o.hl)<600)
    return fail('PARK_VEHICLE_CLEARANCE')
  for (let i=0;i<path.length-1;i++) {
    const a=path[i], b=path[i+1], dz=b.yMm-a.yMm
    if (dz<=0) return fail('TRANSIT_CURVE_INVALID')
    const curve=[a.xMm,a.xMm+dz*Math.tan(a.headingRad)/3,b.xMm-dz*Math.tan(b.headingRad)/3,b.xMm]
    const reason=split(curve,a.yMm,b.yMm,6,(x,z0,z1) => {
      const span=z1-z0, d0=3*(x[1]-x[0])/span,d1=3*(x[2]-x[1])/span,d2=3*(x[3]-x[2])/span
      const slopes=[d0,(d0+2*d1)/3,(2*d1+d2)/3,d2]
      for(let k=0;k<4;k++) if(x[k]-hw-hl*Math.abs(slopes[k])<0 || x[k]+hw+hl*Math.abs(slopes[k])>12800) return 'WALL'
      const angle=Math.atan(Math.max(Math.abs(d0),Math.abs(d1),Math.abs(d2)))
      const xh=projection(hw,hl,angle), zh=projection(hl,hw,angle), left=Math.min(...x),right=Math.max(...x)
      if(z1+zh>50200) return 'WALL'
      if(event.heightMm>3000 && z1+zh>30120) return 'HEIGHT_LIMIT'
      const center=ramp.x_center_mm+6400
      if(z1>=-ramp.length_mm-zh && z0<=zh && (left-xh<center-ramp.width_mm/2 || right+xh>center+ramp.width_mm/2))
        return 'RAMP_GATE_PATH_OUTSIDE'
      if(intersects(left,right,casing.x_min_mm+6400-xh,casing.x_max_mm+6400+xh)
        && intersects(z0,z1,casing.z_min_mm-zh,casing.z_max_mm+zh)) return 'CASING'
      for(const o of others) if(intersects(left,right,o.x-o.hw-xh,o.x+o.hw+xh) && intersects(z0,z1,o.z-o.hl-zh,o.z+o.hl+zh))
        return `VEHICLE_COLLISION:${o.id}`
      return null
    })
    if (reason) return fail(reason)
  }
  return { ok:true, report:{ vehicleId:event.reservationVehicleId, requiredGapMm:0, parkingGapMm:600, rows, ok:true, reason:null } }
}
