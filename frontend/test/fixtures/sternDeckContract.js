export const sternDeckContract = () => ({
  boundary: [[-6400,0],[6400,0],[6400,50200],[-6400,50200]],
  parking_boundary: [[-5800,6600],[5800,6600],[5800,49600],[-5800,49600]],
  height_zones: [
    { id: 'BOW_OPEN', z_min_mm: 6600, z_max_mm: 30120, max_height_mm: 4500 },
    { id: 'STERN_RESTRICTED', z_min_mm: 30120, z_max_mm: 50200, max_height_mm: 3000 },
  ],
  obstacles: [{ type: 'CASING', exclusion_zone: { x_min_mm: -1400, x_max_mm: 1400, z_min_mm: 41900, z_max_mm: 50200 } }],
  clearance: { vehicle_mm: 600, wall_mm: 600 },
})
