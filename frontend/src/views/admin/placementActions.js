// 1. 화면 · placementActions
// The busy flag belongs to the action that the user started.
export async function runExclusiveAction(busy, action) {
  if (busy.value) return
  busy.value = true
  try {
    return await action()
  } finally {
    busy.value = false
  }
}
