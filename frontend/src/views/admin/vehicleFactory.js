// 1. 차종별 Three.js 차량 모델 생성과 정리

import {
  Box3,
  BoxGeometry,
  CylinderGeometry,
  Group,
  Mesh,
  MeshStandardMaterial,
  SphereGeometry,
  Vector3,
} from 'three';

import {
  VEHICLE_MODEL_CONFIG,
  VEHICLE_PART_COLORS,
  VEHICLE_GEOMETRY_TYPES,
  resolveVehicleModel,
  resolveVehicleDimensions,
  normalizeVehicleSpec,
  isWhitelistCargoDisplay,
  hasVehicleModel,
} from './vehicleModelDefinitions.js';

import {
  resolveVehicleWeightStyle,
} from './vehicleWeightColor.js';

// 1. 차량 부품 Material 생성
function createMaterials(bodyColor) {
  const colors = {
    ...VEHICLE_PART_COLORS,
    body: bodyColor,
    serviceRed: 0xd52b38,
    serviceBlue: 0x2463c5,
    serviceYellow: 0xf4bd35,
    serviceWhite: 0xffffff,
    serviceBadge: 0x199b92,
  };

  return Object.fromEntries(
    Object.entries(colors).map(([key, color]) => [
      key,
      new MeshStandardMaterial({
        color,
        roughness: key === 'window' ? 0.25 : 0.75,
        metalness: key === 'wheelHub' ? 0.35 : 0.05,
      }),
    ]),
  );
}

// 2. 공통 Mesh 생성
function addMesh(parent, geometry, material, x = 0, y = 0, z = 0) {
  const mesh = new Mesh(geometry, material);

  mesh.position.set(x, y, z);
  mesh.castShadow = true;
  mesh.receiveShadow = true;

  parent.add(mesh);

  return mesh;
}

// 3. 직육면체 부품 생성
function addBox(parent, material, length, height, width, x = 0, y = 0, z = 0) {
  return addMesh(
    parent,
    new BoxGeometry(length, height, width),
    material,
    x,
    y,
    z,
  );
}

// 4. 원통형 부품 생성
function addCylinder(
  parent,
  material,
  radiusTop,
  radiusBottom,
  height,
  x = 0,
  y = 0,
  z = 0,
  segments = VEHICLE_MODEL_CONFIG.cylinderSegments,
) {
  return addMesh(
    parent,
    new CylinderGeometry(
      radiusTop,
      radiusBottom,
      height,
      segments,
    ),
    material,
    x,
    y,
    z,
  );
}

// 5. 구형 부품 생성
function addSphere(parent, material, radius, x, y, z) {
  return addMesh(
    parent,
    new SphereGeometry(radius, 12, 8),
    material,
    x,
    y,
    z,
  );
}

// 6. 두 좌표를 연결하는 원통형 프레임 생성
function addRod(parent, material, start, end, radius) {
  const from = new Vector3(...start);
  const to = new Vector3(...end);
  const direction = new Vector3().subVectors(to, from);
  const length = direction.length();

  if (length === 0) {
    return null;
  }

  const center = from.clone().add(to).multiplyScalar(0.5);

  const rod = addCylinder(
    parent,
    material,
    radius,
    radius,
    length,
    center.x,
    center.y,
    center.z,
    8,
  );

  rod.quaternion.setFromUnitVectors(
    new Vector3(0, 1, 0),
    direction.normalize(),
  );

  return rod;
}

// 7. 타이어 및 휠 생성
// 타이어의 회전축은 차량 전폭 방향인 Z축을 사용한다.
function addWheel(parent, materials, radius, width, x, z) {
  const wheel = addCylinder(
    parent,
    materials.tire,
    radius,
    radius,
    width,
    x,
    radius,
    z,
    VEHICLE_MODEL_CONFIG.wheelSegments,
  );

  wheel.rotation.x = Math.PI / 2;

  const hub = addCylinder(
    parent,
    materials.wheelHub,
    radius * 0.48,
    radius * 0.48,
    width * 1.04,
    x,
    radius,
    z,
    VEHICLE_MODEL_CONFIG.wheelSegments,
  );

  hub.rotation.x = Math.PI / 2;

  return wheel;
}

// 8. 차량 차축별 바퀴 배치
function addAxleWheels(
  parent,
  materials,
  dimensions,
  shape,
  {
    singleWheel = false,
    diameterRatios = null,
  } = {},
) {
  const { length, width, height } = dimensions;
  const axlePositions = shape.axlePositions ?? [-0.32, 0.32];
  const wheelWidth = width * (shape.wheelWidthRatio ?? 0.13);

  axlePositions.forEach((position, index) => {
    const diameterRatio = diameterRatios?.[index]
      ?? shape.wheelDiameterRatio
      ?? 0.3;

    const radius = height * diameterRatio / 2;
    const x = length * position;
    const z = (width - wheelWidth) / 2;

    if (singleWheel) {
      addWheel(parent, materials, radius, wheelWidth, x, 0);
      return;
    }

    addWheel(parent, materials, radius, wheelWidth, x, -z);
    addWheel(parent, materials, radius, wheelWidth, x, z);
  });
}

// 9. 차량 하부 프레임 생성
function addChassis(parent, materials, dimensions, shape) {
  const { length, width, height } = dimensions;
  const wheelDiameter = height * (shape.wheelDiameterRatio ?? 0.3);

  return addBox(
    parent,
    materials.chassis,
    length * 0.88,
    height * 0.08,
    width * 0.68,
    0,
    wheelDiameter * 0.65,
    0,
  );
}

