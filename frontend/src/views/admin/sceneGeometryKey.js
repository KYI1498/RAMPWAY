// 1. 화면 · sceneGeometryKey
// Polling returns new objects even when the physical scene is unchanged.
// Compare their JSON values so those responses do not rebuild the ferry.
export function sceneGeometryKey(dimensions, casing) {
  return JSON.stringify([dimensions, casing], (_key, value) => {
    if (value && typeof value === 'object' && !Array.isArray(value)) {
      return Object.fromEntries(Object.keys(value).sort().map(key => [key, value[key]]))
    }
    return value
  })
}
