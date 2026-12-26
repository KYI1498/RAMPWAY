// 1. 화면 경로 · scrollPosition
/** Preserve the viewport for selection changes on the same screen. */
export function routeScrollPosition(to, from, savedPosition) {
  if (savedPosition) return savedPosition
  const sameScreen = to.path === from.path && to.query?.section === from.query?.section
  if (to.hash && (!sameScreen || to.hash !== from.hash)) {
    return { el: to.hash, top: 88 }
  }
  if (sameScreen) return false
  return { top: 0 }
}
