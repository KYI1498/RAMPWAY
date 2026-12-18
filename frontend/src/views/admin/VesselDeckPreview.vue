<script setup>
import { scaleThreshold } from 'd3-scale'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  Box3, BoxGeometry, BufferGeometry, Color, DirectionalLight, EdgesGeometry, Group,
  HemisphereLight, LineBasicMaterial, LineSegments, Mesh, MeshStandardMaterial,
  OrthographicCamera, PCFSoftShadowMap, PlaneGeometry, Raycaster, Scene, Vector2, Vector3,
  WebGLRenderer,
} from 'three'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import {
  CASING_CONFIG, casingExclusionBounds, createFerry, createVehicle, disposeFerry, disposeVehicle,
  FERRY_CONFIG, resolvePlacementPosition, updateVehicleWeight,
} from './vesselDeckModels.js'
import {
  calculatePreviewLoads,
  createEqualLoadingZones,
  validatePreviewPlacement,
} from './vesselPlacement.js'
import { normalizeVehicleSpec } from './vehicleModelDefinitions.js'
import { VIcon } from 'vuetify/components'
import { useUiStore } from '../../stores/ui'

const props = defineProps({
  sample: { type: Boolean, default: false },
  dimensions: { type: Object, default: null },
  vehicles: { type: Array, required: true },
  selectedId: { type: String, default: '' },
  tripId: { type: String, required: true },
  casing: { type: Object, default: () => CASING_CONFIG },
  loadZones: { type: Array, default: () => [] },
  exclusions: { type: Array, default: () => [] },
})

const emit = defineEmits(['select'])
const host = ref(null)
const stageRef = ref(null)
const ui = useUiStore()

const unavailable = ref(false)
const editing = ref(false)
const moveModeActive = ref(false)
const panModeActive = ref(false)
const showVehicles = ref(true)
const legendOpen = ref(false)

const internalSelectedId = ref('')
const activeSelectedId = computed(() => props.selectedId || internalSelectedId.value)

const normalizedVehicles = computed(() =>
  props.vehicles.map((vehicle, index) => ({
    ...vehicle,
    ...normalizeVehicleSpec(vehicle),
    plate: vehicle.plate,
    type: vehicle.type,
    zoneCode: vehicle.zoneCode,
    order: vehicle.order ?? index + 1,
  })),
)

const placements = ref([])
const undoStack = ref([])
const redoStack = ref([])
const feedback = ref('')

const current = computed(() => placements.value.find(item => item.id === activeSelectedId.value))
const selectedVehicle = computed(() => {
  const active = placements.value.find(item => item.id === activeSelectedId.value)
  const raw = props.vehicles.find(item => item.id === activeSelectedId.value)
  if (!raw && !active) return null
  return {
    ...raw,
    ...active,
  }
})
const hasDimensions = item => [item.lengthMm, item.widthMm, item.heightMm].every(v => Number.isFinite(v) && v > 0)

const loadingZones = computed(() =>
  props.loadZones.length ? props.loadZones : createEqualLoadingZones({ casing: props.casing }),
)
const loads = computed(() => calculatePreviewLoads(loadingZones.value, placements.value))

// 차량 개개인 무게(kg) 기준 D3 구간 색상 스케일
// 5,000kg(5t) 미만: #BFDBFE / 5,000~10,000kg: #60A5FA / 10,000~17,000kg: #2563EB / 17,000kg 이상: #1D4ED8
const d3VehicleWeightColorScale = scaleThreshold()
  .domain([5000, 10000, 17000])
  .range(['#BFDBFE', '#60A5FA', '#2563EB', '#1D4ED8'])

const meshes = new Map()
const vehicleDeckPads = new Map()
const raycaster = new Raycaster()
let pointerStart
let selectionOutline
let renderer
let controls
let observer
let scene
let camera
let ground
let ferry
let deckPlane
let frameHeight = 25

function render() {
  renderer?.render(scene, camera)
}

function updateSceneTheme() {
  if (!scene || !ground) return
  scene.background.setHex(ui.isDark ? 0x0f172a : 0xf4f7fb)
  ground.material.color.setHex(ui.isDark ? 0x0f172a : 0xf4f7fb)
  render()
}

function disposeObject(object) {
  object.removeFromParent()
  object.traverse(child => {
    child.geometry?.dispose()
    child.material?.map?.dispose()
    child.material?.dispose()
  })
}

// 차량 개개인의 중량(실측 우선, 없으면 예상/차량 중량)으로 패드 색상 결정
function resolveVehiclePadColor(item) {
  const weightKg = Number(item.actualWeightKg ?? item.weightKg ?? 0)
  return d3VehicleWeightColorScale(Number.isFinite(weightKg) ? weightKg : 0)
}