// 10. 전조등 및 후미등 생성
function addLights(
  parent,
  materials,
  dimensions,
  frontX,
  rearX,
  lightY,
) {
  const { length, width, height } = dimensions;
  const lightLength = length * 0.015;
  const lightHeight = height * 0.065;
  const lightWidth = width * 0.17;

  [-1, 1].forEach(side => {
    const z = width * 0.32 * side;

    addBox(
      parent,
      materials.headlight,
      lightLength,
      lightHeight,
      lightWidth,
      frontX,
      lightY,
      z,
    );

    addBox(
      parent,
      materials.tailLight,
      lightLength,
      lightHeight,
      lightWidth,
      rearX,
      lightY,
      z,
    );
  });
}

// 11. 측면 유리창 생성
function addSideWindows(
  parent,
  materials,
  {
    length,
    height,
    width,
    x,
    y,
    count = 2,
  },
) {
  const spacing = length / count;
  const windowLength = spacing * 0.84;
  const thickness = width * 0.015;

  for (let index = 0; index < count; index += 1) {
    const windowX = x - length / 2 + spacing * (index + 0.5);

    [-1, 1].forEach(side => {
      addBox(
        parent,
        materials.window,
        windowLength,
        height,
        thickness,
        windowX,
        y,
        side * width / 2,
      );
    });
  }
}

// 12. 차량 운전석 생성
function addCabin(
  parent,
  materials,
  {
    length,
    height,
    width,
    x,
    baseY,
    windowCount = 1,
  },
) {
  const centerY = baseY + height / 2;
  const windowY = baseY + height * 0.68;

  addBox(
    parent,
    materials.body,
    length,
    height,
    width,
    x,
    centerY,
    0,
  );

  addBox(
    parent,
    materials.window,
    length * 0.025,
    height * 0.32,
    width * 0.84,
    x + length / 2,
    windowY,
    0,
  );

  addSideWindows(parent, materials, {
    length: length * 0.85,
    height: height * 0.32,
    width,
    x,
    y: windowY,
    count: windowCount,
  });
}

// 13. 개방형 적재함 생성
function addCargoBed(
  parent,
  materials,
  {
    length,
    width,
    height,
    x,
    baseY,
  },
) {
  const thickness = Math.min(width * 0.045, height * 0.18);

  addBox(
    parent,
    materials.body,
    length,
    thickness,
    width,
    x,
    baseY + thickness / 2,
    0,
  );

  [-1, 1].forEach(side => {
    addBox(
      parent,
      materials.body,
      length,
      height,
      thickness,
      x,
      baseY + height / 2,
      side * (width - thickness) / 2,
    );

    addBox(
      parent,
      materials.body,
      thickness,
      height,
      width,
      x + side * (length - thickness) / 2,
      baseY + height / 2,
      0,
    );
  });
}

// 14. 자전거 모델
function buildBicycle(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const radius = h * shape.wheelDiameterRatio / 2;
  const thickness = h * shape.frameThicknessRatio;

  const rear = [l * shape.axlePositions[0], radius, 0];
  const front = [l * shape.axlePositions[1], radius, 0];
  const pedal = [-l * 0.04, h * 0.32, 0];
  const seat = [-l * 0.12, h * shape.seatHeightRatio, 0];
  const handle = [l * 0.23, h * shape.handleHeightRatio, 0];

  addAxleWheels(parent, materials, dimensions, shape, {
    singleWheel: true,
  });

  [
    [rear, pedal],
    [rear, seat],
    [pedal, seat],
    [pedal, handle],
    [seat, handle],
    [front, handle],
  ].forEach(([start, end]) => {
    addRod(parent, materials.body, start, end, thickness);
  });

  addBox(
    parent, materials.seat,
    l * 0.15, h * 0.05, w * 0.42,
    seat[0], seat[1], 0,
  );

  addRod(
    parent,
    materials.handle,
    [handle[0], handle[1], -w / 2],
    [handle[0], handle[1], w / 2],
    thickness,
  );

  addRod(
    parent,
    materials.chassis,
    [pedal[0], pedal[1], -w * 0.32],
    [pedal[0], pedal[1], w * 0.32],
    thickness,
  );
}

// 15. 스쿠터 모델
function buildScooter(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;

  addAxleWheels(parent, materials, dimensions, shape, {
    singleWheel: true,
  });

  addBox(
    parent, materials.body,
    l * 0.48, h * 0.12, w * 0.65,
    0, h * 0.30, 0,
  );

  const rearBody = addSphere(
    parent, materials.body,
    1, -l * 0.20, h * 0.43, 0,
  );

  rearBody.scale.set(
    l * 0.24,
    h * shape.bodyHeightRatio / 2,
    w * 0.36,
  );

  addBox(
    parent, materials.body,
    l * 0.15, h * 0.45, w * 0.65,
    l * 0.25, h * 0.55, 0,
  );

  addBox(
    parent, materials.seat,
    l * 0.36, h * 0.08, w * 0.62,
    -l * 0.15, h * shape.seatHeightRatio, 0,
  );

  addRod(
    parent, materials.handle,
    [l * 0.25, h * 0.65, 0],
    [l * 0.20, h * shape.handleHeightRatio, 0],
    w * 0.06,
  );

  addRod(
    parent, materials.handle,
    [l * 0.20, h * shape.handleHeightRatio, -w / 2],
    [l * 0.20, h * shape.handleHeightRatio, w / 2],
    w * 0.045,
  );

  addBox(
    parent, materials.headlight,
    l * 0.035, h * 0.10, w * 0.42,
    l * 0.33, h * 0.72, 0,
  );
}

