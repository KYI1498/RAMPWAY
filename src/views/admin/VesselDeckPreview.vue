<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  AmbientLight, BoxGeometry, Color, DirectionalLight, Mesh, MeshStandardMaterial,
  PerspectiveCamera, Scene, WebGLRenderer,
} from 'three'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'

const props = defineProps({
  vehicles: { type: Array, required: true },
  selectedId: { type: String, default: '' },
})
const host = ref(null)
const unavailable = ref(false)
const meshes = new Map()
let renderer
let controls
let observer
let scene
let camera

function render() {
  renderer?.render(scene, camera)
}

function box(width, height, depth, color) {
  const mesh = new Mesh(
    new BoxGeometry(width, height, depth),
    new MeshStandardMaterial({ color }),
  )
  scene.add(mesh)
  return mesh
}

function removeMesh(mesh) {
  scene.remove(mesh)
  mesh.geometry.dispose()
  mesh.material.dispose()
}

function updateVehicles() {
  if (!renderer) return

  for (const mesh of meshes.values()) removeMesh(mesh)
  meshes.clear()

  // 예시 명단의 적재 완료 차량만 차선 위치에 표시한다.
  for (const [index, vehicle] of props.vehicles.entries()) {
    if (vehicle.status !== '적재 완료') continue

    const mesh = box(1.45, 0.65, 2.45, 0x1769dc)
    mesh.position.set((index % 3 - 1) * 2, 0.52, Math.floor(index / 3) * 3 - 3)
    meshes.set(vehicle.id, mesh)
  }
  highlight()
}

function highlight() {
  for (const [id, mesh] of meshes) {
    mesh.material.color.setHex(id === props.selectedId ? 0xefae30 : 0x1769dc)
  }
  render()
}

function resize() {
  const { clientWidth, clientHeight } = host.value
  if (!clientWidth || !clientHeight) return

  camera.aspect = clientWidth / clientHeight
  camera.updateProjectionMatrix()
  renderer.setSize(clientWidth, clientHeight, false)
  render()
}

function resetView() {
  controls?.reset()
}

onMounted(() => {
  try {
    renderer = new WebGLRenderer({ antialias: true })
  } catch {
    unavailable.value = true
    return
  }

  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
  renderer.domElement.setAttribute('aria-label', '적재 완료 차량의 예시 배치')
  renderer.domElement.setAttribute('role', 'img')
  host.value.append(renderer.domElement)

  scene = new Scene()
  scene.background = new Color(0xe8f1fc)
  scene.add(new AmbientLight(0xffffff, 1.6))
  const light = new DirectionalLight(0xffffff, 2.1)
  light.position.set(4, 9, 5)
  scene.add(light)

  camera = new PerspectiveCamera(42, 1, 0.1, 100)
  camera.position.set(10, 13, 13)
  controls = new OrbitControls(camera, renderer.domElement)
  controls.enablePan = false
  controls.minDistance = 8
  controls.maxDistance = 35
  controls.maxPolarAngle = Math.PI / 2
  controls.update()
  controls.saveState()
  controls.addEventListener('change', render)

  box(7, 0.35, 11, 0xb8cde7)
  for (const x of [-1, 1]) {
    box(0.05, 0.02, 10, 0xffffff).position.set(x, 0.19, 0)
  }
  updateVehicles()
  observer = new ResizeObserver(resize)
  observer.observe(host.value)
  resize()
})

watch(() => props.vehicles, updateVehicles)
watch(() => props.selectedId, highlight)

onBeforeUnmount(() => {
  observer?.disconnect()
  controls?.dispose()
  for (const child of [...(scene?.children ?? [])]) {
    if (child.isMesh) removeMesh(child)
  }
  meshes.clear()
  renderer?.dispose()
})
</script>

<template>
  <section class="admin-panel">
    <div class="admin-panel-heading">
      <h2>차량 적재 배치</h2>
      <button v-if="!unavailable" class="admin-outline" type="button" @click="resetView">시점 초기화</button>
    </div>
    <div v-if="!unavailable" ref="host" class="vessel-deck" />
    <p v-else class="vessel-deck-note">이 환경에서는 3D를 표시할 수 없어요. 차량 목록에서 적재 상태를 확인할 수 있어요.</p>
    <p v-if="!unavailable" class="vessel-deck-note">적재 완료 차량만 표시해요. 드래그로 회전하고 스크롤로 확대할 수 있어요.</p>
  </section>
</template>

<style scoped>
.vessel-deck { height: 270px; overflow: hidden; border-radius: 8px; }
.vessel-deck :deep(canvas) { display: block; width: 100%; height: 100%; }
.vessel-deck-note { margin-top: 10px; font-size: 13px; color: #526883; }
</style>
