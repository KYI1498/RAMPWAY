// Scene +X is the bow, +Z is starboard. Presets do not alter scene coordinates.
export function applyCameraPreset(camera, controls, center, top) {
  controls.target.set(center.x, 0, center.z)
  controls.maxPolarAngle = top ? Math.PI / 2 : Math.PI / 2.1
  if (top) {
    // A small +Z offset avoids the vertical singularity and keeps the bow right.
    camera.position.set(center.x, 65, center.z + 0.01)
  } else {
    camera.position.set(center.x - 9, 27, center.z + 38)
  }
  controls.update()
}