// 회전각을 반영한 차량의 실제 X축 점유 범위(minX, maxX) 계산
function getVehicleSpanX(item) {
  const angle = ((item.rotationDeg ?? 0) * Math.PI) / 180
  const effectiveLen =
    Math.abs(Math.cos(angle)) * item.lengthMm + Math.abs(Math.sin(angle)) * item.widthMm
  return {
    minX: item.xMm - effectiveLen / 2,
    maxX: item.xMm + effectiveLen / 2,
  }
}

/**
 * 5개 레인별 차량 실제 끝단(minX, maxX) 기준 연속 분할:
 * - 각 차량이 차지하는 구역 패드를 빈틈없이 생성하되, 색상은 각 차량의 무게 기준으로 칠함
 */
function computeSeamlessPadMap() {
  const padRects = new Map()
  const deckMinX = -FERRY_CONFIG.deckLengthMm / 2
  const deckMaxX = FERRY_CONFIG.openLoadingLengthMm
  const halfW = FERRY_CONFIG.deckWidthMm / 2
  const laneCount = 5
  const laneWidth = FERRY_CONFIG.deckWidthMm / laneCount
  const casingEx = casingExclusionBounds(props.casing)

  const lanes = Array.from({ length: laneCount }, () => [])
  for (const item of placements.value) {
    if (!hasDimensions(item) || !Number.isFinite(item.xMm) || !Number.isFinite(item.zMm)) continue
    const rawIdx = Math.floor((item.zMm + halfW) / laneWidth)
    const laneIdx = Math.max(0, Math.min(laneCount - 1, rawIdx))
    lanes[laneIdx].push(item)
  }

  for (let laneIdx = 0; laneIdx < laneCount; laneIdx++) {
    const laneItems = lanes[laneIdx].sort((a, b) => a.xMm - b.xMm)
    if (!laneItems.length) continue

    const laneMinZ = -halfW + laneIdx * laneWidth
    const laneMaxZ = laneMinZ + laneWidth
    const overlapsCasingZ = laneMaxZ > casingEx.minZ + 50 && laneMinZ < casingEx.maxZ - 50
    const effectiveMinX = overlapsCasingZ ? Math.max(deckMinX, casingEx.maxX) : deckMinX

    const spans = laneItems.map(getVehicleSpanX)

    for (let i = 0; i < laneItems.length; i++) {
      const curr = laneItems[i]
      const currSpan = spans[i]
      const prevSpan = i > 0 ? spans[i - 1] : null
      const nextSpan = i < laneItems.length - 1 ? spans[i + 1] : null

      const startX =
        i === 0 ? effectiveMinX : (prevSpan.maxX + currSpan.minX) / 2
      const endX =
        i === laneItems.length - 1 ? deckMaxX : (currSpan.maxX + nextSpan.minX) / 2

      if (endX - startX > 300) {
        padRects.set(curr.id, {
          centerX: (startX + endX) / 2000,
          centerZ: (laneMinZ + laneMaxZ) / 2000,
          lengthM: (endX - startX) / 1000,
          widthM: (laneMaxZ - laneMinZ) / 1000,
        })
      }
    }
  }

  return padRects
}

function syncVehicleDeckPads() {
  if (!renderer || !scene) return
  if (props.dimensions) return

  const padRects = computeSeamlessPadMap()
  for (const [id, pad] of vehicleDeckPads) {
    if (padRects.has(id)) continue
    disposeObject(pad)
    vehicleDeckPads.delete(id)
  }

  for (const item of placements.value) {
    const rect = padRects.get(item.id)
    if (!rect) continue

    const sizeKey = `${rect.lengthM.toFixed(3)}x${rect.widthM.toFixed(3)}`
    const fillColor = resolveVehiclePadColor(item)

    let pad = vehicleDeckPads.get(item.id)
    if (pad && pad.userData.sizeKey !== sizeKey) {
      disposeObject(pad)
      vehicleDeckPads.delete(item.id)
      pad = null
    }

    if (!pad) {
      pad = new Group()

      const innerLen = Math.max(0.2, rect.lengthM - 0.08)
      const innerWid = Math.max(0.2, rect.widthM - 0.08)

      const baseGeo = new BoxGeometry(rect.lengthM, 0.01, rect.widthM)
      const baseMat = new MeshStandardMaterial({
        color: 0xffffff,
        roughness: 0.6,
        metalness: 0.0,
        polygonOffset: true,
        polygonOffsetFactor: -1,
        polygonOffsetUnits: -1,
      })
      const baseMesh = new Mesh(baseGeo, baseMat)

      const fillGeo = new BoxGeometry(innerLen, 0.014, innerWid)
      const fillMat = new MeshStandardMaterial({
        color: fillColor,
        roughness: 0.78,
        metalness: 0.0,
        polygonOffset: true,
        polygonOffsetFactor: -2,
        polygonOffsetUnits: -2,
      })
      const fillMesh = new Mesh(fillGeo, fillMat)
      fillMesh.position.y = 0.003
      fillMesh.receiveShadow = true

      const borderLines = new LineSegments(
        new EdgesGeometry(baseGeo),
        new LineBasicMaterial({ color: 0x94a3b8 }),
      )
      borderLines.position.y = 0.008

      pad.add(baseMesh, fillMesh, borderLines)
      pad.userData = { sizeKey, fillMat }
      scene.add(pad)
      vehicleDeckPads.set(item.id, pad)
    } else {
      pad.userData.fillMat.color.set(fillColor)
    }

    pad.position.set(rect.centerX, 0.022, rect.centerZ)
    pad.rotation.y = 0
  }
}

