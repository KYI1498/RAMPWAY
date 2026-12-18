import assert from 'node:assert/strict';
import { Box3 } from 'three';
import { DB_VEHICLE_CATALOG_SNAPSHOT } from '../src/views/admin/vehicleDbCatalog.js';
import { VEHICLE_MODEL_COUNT, VEHICLE_MODEL_LIST, normalizeVehicleSpec } from '../src/views/admin/vehicleModelDefinitions.js';
import { createVehicleModel, getVehicleModelSize, disposeVehicleModel } from '../src/views/admin/vehicleFactory.js';
import { createFerry, disposeFerry, FERRY_CONFIG, LOADING_AREA_M2 } from '../src/views/admin/vesselDeckModels.js';
import { createEqualLoadingZones, calculatePreviewLoads, validatePreviewPlacement } from '../src/views/admin/vesselPlacement.js';
import { previewVehicles, previewLoadZones } from '../src/views/admin/vesselLoadingPreviewData.js';

const near = (a, b, tolerance = 1e-6) => assert.ok(Math.abs(a - b) <= tolerance, `${a} != ${b}`);
assert.equal(VEHICLE_MODEL_COUNT, 29);
const verifySize = (vehicle) => {
  const mesh = createVehicleModel(vehicle);
  assert.ok(mesh);
  const size = getVehicleModelSize(mesh);
  near(size.length, vehicle.lengthMm / 1000);
  near(size.width, vehicle.widthMm / 1000);
  near(size.height, vehicle.heightMm / 1000);
  near(new Box3().setFromObject(mesh, true).min.y, 0);
  mesh.scale.setScalar(0.9);
  near(getVehicleModelSize(mesh).length, vehicle.lengthMm / 1000 * 0.9);
  disposeVehicleModel(mesh);
};
for (const vehicle of Object.values(DB_VEHICLE_CATALOG_SNAPSHOT)) verifySize(vehicle);
for (const { key } of VEHICLE_MODEL_LIST) {
  // 제원 미등록 외형 생성 테스트 전용 치수이며 표준 제원으로 사용하지 않는다.
  verifySize({ modelKey: key, lengthMm: 4000, widthMm: 1700, heightMm: 1900 });
}
assert.equal(createVehicleModel({ vehicleModelId: 1 }), null);
const snakeRow = normalizeVehicleSpec({ vehicle_model_id: 1, length_mm: '5460', width_mm: 1900, height_mm: '1495', actual_weight_kg: '2000.000' });
assert.equal(snakeRow.lengthMm, 5460);
assert.equal(snakeRow.actualWeightKg, 2000);
const dbMesh = createVehicleModel(snakeRow);
assert.equal(dbMesh.name, 'sedan');
disposeVehicleModel(dbMesh);

const full = createFerry({ compactBow: false, showRoof: false });
const compact = createFerry({ compactBow: true, showRoof: false });
assert.equal(full.userData.lengthMm, FERRY_CONFIG.lengthMm);
assert.equal(compact.userData.lengthMm, full.userData.lengthMm);
assert.equal(compact.userData.displayLengthMm, 46470);
assert.equal(compact.userData.loadingAreaM2, full.userData.loadingAreaM2);
assert.equal(compact.userData.deckLengthMm, full.userData.deckLengthMm);
disposeFerry(full);
disposeFerry(compact);

const equalZones = createEqualLoadingZones();
assert.equal(equalZones.length, 5);
for (const zone of equalZones) {
  near(zone.areaMm2 / 1e6, LOADING_AREA_M2 / 5);
  assert.equal(zone.maxWeightKg, null);
}
assert.ok(previewVehicles.every(v => v.placement));
const placed = previewVehicles.map(v => ({ ...v, ...v.placement }));
for (const v of placed) assert.equal(validatePreviewPlacement(v, placed, { loadingZones: equalZones }), null);
const loads = calculatePreviewLoads(previewLoadZones, placed);
near(loads.reduce((sum, z) => sum + z.occupiedAreaMm2, 0), placed.reduce((sum, v) => sum + v.lengthMm * v.widthMm, 0), 0.01);
assert.ok(loads.every(z => z.occupancyRate > 0 && z.occupancyRate < 100));
assert.ok(loads.some(z => z.partial));
assert.ok(loads.every(z => z.loadPercent === null));
const v = placed[0];
assert.equal(validatePreviewPlacement({ ...v, xMm: 14000 }, placed), 'MANEUVER_ZONE');
assert.equal(validatePreviewPlacement({ ...v, xMm: -14000, zMm: 0 }, placed), 'CASING');
assert.equal(validatePreviewPlacement({ ...v, heightMm: 3500 }, placed), 'HEIGHT_EXCEEDED');

const small = { id: 'T1', xMm: 3000, zMm: 0, rotationDeg: 0, lengthMm: 2000, widthMm: 1000, heightMm: 1200 };
const neighbor = { ...small, id: 'T2', xMm: 5590 };
assert.equal(validatePreviewPlacement(small, [neighbor]), 'GAP');
assert.equal(validatePreviewPlacement(small, [{ ...neighbor, xMm: 5600 }]), null);
const rotated = { ...small, rotationDeg: 45, xMm: 1000 };
assert.equal(validatePreviewPlacement(rotated, [], { loadingZones: equalZones }), null);
const rotatedLoads = calculatePreviewLoads(equalZones, [rotated]);
near(rotatedLoads.reduce((sum, zone) => sum + zone.occupiedAreaMm2, 0), rotated.lengthMm * rotated.widthMm, 0.01);
assert.ok(rotatedLoads.filter(zone => zone.occupiedVehicleIds.includes(rotated.id)).length > 1);

console.log('PASS: 29 외형 생성, 13 DB 제원, 90% 표시 배율, 선수 길이, 균등 5구역, 면적 점유 보존, 9대 초기 배치 및 금지구역 검증');

