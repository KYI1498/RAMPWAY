// 1. 공통 상수 · daebu-fares
export const daebuPassengerFares = {
  outbound: [
    ['jawol', [14300, 1500, 11700, 1500, 7150, 600]],
    ['seungbong', [15500, 1500, 12650, 1500, 7750, 600]],
    ['ijak', [15500, 1500, 12650, 1500, 7750, 600]],
  ],
  inbound: [
    ['jawol', [13000, 1500, 10400, 1500, 6500, 600]],
    ['seungbong', [14100, 1500, 11250, 1500, 7050, 600]],
    ['ijak', [14100, 1500, 11250, 1500, 7050, 600]],
  ],
}

// 각 구간은 공차 도서민, 공차 일반인, 적재 도서민, 적재 일반인 순서다.
export const daebuVehicleFares = [
  ['bicycle', [5000, 8000, null, null], [5000, 8000, null, null]],
  ['kei', [24500, 38500, null, null], [30300, 40900, null, null]],
  ['compact', [30300, 44400, null, null], [35000, 46700, null, null]],
  ['midsize', [32700, 46100, null, null], [38500, 48400, null, null]],
  ['large', [35000, 47900, null, null], [42000, 50100, null, null]],
  ['extraLarge', [36200, 52500, null, null], [42000, 56000, null, null]],
  ['rv', [35000, 47900, null, null], [42000, 50100, null, null]],
  ['specialRv', [35000, 50200, null, null], [42000, 53100, null, null]],
  ['van12', [36200, 52500, null, null], [40900, 56000, null, null]],
  ['van15', [59500, 74600, null, null], [61800, 78200, null, null]],
  ['minibus', [null, 93300, null, null], [null, 140000, null, null]],
  ['bus', [null, 214600, null, null], [null, 233700, null, null]],
  ['truck1', [35000, 47900, 40000, 52900], [42000, 50100, 47000, 55100]],
  ['truck2', [null, 52500, null, 62500], [null, 56000, null, 66000]],
  ['truck25', [null, 67700, null, 80200], [null, 78200, null, 90700]],
  ['truck35', [null, 81000, null, 98500], [null, 93000, null, 110800]],
  ['truck5Short', [null, 94500, null, 119500], [null, 108500, null, 133500]],
  ['truck5Long', [null, 127200, null, 152200], [null, 141200, null, 166200]],
]

export const daebuAdditionalVehicleFares = [
  ['heavyTruck', 20000, 25000],
  ['heavyCargo', 5000, 5000],
  ['machinery', 30000, 40000],
  ['motorcycle125', 10000, 10000],
  ['motorcycle500', 20000, 20000],
  ['quad', 30000, 40000],
]