function updateVehicles() {
  if (!renderer || !scene) return

  const activeIds = new Set(placements.value.map(item => item.id))
  for (const [id, mesh] of meshes) {
    if (activeIds.has(id)) continue
    disposeVehicle(mesh)
    meshes.delete(id)
  }

  for (const item of placements.value) {
    const position = resolvePlacementPosition(item)
    if (!position || !hasDimensions(item)) continue

    const shapeKey = JSON.stringify([item.vehicleModelId, item.modelKey, item.lengthMm, item.widthMm, item.heightMm])
    let mesh = meshes.get(item.id)
    if (mesh && mesh.userData.shapeKey !== shapeKey) {
      disposeVehicle(mesh)
      meshes.delete(id)
      mesh = null
    }
    if (!mesh) {
      mesh = createVehicle(item)
      if (!mesh) continue
      mesh.userData.shapeKey = shapeKey
      scene.add(mesh)
      meshes.set(item.id, mesh)
    }

    const weightForDisplay = item.actualWeightKg ?? item.weightKg ?? null
    if (mesh.userData.measuredWeight !== weightForDisplay) {
      updateVehicleWeight(mesh, weightForDisplay)
      mesh.userData.measuredWeight = weightForDisplay
    }

    mesh.scale.setScalar(0.95)
    mesh.position.set(position.x, position.y + 0.034, position.z)
    mesh.rotation.y = position.rotationY
    mesh.userData.vehicleId = item.id
    mesh.visible = showVehicles.value
  }

  syncVehicleDeckPads()
  highlight()
}

function rectangleLines(length, width, color) {
  const corners = [
    [-length / 2, -width / 2], [length / 2, -width / 2],
    [length / 2, width / 2], [-length / 2, width / 2],
  ]
  const points = corners.flatMap(([x, z], i) => [
    new Vector3(x, 0, z),
    new Vector3(corners[(i + 1) % 4][0], 0, corners[(i + 1) % 4][1]),
  ])
  return new LineSegments(
    new BufferGeometry().setFromPoints(points),
    new LineBasicMaterial({ color, linewidth: 2 }),
  )
}

function highlight() {
  if (!scene) return
  if (selectionOutline) disposeObject(selectionOutline)
  selectionOutline = new Group()
  scene.add(selectionOutline)

  if (!current.value || !hasDimensions(current.value) || !showVehicles.value) {
    render()
    return
  }
  const position = resolvePlacementPosition(current.value)
  if (!position) return

  const length = current.value.lengthMm / 1000 + 0.36
  const width = current.value.widthMm / 1000 + 0.36
  selectionOutline.add(rectangleLines(length, width, 0x1d4ed8))
  selectionOutline.position.set(position.x, 0.048, position.z)
  selectionOutline.rotation.y = position.rotationY
  render()
}

function rememberPointer(event) {
  pointerStart = event.button === 0 ? new Vector2(event.clientX, event.clientY) : null
}

function handleStageClick(event) {
  const start = pointerStart
  pointerStart = null
  if (!start || start.distanceTo(new Vector2(event.clientX, event.clientY)) > 5) return

  const rect = renderer.domElement.getBoundingClientRect()
  const ndc = new Vector2(
    ((event.clientX - rect.left) / rect.width) * 2 - 1,
    -((event.clientY - rect.top) / rect.height) * 2 + 1,
  )
  raycaster.setFromCamera(ndc, camera)

  if (editing.value && moveModeActive.value && current.value && !current.value.locked && deckPlane) {
    const hit = raycaster.intersectObject(deckPlane, false)[0]
    if (hit) {
      const nextX = Math.round(hit.point.x * 1000)
      const nextZ = Math.round(hit.point.z * 1000)
      const candidate = { ...current.value, xMm: nextX, zMm: nextZ }
      const problem = validatePreviewPlacement(candidate, placements.value)
      if (!problem) {
        apply(placements.value.map(item => (item.id === candidate.id ? candidate : item)))
        moveModeActive.value = false
        feedback.value = ''
      } else {
        feedback.value = '해당 위치에는 차량을 배치할 수 없습니다. (간격 600mm, 중앙 계단통 및 높이 제한 확인)'
      }
      return
    }
  }

  if (!showVehicles.value) return
  let object = raycaster.intersectObjects([...meshes.values()], true)[0]?.object
  while (object && !object.userData.vehicleId) object = object.parent
  if (object?.userData.vehicleId) {
    moveModeActive.value = false
    internalSelectedId.value = object.userData.vehicleId
    emit('select', object.userData.vehicleId)
  }
}