// 16. 오토바이 모델
function buildMotorcycle(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;

  addAxleWheels(parent, materials, dimensions, shape, {
    singleWheel: true,
  });

  addBox(
    parent, materials.chassis,
    l * 0.25, h * 0.27, w * 0.52,
    0, h * 0.35, 0,
  );

  const tank = addSphere(
    parent, materials.body,
    1, l * 0.08, h * 0.62, 0,
  );

  tank.scale.set(
    l * 0.20,
    h * shape.bodyHeightRatio / 2,
    w * 0.37,
  );

  addBox(
    parent, materials.seat,
    l * 0.32, h * 0.08, w * 0.58,
    -l * 0.18, h * shape.seatHeightRatio, 0,
  );

  addRod(
    parent, materials.chassis,
    [-l * 0.35, h * 0.21, 0],
    [0, h * 0.40, 0],
    w * 0.055,
  );

  addRod(
    parent, materials.hydraulicRod,
    [l * 0.35, h * 0.21, 0],
    [l * 0.18, h * shape.handleHeightRatio, 0],
    w * 0.055,
  );

  addRod(
    parent, materials.handle,
    [l * 0.18, h * shape.handleHeightRatio, -w / 2],
    [l * 0.18, h * shape.handleHeightRatio, w / 2],
    w * 0.04,
  );

  addSphere(
    parent, materials.headlight,
    w * 0.15, l * 0.28, h * 0.77, 0,
  );
}

// 17. 사륜 오토바이 모델
function buildAtv(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;

  addAxleWheels(parent, materials, dimensions, shape);
  addChassis(parent, materials, dimensions, shape);

  addBox(
    parent, materials.body,
    l * 0.68, h * shape.bodyHeightRatio, w * 0.58,
    0, h * 0.45, 0,
  );

  shape.axlePositions.forEach(position => {
    addBox(
      parent, materials.body,
      l * 0.24, h * 0.10, w * 0.96,
      l * position, h * 0.55, 0,
    );
  });

  addBox(
    parent, materials.seat,
    l * 0.34, h * 0.08, w * 0.36,
    -l * 0.10, h * shape.seatHeightRatio, 0,
  );

  addRod(
    parent, materials.handle,
    [l * 0.20, h * 0.55, 0],
    [l * 0.16, h * shape.handleHeightRatio, 0],
    w * 0.035,
  );

  addRod(
    parent, materials.handle,
    [l * 0.16, h * shape.handleHeightRatio, -w * 0.36],
    [l * 0.16, h * shape.handleHeightRatio, w * 0.36],
    w * 0.035,
  );
}

// 18. 경운기 본체 모델
function buildWalkingTractor(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;

  addAxleWheels(parent, materials, dimensions, shape);

  addBox(
    parent, materials.body,
    l * shape.engineLengthRatio,
    h * shape.engineHeightRatio,
    w * 0.48,
    l * 0.22, h * 0.48, 0,
  );

  [-1, 1].forEach(side => {
    addRod(
      parent,
      materials.handle,
      [l * 0.12, h * 0.42, side * w * 0.15],
      [
        l * (0.12 - shape.handleLengthRatio * 0.8),
        h * 0.90,
        side * w * 0.38,
      ],
      w * 0.035,
    );
  });
}

// 19. 경운기 + 적재함 모델
function buildWalkingTractorTrailer(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;

  addAxleWheels(parent, materials, dimensions, shape);

  addBox(
    parent, materials.body,
    l * shape.engineLengthRatio, h * 0.34, w * 0.48,
    l * 0.32, h * 0.42, 0,
  );

  addBox(
    parent, materials.chassis,
    l * 0.68, h * 0.07, w * 0.35,
    0, h * 0.24, 0,
  );

  addCargoBed(parent, materials, {
    length: l * shape.cargoLengthRatio,
    width: w * 0.94,
    height: h * shape.cargoHeightRatio,
    x: -l * 0.23,
    baseY: h * 0.32,
  });

  addBox(
    parent, materials.seat,
    l * 0.12, h * 0.07, w * 0.35,
    l * 0.04, h * 0.64, 0,
  );

  [-1, 1].forEach(side => {
    addRod(
      parent, materials.handle,
      [l * 0.30, h * 0.48, side * w * 0.15],
      [l * 0.04, h * 0.85, side * w * 0.30],
      w * 0.025,
    );
  });
}

// 20. 농업용 트랙터 모델
function buildTractor(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;

  addAxleWheels(parent, materials, dimensions, shape, {
    diameterRatios: [
      shape.rearWheelDiameterRatio,
      shape.frontWheelDiameterRatio,
    ],
  });

  addChassis(parent, materials, dimensions, shape);

  addBox(
    parent, materials.body,
    l * shape.engineLengthRatio, h * 0.28, w * 0.48,
    l * 0.23, h * 0.43, 0,
  );

  if (shape.hasCabin) {
    addCabin(parent, materials, {
      length: l * shape.cabinLengthRatio,
      height: h * shape.cabinHeightRatio,
      width: w * 0.65,
      x: -l * 0.17,
      baseY: h * 0.52,
      windowCount: 2,
    });
  }

  [-1, 1].forEach(side => {
    addBox(
      parent, materials.body,
      l * 0.32, h * 0.07, w * 0.23,
      -l * 0.28, h * 0.60, side * w * 0.37,
    );
  });

  addCylinder(
    parent, materials.chassis,
    w * 0.025, w * 0.025, h * 0.30,
    l * 0.18, h * 0.70, w * 0.18,
  );
}

