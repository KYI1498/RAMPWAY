// Keep placement job requests aligned with PlacementController mappings.
export const placementJobPaths = Object.freeze({
  create: stopId => `/voyage-stops/${encodeURIComponent(stopId)}/placement-jobs`,
  status: jobId => `/placement-jobs/${encodeURIComponent(jobId)}`,
  result: jobId => `/placement-jobs/${encodeURIComponent(jobId)}/result`,
})