function resize() {
  if (!host.value || !camera || !renderer) return
  const { clientWidth, clientHeight } = host.value
  if (!clientWidth || !clientHeight) return

  const aspect = clientWidth / clientHeight
  camera.left = (-frameHeight * aspect) / 2
  camera.right = (frameHeight * aspect) / 2
  camera.top = frameHeight / 2
  camera.bottom = -frameHeight / 2
  camera.updateProjectionMatrix()
  renderer.setSize(clientWidth, clientHeight, false)
  render()
}

function fitView(top = false) {
  if (!controls || !ferry || !host.value) return
  const bounds = new Box3().setFromObject(ferry, true)
  const center = bounds.getCenter(new Vector3())
  controls.target.set(center.x, 0, center.z)

  if (top) {
    camera.position.set(center.x, 65, center.z - 0.01)
  } else {
    camera.position.set(center.x - 9, 27, center.z + 38)
  }

  camera.zoom = 1.05
  controls.update()
  camera.updateMatrixWorld(true)

  const projected = []
  for (const x of [bounds.min.x, bounds.max.x]) {
    for (const y of [bounds.min.y, bounds.max.y]) {
      for (const z of [bounds.min.z, bounds.max.z]) {
        projected.push(new Vector3(x, y, z).applyMatrix4(camera.matrixWorldInverse))
      }
    }
  }

  const halfHeight = Math.max(...projected.map(p => Math.abs(p.y)))
  const halfWidth = Math.max(...projected.map(p => Math.abs(p.x)))
  const aspect = host.value.clientWidth / Math.max(host.value.clientHeight, 1)
  frameHeight = Math.max(halfHeight * 2, (halfWidth * 2) / Math.max(aspect, 0.1)) * 0.95
  resize()
  controls.saveState()
}

function zoom(factor) {
  if (!controls || !camera) return
  camera.zoom = Math.min(3.5, Math.max(0.6, camera.zoom / factor))
  camera.updateProjectionMatrix()
  controls.update()
  render()
}

function togglePanMode() {
  panModeActive.value = !panModeActive.value
  if (controls) {
    controls.enableRotate = !panModeActive.value
  }
}

function rotateCameraStep() {
  if (!controls || !camera) return
  const offset = camera.position.clone().sub(controls.target)
  const angle = Math.PI / 6
  const x = offset.x * Math.cos(angle) - offset.z * Math.sin(angle)
  const z = offset.x * Math.sin(angle) + offset.z * Math.cos(angle)
  offset.x = x
  offset.z = z
  camera.position.copy(controls.target).add(offset)
  controls.update()
  render()
}

function toggleFullscreen() {
  if (!stageRef.value) return
  if (!document.fullscreenElement) {
    stageRef.value.requestFullscreen?.().catch(() => {})
  } else {
    document.exitFullscreen?.().catch(() => {})
  }
}

function buildFerry() {
  if (!scene) return
  if (ferry) disposeFerry(ferry)
  ferry = createFerry({
    casing: props.casing,
    dimensions: props.dimensions,
    compactBow: true,
    showRoof: false,
    zones: [],
  })
  scene.add(ferry)
  fitView(false)
}

function initialPlacements() {
  return normalizedVehicles.value.flatMap(vehicle => {
    const position = vehicle.placement
    return position && hasDimensions(vehicle) && resolvePlacementPosition(position)
      ? [{ ...vehicle, ...position, id: vehicle.id }]
      : []
  })
}

function apply(next) {
  undoStack.value.push(placements.value)
  redoStack.value = []
  placements.value = next
}

function undo() {
  if (!undoStack.value.length) return
  redoStack.value.push(placements.value)
  placements.value = undoStack.value.pop()
}

function redo() {
  if (!redoStack.value.length) return
  undoStack.value.push(placements.value)
  placements.value = redoStack.value.pop()
}

function triggerMoveMode() {
  if (!current.value || current.value.locked) return
  editing.value = true
  moveModeActive.value = !moveModeActive.value
  feedback.value = moveModeActive.value ? '갑판 위에서 차량을 이동할 위치를 클릭하세요.' : ''
}

function rotateSelectedVehicle() {
  if (!current.value) return
  if (!editing.value) editing.value = true
  if (current.value.locked) {
    feedback.value = '고정된 차량은 회전할 수 없습니다.'
    return
  }
  const candidate = { ...current.value, rotationDeg: ((current.value.rotationDeg ?? 0) + 90) % 360 }
  const problem = validatePreviewPlacement(candidate, placements.value)
  if (problem) {
    feedback.value = '회전 시 주변 차량 또는 갑판 경계와 충돌합니다.'
    return
  }
  feedback.value = ''
  apply(placements.value.map(item => (item.id === candidate.id ? candidate : item)))
}