// 21. 승용차 공통 모델 (경차, 세단, SUV)
function buildCar(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const bodyHeight = h * shape.bodyHeightRatio;
  const bodyBase = h * 0.15;
  const cabinLength = l * shape.cabinLengthRatio;

  addAxleWheels(parent, materials, dimensions, shape);

  addBox(
    parent, materials.body,
    l * 0.97, bodyHeight, w * 0.94,
    0, bodyBase + bodyHeight / 2, 0,
  );

  addCabin(parent, materials, {
    length: cabinLength,
    height: h * shape.cabinHeightRatio,
    width: w * 0.83,
    x: -l * 0.07,
    baseY: bodyBase + bodyHeight,
    windowCount: shape.windowCount,
  });

  addBox(
    parent, materials.window,
    l * 0.018, h * 0.15, w * 0.68,
    -l * 0.07 - cabinLength / 2,
    bodyBase + bodyHeight + h * 0.24,
    0,
  );

  addLights(
    parent, materials, dimensions,
    l * 0.485, -l * 0.485, h * 0.35,
  );
}

// 22. 승합차 공통 모델 (경형, 12인승, 15인승)
function buildVan(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const bodyLength = l * (1 - shape.hoodLengthRatio);
  const bodyHeight = h * shape.bodyHeightRatio;
  const baseY = h * 0.16;
  const bodyX = -l * shape.hoodLengthRatio / 2;

  addAxleWheels(parent, materials, dimensions, shape);

  addBox(
    parent, materials.body,
    bodyLength, bodyHeight, w * 0.95,
    bodyX, baseY + bodyHeight / 2, 0,
  );

  addBox(
    parent, materials.body,
    l * shape.hoodLengthRatio, h * 0.36, w * 0.91,
    l * 0.5 - l * shape.hoodLengthRatio / 2,
    h * 0.34, 0,
  );

  addSideWindows(parent, materials, {
    length: bodyLength * 0.88,
    height: h * 0.24,
    width: w * 0.95,
    x: bodyX,
    y: h * 0.69,
    count: shape.windowCount,
  });

  addBox(
    parent, materials.window,
    l * 0.018, h * 0.25, w * 0.80,
    bodyX + bodyLength / 2, h * 0.69, 0,
  );

  addBox(
    parent, materials.window,
    l * 0.018, h * 0.22, w * 0.76,
    bodyX - bodyLength / 2, h * 0.68, 0,
  );

  addLights(
    parent, materials, dimensions,
    l / 2, -l / 2, h * 0.33,
  );
}

// 23. 픽업트럭 모델
function buildPickup(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const cabinLength = l * shape.cabinLengthRatio;
  const cargoLength = l * shape.cargoLengthRatio;

  addAxleWheels(parent, materials, dimensions, shape);

  addBox(
    parent, materials.body,
    l * 0.96, h * 0.31, w * 0.94,
    0, h * 0.31, 0,
  );

  addCabin(parent, materials, {
    length: cabinLength,
    height: h * shape.cabinHeightRatio,
    width: w * 0.84,
    x: l * 0.07,
    baseY: h * 0.46,
    windowCount: 2,
  });

  addCargoBed(parent, materials, {
    length: cargoLength,
    width: w * 0.94,
    height: h * shape.cargoHeightRatio,
    x: -l * 0.48 + cargoLength / 2,
    baseY: h * 0.46,
  });

  addLights(
    parent, materials, dimensions,
    l * 0.48, -l * 0.48, h * 0.35,
  );
}

// 24. 버스 공통 모델 (미니버스, 대형 버스)
function buildBus(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const bodyHeight = h * shape.bodyHeightRatio;

  addAxleWheels(parent, materials, dimensions, shape);

  addBox(
    parent, materials.body,
    l * 0.98, bodyHeight, w * 0.96,
    0, h * 0.13 + bodyHeight / 2, 0,
  );

  addSideWindows(parent, materials, {
    length: l * 0.88,
    height: h * 0.29,
    width: w * 0.96,
    x: -l * 0.015,
    y: h * 0.70,
    count: shape.windowCount,
  });

  addBox(
    parent, materials.window,
    l * 0.015, h * 0.38, w * 0.85,
    l * 0.49, h * 0.65, 0,
  );

  addBox(
    parent, materials.window,
    l * 0.015, h * 0.23, w * 0.80,
    -l * 0.49, h * 0.72, 0,
  );

  addBox(
    parent, materials.chassis,
    l * 0.08, h * 0.31, w * 0.012,
    l * 0.36, h * 0.32, w * 0.48,
  );

  addLights(
    parent, materials, dimensions,
    l * 0.49, -l * 0.49, h * 0.25,
  );
}

// 25. 화물차 공통 하부 및 운전석
function buildTruckBase(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const cabinLength = l * shape.cabinLengthRatio;
  const cabinBase = h * 0.23;

  addAxleWheels(parent, materials, dimensions, shape);
  addChassis(parent, materials, dimensions, shape);

  addCabin(parent, materials, {
    length: cabinLength,
    height: h * shape.cabinHeightRatio,
    width: w * 0.92,
    x: l * 0.49 - cabinLength / 2,
    baseY: cabinBase,
  });

  addBox(
    parent, materials.bumper,
    l * 0.025, h * 0.09, w * 0.95,
    l * 0.49, h * 0.23, 0,
  );

  addLights(
    parent, materials, dimensions,
    l * 0.49, -l * 0.49, h * 0.28,
  );
}

