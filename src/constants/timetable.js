const OUTBOUND_PORTS = ['incheon', 'jawol', 'seungbong', 'daeijak', 'soijak']

// Times are in Korea Standard Time. Each pair is [arrival, departure].
// Terminals list only the one applicable time.
export const TIMETABLE = [
  {
    id: 'outbound',
    ports: OUTBOUND_PORTS,
    trips: [
      [
        [null, '07:50'],
        ['09:20', '09:25'],
        ['09:50', '09:55'],
        ['10:10', '10:15'],
        ['10:25', null],
      ],
      [
        [null, '12:40'],
        ['14:10', '14:15'],
        ['14:40', '14:45'],
        ['15:00', '15:05'],
        ['15:15', null],
      ],
    ],
  },
  {
    id: 'inbound',
    ports: [...OUTBOUND_PORTS].reverse(),
    trips: [
      [
        [null, '10:30'],
        ['10:40', '10:45'],
        ['11:00', '11:05'],
        ['11:30', '11:35'],
        ['13:05', null],
      ],
      [
        [null, '15:20'],
        ['15:30', '15:35'],
        ['15:50', '15:55'],
        ['16:20', '16:25'],
        ['17:55', null],
      ],
    ],
  },
]

export const PLANNED_DEPARTURES = TIMETABLE.flatMap(({ id, ports, trips }) =>
  trips.map((trip, index) => ({
    id: `${id}-${index}`,
    origin: ports[0],
    departure: trip[0][1],
    stops: ports.slice(1),
  })),
).sort((a, b) => a.departure.localeCompare(b.departure))
