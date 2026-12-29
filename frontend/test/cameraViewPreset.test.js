import test from 'node:test'
import assert from 'node:assert/strict'
import { OrthographicCamera, Vector2, Vector3, Raycaster, Mesh, PlaneGeometry, MeshBasicMaterial } from 'three'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import { applyCameraPreset } from '../src/views/admin/cameraViewPreset.js'
import { draggedVehicleCoordinates } from '../src/views/admin/vehicleDragCoordinates.js'

test('top view keeps bow right, stern left and deck text upright on repeated selection', () => {
  const camera = new OrthographicCamera(-40, 40, 20, -20, 0.1, 300)
  const controls = new OrbitControls(camera)
  const center = new Vector3(0, 0, 0)
  const scenePoints = [new Vector3(20, 0, 0), new Vector3(-20, 0, 0), new Vector3(0, 0, -5)]
  const original = scenePoints.map(p => p.toArray())
  let previous
  for (let i = 0; i < 3; i++) {
    applyCameraPreset(camera, controls, center, true)
    camera.updateMatrixWorld(true)
    const screen = scenePoints.map(p => p.clone().project(camera))
    assert.ok(screen[0].x > screen[1].x)
    assert.ok(screen[2].y > 0)
    if (previous) assert.ok(camera.position.distanceTo(previous) < 1e-8)
    previous = camera.position.clone()
  }
  assert.deepEqual(scenePoints.map(p => p.toArray()), original)
  applyCameraPreset(camera, controls, center, false)
  assert.equal(controls.maxPolarAngle, Math.PI / 2.1)
})

test('top-view pointer projection preserves deck coordinates for editing', () => {
  const camera = new OrthographicCamera(-40, 40, 20, -20, 0.1, 300)
  const controls = new OrbitControls(camera)
  applyCameraPreset(camera, controls, new Vector3(), true)
  camera.updateMatrixWorld(true)
  const plane = new Mesh(new PlaneGeometry(80, 40), new MeshBasicMaterial())
  plane.rotation.x = -Math.PI / 2
  plane.updateMatrixWorld(true)
  const raycaster = new Raycaster()
  const hit = point => {
    const projected = point.clone().project(camera)
    raycaster.setFromCamera(new Vector2(projected.x, projected.y), camera)
    return raycaster.intersectObject(plane)[0].point
  }
  const start = hit(new Vector3(2, 0, 1)), end = hit(new Vector3(4, 0, -2))
  const moved = draggedVehicleCoordinates({ xMm: 1000, zMm: 500 }, start, end)
  assert.ok(Math.abs(moved.xMm - 3000) < 1e-6)
  assert.ok(Math.abs(moved.zMm + 2500) < 1e-6)
  plane.geometry.dispose(); plane.material.dispose()
})