// 26. 일반 화물차 모델
// 경형, 소형, 중형, 대형 및 장축 화물차가 공통으로 사용한다.
function buildTruck(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const cargoLength = l * shape.cargoLengthRatio;

  buildTruckBase(parent, materials, dimensions, shape);

  if (shape.openCargoBed) {
    addCargoBed(parent, materials, {
      length: cargoLength,
      width: w * 0.96,
      height: h * shape.cargoHeightRatio,
      x: -l * 0.49 + cargoLength / 2,
      baseY: h * 0.31,
    });
  } else {
    addBox(
      parent, materials.body,
      cargoLength, h * shape.cargoHeightRatio, w * 0.96,
      -l * 0.49 + cargoLength / 2,
      h * 0.31 + h * shape.cargoHeightRatio / 2,
      0,
    );
  }
}

// 27. 캠핑카 모델
function buildCamper(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const bodyLength = l * shape.livingBodyLengthRatio;
  const bodyHeight = h * shape.livingBodyHeightRatio;
  const bodyX = -l * 0.49 + bodyLength / 2;

  buildTruckBase(parent, materials, dimensions, shape);

  addBox(
    parent, materials.body,
    bodyLength, bodyHeight, w * 0.98,
    bodyX, h * 0.22 + bodyHeight / 2, 0,
  );

  addSideWindows(parent, materials, {
    length: bodyLength * 0.75,
    height: h * 0.22,
    width: w * 0.98,
    x: bodyX,
    y: h * 0.65,
    count: shape.windowCount,
  });

  addBox(
    parent, materials.body,
    l * 0.18, h * 0.07, w * 0.58,
    -l * 0.10, h * 0.99, 0,
  );
}

// 28. 굴삭기 모델
// 붐대와 버킷은 선적 상태에 맞춰 접힌 형태로 표현한다.
function buildExcavator(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const trackLength = l * shape.trackLengthRatio;
  const trackWidth = w * shape.trackWidthRatio;
  const trackHeight = h * shape.trackHeightRatio;

  [-1, 1].forEach(side => {
    const z = side * (w - trackWidth) / 2;

    addBox(
      parent, materials.track,
      trackLength, trackHeight, trackWidth,
      -l * 0.17, trackHeight / 2, z,
    );

    for (let index = 0; index < 5; index += 1) {
      addWheel(
        parent,
        materials,
        trackHeight * 0.36,
        trackWidth * 0.92,
        -l * 0.17 + trackLength * (index / 4 - 0.5) * 0.8,
        z,
      );
    }
  });

  addCylinder(
    parent, materials.chassis,
    w * 0.30, w * 0.30, h * 0.07,
    -l * 0.17, h * 0.20, 0,
  );

  addBox(
    parent, materials.body,
    l * 0.38, h * 0.28, w * 0.90,
    -l * 0.18, h * 0.36, 0,
  );

  addCabin(parent, materials, {
    length: l * shape.cabinLengthRatio,
    height: h * shape.cabinHeightRatio,
    width: w * 0.38,
    x: -l * 0.10,
    baseY: h * 0.50,
    windowCount: 1,
  });

  const boomStart = [0, h * 0.38, w * 0.24];

  const boomEnd = [
    l * shape.boomLengthRatio * 0.55,
    h * 0.83,
    w * 0.24,
  ];

  const armEnd = [
    boomEnd[0] + l * shape.armLengthRatio * 0.55,
    h * 0.30,
    w * 0.24,
  ];

  addRod(
    parent, materials.body,
    boomStart, boomEnd, w * 0.085,
  );

  addRod(
    parent, materials.body,
    boomEnd, armEnd, w * 0.065,
  );

  addRod(
    parent, materials.hydraulicRod,
    [0, h * 0.28, w * 0.24],
    [boomEnd[0] * 0.7, h * 0.68, w * 0.24],
    w * 0.028,
  );

  const bucket = addBox(
    parent, materials.body,
    l * shape.bucketLengthRatio,
    h * 0.20,
    w * 0.45,
    armEnd[0], h * 0.16, w * 0.24,
  );

  bucket.rotation.z = -Math.PI / 8;
}

// 29. 기타 장비 제원 박스
function buildEquipmentBox(parent, materials, dimensions) {
  const { length, width, height } = dimensions;

  addBox(
    parent,
    materials.body,
    length,
    height,
    width,
    0,
    height / 2,
    0,
  );
}

// 30. 믹서트럭 모델
function buildMixerTruck(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;

  buildTruckBase(parent, materials, dimensions, shape);

  const drumLength = l * shape.drumLengthRatio;
  const radius = Math.min(
    h * shape.drumDiameterRatio / 2,
    w * 0.46,
  );

  const drum = new Group();

  drum.position.set(-l * 0.14, h * 0.61, 0);
  drum.rotation.z = Math.PI / 2
    + shape.drumTiltDegrees * Math.PI / 180;

  addCylinder(
    drum, materials.body,
    radius, radius,
    drumLength * 0.54,
  );

  addCylinder(
    drum, materials.body,
    radius * 0.48, radius,
    drumLength * 0.23,
    0, drumLength * 0.385, 0,
  );

  addCylinder(
    drum, materials.body,
    radius, radius * 0.62,
    drumLength * 0.23,
    0, -drumLength * 0.385, 0,
  );

  parent.add(drum);

  addBox(
    parent, materials.chassis,
    l * 0.42, h * 0.13, w * 0.65,
    -l * 0.15, h * 0.32, 0,
  );

  const chute = addBox(
    parent, materials.body,
    l * shape.chuteLengthRatio,
    h * 0.08,
    w * 0.32,
    -l * 0.43, h * 0.38, 0,
  );

  chute.rotation.z = Math.PI / 7;
}

