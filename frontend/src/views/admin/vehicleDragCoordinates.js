// 포인터가 닿은 갑판 위치의 이동량만 차량 중심에 적용한다.
export function draggedVehicleCoordinates(position, startPoint, point) {
  return {
    xMm: position.xMm + (point.x - startPoint.x) * 1000,
    zMm: position.zMm + (point.z - startPoint.z) * 1000,
  }
}