function toggleLockSelectedVehicle() {
  if (!current.value) return
  if (!editing.value) editing.value = true
  const candidate = { ...current.value, locked: !current.value.locked }
  feedback.value = ''
  apply(placements.value.map(item => (item.id === candidate.id ? candidate : item)))
}

onMounted(() => {
  try {
    renderer = new WebGLRenderer({ antialias: true, alpha: false })
  } catch {
    unavailable.value = true
    return
  }

  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2))
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = PCFSoftShadowMap
  renderer.domElement.addEventListener('pointerdown', rememberPointer)
  renderer.domElement.addEventListener('pointerup', handleStageClick)
  host.value.append(renderer.domElement)

  scene = new Scene()
  scene.background = new Color(0xf4f7fb)

  scene.add(new HemisphereLight(0xffffff, 0x94a3b8, 2.2))
  const light = new DirectionalLight(0xffffff, 1.8)
  light.position.set(-18, 42, 28)
  light.castShadow = true
  light.shadow.mapSize.set(2048, 2048)
  light.shadow.camera.left = light.shadow.camera.bottom = -40
  light.shadow.camera.right = light.shadow.camera.top = 40
  light.shadow.camera.far = 120
  light.shadow.bias = -0.0004
  scene.add(light)

  camera = new OrthographicCamera(-30, 30, 15, -15, 0.1, 300)
  controls = new OrbitControls(camera, renderer.domElement)
  controls.enablePan = true
  controls.minZoom = 0.6
  controls.maxZoom = 3.5
  controls.maxPolarAngle = Math.PI / 2.1
  controls.addEventListener('change', render)

  ground = new Mesh(new PlaneGeometry(160, 160), new MeshStandardMaterial({ color: 0xf4f7fb, roughness: 1 }))
  ground.rotation.x = -Math.PI / 2
  ground.position.y = -2.1
  ground.receiveShadow = true
  scene.add(ground)

  deckPlane = new Mesh(new PlaneGeometry(38.67, 12.175), new MeshStandardMaterial({ visible: false }))
  deckPlane.rotation.x = -Math.PI / 2
  deckPlane.position.y = 0.02
  scene.add(deckPlane)

  buildFerry()
  updateSceneTheme()
  updateVehicles()

  observer = new ResizeObserver(resize)
  observer.observe(host.value)
  resize()
})

watch(normalizedVehicles, list => {
  placements.value = initialPlacements()
  undoStack.value = []
  redoStack.value = []

  if (!props.selectedId && !internalSelectedId.value && list.length) {
    const defaultTarget = list.find(v => (v.actualWeightKg ?? v.weightKg ?? 0) >= 10000) ?? list[0]
    internalSelectedId.value = defaultTarget.id
  }
}, { immediate: true })

watch([placements, showVehicles], updateVehicles)

watch(loads, () => {
  syncVehicleDeckPads()
  render()
}, { deep: true })

watch(() => ui.isDark, updateSceneTheme)
watch([current, activeSelectedId], () => {
  highlight()
}, { immediate: true })

onBeforeUnmount(() => {
  observer?.disconnect()
  renderer?.domElement.removeEventListener('pointerdown', rememberPointer)
  renderer?.domElement.removeEventListener('pointerup', handleStageClick)
  controls?.dispose()
  for (const vehicle of meshes.values()) disposeVehicle(vehicle)
  for (const pad of vehicleDeckPads.values()) disposeObject(pad)
  disposeFerry(ferry)
  for (const child of [...(scene?.children ?? [])]) disposeObject(child)
  meshes.clear()
  vehicleDeckPads.clear()
  renderer?.dispose()
  renderer?.domElement.remove()
})
</script>