// 31. 콘크리트 펌프카 모델
function buildConcretePumpTruck(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;

  buildTruckBase(parent, materials, dimensions, shape);

  addBox(
    parent, materials.body,
    l * 0.65, h * 0.20, w * 0.90,
    -l * 0.12, h * 0.39, 0,
  );

  addCylinder(
    parent, materials.chassis,
    w * 0.23, w * 0.23, h * 0.09,
    l * 0.12, h * 0.53, 0,
  );

  // 붐대와 아웃트리거는 펼치지 않고 접힌 상태로 생성한다.
  const boomLength = l * shape.boomLengthRatio;

  for (let index = 0; index < shape.boomSectionCount; index += 1) {
    const sectionLength = boomLength * (1 - index * 0.12);
    const y = h * (0.60 + index * 0.09);

    addBox(
      parent, materials.body,
      sectionLength, h * 0.065, w * 0.25,
      -l * 0.08, y, 0,
    );

    addRod(
      parent, materials.hydraulicRod,
      [-sectionLength * 0.25, y, w * 0.15],
      [sectionLength * 0.25, y, w * 0.15],
      w * 0.022,
    );
  }

  [-1, 1].forEach(side => {
    [-0.29, 0.15].forEach(position => {
      addBox(
        parent, materials.chassis,
        l * 0.13, h * 0.08, w * 0.12,
        l * position, h * 0.30, side * w * 0.42,
      );
    });
  });
}

// 32. 덤프트럭 모델
function buildDumpTruck(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const cargoLength = l * shape.cargoLengthRatio;
  const cargoHeight = h * shape.cargoHeightRatio;
  const cargoX = -l * 0.49 + cargoLength / 2;

  buildTruckBase(parent, materials, dimensions, shape);

  addCargoBed(parent, materials, {
    length: cargoLength,
    width: w * 0.96,
    height: cargoHeight,
    x: cargoX,
    baseY: h * 0.32,
  });

  [-1, 1].forEach(side => {
    for (let index = 0; index < 4; index += 1) {
      addBox(
        parent, materials.body,
        l * 0.018, cargoHeight * 0.86, w * 0.035,
        cargoX + cargoLength * (index / 3 - 0.5) * 0.8,
        h * 0.32 + cargoHeight / 2,
        side * w * 0.48,
      );
    }
  });
}

// 33. 트레일러 모델
// 컨테이너 적재 여부를 임의로 추정하지 않고 빈 샤시로 표현한다.
function buildSemiTrailer(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const trailerLength = l * shape.trailerLengthRatio;
  const tractorLength = l * shape.tractorLengthRatio;
  const trailerX = -l * 0.49 + trailerLength / 2;

  buildTruckBase(parent, materials, dimensions, shape);

  addBox(
    parent, materials.chassis,
    tractorLength, h * 0.12, w * 0.72,
    l * 0.49 - tractorLength / 2,
    h * 0.27, 0,
  );

  [-1, 1].forEach(side => {
    addBox(
      parent, materials.body,
      trailerLength, h * shape.chassisHeightRatio, w * 0.09,
      trailerX, h * 0.38, side * w * 0.28,
    );
  });

  for (let index = 0; index < 6; index += 1) {
    addBox(
      parent, materials.body,
      l * 0.018, h * 0.08, w * 0.86,
      trailerX + trailerLength * (index / 5 - 0.5) * 0.95,
      h * 0.38, 0,
    );
  }

  addBox(
    parent, materials.bumper,
    l * 0.025, h * 0.10, w * 0.94,
    -l * 0.49, h * 0.23, 0,
  );
}

// 34. 탱크로리 모델
function buildTankerTruck(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  const tankLength = l * shape.tankLengthRatio;
  const radius = Math.min(
    h * shape.tankDiameterRatio / 2,
    w * 0.46,
  );

  const tankX = -l * 0.48 + tankLength / 2;
  const tankY = h * 0.33 + radius;
  const cylinderLength = Math.max(
    tankLength - radius * 0.7,
    tankLength * 0.5,
  );

  buildTruckBase(parent, materials, dimensions, shape);

  const tank = addCylinder(
    parent, materials.body,
    radius, radius, cylinderLength,
    tankX, tankY, 0,
  );

  tank.rotation.z = Math.PI / 2;

  [-1, 1].forEach(side => {
    const cap = addSphere(
      parent, materials.body,
      radius,
      tankX + side * cylinderLength / 2,
      tankY,
      0,
    );

    cap.scale.x = 0.35;
  });

  [-0.22, 0.22].forEach(position => {
    const band = addCylinder(
      parent, materials.chassis,
      radius * 1.015,
      radius * 1.015,
      l * 0.018,
      tankX + tankLength * position,
      tankY,
      0,
    );

    band.rotation.z = Math.PI / 2;
  });

  addCylinder(
    parent, materials.body,
    w * 0.12, w * 0.12, h * 0.04,
    tankX, tankY + radius, 0,
  );
}

