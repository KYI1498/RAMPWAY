// 1. 공통 상수 · fares
// Fare amounts approved for RampWay from the project's Notion fare tables.
// Column order: general empty, general loaded, resident empty, resident loaded.
export const VEHICLE_CLASSES = [
  { id: 1, category: 'car', detail: 'fare.vehicleDetail.v1' },
  { id: 2, category: 'car', detail: 'fare.vehicleDetail.v2' },
  { id: 3, category: 'car', detail: 'fare.vehicleDetail.v3' },
  { id: 4, category: 'van', detail: 'fare.vehicleDetail.v4' },
  { id: 5, category: 'bus', detail: 'fare.vehicleDetail.v5' },
  { id: 6, category: 'bus', detail: 'fare.vehicleDetail.v6' },
  { id: 7, category: 'truck', detail: 'fare.vehicleDetail.v7' },
  { id: 8, category: 'truck', detail: 'fare.vehicleDetail.v8' },
  { id: 9, category: 'truck', detail: 'fare.vehicleDetail.v9' },
  { id: 10, category: 'truck', detail: 'fare.vehicleDetail.v10' },
  { id: 11, category: 'truck', detail: 'fare.vehicleDetail.v11' },
  { id: 12, category: 'truck', detail: 'fare.vehicleDetail.v12' },
  { id: 13, category: 'truck', detail: 'fare.vehicleDetail.v13' },
  { id: 14, category: 'truck', detail: 'fare.vehicleDetail.v14' },
  { id: 15, category: 'special', detail: 'fare.vehicleDetail.v15' },
  { id: 16, category: 'special', detail: 'fare.vehicleDetail.v16' },
  { id: 17, category: 'special', detail: 'fare.vehicleDetail.v17' },
  { id: 18, category: 'tanker', detail: 'fare.vehicleDetail.v18' },
  { id: 19, category: 'tanker', detail: 'fare.vehicleDetail.v19' },
  { id: 20, category: 'tanker', detail: 'fare.vehicleDetail.v20' },
  { id: 21, category: 'tanker', detail: 'fare.vehicleDetail.v21' },
  { id: 22, category: 'farm', detail: 'fare.vehicleDetail.v22' },
  { id: 23, category: 'farm', detail: 'fare.vehicleDetail.v23' },
  { id: 24, category: 'farm', detail: 'fare.vehicleDetail.v24' },
  { id: 25, category: 'motorcycle', detail: 'fare.vehicleDetail.v25' },
  { id: 26, category: 'motorcycle', detail: 'fare.vehicleDetail.v26' },
  { id: 27, category: 'motorcycle', detail: 'fare.vehicleDetail.v27' },
  { id: 28, category: 'bicycle', detail: 'fare.vehicleDetail.v28' },
]

export const VEHICLE_FARES = {
  mainland: [
    [32000, null, 19000, null],
    [45000, null, 19000, null],
    [52000, null, 22000, null],
    [58000, null, 25000, null],
    [85000, null, 43000, null],
    [252000, null, 176000, null],
    [85000, 115000, 43000, 43000],
    [91000, 127000, 63000, 88000],
    [91000, 139000, 63000, 97000],
    [130000, 178000, 91000, 124000],
    [157000, 205000, null, null],
    [327000, 460000, null, null],
    [327000, 507000, null, null],
    [370000, 610000, null, null],
    [104000, null, 72000, null],
    [209000, null, 146000, null],
    [261000, null, 182000, null],
    [45000, 65000, null, null],
    [85000, 185000, null, null],
    [91000, 251000, null, null],
    [157000, 557000, null, null],
    [17000, null, 17000, null],
    [85000, null, 51000, null],
    [130000, null, 78000, null],
    [12000, null, 8000, null],
    [15000, null, 9000, null],
    [20000, null, 12000, null],
    [4000, null, 4000, null],
  ],
  island: [
    [14000, null, 8000, null],
    [19000, null, 8000, null],
    [23000, null, 9000, null],
    [25000, null, 11000, null],
    [36000, null, 18000, null],
    [115000, null, 80000, null],
    [36000, 50000, 18000, 18000],
    [39000, 55000, 27000, 38000],
    [39000, 61000, 27000, 42000],
    [55000, 77000, 38000, 53000],
    [66000, 88000, null, null],
    [136000, 201000, null, null],
    [136000, 218000, null, null],
    [160000, 265000, null, null],
    [44000, null, 30000, null],
    [88000, null, 61000, null],
    [109000, null, 76000, null],
    [19000, 29000, null, null],
    [36000, 86000, null, null],
    [39000, 119000, null, null],
    [66000, 266000, null, null],
    [7000, null, 7000, null],
    [36000, null, 21000, null],
    [55000, null, 33000, null],
    [5000, null, 3000, null],
    [7000, null, 4000, null],
    [9000, null, 6000, null],
    [1500, null, 1500, null],
  ],
}

export const ISLAND_FARE_TIERS = {
  jawol: 'jawol',
  seungbong: 'seungbong',
  daeijak: 'daeijak',
  soijak: 'daeijak',
}

// Basic: four general tiers, two resident tiers, two Incheon citizen tiers.
// Surcharge: adult, student, senior, child. Incheon citizens are exempt.
const JAWOL = {
  outbound: { basic: [6800, 6150, 5550, 3700, 4700, 1300, 1900, 1900], surcharge: [7400, 6700, 6000, 4000] },
  inbound: { basic: [6200, 5550, 4950, 3100, 4400, 1300, 1300, 1300], surcharge: [6800, 6100, 5400, 3400] },
}

const DAEIJAK = {
  outbound: { basic: [7600, 6900, 6200, 4100, 5300, 1500, 2100, 2100], surcharge: [8300, 7500, 6750, 4450] },
  inbound: { basic: [7000, 6300, 5600, 3500, 5000, 1500, 1500, 1500], surcharge: [7700, 6900, 6150, 3850] },
}

export const PASSENGER_FARES = {
  jawol: JAWOL,
  seungbong: DAEIJAK,
  daeijak: DAEIJAK,
  island: { basic: [2300, 2050, 1800, 1150, 1700, 550, 550, 550], surcharge: [2500, 2250, 1950, 1250] },
}