<template>
  <section ref="stageRef" class="rw-deck-wrapper">
    <div class="rw-deck-toolbar">
      <div class="rw-toolbar-left">
        <div class="rw-mode-tabs" role="tablist">
          <button
            type="button"
            role="tab"
            :aria-selected="!editing"
            :class="['rw-mode-btn', { 'is-active': !editing }]"
            @click="editing = false; moveModeActive = false; feedback = ''"
          >
            <VIcon icon="mdi-eye-outline" size="18" />
            <span>보기 모드</span>
          </button>
          <button
            type="button"
            role="tab"
            v-if="!dimensions"
            :aria-selected="editing"
            :class="['rw-mode-btn', { 'is-active': editing }]"
            @click="editing = true"
          >
            <VIcon icon="mdi-cursor-move" size="18" />
            <span>배치 수정 모드</span>
          </button>
        </div>

        <span class="rw-toolbar-divider" aria-hidden="true" />

        <label class="rw-toggle-label">
          <span>차량 표시</span>
          <button
            type="button"
            role="switch"
            :aria-checked="showVehicles"
            :class="['rw-switch', { 'is-on': showVehicles }]"
            @click="showVehicles = !showVehicles"
          >
            <span class="rw-switch-thumb" />
          </button>
        </label>
      </div>

      <div class="rw-toolbar-right">
        <button
          type="button"
          class="rw-history-btn"
          :disabled="!undoStack.length"
          @click="undo"
        >
          <VIcon icon="mdi-undo" size="17" />
          <span>실행 취소</span>
        </button>
        <button
          type="button"
          class="rw-history-btn"
          :disabled="!redoStack.length"
          @click="redo"
        >
          <VIcon icon="mdi-redo" size="17" />
          <span>다시 실행</span>
        </button>
      </div>
    </div>

    <div v-if="!unavailable" class="rw-canvas-stage" :class="{ 'is-move-cursor': moveModeActive }">
      <div ref="host" class="rw-canvas-host" aria-label="선박 차량 적재 3D 뷰어" />

      <div v-if="feedback" class="rw-toast-notice" role="status">
        {{ feedback }}
      </div>

      <div class="rw-floating-controls" aria-label="3D 뷰어 조작">
        <button type="button" title="확대" @click="zoom(0.85)">
          <VIcon icon="mdi-plus" size="20" />
        </button>
        <button type="button" title="축소" @click="zoom(1.15)">
          <VIcon icon="mdi-minus" size="20" />
        </button>
        <div class="rw-ctrl-sep" />
        <button type="button" :class="{ 'is-active': panModeActive }" title="화면 이동" @click="togglePanMode">
          <VIcon icon="mdi-hand-back-right-outline" size="19" />
        </button>
        <button type="button" title="시점 회전" @click="rotateCameraStep">
          <VIcon icon="mdi-refresh" size="20" />
        </button>
        <button type="button" title="탑뷰 전환" @click="fitView(true)">
          <VIcon icon="mdi-fit-to-screen-outline" size="19" />
        </button>
        <div class="rw-ctrl-sep" />
        <button type="button" title="입체 뷰" @click="fitView(false)">
          <VIcon icon="mdi-cube-outline" size="19" />
        </button>
        <button type="button" title="기본 시점 초기화" @click="fitView(false)">
          <VIcon icon="mdi-home-outline" size="20" />
        </button>
        <button type="button" title="전체화면" @click="toggleFullscreen">
          <VIcon icon="mdi-fullscreen" size="20" />
        </button>
      </div>
    </div>

    <div class="rw-legend-toggle-row">
      <button type="button" class="rw-legend-toggle-btn" @click="legendOpen = !legendOpen">
        <VIcon :icon="legendOpen ? 'mdi-chevron-up' : 'mdi-chevron-down'" size="18" />
        <span>기준 및 범례 보기</span>
      </button>
      <div v-if="legendOpen" class="rw-legend-detail-box">
        <p>Three.js 좌표축 · X 선미→선수 · Y 갑판 위쪽 · Z 좌현→우현</p>
        <template v-if="dimensions?.stern40">
          <p>STERN_40 DB 좌표축 · X 횡방향 · Y 높이 · Z 선수→선미</p>
          <p>노란색은 주차 금지 구역, 붉은색은 케이싱 안전구역, 파란색은 선미 높이 제한 경계입니다.</p>
          <p v-for="zone in dimensions.layout.height_zones" :key="zone.id">{{ zone.name }} · 최대 {{ zone.max_height_mm }} mm</p>
        </template>
        <template v-if="!dimensions">
          <p>노란 영역은 선수 이동 구역, 붉은 테두리는 케이싱 안전구역입니다.</p>
          <p>파란 선은 천장 아래 높이 제한 구역({{ FERRY_CONFIG.coveredDeckMaxHeightMm.toLocaleString('ko-KR') }} mm)과 상부 개방 구역의 경계입니다.</p>
          <p>갑판 적재 기준 · 차량 간 최소 안전거리 600mm · 선수 회전공간 6m</p>
        </template>
      </div>
    </div>

    <div v-if="selectedVehicle" class="rw-selected-bar">
      <div class="rw-selected-left">
        <div class="rw-selected-title">선택 차량 정보</div>
        <div class="rw-selected-content">
          <div class="rw-truck-badge" aria-hidden="true">
            <svg viewBox="0 0 64 40" width="54" height="34" fill="none">
              <rect x="4" y="8" width="36" height="20" rx="2" fill="#F97316" />
              <path d="M40 14H52L58 21V28H40V14Z" fill="#FB923C" />
              <path d="M43 16H50.5L54.5 21H43V16Z" fill="#E0F2FE" />
              <circle cx="15" cy="29" r="5" fill="#1E293B" />
              <circle cx="15" cy="29" r="2" fill="#94A3B8" />
              <circle cx="49" cy="29" r="5" fill="#1E293B" />
              <circle cx="49" cy="29" r="2" fill="#94A3B8" />
            </svg>
          </div>

          <div class="rw-info-item">
            <span class="rw-info-label">차량번호</span>
            <strong class="rw-info-value">{{ selectedVehicle.plate || '—' }}</strong>
          </div>

          <div class="rw-info-item">
            <span class="rw-info-label">차종</span>
            <strong class="rw-info-value">{{ selectedVehicle.type || '—' }}</strong>
          </div>

          <div class="rw-info-item">
            <span class="rw-info-label">차량 중량</span>
            <strong class="rw-info-value">
              {{ (selectedVehicle.actualWeightKg ?? selectedVehicle.weightKg)
                ? `${Number(selectedVehicle.actualWeightKg ?? selectedVehicle.weightKg).toLocaleString('ko-KR')} kg`
                : '미확인' }}
            </strong>
          </div>

          <div class="rw-info-divider" aria-hidden="true" />

          <div class="rw-info-item">
            <span class="rw-info-label">배치 위치</span>
            <div class="rw-position-value">
              <template v-if="dimensions && selectedVehicle.plannedPosition">
                <span>X {{ selectedVehicle.plannedPosition.xMm }} mm</span>
                <span>{{ dimensions.stern40 ? 'Z' : 'Y' }} {{ selectedVehicle.plannedPosition.yMm }} mm</span>
              </template>
              <template v-else>
                <span>구역 <strong>{{ selectedVehicle.zoneCode || '—' }}</strong></span>
                <span class="rw-pos-sep">|</span>
                <span>순서 <strong>{{ selectedVehicle.order ?? '—' }}</strong></span>
              </template>
            </div>
          </div>
        </div>
      </div>

      <div v-if="!dimensions" class="rw-selected-actions">
        <button
          type="button"
          :class="['rw-action-chip', { 'is-active': moveModeActive }]"
          :disabled="current?.locked"
          @click="triggerMoveMode"
        >
          <VIcon icon="mdi-swap-horizontal" size="18" />
          <span>위치 이동</span>
        </button>
        <button
          type="button"
          class="rw-action-chip"
          :disabled="current?.locked"
          @click="rotateSelectedVehicle"
        >
          <VIcon icon="mdi-refresh" size="18" />
          <span>회전</span>
        </button>
        <button
          type="button"
          :class="['rw-action-chip', { 'is-locked': current?.locked }]"
          @click="toggleLockSelectedVehicle"
        >
          <VIcon :icon="current?.locked ? 'mdi-lock' : 'mdi-lock-outline'" size="18" />
          <span>{{ current?.locked ? '고정됨' : '고정' }}</span>
        </button>
      </div>
    </div>

    <footer class="rw-bottom-legend">
      <div class="rw-legend-line">
        <strong class="rw-legend-head">D3 차량 무게 기준:</strong>
        <span class="rw-legend-item">
          <i class="rw-swatch" style="background: #BFDBFE; border-color: #93C5FD;" />
          경량 (&lt;5t #BFDBFE)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch" style="background: #60A5FA; border-color: #3B82F6;" />
          중량 (5~10t #60A5FA)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch" style="background: #2563EB; border-color: #1D4ED8;" />
          고중량 (10~17t #2563EB)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch" style="background: #1D4ED8; border-color: #1E3A8A;" />
          초고중량 (≥17t #1D4ED8)
        </span>
      </div>

      <div class="rw-legend-line">
        <strong class="rw-legend-head">Three.js 차량 중량:</strong>
        <span class="rw-legend-item">
          <i class="rw-swatch" style="background: #FFFFFF; border-color: #CBD5E1;" />
          일반 (&lt;5t #FFFFFF)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch" style="background: #FCA5A5; border-color: #F87171;" />
          중량 (5~10t #FCA5A5)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch" style="background: #EF4444; border-color: #DC2626;" />
          고중량 (10~17t #EF4444)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch" style="background: #991B1B; border-color: #7F1D1D;" />
          초고중량 (≥17t #991B1B)
        </span>
      </div>
    </footer>
  </section>
</template>

<style scoped>
.rw-deck-wrapper {
  display: flex;
  flex-direction: column;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 12px;
  overflow: hidden;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.04);
}

.rw-deck-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding: 12px 20px;
  background: #ffffff;
  border-bottom: 1px solid #e2e8f0;
}

.rw-toolbar-left,
.rw-toolbar-right {
  display: flex;
  align-items: center;
  gap: 14px;
}

.rw-mode-tabs {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.rw-mode-btn {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 38px;
  padding: 0 16px;
  border-radius: 8px;
  border: 1px solid #cbd5e1;
  background: #ffffff;
  color: #334155;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s ease;
}

.rw-mode-btn:hover {
  background: #f8fafc;
}

.rw-mode-btn.is-active {
  background: #1d6ce0;
  border-color: #1d6ce0;
  color: #ffffff;
  box-shadow: 0 2px 6px rgba(29, 108, 224, 0.25);
}

.rw-toolbar-divider {
  width: 1px;
  height: 22px;
  background: #cbd5e1;
}

.rw-toggle-label {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  font-size: 14px;
  font-weight: 600;
  color: #1e293b;
  cursor: pointer;
}

.rw-switch {
  position: relative;
  width: 44px;
  height: 24px;
  border-radius: 999px;
  border: none;
  background: #cbd5e1;
  padding: 2px;
  cursor: pointer;
  transition: background 0.2s ease;
}

.rw-switch.is-on {
  background: #1d6ce0;
}

.rw-switch-thumb {
  display: block;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: #ffffff;
  transition: transform 0.2s ease;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.2);
}

.rw-switch.is-on .rw-switch-thumb {
  transform: translateX(20px);
}

.rw-history-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 36px;
  padding: 0 14px;
  border-radius: 8px;
  border: 1px solid #e2e8f0;
  background: #ffffff;
  color: #475569;
  font-size: 13.5px;
  font-weight: 600;
  cursor: pointer;
}

.rw-history-btn:hover:not(:disabled) {
  background: #f8fafc;
  border-color: #cbd5e1;
}

.rw-history-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.rw-canvas-stage {
  position: relative;
  width: 100%;
  height: clamp(460px, 54vh, 620px);
  background: #f4f7fb;
}

.rw-canvas-stage.is-move-cursor {
  cursor: crosshair;
}

.rw-canvas-host {
  width: 100%;
  height: 100%;
}

.rw-canvas-host :deep(canvas) {
  display: block;
  width: 100%;
  height: 100%;
}

.rw-toast-notice {
  position: absolute;
  top: 14px;
  left: 50%;
  transform: translateX(-50%);
  padding: 8px 16px;
  border-radius: 999px;
  background: rgba(15, 23, 42, 0.86);
  color: #ffffff;
  font-size: 13px;
  font-weight: 500;
  z-index: 10;
}

.rw-floating-controls {
  position: absolute;
  top: 16px;
  right: 16px;
  display: flex;
  flex-direction: column;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  box-shadow: 0 4px 12px rgba(15, 23, 42, 0.08);
  overflow: hidden;
  z-index: 5;
}

.rw-floating-controls button {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 38px;
  height: 36px;
  border: none;
  background: transparent;
  color: #334155;
  cursor: pointer;
  transition: background 0.15s ease, color 0.15s ease;
}

.rw-floating-controls button:hover {
  background: #f1f5f9;
  color: #1d6ce0;
}

.rw-floating-controls button.is-active {
  background: #eff6ff;
  color: #1d6ce0;
}

.rw-ctrl-sep {
  height: 1px;
  background: #e2e8f0;
  margin: 0 6px;
}

.rw-legend-toggle-row {
  padding: 10px 20px;
  background: #f8fafc;
  border-top: 1px solid #e2e8f0;
}

.rw-legend-toggle-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: none;
  background: transparent;
  color: #334155;
  font-size: 13.5px;
  font-weight: 700;
  cursor: pointer;
  padding: 2px 0;
}

.rw-legend-detail-box {
  margin-top: 8px;
  padding: 10px 14px;
  border-radius: 8px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  font-size: 13px;
  line-height: 1.6;
  color: #475569;
}

.rw-selected-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 16px;
  margin: 0 20px 12px;
  padding: 14px 20px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
}

.rw-selected-left {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.rw-selected-title {
  font-size: 13.5px;
  font-weight: 700;
  color: #1e293b;
}

.rw-selected-content {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 24px;
}

.rw-truck-badge {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 68px;
  height: 44px;
  border-radius: 8px;
  background: #fff7ed;
  border: 1px solid #fed7aa;
}

.rw-info-item {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.rw-info-label {
  font-size: 12px;
  color: #64748b;
  font-weight: 500;
}

.rw-info-value {
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
}

.rw-info-divider {
  width: 1px;
  height: 34px;
  background: #e2e8f0;
}

.rw-position-value {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 15px;
  color: #334155;
}

.rw-position-value strong {
  font-size: 16px;
  font-weight: 700;
  color: #0f172a;
  margin-left: 3px;
}

.rw-pos-sep {
  color: #cbd5e1;
}

.rw-selected-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.rw-action-chip {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  height: 40px;
  padding: 0 18px;
  border-radius: 8px;
  border: 1px solid #cbd5e1;
  background: #ffffff;
  color: #1e293b;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s ease;
}

.rw-action-chip:hover:not(:disabled) {
  background: #f8fafc;
  border-color: #94a3b8;
}

.rw-action-chip.is-active {
  background: #eff6ff;
  border-color: #1d6ce0;
  color: #1d6ce0;
}

.rw-action-chip.is-locked {
  background: #fef3c7;
  border-color: #f59e0b;
  color: #b45309;
}

.rw-action-chip:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.rw-bottom-legend {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 10px 20px 14px;
  background: #f8fafc;
  border-top: 1px solid #e2e8f0;
  font-size: 12.5px;
  color: #475569;
}

.rw-legend-line {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
}

.rw-legend-head {
  min-width: 125px;
  color: #1e293b;
  font-weight: 700;
}

.rw-legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.rw-swatch {
  display: inline-block;
  width: 13px;
  height: 13px;
  border-radius: 3px;
  border: 1px solid #cbd5e1;
}
</style>