// 서비스 차량도 실제 제원에 맞추고 표식은 중량 색상과 독립적으로 유지한다.
function buildServiceVehicle(parent, materials, dimensions, shape) {
  const { length: l, width: w, height: h } = dimensions;
  if (shape.service === 'police') {
    buildCar(parent, materials, dimensions, shape);
  } else {
    const truckShape = {
      ...shape, cabinLengthRatio: shape.cabinLengthRatio ?? 0.30,
      cabinHeightRatio: shape.cabinHeightRatio ?? 0.64,
      cargoLengthRatio: shape.cargoLengthRatio ?? 0.67,
      cargoHeightRatio: shape.cargoHeightRatio ?? 0.66,
    };
    buildTruck(parent, materials, dimensions, truckShape);
  }
  const emergency = shape.service === 'ambulance' || shape.service === 'police';
  if (emergency) {
    const roofX = shape.service === 'police' ? -l * 0.07 : l * 0.32;
    addBox(parent, materials.serviceRed, l * 0.07, h * 0.045, w * 0.24, roofX, h * 0.97, -w * 0.14);
    addBox(parent, shape.service === 'police' ? materials.serviceBlue : materials.serviceRed,
      l * 0.07, h * 0.045, w * 0.24, roofX, h * 0.97, w * 0.14);
  }
  for (const side of [-1, 1]) {
    const z = side * w * 0.483;
    if (shape.service === 'police') {
      addBox(parent, materials.serviceBlue, l * 0.72, h * 0.12, w * 0.012, 0, h * 0.43, z);
      addBox(parent, materials.serviceYellow, l * 0.72, h * 0.035, w * 0.014, 0, h * 0.51, z);
    } else {
      const accent = shape.service === 'parcel' ? materials.serviceBadge : materials.serviceRed;
      addBox(parent, accent, l * 0.57, h * 0.045, w * 0.015, -l * 0.14, h * 0.40, z);
      if (shape.service === 'ambulance') {
        addBox(parent, accent, l * 0.045, h * 0.28, w * 0.018, -l * 0.19, h * 0.70, z);
        addBox(parent, accent, l * 0.15, h * 0.075, w * 0.020, -l * 0.19, h * 0.70, z);
      } else {
        addBox(parent, accent, l * 0.12, h * 0.16, w * 0.018, -l * 0.19, h * 0.70, z);
      }
    }
  }
}

// 35. 차량 외형별 생성 함수 연결
const MODEL_BUILDERS = Object.freeze({
  [VEHICLE_GEOMETRY_TYPES.SERVICE]: buildServiceVehicle,
  [VEHICLE_GEOMETRY_TYPES.BICYCLE]: buildBicycle,
  [VEHICLE_GEOMETRY_TYPES.SCOOTER]: buildScooter,
  [VEHICLE_GEOMETRY_TYPES.MOTORCYCLE]: buildMotorcycle,
  [VEHICLE_GEOMETRY_TYPES.ATV]: buildAtv,
  [VEHICLE_GEOMETRY_TYPES.WALKING_TRACTOR]: buildWalkingTractor,
  [VEHICLE_GEOMETRY_TYPES.WALKING_TRACTOR_TRAILER]: buildWalkingTractorTrailer,
  [VEHICLE_GEOMETRY_TYPES.TRACTOR]: buildTractor,
  [VEHICLE_GEOMETRY_TYPES.CAR]: buildCar,
  [VEHICLE_GEOMETRY_TYPES.VAN]: buildVan,
  [VEHICLE_GEOMETRY_TYPES.PICKUP]: buildPickup,
  [VEHICLE_GEOMETRY_TYPES.BUS]: buildBus,
  [VEHICLE_GEOMETRY_TYPES.TRUCK]: buildTruck,
  [VEHICLE_GEOMETRY_TYPES.CAMPER]: buildCamper,
  [VEHICLE_GEOMETRY_TYPES.EXCAVATOR]: buildExcavator,
  [VEHICLE_GEOMETRY_TYPES.EQUIPMENT_BOX]: buildEquipmentBox,
  [VEHICLE_GEOMETRY_TYPES.MIXER_TRUCK]: buildMixerTruck,
  [VEHICLE_GEOMETRY_TYPES.CONCRETE_PUMP_TRUCK]: buildConcretePumpTruck,
  [VEHICLE_GEOMETRY_TYPES.DUMP_TRUCK]: buildDumpTruck,
  [VEHICLE_GEOMETRY_TYPES.SEMI_TRAILER]: buildSemiTrailer,
  [VEHICLE_GEOMETRY_TYPES.TANKER_TRUCK]: buildTankerTruck,
});

// 화이트리스트 표식은 승하선 강조 및 중량 색상과 별도로 표시한다.
function addWhitelistBadge(parent, materials, dimensions) {
  const { length: l, width: w, height: h } = dimensions;
  for (const side of [-1, 1]) {
    const z = side * w * 0.484;
    addBox(parent, materials.serviceBadge, l * 0.09, h * 0.16, w * 0.015, -l * 0.34, h * 0.43, z);
    const first = addBox(parent, materials.serviceWhite, l * 0.032, h * 0.025, w * 0.018,
      -l * 0.355, h * 0.425, z);
    first.rotation.z = -0.55;
    const second = addBox(parent, materials.serviceWhite, l * 0.045, h * 0.025, w * 0.018,
      -l * 0.325, h * 0.44, z);
    second.rotation.z = 0.55;
  }
}

