// 1. 화면 · vesselLoadingPreviewData
import { DB_VEHICLE_CATALOG_SNAPSHOT, getDemoVehicleModelKey } from './vehicleDbCatalog.js'
import { getVehicleModelDefinition } from '../../src/views/admin/vehicleModelDefinitions.js'
import { createEqualLoadingZones } from '../../src/views/admin/vesselPlacement.js'

const fleetPlan = [
  // ── 1레인 (좌현 외측, z = -4,900mm) ──
  { id: 'V-01', plate: '12가 3401', modelId: 1, weight: 2100,  xMm: -16300, zMm: -4900, zoneCode: 'A-01', order: 1 },
  { id: 'V-02', plate: '23나 4502', modelId: 1, weight: 1980,  xMm: -10300, zMm: -4900, zoneCode: 'B-01', order: 2 },
  { id: 'V-03', plate: '34다 5603', modelId: 1, weight: 2050,  xMm: -4300,  zMm: -4900, zoneCode: 'C-01', order: 3 },
  { id: 'V-04', plate: '45라 6704', modelId: 3, weight: 6200,  xMm: 2200,   zMm: -4900, zoneCode: 'D-01', order: 4 },
  { id: 'V-05', plate: '56마 7805', modelId: 1, weight: 1950,  xMm: 9400,   zMm: -4900, zoneCode: 'E-01', order: 5 },

  // ── 2레인 (좌현 내측, z = -2,450mm - 케이싱 안전구역 외측) ──
  { id: 'V-06', plate: '67바 8906', modelId: 1, weight: 1850,  xMm: -16300, zMm: -2450, zoneCode: 'A-02', order: 6 },
  { id: 'V-07', plate: '78사 9007', modelId: 1, weight: 2200,  xMm: -10300, zMm: -2450, zoneCode: 'B-02', order: 7 },
  { id: 'V-08', plate: '89아 1108', modelId: 1, weight: 1980,  xMm: -4300,  zMm: -2450, zoneCode: 'C-02', order: 8 },
  { id: 'V-09', plate: '90자 2209', modelId: 1, weight: 2150,  xMm: 2200,   zMm: -2450, zoneCode: 'D-02', order: 9 },
  { id: 'V-10', plate: '11차 3310', modelId: 1, weight: 2010,  xMm: 9400,   zMm: -2450, zoneCode: 'E-02', order: 10 },

  // ── 3레인 (중앙 라인, z = 0mm - 선미 중앙 케이싱 계단통 x < -11,335mm 비움) ──
  { id: 'V-11', plate: '22카 4411', modelId: 1, weight: 2100,  xMm: -8100,  zMm: 0,     zoneCode: 'B-03', order: 11 },
  { id: 'V-12', plate: '33타 5512', modelId: 1, weight: 1920,  xMm: -2100,  zMm: 0,     zoneCode: 'C-03', order: 12 },
  { id: 'V-13', plate: '44파 6613', modelId: 3, weight: 5800,  xMm: 4200,   zMm: 0,     zoneCode: 'D-03', order: 13 },
  { id: 'V-14', plate: '55하 7714', modelId: 1, weight: 2080,  xMm: 10300,  zMm: 0,     zoneCode: 'E-03', order: 14 },

  // ── 4레인 (우현 내측, z = +2,450mm) ──
  { id: 'V-15', plate: '77너 9916', modelId: 1, weight: 2120,  xMm: -16300, zMm: 2450,  zoneCode: 'A-04', order: 15 },
  { id: 'V-16', plate: '88더 1017', modelId: 1, weight: 1990,  xMm: -10300, zMm: 2450,  zoneCode: 'B-04', order: 16 },
  { id: 'V-17', plate: '66거 8815', modelId: 1, weight: 2040,  xMm: -4300,  zMm: 2450,  zoneCode: 'C-04', order: 17 },
  // 상부 개방 구역(x >= 0): 선택 차량 85라 5678 대형 화물차
  { id: 'V-18', plate: '85라 5678', modelId: 6, weight: 12400, xMm: 6200,   zMm: 2450,  zoneCode: 'D-05', order: 18, customType: '대형 화물차' },

  // ── 5레인 (우현 외측, z = +4,900mm) ──
  { id: 'V-19', plate: '10머 3020', modelId: 4, weight: 10800, xMm: -16600, zMm: 4900,  zoneCode: 'A-05', order: 19 },
  { id: 'V-20', plate: '20버 4021', modelId: 1, weight: 2150,  xMm: -11200, zMm: 4900,  zoneCode: 'B-05', order: 20 },
  { id: 'V-21', plate: '30서 5022', modelId: 1, weight: 2040,  xMm: -5800,  zMm: 4900,  zoneCode: 'C-05', order: 21 },
  { id: 'V-22', plate: '99러 2019', modelId: 2, weight: 11200, xMm: 800,    zMm: 4900,  zoneCode: 'D-06', order: 22, customType: '중형 화물차' },
  { id: 'V-23', plate: '40어 6023', modelId: 1, weight: 2090,  xMm: 9600,   zMm: 4900,  zoneCode: 'E-05', order: 23 },
]

export const previewVehicles = fleetPlan.map((item) => {
  const spec = DB_VEHICLE_CATALOG_SNAPSHOT[item.modelId] ?? {}
  const modelKey = getDemoVehicleModelKey(item.modelId)

  return {
    ...spec,
    id: item.id,
    modelKey,
    actualWeightKg: item.weight,
    type: item.customType ?? getVehicleModelDefinition(modelKey).label,
    plate: item.plate,
    zoneCode: item.zoneCode,
    order: item.order,
    status: '적재 대기',
    time: '—',
    placement: {
      xMm: item.xMm,
      zMm: item.zMm,
      rotationDeg: 0,
    },
  }
})

const zoneLabels = ['A구역 (선미)', 'B구역 (후부)', 'C구역 (중앙)', 'D구역 (전부)', 'E구역 (선수)']
const zoneMaxWeightsKg = [26000, 22000, 20000, 24000, 22000]

export const previewLoadZones = createEqualLoadingZones().map((zone, idx) => ({
  ...zone,
  label: zoneLabels[idx] ?? `${idx + 1}구역`,
  maxWeightKg: zoneMaxWeightsKg[idx] ?? 24000,
}))
