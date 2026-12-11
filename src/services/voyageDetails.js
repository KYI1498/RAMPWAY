export async function getVoyageDetails({ demo = false } = {}) {
  if (import.meta.env.DEV && demo) {
    const { mockVoyageDetails } = await import('../mocks/voyageDetails')
    return mockVoyageDetails
  }

  // API-022, API-025 and API-027 require an actual voyage ID and confirmed payloads.
  return null
}