// 36. 차량 모델 실제 크기 보정
// 모든 부품을 포함한 Bounding Box를 DB 전장·전폭·전고에 맞춘다.
// 모델의 바닥면 중앙을 원점으로 이동한다.
function fitVehicleDimensions(model, dimensions) {
  model.updateMatrixWorld(true);

  const bounds = new Box3().setFromObject(model, true);
  const size = bounds.getSize(new Vector3());

  if (
    !Number.isFinite(size.x)
    || !Number.isFinite(size.y)
    || !Number.isFinite(size.z)
    || size.x <= 0
    || size.y <= 0
    || size.z <= 0
  ) {
    return false;
  }

  model.scale.set(
    dimensions.length / size.x,
    dimensions.height / size.y,
    dimensions.width / size.z,
  );

  model.updateMatrixWorld(true);

  const fittedBounds = new Box3().setFromObject(model, true);
  const center = fittedBounds.getCenter(new Vector3());

  model.position.set(
    -center.x,
    -fittedBounds.min.y,
    -center.z,
  );

  model.updateMatrixWorld(true);

  return true;
}

// 37. 차량 모델 최종 생성
// 제원이 없거나 유효하지 않으면 임의의 크기로 생성하지 않는다.
export function createVehicleModel(vehicle = {}, options = {}) {
  vehicle = normalizeVehicleSpec(vehicle);
  const dimensions = resolveVehicleDimensions({
    lengthMm: vehicle.lengthMm,
    widthMm: vehicle.widthMm,
    heightMm: vehicle.heightMm,
  });

  if (!dimensions) {
    return null;
  }

  const visualModelKey = Object.hasOwn(vehicle, 'visualModelKey')
      ? (typeof vehicle.visualModelKey === 'string' && vehicle.visualModelKey.trim() ? vehicle.visualModelKey.trim() : 'generic_equipment')
      : vehicle.modelKey
  const identifiedGeometry = visualModelKey ? resolveVehicleModel({ modelKey: visualModelKey }).geometryType : null
  const useWhitelistCargo = isWhitelistCargoDisplay({ ...vehicle, modelKey: visualModelKey })
    && (!Object.hasOwn(vehicle, 'visualModelKey') || identifiedGeometry === VEHICLE_GEOMETRY_TYPES.TRUCK)
  const serviceDisplayKey = hasVehicleModel(vehicle.displayModelKey) ? vehicle.displayModelKey : null
  const definition = resolveVehicleModel({
    modelKey: serviceDisplayKey ?? (useWhitelistCargo ? 'parcel_truck' : visualModelKey),
    vehicleModelId: vehicle.vehicleModelId,
  });

  const weightStyle = resolveVehicleWeightStyle(vehicle);

  const bodyColor = options.preview === true
    ? VEHICLE_PART_COLORS.body
    : weightStyle.hex;

  const materials = createMaterials(bodyColor);
  const root = new Group();
  const model = new Group();

  const builder = MODEL_BUILDERS[definition.geometryType]
    ?? buildEquipmentBox;

  root.add(model);

  builder(
    model,
    materials,
    dimensions,
    definition.shape,
  );
  if (vehicle.displayWhitelistEligible === true || vehicle.allocatedSpacePool === 'WHITELIST' || vehicle.allocated_space_pool === 'WHITELIST') {
    addWhitelistBadge(model, materials, dimensions);
  }

  if (!fitVehicleDimensions(model, dimensions)) {
    disposeVehicleModel(root);

    Object.values(materials).forEach(material => {
      material.dispose();
    });

    return null;
  }

  root.name = definition.key;

  root.userData = {
    vehicleId: vehicle.id ?? null,
    vehicleModelId: vehicle.vehicleModelId ?? null,
    modelKey: definition.key,
    label: definition.label,
    dimensions,
    actualWeightKg: weightStyle.weightKg,
    weightSource: weightStyle.source,
    weightLabel: weightStyle.label,
    bodyColor,
    preview: options.preview === true,
    bodyMaterial: materials.body,
    materials: Object.values(materials),
  };

  return root;
}

// 38. 차량 실측 중량 및 몸체 색상 갱신
// 차량을 다시 생성하지 않고 몸체 Material만 변경한다.
export function updateVehicleWeight(model, actualWeightKg) {
  if (!model?.userData?.bodyMaterial) {
    return false;
  }

  const style = resolveVehicleWeightStyle({
    actualWeightKg,
  });

  model.userData.bodyMaterial.color.setHex(style.hex);

  Object.assign(model.userData, {
    actualWeightKg: style.weightKg,
    weightSource: style.source,
    weightLabel: style.label,
    bodyColor: style.hex,
    preview: false,
  });

  return true;
}

// 39. 차량 모델 실제 크기 조회
export function getVehicleModelSize(model) {
  if (!model?.isObject3D) {
    return null;
  }

  model.updateWorldMatrix(true, true);

  const bounds = new Box3().setFromObject(model, true);

  if (bounds.isEmpty()) {
    return null;
  }

  const size = bounds.getSize(new Vector3());

  return {
    length: size.x,
    width: size.z,
    height: size.y,
  };
}

// 40. 차량 모델 메모리 해제
// 차량 삭제 및 화면 종료 시 Geometry와 Material을 해제한다.
export function disposeVehicleModel(model) {
  if (!model?.isObject3D) {
    return;
  }

  const geometries = new Set();
  const materials = new Set(model.userData.materials ?? []);

  model.traverse(object => {
    if (!object.isMesh) {
      return;
    }

    if (object.geometry) {
      geometries.add(object.geometry);
    }

    if (Array.isArray(object.material)) {
      object.material.forEach(material => {
        materials.add(material);
      });
    } else if (object.material) {
      materials.add(object.material);
    }
  });

  geometries.forEach(geometry => {
    geometry.dispose();
  });

  materials.forEach(material => {
    material.dispose();
  });

  model.removeFromParent();
  model.clear();
  model.userData = {};
}
