// Canvas 표시용 경로다. 실제 램프·충돌 검증 결과로 사용하지 않는다.
export function visualTransitRoute({ vehicle, ramp, direction }) {
  const x = Number(vehicle?.xMm), z = Number(vehicle?.zMm)
  const hinge = Number(ramp?.hingeX) * 1000
  const length = Number(ramp?.lengthMm)
  if (![x, z, hinge, length].every(Number.isFinite) || length <= 0) return null
  const points = [
    { xMm: hinge + length * Math.cos(0.18), zMm: 0 },
    { xMm: hinge, zMm: 0 },
    { xMm: x, zMm: 0 },
    { xMm: x, zMm: z },
  ].filter((point, index, all) => !index
    || point.xMm !== all[index - 1].xMm || point.zMm !== all[index - 1].zMm)
  return direction === 'UNLOADING' ? points.reverse() : points
}
