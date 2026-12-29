<script setup>
// 1. Three.js 갑판 장면과 차량 애니메이션 표시
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  Box3, BoxGeometry, BufferGeometry, Color, DirectionalLight, EdgesGeometry, Group,
  HemisphereLight, LineBasicMaterial, LineSegments, Mesh, MeshStandardMaterial,
  OrthographicCamera, PCFShadowMap, PlaneGeometry, Raycaster, Scene, Vector2, Vector3,
  WebGLRenderer,
} from 'three'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import {
  CASING_CONFIG, createFerry, createVehicle, disposeFerry, disposeVehicle,
  createVehicleWeightSurface, updateVehicleWeightSurface,
  updateVehicleWeightSurfacePosition, disposeVehicleWeightSurface,
  FERRY_CONFIG, resolvePlacementPosition, resolveLayoutRectangle, setCoveredDeckVisible, updateVehicleWeight,
} from './vesselDeckModels.js'
import {
  VEHICLE_DISPLAY_SCALE,
  validatePreviewPlacement,
} from './vesselPlacement.js'
import { normalizeVehicleSpec } from './vehicleModelDefinitions.js'
import { sceneGeometryKey } from './sceneGeometryKey.js'
import { calculateDeckMoments } from './deckMoments.js'
import { isBoardingPlaybackCandidate, isUnloadingPlaybackCandidate } from './vehiclePlaybackState.js'
import { verifiedTransitRoute } from './verifiedTransitRoute.js'
import { boardingOccupancyReport } from './boardingOccupancy.js'
import { revalidateBoardingProof } from './revalidateBoardingProof.js'
import { bindConfirmedTransit, confirmedTransitWaypoints, confirmedTransitYaw, confirmedTransitPose } from './confirmedTransit.js'
import { virtualUnloadRoute, resolveVirtualGateRamp } from './virtualUnloadRoute.js'
import { checkDeckRampCrossing, resolveDeckRamp } from './deckRampGeometry.js'
import { applyCameraPreset } from './cameraViewPreset.js'
import { auditHistoricalUnload, historicalVisualRamp } from './historicalUnloadReplay.js'
import { resolveScenePosition } from './sceneDimensions.js'
import { placementLayoutCoordinates } from './placementRevisionCoordinates.js'
import { placementEditRestriction } from './placementEditPolicy.js'
import { placementValidationReason } from './placementFeedback.js'
import { draggedVehicleCoordinates } from './vehicleDragCoordinates.js'
import { VIcon } from 'vuetify/components'
import { useUiStore } from '../../stores/ui'
import { TtsService } from '../../services/ttsService'

const props = defineProps({
  sample: { type: Boolean, default: false },
  allowDemo: { type: Boolean, default: true },
  skipAnimations: { type: Boolean, default: false },
  readOnly: { type: Boolean, default: false },
  dimensions: { type: Object, default: null },
  vehicles: { type: Array, required: true },
  selectedId: { type: String, default: '' },
  tripId: { type: String, required: true },
  casing: { type: Object, default: () => CASING_CONFIG },
  loadZones: { type: Array, default: () => [] },
  exclusions: { type: Array, default: () => [] },
  plan: { type: Object, default: null },
  routeProof: { type: Object, default: null },
  onboardVehicles: { type: Array, default: null },
  historicalUnload: { type: Object, default: null },
  boardingValidationContext: { type: Object, default: null },
  currentDecks: { type: Array, default: null },
  rampState: { type: String, default: 'CLOSED' },
  rampFinalized: { type: Boolean, default: false },
  operateRamp: { type: Function, default: null },

  busy: { type: Boolean, default: false },
  generation: { type: Object, default: null },
  canApprove: { type: Boolean, default: false },
  validationResult: { type: Object, default: null },
  placementFeedback: { type: Object, default: null },
  operationalRampOpen: { type: Boolean, default: false },
  roofVisible: { type: Boolean, default: undefined },
  unloadingStopOrder: { type: Number, default: null },
  processDemoVehicle: { type: Function, default: null },
})

const emit = defineEmits(['select', 'save-placement', 'validate-placement', 'approve-placement', 'editing-change', 'dirty-change', 'request-demo', 'exit-demo', 'ramp-changed', 'update:roofVisible'])

const host = ref(null)
const stageRef = ref(null)
const generationNow = ref(Date.now())
let generationClock = null
watch(() => Boolean(props.generation), active => {
  window.clearInterval(generationClock)
  generationClock = null
  if (active) {
    generationNow.value = Date.now()
    generationClock = window.setInterval(() => { generationNow.value = Date.now() }, 1000)
  }
}, { immediate: true })
onBeforeUnmount(() => window.clearInterval(generationClock))
const generationLabel = computed(() => ({
  REQUESTING: '배치 요청 중',
  QUEUED: '배치 생성 대기 중',
  RUNNING: '차량 배치 계산 중',
  RESULT_LOADING: '배치 결과 조회 중',
  SUCCEEDED: '배치 결과 불러오는 중',
}[props.generation?.status] ?? '배치 생성 중'))
const generationElapsed = computed(() => {
  const requested = Date.parse(props.generation?.requestedAt ?? '')
  return Number.isFinite(requested) ? Math.max(0, Math.floor((generationNow.value - requested) / 1000)) : null
})
const ui = useUiStore()
const rampSpec = computed(() => resolveDeckRamp(props.dimensions))

const unavailable = ref(false)
const editing = ref(false)
const editRestriction = computed(() => placementEditRestriction({
  plan: props.plan, rampState: rampState.value, rampFinalized: props.rampFinalized,
  readOnly: props.readOnly, busy: props.busy,
}))
watch(editing, value => emit('editing-change', value))
const moveModeActive = ref(false)
const panModeActive = ref(false)
const showVehicles = ref(true)
const skipVehicleAnimation = ref(false)
const showWeightSurfaces = ref(true)
const localRoofVisible = ref(true)
const showRoof = computed({
  get: () => props.roofVisible ?? localRoofVisible.value,
  set: value => {
    localRoofVisible.value = value
    emit('update:roofVisible', value)
  },
})
const legendOpen = ref(false)
const invalidPlacementId = ref(null)
const rampState = ref('CLOSED')
const rampCommandBusy = ref(false)
const finalizedRamp = ref(false)
const rampBusy = ref(false)
const vehicleAnimationActive = ref(false)
const virtualRampPreview = ref(false)

const demoMode = ref(false)
const demoFlow = ref('')
const demoBoardedIds = ref(new Set())
const demoUnloadedIds = ref(new Set())
const attemptedBoardingIds = new Set()
watch(() => props.tripId, () => {
  attemptedBoardingIds.clear()
  completedBoardings.clear()
  setFeedback('')
})
const heldUnloads = new Map()
const heldBoardings = new Map()
const completedBoardings = new Set()
let departureClosing = false
const demoHistory = ref([])
const demoSpeed = ref(1)
const demoVoice = ref(false)
const demoPreparing = ref(false)
const demoTts = new TtsService({ onError: message => { setFeedback(message) } })
const autoPlaying = ref('')
let autoPlayTimer = 0
const completedVehicle = ref(null)
const orderedBoardingTotal = computed(() => placements.value.filter(item =>
  !['UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(item.status) && orderValue(item, 'loadingOrder') != null,
).length)
const orderedUnloadingTotal = computed(() => placements.value.filter(item =>
  !['UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(item.status) && orderValue(item, 'unloadingOrder') != null,
).length)
const confirmedUnloadedCount = computed(() => {
  if (demoMode.value) return demoUnloadedIds.value.size
  if (props.unloadingStopOrder == null) return 0
  return props.vehicles.filter(item => item.status === 'UNLOADED'
    && Number(item.alightingStopOrder) === Number(props.unloadingStopOrder)).length
})
function nextBoardingVehicle() {
  return visiblePlacements.value.filter(item => isBoardingPlaybackCandidate(item, {
    stopOrder: props.unloadingStopOrder,
  }) && orderValue(item, 'loadingOrder') != null)
    .sort((a, b) => orderValue(a, 'loadingOrder') - orderValue(b, 'loadingOrder'))[0] ?? null
}
function nextUnloadingVehicle() {
  return visiblePlacements.value.filter(item => isUnloadingPlaybackCandidate(item, {
    stopOrder: props.unloadingStopOrder,
  }) && orderValue(item, 'unloadingOrder') != null)
    .sort((a, b) => orderValue(a, 'unloadingOrder') - orderValue(b, 'unloadingOrder'))[0] ?? null
}
const nextBoardingPlate = computed(() => { const v = nextBoardingVehicle(); return v ? (v.plate || '번호판 미등록') : '없음' })
const nextUnloadingPlate = computed(() => { const v = nextUnloadingVehicle(); return v ? (v.plate || '번호판 미등록') : '없음' })

const rampStatusLabel = computed(() => ({ OPEN: '개방 완료', OPENING: '개방 중', CLOSED: '폐쇄 완료', CLOSING: '폐쇄 중' })[rampState.value])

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
const currentMoments = computed(() => calculateDeckMoments(placements.value, props.dimensions))
const momentFormatter = new Intl.NumberFormat('ko-KR', { maximumFractionDigits: 1 })
const undoStack = ref([])
const redoStack = ref([])
const feedback = ref('')
let feedbackTimer = 0
let transitFailure = ''
const boardingReport = ref(null)
const replayVehicleId = ref('')
const historicalRows = ref([])
const historicalHidden = ref(new Set())
const historicalPlaying = ref(false)
const unloadTrace = computed(() => {
  const id = String(replayVehicleId.value || current.value?.id || '')
  return props.onboardVehicles?.find(v => String(v.id) === id)?.unloadRoute ?? null
})
const unloadDeckDiagnostic = computed(() => {
  const saved = unloadTrace.value?.source?.savedDecks
  const live = props.currentDecks
  if (!Array.isArray(saved) || !Array.isArray(live)) return '저장 또는 현재 갑판 목록 없음'
  return saved.map(d => {
    const currentDeck = live.find(row => String(row.id) === String(d.id))
    if (!currentDeck) return `갑판 ${d.id} 현재 목록 없음`
    const differences = (a, b, path = '') => {
      if (a === b) return []
      if (a && b && typeof a === 'object' && typeof b === 'object') {
        return [...new Set([...Object.keys(a), ...Object.keys(b)])]
          .flatMap(key => differences(a[key], b[key], path ? `${path}.${key}` : key))
      }
      return [path]
    }
    const keys = differences(d, currentDeck)
    return `갑판 ${d.id} 차이 필드: ${keys.join(', ') || '없음'}`
  }).join(' · ')
})

function setFeedback(message, durationMs = 5000) {
  feedback.value = message
  if (feedbackTimer) {
    window.clearTimeout(feedbackTimer)
    feedbackTimer = 0
  }
  if (message && durationMs > 0) {
    feedbackTimer = window.setTimeout(() => {
      feedback.value = ''
      feedbackTimer = 0
    }, durationMs)
  }
}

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
const selectedHeightLimit = computed(() => {
  const vehicle = selectedVehicle.value
  const dimensions = props.dimensions
  if (!vehicle || !dimensions || !Number.isFinite(vehicle.xMm) || !Number.isFinite(vehicle.zMm)) return null
  const zones = dimensions.layout?.height_zones ?? []
  const limits = zones.flatMap(zone => {
    const bounds = resolveLayoutRectangle(dimensions, zone)
    const limit = Number(zone.max_height_mm)
    if (!bounds || !Number.isFinite(limit) || limit <= 0) return []
    const intersects = vehicle.xMm - vehicle.lengthMm / 2 < bounds.maxX
      && vehicle.xMm + vehicle.lengthMm / 2 > bounds.minX
      && vehicle.zMm - vehicle.widthMm / 2 < bounds.maxZ
      && vehicle.zMm + vehicle.widthMm / 2 > bounds.minZ
    return intersects ? [limit] : []
  })
  const deckLimit = Number(dimensions.deckHeightMm)
  if (Number.isFinite(deckLimit) && deckLimit > 0) limits.push(deckLimit)
  return limits.length ? Math.min(...limits) : null
})
const formatMm = value => Number(value) > 0 && Number.isFinite(Number(value))
  ? `${Number(value).toLocaleString('ko-KR')} mm` : '미확인'

const hasDimensions = item => [item.lengthMm, item.widthMm, item.heightMm].every(v => Number.isFinite(v) && v > 0)

const meshes = new Map()
const vehicleDeckPads = new Map()
const animationOverrides = new Map()
const raycaster = new Raycaster()
let pointerStart
let pointerStartedOnVehicle = false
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
let rampAnimationFrame = 0
let vehicleAnimationFrame = 0
let pulseAnimationFrame = 0
let pendingRenderFrame = 0
let lastPulsePaint = 0
let pulseMaterials = []
let sequenceHighlightGroup
let completedTimer = 0
const heldBoardingProofs = new Map()
let activeVehicleResolve = null
let finishActiveVehicle = null
const showRouteDiagnostics = import.meta.env.DEV && import.meta.env.VITE_ROUTE_DIAGNOSTICS === 'true'
let componentUnmounted = false

const isVisibleVehicle = item => {
  if (historicalHidden.value.has(String(item.id))) return false
  if (['UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(item.status)) return false
  return true
}
const visiblePlacements = computed(() => placements.value.filter(item =>
  isVisibleVehicle(item) && hasDimensions(item) && resolvePlacementPosition(item),
))

function orderValue(item, field) {
  const value = Number(item?.[field])
  return Number.isFinite(value) && value > 0 ? value : null
}

function render() {
  if (!renderer || !scene || !camera || pendingRenderFrame) return
  pendingRenderFrame = requestAnimationFrame(() => {
    pendingRenderFrame = 0
    renderer?.render(scene, camera)
  })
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

function syncVehicleDeckPads() {
  if (!renderer || !scene) return
  const activeIds = new Set(visiblePlacements.value.map(item => item.id))
  for (const [id, pad] of vehicleDeckPads) {
    if (activeIds.has(id)) continue
    disposeVehicleWeightSurface(pad)
    vehicleDeckPads.delete(id)
  }

  for (const item of visiblePlacements.value) {
    const sizeKey = `${item.lengthMm}x${item.widthMm}`
    let pad = vehicleDeckPads.get(item.id)
    if (pad && pad.userData.sizeKey !== sizeKey) {
      disposeVehicleWeightSurface(pad)
      vehicleDeckPads.delete(item.id)
      pad = null
    }
    if (!pad) {
      pad = createVehicleWeightSurface(item)
      if (!pad) continue
      pad.userData.sizeKey = sizeKey
      scene.add(pad)
      vehicleDeckPads.set(item.id, pad)
    }
    pad.traverse(child => {
      if (!child.isMesh || !child.material) return
      for (const material of [].concat(child.material)) {
        material.opacity = vehicleOpacity(item)
        material.transparent = material.opacity < 1
        material.depthWrite = material.opacity === 1
      }
    })
    updateVehicleWeightSurface(pad, item.actualWeightKg ?? null)
    updateVehicleWeightSurfacePosition(pad, item)
    pad.visible = showWeightSurfaces.value && vehicleOpacity(item) === 1 && !animationOverrides.has(item.id)
  }
}

function updateBoardingOpacity(mesh, item) {
  const override = animationOverrides.get(item.id)
  const opacity = override?.opacity ?? vehicleOpacity(item)
  if (mesh.userData.boardingOpacity === opacity) return
  mesh.userData.boardingOpacity = opacity
  mesh.traverse(child => {
    if (!child.isMesh || !child.material) return
    if (child.userData.originalCastShadow == null) child.userData.originalCastShadow = child.castShadow
    child.castShadow = opacity === 1 && child.userData.originalCastShadow
    for (const material of [].concat(child.material)) {
      material.opacity = opacity
      material.transparent = opacity < 1
      material.depthWrite = opacity === 1
      material.needsUpdate = true
    }
  })
}

function vehicleOpacity(item) {
  const id = String(item.id)
  if (completedBoardings.has(id)) return 1
  if (heldBoardings.has(id)) return 0.22
  const loaded = props.sample && demoMode.value
    ? demoBoardedIds.value.has(item.id)
    : item.status === 'LOADED'
  return loaded ? 1 : 0.22
}

function sequenceTargets() {
  const targets = []
  if (props.unloadingStopOrder != null) {
    for (const item of visiblePlacements.value) {
      if (item.status === 'LOADED' && Number(item.alightingStopOrder) === props.unloadingStopOrder) {
        targets.push({ item, color: 0xf59e0b })
      }
    }
  }

  if (demoMode.value && demoFlow.value === 'BOARDING') {
    const item = nextBoardingVehicle()
    if (item) targets.push({ item, color: 0xf59e0b })
  } else if (demoMode.value && demoFlow.value === 'UNLOADING') {
    const item = nextUnloadingVehicle()
    if (item) targets.push({ item, color: 0xf59e0b })
  } else {
    const boarding = nextBoardingVehicle()
    const unloading = nextUnloadingVehicle()
    if (boarding) targets.push({ item: boarding, color: 0xf59e0b })
    if (unloading && unloading.id !== boarding?.id && !targets.some(t => t.item.id === unloading.id)) targets.push({ item: unloading, color: 0xf59e0b })

  }
  if (completedVehicle.value && completedVehicle.value.until > Date.now()) {
    const item = visiblePlacements.value.find(vehicle => vehicle.id === completedVehicle.value.id)
    if (item) targets.push({ item, color: completedVehicle.value.color, completed: true })
  }
  return targets
}

function clearSequenceHighlights() {
  pulseMaterials = []
  if (sequenceHighlightGroup) {
    for (const child of [...sequenceHighlightGroup.children]) disposeObject(child)
  }
}

function syncSequenceHighlights() {
  if (!scene || !sequenceHighlightGroup) return
  clearSequenceHighlights()
  if (vehicleAnimationActive.value) return
  const targets = sequenceTargets()
  for (const { item, color, completed } of targets) {
    const position = animationOverrides.get(item.id) ?? item
    const outline = new LineSegments(
      new EdgesGeometry(new BoxGeometry(
        item.lengthMm / 1000 * VEHICLE_DISPLAY_SCALE + 0.08,
        item.heightMm / 1000 * VEHICLE_DISPLAY_SCALE + 0.08,
        item.widthMm / 1000 * VEHICLE_DISPLAY_SCALE + 0.08,
      )),
      new LineBasicMaterial({ color, transparent: true }),
    )
    outline.userData.vehicleId = item.id
    outline.position.set(position.xMm / 1000, FERRY_CONFIG.deckSurfaceY + 0.034 + item.heightMm / 2000 * VEHICLE_DISPLAY_SCALE, position.zMm / 1000)
    outline.rotation.y = 0
    sequenceHighlightGroup.add(outline)
    outline.material.transparent = true
    outline.material.opacity = completed ? 0.8 : 0.55
    pulseMaterials.push(outline.material)
  }
  if (targets.length && !pulseAnimationFrame) pulseAnimationFrame = requestAnimationFrame(pulseSequenceHighlights)
  if (!targets.length && pulseAnimationFrame) {
    cancelAnimationFrame(pulseAnimationFrame)
    pulseAnimationFrame = 0
  }
}

function pulseSequenceHighlights(time = performance.now()) {
  if (!pulseMaterials.length) {
    pulseAnimationFrame = 0
    return
  }
  if (time - lastPulsePaint < 33) {
    pulseAnimationFrame = requestAnimationFrame(pulseSequenceHighlights)
    return
  }
  lastPulsePaint = time
  const opacity = 0.28 + (Math.sin((time * Math.PI * 2) / 1200) + 1) * 0.31
  pulseMaterials.forEach(material => {
    material.opacity = opacity
    material.needsUpdate = true
  })
  render()
  pulseAnimationFrame = requestAnimationFrame(pulseSequenceHighlights)
}

function showCompletedVehicle(id, color) {
  if (completedTimer) window.clearTimeout(completedTimer)
  completedVehicle.value = { id, color, until: Date.now() + 1500 }
  syncSequenceHighlights()
  completedTimer = window.setTimeout(() => {
    completedVehicle.value = null
    syncSequenceHighlights()
  }, 1500)
}

// 2. 차량 갱신
function updateVehicles() {
  if (!renderer || !scene) return

  const activeIds = new Set(visiblePlacements.value.map(item => item.id))
  for (const [id, mesh] of meshes) {
    if (activeIds.has(id)) continue
    disposeVehicle(mesh)
    meshes.delete(id)
  }

  for (const item of visiblePlacements.value) {
    const position = resolvePlacementPosition(item)
    if (!position || !hasDimensions(item)) continue

    const shapeKey = JSON.stringify([item.vehicleModelId, item.modelKey, item.vehicleType, item.type, item.displayWhitelistEligible, item.allocatedSpacePool, item.allocated_space_pool, item.lengthMm, item.widthMm, item.heightMm])
    let mesh = meshes.get(item.id)
    if (mesh && mesh.userData.shapeKey !== shapeKey) {
      disposeVehicle(mesh)
      meshes.delete(item.id)
      mesh = null
    }
    if (!mesh) {
      mesh = createVehicle(item)
      if (!mesh) continue
      mesh.userData.shapeKey = shapeKey
      scene.add(mesh)
      meshes.set(item.id, mesh)
    }

    const weightForDisplay = item.actualWeightKg ?? null
    if (mesh.userData.measuredWeight !== weightForDisplay) {
      updateVehicleWeight(mesh, weightForDisplay)
      mesh.userData.measuredWeight = weightForDisplay
    }

    mesh.scale.setScalar(VEHICLE_DISPLAY_SCALE)
    updateBoardingOpacity(mesh, item)
    const override = animationOverrides.get(item.id)
    mesh.position.set(
      (override?.xMm ?? item.xMm) / 1000,
      position.y + 0.034,
      (override?.zMm ?? item.zMm) / 1000,
    )
    mesh.rotation.y = position.rotationY
    mesh.rotation.z = 0
    mesh.userData.vehicleId = item.id
    mesh.visible = showVehicles.value
  }

  syncVehicleDeckPads()
  syncSequenceHighlights()
  highlight()
}

function highlight() {
  if (!scene) return
  if (selectionOutline) disposeObject(selectionOutline)
  selectionOutline = new Group()
  scene.add(selectionOutline)

  if (vehicleAnimationActive.value || !current.value || !isVisibleVehicle(current.value) || !hasDimensions(current.value) || !showVehicles.value) {
    render()
    return
  }
  const position = resolvePlacementPosition(current.value)
  if (!position) return

  const length = current.value.lengthMm / 1000 * VEHICLE_DISPLAY_SCALE + 0.12
  const width = current.value.widthMm / 1000 * VEHICLE_DISPLAY_SCALE + 0.12
  const height = current.value.heightMm / 1000 * VEHICLE_DISPLAY_SCALE + 0.12
  const sequenceTarget = sequenceTargets().some(({ item }) => item.id === current.value.id)
  selectionOutline.add(new LineSegments(new EdgesGeometry(new BoxGeometry(length, height, width)),
    new LineBasicMaterial({ color: invalidPlacementId.value === current.value.id ? 0xef4444 : sequenceTarget ? 0xf59e0b : 0x1d4ed8 })))
  selectionOutline.position.set(position.x, FERRY_CONFIG.deckSurfaceY + 0.034 + height / 2, position.z)
  selectionOutline.rotation.y = position.rotationY
  render()
}

let dragState = null

function pointerToDeck(event) {
  const rect = renderer.domElement.getBoundingClientRect()
  const ndc = new Vector2(
    ((event.clientX - rect.left) / rect.width) * 2 - 1,
    -((event.clientY - rect.top) / rect.height) * 2 + 1,
  )
  raycaster.setFromCamera(ndc, camera)
  return raycaster.intersectObject(deckPlane, false)[0]?.point ?? null
}

function vehicleAtPointer(event) {
  const point = pointerToDeck(event)
  const rect = renderer.domElement.getBoundingClientRect()
  const ndc = new Vector2(
    ((event.clientX - rect.left) / rect.width) * 2 - 1,
    -((event.clientY - rect.top) / rect.height) * 2 + 1,
  )
  raycaster.setFromCamera(ndc, camera)
  let object = raycaster.intersectObjects([...meshes.values()], true)[0]?.object
  while (object && !object.userData.vehicleId) object = object.parent
  return { id: object?.userData?.vehicleId ?? null, point }
}

function rememberPointer(event) {
  pointerStart = event.button === 0 ? new Vector2(event.clientX, event.clientY) : null
  pointerStartedOnVehicle = false
  if (event.button !== 0 || !showVehicles.value || !editing.value) return
  const hit = vehicleAtPointer(event)
  pointerStartedOnVehicle = Boolean(hit.id)
  if (!hit.id) return
  internalSelectedId.value = hit.id
  emit('select', hit.id)
  const item = placements.value.find(vehicle => vehicle.id === hit.id)
  if (!item || item.locked || item.status === 'LOADED') return
  dragState = {
    id: hit.id,
    startPoint: hit.point,
    startPosition: { xMm: item.xMm, zMm: item.zMm },
    initial: placements.value.map(vehicle => ({ ...vehicle })),
    moved: false,
    valid: true,
  }
  controls.enabled = false
  renderer.domElement.setPointerCapture?.(event.pointerId)
}

function moveDraggedVehicle(event) {
  if (!dragState) return
  const point = pointerToDeck(event)
  if (!point) return
  if (!dragState.startPoint) return
  const candidate = {
    ...placements.value.find(vehicle => vehicle.id === dragState.id),
    ...draggedVehicleCoordinates(dragState.startPosition, dragState.startPoint, point),
    rotationDeg: placements.value.find(vehicle => vehicle.id === dragState.id)?.rotationDeg ?? 0,
  }
  const problem = validatePreviewPlacement(candidate, placements.value, {
    casing: props.casing,
    exclusions: props.exclusions,
    loadingZones: props.loadZones,
    dimensions: props.dimensions,
    virtualPlayback: true,
  })
  dragState.moved = true
  dragState.valid = !problem
  invalidPlacementId.value = problem ? dragState.id : null
  setFeedback(problem ? placementProblemMessage(problem) : '', 0)
  placements.value = placements.value.map(vehicle => vehicle.id === dragState.id ? candidate : vehicle)
}

function finishVehicleDrag(event) {
  if (!dragState) return
  const state = dragState
  dragState = null
  controls.enabled = true
  renderer.domElement.releasePointerCapture?.(event.pointerId)
  if (state.moved && state.valid) {
    undoStack.value.push(state.initial)
    redoStack.value = []
    setFeedback('')
    invalidPlacementId.value = null
  } else if (state.moved) {
    placements.value = state.initial
    invalidPlacementId.value = null
  }
}

function placementProblemMessage(problem) {
  const messages = {
    CASING: '중앙 케이싱 안전거리와 겹칩니다.',
    EXCLUSION: '제한 구역과 겹칩니다.',
    NO_PARKING_ZONE: '주차 금지 구역에는 차량을 둘 수 없습니다.',
    OBSTACLE: '갑판 시설물 및 안전거리와 겹칩니다.',
    COLLISION: '다른 차량과 충돌합니다.',
    GAP: '차량 간 최소 간격 600mm가 필요합니다.',
    WALL_CLEARANCE: '외벽에서 600mm 이상 떨어뜨려 주세요.',
    HEIGHT_LIMIT: '해당 구역의 높이 제한을 초과합니다.',
    OUTSIDE_DECK: '차량 전체가 갑판 경계 안에 있어야 합니다.',
  }
  return messages[problem] ?? '해당 위치에는 차량을 배치할 수 없습니다.'
}

function handleStageClick(event) {
  if (dragState) return
  const start = pointerStart
  pointerStart = null
  if (!start || start.distanceTo(new Vector2(event.clientX, event.clientY)) > 5) return
  if (editing.value && pointerStartedOnVehicle) return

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
      const problem = validatePreviewPlacement(candidate, placements.value, { casing: props.casing, exclusions: props.exclusions, loadingZones: props.loadZones, dimensions: props.dimensions })
      if (!problem) {
        apply(placements.value.map(item => (item.id === candidate.id ? candidate : item)))
        moveModeActive.value = false
        setFeedback('')
      } else {
        setFeedback(placementProblemMessage(problem))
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
  applyCameraPreset(camera, controls, center, top)
  camera.zoom = 1.05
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
    showSternSideStairs: false,
    showRoof: showRoof.value,
    rampOpen: rampState.value === 'OPEN',
    zones: [],
  })
  scene.add(ferry)
}

function animateRamp(open) {
  if (!ferry?.userData?.ramp || rampBusy.value || vehicleAnimationActive.value) return false
  const ramp = ferry.userData.ramp
  const from = ramp.rotation.z
  const to = open ? ramp.userData.openRotationZ : ramp.userData.closedRotationZ
  if (Math.abs(from - to) < 0.001) {
    rampState.value = open ? 'OPEN' : 'CLOSED'
    return true
  }
  rampBusy.value = true
  rampState.value = open ? 'OPENING' : 'CLOSING'
  const startedAt = performance.now()
  const duration = 2400
  const animate = now => {
    const raw = Math.min(1, (now - startedAt) / duration)
    const eased = raw < 0.5 ? 4 * raw ** 3 : 1 - ((-2 * raw + 2) ** 3) / 2
    ramp.rotation.z = from + (to - from) * eased
    render()
    if (raw < 1) {
      rampAnimationFrame = requestAnimationFrame(animate)
      return
    }
    rampAnimationFrame = 0
    rampBusy.value = false
    rampState.value = open ? 'OPEN' : 'CLOSED'
    {
      emit('ramp-changed', { rampState: open ? 'OPEN' : 'CLOSED', rampFinalized: finalizedRamp.value })
    }

  }
  rampAnimationFrame = requestAnimationFrame(animate)
  return true
}

async function syncOperationalRamp() {
  while (!componentUnmounted && rampBusy.value) {
    await new Promise(resolve => window.setTimeout(resolve, 50))
  }
  if (componentUnmounted || props.operateRamp || departureClosing || vehicleAnimationActive.value || virtualRampPreview.value) return

  const open = props.operationalRampOpen
  if ((open && rampState.value !== 'OPEN') || (!open && rampState.value !== 'CLOSED')) animateRamp(open)
}

function prepareHistoricalAudit() {
  const ramp = ferry?.userData?.ramp
  const visualRamp = historicalVisualRamp(ramp, props.historicalUnload)
  if (!visualRamp) { setFeedback('기록 proof의 가상 램프 폭을 확인할 수 없습니다.'); return null }
  const audit = auditHistoricalUnload({ history: props.historicalUnload, dimensions: props.dimensions,
    decks: props.currentDecks, ramp: visualRamp })
  if (audit.error) { setFeedback(audit.error); return null }
  historicalRows.value = audit.rows.map(row => ({ ...row, state: row.reason ? 'BLOCKED' : 'READY' }))
  return visualRamp
}

async function playHistorical(onlyId = null) {
  if (historicalPlaying.value || vehicleAnimationActive.value || rampBusy.value) return
  const visualRamp = prepareHistoricalAudit()
  if (!visualRamp) return
  const ramp = ferry.userData.ramp, approach = ferry.getObjectByName('BOW_RAMP_APPROACH')
  const old = { rotation: ramp.rotation.z, width: ramp.scale.z, approachWidth: approach?.scale.z }
  const view = camera && controls ? { position: camera.position.clone(), target: controls.target.clone(),
    zoom: camera.zoom, frameHeight } : null
  historicalPlaying.value = true
  virtualRampPreview.value = true
  ramp.rotation.z = ramp.userData.openRotationZ
  const scale = visualRamp.userData.widthMm / ramp.userData.widthMm
  ramp.scale.z = old.width * scale
  if (approach) approach.scale.z = old.approachWidth * scale
  if (view) { fitView(false); camera.zoom = 0.9; resize() }
  render()
  try {
    const rows = onlyId == null ? historicalRows.value : historicalRows.value.filter(r => String(r.id) === String(onlyId))
    for (const row of rows) {
      if (componentUnmounted) break
      const before = new Set(row.beforeIds.map(String))
      historicalHidden.value = new Set(props.historicalUnload.vehicles.filter(v => !before.has(String(v.id))).map(v => String(v.id)))
      if (!row.route) continue
      const vehicle = placements.value.find(v => String(v.id) === String(row.id))
      if (!vehicle || Math.abs(row.start.xMm - vehicle.xMm) > 0.01 || Math.abs(row.start.zMm - vehicle.zMm) > 0.01) {
        row.state = 'BLOCKED'; row.reason = 'SCREEN_START_MISMATCH'; continue
      }
      row.state = 'PLAYING'
      const success = await animateVehicleAlongRoute(vehicle, row.route, 'UNLOADING', { preview: true })
      row.state = success ? 'PLAYED' : 'INTERRUPTED'
      if (success) historicalHidden.value = new Set([...historicalHidden.value, String(row.id)])
      else break
    }
    setFeedback('기록 기반 가상 재생 종료 · 백엔드 상태 변경 없음 · 실제 램프 미검증')
  } finally {
    ramp.rotation.z = old.rotation
    ramp.scale.z = old.width
    if (approach) approach.scale.z = old.approachWidth
    virtualRampPreview.value = false
    historicalPlaying.value = false
    if (view && !componentUnmounted) {
      camera.position.copy(view.position); controls.target.copy(view.target); camera.zoom = view.zoom
      frameHeight = view.frameHeight; controls.update(); resize()
    }
    render()
  }
}

function resetHistorical() {
  historicalHidden.value = new Set()
  historicalRows.value = []
  render()
}

const scenePointText = p => p ? `(${Math.round(p.xMm)}, ${Math.round(p.zMm)})` : '—'
const proofPointsText = points => (points ?? []).map(p => `(${p.xMm}, ${p.yMm})`).join(' → ') || '없음'

async function closeRampForDeparture() {
  departureClosing = true
  while (!componentUnmounted && rampBusy.value) await new Promise(resolve => window.setTimeout(resolve, 50))
  if (componentUnmounted) return
  if (vehicleAnimationActive.value) throw new Error('차량 이동이 끝난 뒤 출항해 주세요.')
  if (rampState.value !== 'CLOSED' && !animateRamp(false)) throw new Error('램프를 닫을 수 없습니다.')
  while (!componentUnmounted && rampBusy.value) await new Promise(resolve => window.setTimeout(resolve, 50))
}

function resumeOperationalRamp() {
  departureClosing = false
  void syncOperationalRamp()
}

async function toggleRamp() {
  if (rampBusy.value || rampCommandBusy.value || vehicleAnimationActive.value) return
  const open = rampState.value !== 'OPEN'
  if (props.sample) {
    animateRamp(open)
    return
  }
  if (!props.operateRamp || finalizedRamp.value) return
  rampCommandBusy.value = true
  try {
    const result = await props.operateRamp(open ? 'open' : 'close')
    finalizedRamp.value = result.rampFinalized === true
    animateRamp(open)
  } catch (error) {
    setFeedback(error.response?.data?.detail ?? error.message ?? '램프 상태를 변경하지 못했어요.')
  } finally {
    rampCommandBusy.value = false
  }
}

function syncRampFromServer() {
  if (rampBusy.value || vehicleAnimationActive.value) return
  finalizedRamp.value = props.rampFinalized
  rampState.value = props.rampState === 'OPEN' ? 'OPEN' : 'CLOSED'
}

watch(() => [props.rampState, props.rampFinalized], syncRampFromServer, { immediate: true })


function heapPush(heap, item) {
  let index = heap.length
  heap.push(item)
  while (index > 0) {
    const parent = Math.floor((index - 1) / 2)
    if (heap[parent].f <= item.f) break
    heap[index] = heap[parent]
    index = parent
  }
  heap[index] = item
}

function heapPop(heap) {
  if (!heap.length) return null
  const first = heap[0]
  const last = heap.pop()
  if (heap.length && last) {
    let index = 0
    while (true) {
      const left = index * 2 + 1
      const right = left + 1
      if (left >= heap.length) break
      const child = right < heap.length && heap[right].f < heap[left].f ? right : left
      if (heap[child].f >= last.f) break
      heap[index] = heap[child]
      index = child
    }
    heap[index] = last
  }
  return first
}

// Live operations may animate only the exact backend proof bound to the selected plan.
function buildVerifiedTransitRoute(vehicle, direction, savedBoarding = null, transitEvent = null) {
  if (direction === 'BOARDING' && !props.sample) {
    const source = savedBoarding ?? { plan: props.plan, proof: props.routeProof,
      context: props.boardingValidationContext, stopId: props.tripId }
    // A load changes the input snapshot. Revalidate the bound approved event
    // against current geometry, target dimensions and live occupancy below.
    const proof = bindConfirmedTransit(source.proof, transitEvent, source.plan, vehicle.id, source.stopId, 'BOARD')
    if (!proof) { transitFailure = 'CONFIRMED_TRANSIT_MISMATCH'; return null }
    const checked = revalidateBoardingProof({ ...source, proof, vehicle, vehicles: props.onboardVehicles })
    if (checked.report) boardingReport.value = { ...checked.report, proofReason: checked.ok ? null : checked.reason }

    if (!checked.ok) { transitFailure = checked.reason; return null }
    const waypoints = transitEvent ? confirmedTransitWaypoints(checked.event) : checked.event.waypoints
    if (!waypoints) { transitFailure = 'RAMP_APPROACH_INVALID'; return null }
    const rampCheck = checkDeckRampCrossing({ ...checked.event, waypoints }, props.dimensions)
    if (!rampCheck.ok) { transitFailure = rampCheck.reason; return null }
    const route = waypoints.map(p => ({ ...resolveScenePosition(props.dimensions,
      ...placementLayoutCoordinates(props.dimensions, p.xMm, p.yMm)), headingRad: p.headingRad }))
    const last = route.at(-1)
    if (Math.abs(last.xMm - vehicle.xMm) > 0.01 || Math.abs(last.zMm - vehicle.zMm) > 0.01) {
      transitFailure = 'SCREEN_TARGET_MISMATCH'
      return null
    }
    return route
  }
  if (direction === 'UNLOADING' && !props.sample) {
    const lookup = vehicle.unloadRoute
    const source = lookup?.source
    if (!source) {
      transitFailure = `하선 proof 없음 · ${lookup?.reason ?? 'UNLOAD_PROOF_LOOKUP_UNAVAILABLE'}`
      return null
    }
    const plan = { id: source.planId, revision: source.revision, status: source.status }
    const proof = bindConfirmedTransit(source.proof, transitEvent, plan, vehicle.id, lookup.stopId, 'UNLOAD')
    if (!proof) { transitFailure = 'CONFIRMED_TRANSIT_MISMATCH'; return null }
    const checked = revalidateBoardingProof({
      plan,
      proof, context: { saved: { decks: source.savedDecks },
        currentDecks: props.currentDecks, validation: source.validation },
      vehicle, vehicles: props.onboardVehicles, unload: true, stopId: lookup.stopId,
    })
    if (!checked.ok) { transitFailure = `하선 경로 검증 실패 · ${checked.reason}`; return null }
    const rampCheck = checkDeckRampCrossing(checked.event, props.dimensions)
    if (!rampCheck.ok) { transitFailure = rampCheck.reason; return null }
    if (transitEvent) {
      const waypoints = confirmedTransitWaypoints(checked.event)
      if (!waypoints || !checkDeckRampCrossing({ ...checked.event, waypoints }, props.dimensions).ok) {
        transitFailure = 'RAMP_APPROACH_INVALID'; return null
      }
      return waypoints.map(p => ({ ...resolveScenePosition(props.dimensions,
        ...placementLayoutCoordinates(props.dimensions, p.xMm, p.yMm)), headingRad: p.headingRad }))
    }
    const visual = virtualUnloadRoute({ event: checked.event, dimensions: props.dimensions,
      ramp: ferry?.userData?.ramp, vehicles: props.onboardVehicles,
      deckId: vehicle.onboardPosition?.deckId, vehicleId: vehicle.id })
    if (!visual.ok) { transitFailure = `가상 램프 연결 실패 · ${visual.reason}`; return null }
    const route = visual.route
    const start = route[0]
    if (Math.abs(start.xMm - vehicle.xMm) > 0.01 || Math.abs(start.zMm - vehicle.zMm) > 0.01) {
      transitFailure = '하선 출발 화면 좌표 불일치'
      return null
    }
    return route
  }
  const result = verifiedTransitRoute({
    proof: props.routeProof,
    plan: props.plan,
    vehicleId: vehicle.id,
    action: direction === 'BOARDING' ? 'BOARD' : 'UNLOAD',
    stopOrder: direction === 'BOARDING' ? vehicle.boardingStopOrder : props.unloadingStopOrder,
    dimensions: props.dimensions,
    virtualPlayback: direction === 'BOARDING' && !props.sample,
  })
  if (!result.ok) {
    transitFailure = result.reason === 'PHYSICAL_RAMP_GEOMETRY_UNVERIFIED'
      ? '물리 램프 제원이 확인되지 않았습니다.'
      : `현재 계획에 유효한 백엔드 승하선 경로 proof가 없습니다. (${result.reason})`
    return null
  }
  return result.route
}

// 운영 경로는 저장된 계획의 검증 결과만 확인한다. 차량 상태는 변경하지 않는다.
async function replayBoarding() {
  const id = String(replayVehicleId.value).trim() || String(current.value?.id)
  const vehicle = placements.value.find(v => String(v.id) === id)
  if (!vehicle || rampState.value !== 'OPEN' || vehicleAnimationActive.value) {
    setFeedback('배치 차량과 개방된 램프를 확인해 주세요.')
    return
  }
  transitFailure = ''
  const route = buildVerifiedTransitRoute(vehicle, 'BOARDING')
  if (!route) { setFeedback('재생 검증 실패 · ' + transitFailure); return }
  const success = await animateVehicleAlongRoute(vehicle, route, 'BOARDING', { preview: true })
  setFeedback(success ? '가상 승선 경로 재생 완료 · 운항 데이터 변경 없음' : '가상 승선 재생 중단')
}

// 승인된 하선 proof를 현재 점유 상태로 재검증하며 운항 상태는 변경하지 않는다.
async function replayUnloading() {
  const id = String(replayVehicleId.value).trim() || String(current.value?.id)
  const vehicle = placements.value.find(v => String(v.id) === id && v.status === 'LOADED')
  if (!vehicle || vehicleAnimationActive.value || rampBusy.value || !ferry?.userData?.ramp) {
    setFeedback('하선 대상 선적 차량과 가상 램프를 확인해 주세요.')
    return
  }
  transitFailure = ''
  const route = buildVerifiedTransitRoute(vehicle, 'UNLOADING')
  if (!route) { setFeedback('하선 재생 검증 실패 · ' + transitFailure); return }
  const ramp = ferry.userData.ramp
  const originalRotation = ramp.rotation.z
  const restoreRamp = showVirtualGateRamp(vehicle.unloadRoute?.source?.event)
  const view = camera && controls ? { position: camera.position.clone(), target: controls.target.clone(),
    zoom: camera.zoom, frameHeight } : null
  virtualRampPreview.value = true
  ramp.rotation.z = ramp.userData.openRotationZ
  if (view) {
    fitView(false)
    camera.zoom = 0.9
    resize()
  }
  render()
  try {
    const success = await animateVehicleAlongRoute(vehicle, route, 'UNLOADING', { preview: true })
    setFeedback(success ? '가상 하선 경로 재생 완료 · 실제 램프 미검증 · 운항 데이터 변경 없음' : '가상 하선 재생 중단')
  } finally {
    ramp.rotation.z = originalRotation
    restoreRamp()
    virtualRampPreview.value = false
    if (view && !componentUnmounted) {
      camera.position.copy(view.position)
      controls.target.copy(view.target)
      camera.zoom = view.zoom
      frameHeight = view.frameHeight
      controls.update()
      resize()
    }
    render()
  }
}

function checkSelectedTransit(direction) {
  if (!current.value) return
  transitFailure = ''
  const route = buildVerifiedTransitRoute(current.value, direction)
  setFeedback(route?.length
    ? `가상 ${direction === 'UNLOADING' ? '하선' : '승선'} 경로 확인 · 실제 램프 미검증`
    : transitFailure || '현재 배치안에서 경로를 확인할 수 없습니다.')
}

function paintAnimatedVehicle(id, item) {
  const override = animationOverrides.get(id)
  if (!override) return
  const mesh = meshes.get(id)
  if (mesh) {
    mesh.userData.boardingOpacity = null
    const ramp = override.rampSurface ? ferry?.userData?.ramp?.userData : null
    const onRamp = ramp && override.xMm > ramp.hingeX * 1000
    const rise = onRamp ? (override.xMm / 1000 - ramp.hingeX) * Math.tan(ramp.openRotationZ)
      + 0.08 / Math.cos(ramp.openRotationZ) : 0
    mesh.position.set(override.xMm / 1000, FERRY_CONFIG.deckSurfaceY + 0.034 + rise, override.zMm / 1000)
    if (Number.isFinite(override.rotationY)) mesh.rotation.y = override.rotationY
    mesh.rotation.z = onRamp ? ramp.openRotationZ : 0
    mesh.visible = showVehicles.value
    updateBoardingOpacity(mesh, item)
  }
  const outline = sequenceHighlightGroup?.children.find(child => child.userData.vehicleId === id)
  if (outline) {
    outline.position.x = override.xMm / 1000
    outline.position.z = override.zMm / 1000
  }
  render()
}

function animateVehicleAlongRoute(vehicle, route, flow, { preview = false, confirmed = false } = {}) {
  if (!route?.length || vehicleAnimationActive.value
    || (rampState.value !== 'OPEN' && !(preview && flow === 'UNLOADING' && virtualRampPreview.value)))
    return Promise.resolve(false)
  const distances = [0]
  for (let index = 1; index < route.length; index += 1) {
    distances.push(distances[index - 1] + Math.hypot(
      route[index].xMm - route[index - 1].xMm,
      route[index].zMm - route[index - 1].zMm,
    ))
  }
  const totalLength = distances.at(-1) ?? 0
  if (totalLength <= 0) return Promise.resolve(false)
  vehicleAnimationActive.value = true
  const movingPad = vehicleDeckPads.get(vehicle.id)
  if (movingPad) movingPad.visible = false
  const startedAt = performance.now()
  const normalDuration = Math.max(2400, Math.min(9000, totalLength / 1000 * 350))
  const duration = preview && props.historicalUnload ? normalDuration / 4 : normalDuration
  const item = placements.value.find(candidate => candidate.id === vehicle.id) ?? vehicle
  const animate = () => new Promise(resolve => {
    activeVehicleResolve = resolve
    const finish = () => {
      if (vehicleAnimationFrame) cancelAnimationFrame(vehicleAnimationFrame)
      vehicleAnimationFrame = 0
      if (flow === 'BOARDING' && !preview) {
        if (props.sample) demoBoardedIds.value = new Set([...demoBoardedIds.value, vehicle.id])
        else completedBoardings.add(String(vehicle.id))
      }
      animationOverrides.delete(vehicle.id)
      vehicleAnimationActive.value = false
      updateVehicles()
      if (flow === 'BOARDING') showCompletedVehicle(vehicle.id, 0x22c55e)
      activeVehicleResolve = null
      finishActiveVehicle = null
      resolve(true)
    }
    finishActiveVehicle = finish
    const frame = timestamp => {
      if (componentUnmounted) {
        vehicleAnimationFrame = 0
        vehicleAnimationActive.value = false
        activeVehicleResolve = null
        resolve(false)
        return
      }
      const progress = Math.min(1, (timestamp - startedAt) / duration)

      const eased = progress < 0.5 ? 4 * progress ** 3 : 1 - ((-2 * progress + 2) ** 3) / 2
      const traveled = totalLength * eased
      let segment = distances.findIndex((distance, index) => index < distances.length - 1 && distances[index + 1] >= traveled)
      if (segment < 0) segment = route.length - 2
      const span = Math.max(1, distances[segment + 1] - distances[segment])
      const local = Math.max(0, Math.min(1, (traveled - distances[segment]) / span))
      const a = route[segment]
      const b = route[segment + 1]
      const pose = confirmed ? confirmedTransitPose(a, b, local) : null
      animationOverrides.set(vehicle.id, {
        xMm: pose?.xMm ?? a.xMm + (b.xMm - a.xMm) * local,
        zMm: pose?.zMm ?? a.zMm + (b.zMm - a.zMm) * local,
        rotationY: confirmed ? (pose?.rotationY ?? confirmedTransitYaw(a, b, flow)) : undefined,
        opacity: flow === 'BOARDING' ? 0.75 : 1,
        rampSurface: !props.sample,
      })
      paintAnimatedVehicle(vehicle.id, item)
      if (progress < 1) {
        vehicleAnimationFrame = requestAnimationFrame(frame)
        return
      }
      finish()
    }
    vehicleAnimationFrame = requestAnimationFrame(frame)
  })
  return animate()
}

function toggleAnimationSkip() {
  skipVehicleAnimation.value = !skipVehicleAnimation.value
  if (skipVehicleAnimation.value) finishActiveVehicle?.()
}

function demoSnapshot() {
  return {
    flow: demoFlow.value,
    boarded: [...demoBoardedIds.value],
    unloaded: [...demoUnloadedIds.value],
  }
}

async function runDemoStep(flow) {
  if (!demoMode.value || demoPreparing.value || vehicleAnimationActive.value) {
    setFeedback('먼저 시연 모드를 켜 주세요.')
    return false
  }
  demoPreparing.value = true
  try {
    if (!props.sample && rampState.value !== 'OPEN') {
      setFeedback('운항 제어에서 램프를 개방한 뒤 처리해 주세요.')
      return false
    }
    if (props.sample && rampState.value === 'CLOSED' && !animateRamp(true)) {
      return false
    }
    while (!componentUnmounted && rampBusy.value) {
      await new Promise(resolve => window.setTimeout(resolve, 50))
    }
    if (componentUnmounted || rampState.value !== 'OPEN') return false
  } finally {
    demoPreparing.value = false
  }
  const before = demoSnapshot()
  demoFlow.value = flow
  if (props.sample && flow === 'UNLOADING' && !demoBoardedIds.value.size && !demoUnloadedIds.value.size && !demoHistory.value.length) {

    demoBoardedIds.value = new Set(placements.value.map(item => item.id))
  }
  const vehicle = flow === 'BOARDING' ? nextBoardingVehicle() : nextUnloadingVehicle()
  if (!vehicle) {
    setFeedback(props.sample ? '시연할 차량이 없습니다. 시연 초기화 후 다시 시작해 주세요.'
      : '현재 기항지에 처리할 차량이 없습니다.')
    return false
  }
  if (orderValue(vehicle, flow === 'BOARDING' ? 'loadingOrder' : 'unloadingOrder') == null) {
    setFeedback('DB 배치안에 차량 순서가 없어 순서대로 시연할 수 없습니다.')
    return false
  }
  const skipPlayback = props.skipAnimations
  const route = skipPlayback ? null : buildVerifiedTransitRoute(vehicle, flow)
  if (!skipPlayback && !route) {
    setFeedback(transitFailure || '이동 경로를 확인할 수 없어 진행을 중단했어요.')
    return false
  }
  if (props.sample) demoHistory.value.push(before)
  setFeedback(flow === 'BOARDING' ? `${vehicle.plate ?? '차량'} 승선 시연 중` : `${vehicle.plate ?? '차량'} 하선 시연 중`, 0)
  if (props.sample && demoVoice.value) {
    const plate = String(vehicle.plate ?? '차량').split('').join(' ')
    demoTts.enqueue(`${flow === 'BOARDING' ? '승선' : '하선'} 순서 ${orderValue(vehicle, flow === 'BOARDING' ? 'loadingOrder' : 'unloadingOrder')}번, 차량번호 ${plate}입니다.`)
  }
  const playback = () => skipPlayback ? Promise.resolve(true) : animateVehicleAlongRoute(vehicle, route, flow)
  const success = props.sample ? await playback()
    : await props.processDemoVehicle?.(vehicle.id, flow, playback)
  if (!success) return false
  if (flow === 'BOARDING') demoBoardedIds.value = new Set([...demoBoardedIds.value, vehicle.id])
  updateVehicles()
  setFeedback(`${vehicle.plate ?? '차량'} ${flow === 'BOARDING' ? '승선' : '하선'} ${props.sample ? '시연 완료' : '처리 완료 · DB 반영'}`)
  return true
}

async function playAuto(flow) {
  autoPlaying.value = flow
  while (autoPlaying.value === flow && demoMode.value) {
    const success = await runDemoStep(flow)
    if (!success) break
    await new Promise(resolve => { autoPlayTimer = window.setTimeout(resolve, 300) })
    autoPlayTimer = 0
  }
  if (autoPlaying.value === flow) autoPlaying.value = ''
}

function toggleAutoPlay(flow) {
  if (autoPlaying.value) {
    autoPlaying.value = ''
    return
  }
  void playAuto(flow)
}

async function toggleFullDemo() {
  if (autoPlaying.value) {
    autoPlaying.value = ''
    return
  }
  autoPlaying.value = 'FULL'
  for (const flow of ['BOARDING', 'UNLOADING']) {
    while (autoPlaying.value === 'FULL' && demoMode.value && !componentUnmounted) {
      const next = flow === 'BOARDING' ? nextBoardingVehicle() : nextUnloadingVehicle()
      if (!next) break
      if (!await runDemoStep(flow)) {
        autoPlaying.value = ''
        return
      }
      await new Promise(resolve => { autoPlayTimer = window.setTimeout(resolve, 300) })
      autoPlayTimer = 0
    }
  }
  if (autoPlaying.value === 'FULL') autoPlaying.value = ''
}

function undoDemoStep() {
  if (!demoHistory.value.length || vehicleAnimationActive.value) return
  const previous = demoHistory.value.pop()
  demoFlow.value = previous.flow
  demoBoardedIds.value = new Set(previous.boarded)
  demoUnloadedIds.value = new Set(previous.unloaded)
  animationOverrides.clear()
  completedVehicle.value = null
  setFeedback('시연 마지막 단계를 취소했어요. 실제 운영 데이터는 변경되지 않았어요.')
  updateVehicles()
}

function resetDemo() {
  if (!props.sample || vehicleAnimationActive.value) return

  autoPlaying.value = ''
  demoFlow.value = 'BOARDING'
  demoBoardedIds.value = new Set()
  demoUnloadedIds.value = new Set()
  demoHistory.value = []
  animationOverrides.clear()
  setFeedback('시연 상태를 초기화했어요. 실제 운영 데이터는 변경되지 않았어요.')
  updateVehicles()
}

function initialDemoBoardedIds() {
  if (props.sample) return new Set()
  return new Set(placements.value.filter(item => item.status === 'LOADED').map(item => item.id))
}


function setDemoMode(enabled) {
  if (vehicleAnimationActive.value || rampBusy.value) return
  demoMode.value = enabled
  demoFlow.value = enabled ? 'BOARDING' : ''
  demoBoardedIds.value = initialDemoBoardedIds()

  if (enabled) {
    editing.value = false
    moveModeActive.value = false
  }
  demoUnloadedIds.value = new Set()
  demoHistory.value = []
  autoPlaying.value = ''
  setFeedback('')
  updateVehicles()
  if (!enabled && !props.sample) void syncOperationalRamp()
}

async function playConfirmedBoarding(vehicleId, transitEvent = null) {
  const id = String(vehicleId)
  const vehicle = heldBoardings.get(id) ?? placements.value.find(item => String(item.id) === id)
  if (!vehicle) return false
  if (attemptedBoardingIds.has(id)) return false
  if (rampState.value !== 'OPEN') {
    attemptedBoardingIds.add(id)
    heldBoardings.delete(id)
    heldBoardingProofs.delete(id)
    setFeedback('백엔드 승선 상태는 반영됐지만 램프가 열려 있지 않아 애니메이션을 생략했어요.')
    updateVehicles()
    return false
  }
  const route = buildVerifiedTransitRoute(vehicle, 'BOARDING', heldBoardingProofs.get(id), transitEvent)
  heldBoardingProofs.delete(id)
  if (!route) {
    attemptedBoardingIds.add(id)
    heldBoardings.delete(id)
    setFeedback(`백엔드 승선 상태는 반영됐지만 안전한 이동 경로가 없어 애니메이션을 생략했어요.${transitFailure ? ` (${transitFailure})` : ''}`)
    updateVehicles()
    return false
  }
  attemptedBoardingIds.add(id)
  return animateVehicleAlongRoute(vehicle, route, 'BOARDING', { confirmed: Boolean(transitEvent) }).finally(() => {
    heldBoardings.delete(id)
    updateVehicles()
  })
}

function holdForBoarding(vehicleId) {
  const id = String(vehicleId)
  const vehicle = placements.value.find(item => String(item.id) === id)
  if (!vehicle || vehicle.status !== 'CHECKED_IN' || heldBoardings.has(id)
    || vehicleAnimationActive.value || !resolvePlacementPosition(vehicle)) return false
  heldBoardings.set(id, { ...vehicle })
  // Bind playback to the approved scene before the operation changes vehicle status.
  heldBoardingProofs.set(id, JSON.parse(JSON.stringify({ plan: props.plan, proof: props.routeProof,
    context: props.boardingValidationContext, stopId: props.tripId })))
  return true
}

function cancelHeldBoarding(vehicleId) {
  heldBoardings.delete(String(vehicleId))
  heldBoardingProofs.delete(String(vehicleId))
}

function holdForUnloading(vehicleId) {
  const id = String(vehicleId)
  const vehicle = placements.value.find(item => item.id === id)
  if (!vehicle || vehicle.status !== 'LOADED' || heldUnloads.has(id) || vehicleAnimationActive.value || !resolvePlacementPosition(vehicle)) return false
  heldUnloads.set(id, { ...vehicle })
  return true
}

function cancelHeldUnloading(vehicleId) {
  heldUnloads.delete(String(vehicleId))
}

// The visual ramp follows the proof gate only during virtual playback.
function showVirtualGateRamp(event) {
  const ramp = ferry?.userData?.ramp
  const visual = resolveVirtualGateRamp(event, props.dimensions, ramp)
  if (!visual) return () => {}
  const approach = ferry.getObjectByName('BOW_RAMP_APPROACH')
  const old = { scale: ramp.scale.z, z: ramp.position.z,
    approachScale: approach?.scale.z, approachZ: approach?.position.z }
  const scale = visual.userData.widthMm / ramp.userData.widthMm
  ramp.scale.z = old.scale * scale
  ramp.position.z = (visual.userData.centerZMm ?? 0) / 1000
  if (approach) {
    approach.scale.z = old.approachScale * scale
    approach.position.z = (visual.userData.centerZMm ?? 0) / 1000
  }
  render()
  return () => {
    ramp.scale.z = old.scale
    ramp.position.z = old.z
    if (approach) {
      approach.scale.z = old.approachScale
      approach.position.z = old.approachZ
    }
    render()
  }
}

async function playConfirmedUnloading(vehicleId, transitEvent = null) {
  const id = String(vehicleId)
  const vehicle = heldUnloads.get(id)
  if (!vehicle || componentUnmounted) { heldUnloads.delete(id); return false }
  if (!placements.value.some(item => item.id === id)) placements.value = [...placements.value, vehicle]
  try {
    if (rampState.value !== 'OPEN') {
      setFeedback('백엔드 하선 완료를 반영했어요. 램프가 닫혀 있어 애니메이션은 생략했어요.')
      return false
    }
  const route = buildVerifiedTransitRoute(vehicle, 'UNLOADING', null, transitEvent)
    if (!route) {
      setFeedback(`백엔드 하선 완료를 반영했어요. 애니메이션은 생략했어요. ${transitFailure}`)
      return false
    }
    const restoreRamp = showVirtualGateRamp(vehicle.unloadRoute?.source?.event)
    try { return await animateVehicleAlongRoute(vehicle, route, 'UNLOADING', { confirmed: Boolean(transitEvent) }) }
    finally { restoreRamp() }
  } finally {
    heldUnloads.delete(id)
    // Do not synthesize an unload completion here. The post-operation scene refresh is
    // authoritative; on playback failure keep the current mesh until that refresh arrives.
    attemptedBoardingIds.delete(id)
  }
}

function syncVehicleList(list) {
  const activeIds = new Set(list.map(v => String(v.id)))
  for (const id of completedBoardings) {
    const vehicle = list.find(v => String(v.id) === id)
    if (!vehicle || ['LOADED', 'UNLOADED', 'CANCELLED', 'NO_SHOW'].includes(vehicle.status)) completedBoardings.delete(id)
  }
  for (const id of [...attemptedBoardingIds]) {
    if (!activeIds.has(id)) attemptedBoardingIds.delete(id)
  }

  const nextPlacements = list.flatMap(vehicle => {
    const position = vehicle.placement
    if (!position || !hasDimensions(vehicle) || !resolvePlacementPosition(position)) return []
    const existing = placements.value.find(item => item.id === vehicle.id)
    return [{ ...existing, ...vehicle, ...position, rotationDeg: 0, id: vehicle.id }]
  })
  for (const [id, item] of heldUnloads) {
    const index = nextPlacements.findIndex(row => row.id === id)
    if (index >= 0) nextPlacements[index] = item
    else nextPlacements.push(item)
  }

  placements.value = nextPlacements
}

function initialPlacements() {
  return normalizedVehicles.value.flatMap(vehicle => {
    const position = vehicle.placement
    return position && hasDimensions(vehicle) && resolvePlacementPosition(position)
      ? [{ ...vehicle, ...position, rotationDeg: 0, id: vehicle.id }]
      : []
  })
}

function placementSignature(items) {
  return JSON.stringify(items.map(item => [item.id, item.xMm, item.zMm, item.rotationDeg ?? 0, Boolean(item.locked)])
    .sort((a, b) => String(a[0]).localeCompare(String(b[0]))))
}
const placementDirty = computed(() =>
  placementSignature(placements.value) !== placementSignature(initialPlacements()))
const unsupportedRotation = computed(() => placements.value.some(item => (item.rotationDeg ?? 0) !== 0))

function rotateSelectedVehicle() {
  if (!editing.value || !current.value || current.value.locked || current.value.status === 'LOADED') return
  const candidate = { ...current.value, rotationDeg: ((current.value.rotationDeg ?? 0) + 90) % 360 }
  const problem = validatePreviewPlacement(candidate, placements.value, {
    casing: props.casing, exclusions: props.exclusions, loadingZones: props.loadZones, dimensions: props.dimensions,
  })
  if (problem) { setFeedback(placementProblemMessage(problem)); return }
  apply(placements.value.map(item => item.id === candidate.id ? candidate : item))
  setFeedback(candidate.rotationDeg ? '회전 미리보기입니다. 현재 저장 검증은 0도만 지원합니다.' : '차량을 0도로 되돌렸습니다.')
}

function resetSelectedRotation() {
  if (!editing.value || !current.value || current.value.locked || !current.value.rotationDeg) return
  const candidate = { ...current.value, rotationDeg: 0 }
  const problem = validatePreviewPlacement(candidate, placements.value, {
    casing: props.casing, exclusions: props.exclusions, loadingZones: props.loadZones, dimensions: props.dimensions,
  })
  if (problem) { setFeedback(placementProblemMessage(problem)); return }
  apply(placements.value.map(item => item.id === candidate.id ? candidate : item))
  setFeedback('차량을 0도로 되돌렸습니다.')
}

const unsavedDialog = ref(null)
let exitAfterSave = false
function requestViewMode() {
  if (placementDirty.value) {
    unsavedDialog.value?.showModal()
    return
  }
  editing.value = false
  moveModeActive.value = false
  setFeedback('')
  invalidPlacementId.value = null
}
function saveBeforeLeaving() {
  exitAfterSave = true
  unsavedDialog.value?.close()
  emit('save-placement', placements.value.map(item => ({ ...item })))
}
watch(placementDirty, dirty => {
  emit('dirty-change', dirty)
  if (!dirty && exitAfterSave) {
    exitAfterSave = false
    requestViewMode()
  }
})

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
  if (!current.value || current.value.locked || vehicleAnimationActive.value) return
  editing.value = true
  moveModeActive.value = !moveModeActive.value
  setFeedback(moveModeActive.value ? '차량을 마우스로 끌어 이동하세요.' : '', 0)
}

function toggleLockSelectedVehicle() {
  if (!current.value) return
  if (!editing.value) editing.value = true
  if (current.value.status === 'LOADED') {
    setFeedback('이미 승선한 차량은 위치를 바꿀 수 없습니다.')
    return
  }
  const candidate = { ...current.value, locked: !current.value.locked }
  setFeedback('')
  apply(placements.value.map(item => (item.id === candidate.id ? candidate : item)))
}

function restorePlacements() {
  placements.value = initialPlacements()
  undoStack.value = []
  redoStack.value = []
  invalidPlacementId.value = null
  setFeedback('조회된 배치 위치로 되돌렸어요.')
}

onMounted(() => {
  try {
    renderer = new WebGLRenderer({ antialias: true, alpha: false })
  } catch {
    unavailable.value = true
    return
  }

  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 1.5))
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = PCFShadowMap
  renderer.domElement.addEventListener('pointerdown', rememberPointer)
  renderer.domElement.addEventListener('pointermove', moveDraggedVehicle)
  renderer.domElement.addEventListener('pointerup', handleStageClick)
  renderer.domElement.addEventListener('pointerup', finishVehicleDrag)
  renderer.domElement.addEventListener('pointercancel', finishVehicleDrag)
  host.value.append(renderer.domElement)

  scene = new Scene()
  scene.background = new Color(0xf4f7fb)

  scene.add(new HemisphereLight(0xffffff, 0x94a3b8, 2.2))
  const light = new DirectionalLight(0xffffff, 1.8)
  light.position.set(-18, 42, 28)
  light.castShadow = true
  light.shadow.mapSize.set(1024, 1024)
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

  deckPlane = new Mesh(new PlaneGeometry((props.dimensions?.deckLengthMm ?? FERRY_CONFIG.deckLengthMm) / 1000, (props.dimensions?.deckWidthMm ?? FERRY_CONFIG.deckWidthMm) / 1000), new MeshStandardMaterial({ visible: false }))
  deckPlane.rotation.x = -Math.PI / 2
  deckPlane.position.y = 0.02
  scene.add(deckPlane)

  buildFerry()
  void syncOperationalRamp()
  fitView(false)
  sequenceHighlightGroup = new Group()
  sequenceHighlightGroup.name = 'BOARDING_UNLOADING_SEQUENCE_HIGHLIGHTS'
  scene.add(sequenceHighlightGroup)
  updateSceneTheme()
  updateVehicles()

  observer = new ResizeObserver(resize)
  observer.observe(host.value)
  resize()
})

watch(normalizedVehicles, list => {
  syncVehicleList(list)
  if (demoMode.value && !props.sample) {
    demoBoardedIds.value = new Set([...demoBoardedIds.value,
      ...list.filter(item => item.status === 'LOADED' && !demoUnloadedIds.value.has(item.id)).map(item => item.id)])
  }


  if (!props.selectedId && !internalSelectedId.value && list.length) {
    const defaultTarget = list.find(v => (v.actualWeightKg ?? 0) >= 10000) ?? list[0]
    internalSelectedId.value = defaultTarget.id
  }
}, { immediate: true })

watch([placements, showVehicles, demoBoardedIds, demoMode, historicalHidden], updateVehicles)
watch(() => props.historicalUnload, resetHistorical)
watch(showWeightSurfaces, () => {
  syncVehicleDeckPads()
  render()
})
watch(() => props.operationalRampOpen, open => {
  if (!open) departureClosing = false
  void syncOperationalRamp()
}, { immediate: true })
watch(vehicleAnimationActive, active => {
  syncSequenceHighlights()
  highlight()
  if (!active) void syncOperationalRamp()
})
watch(() => props.unloadingStopOrder, () => syncSequenceHighlights())

watch(showRoof, visible => {
  setCoveredDeckVisible(ferry, visible)
  render()
})

watch(() => sceneGeometryKey(props.dimensions, props.casing), () => {
  if (!scene) return
  if (rampAnimationFrame) {
    cancelAnimationFrame(rampAnimationFrame)
    rampAnimationFrame = 0
    rampBusy.value = false
    rampState.value = props.sample ? (rampState.value === 'OPENING' ? 'OPEN' : 'CLOSED')
      : (props.operateRamp ? props.rampState : props.operationalRampOpen && !departureClosing ? 'OPEN' : 'CLOSED')

  }
  buildFerry()
  deckPlane.geometry.dispose()
  deckPlane.geometry = new PlaneGeometry(
    (props.dimensions?.deckLengthMm ?? FERRY_CONFIG.deckLengthMm) / 1000,
    (props.dimensions?.deckWidthMm ?? FERRY_CONFIG.deckWidthMm) / 1000,
  )
  updateVehicles()
})

watch(() => rampState.value === 'OPEN', open => {
  if (!ferry?.userData?.ramp || rampBusy.value) return
  ferry.userData.ramp.rotation.z = open
    ? ferry.userData.ramp.userData.openRotationZ
    : ferry.userData.ramp.userData.closedRotationZ
  render()
})

watch(() => ui.isDark, updateSceneTheme)
watch([current, activeSelectedId], () => {
  highlight()
}, { immediate: true })

onBeforeUnmount(() => {
  if (feedbackTimer) window.clearTimeout(feedbackTimer)

  componentUnmounted = true
  if (rampAnimationFrame) cancelAnimationFrame(rampAnimationFrame)
  if (vehicleAnimationFrame) cancelAnimationFrame(vehicleAnimationFrame)
  activeVehicleResolve?.(false)
  activeVehicleResolve = null
  finishActiveVehicle = null
  if (pulseAnimationFrame) cancelAnimationFrame(pulseAnimationFrame)
  if (pendingRenderFrame) cancelAnimationFrame(pendingRenderFrame)
  if (completedTimer) window.clearTimeout(completedTimer)
  observer?.disconnect()
  renderer?.domElement.removeEventListener('pointerdown', rememberPointer)
  renderer?.domElement.removeEventListener('pointermove', moveDraggedVehicle)
  renderer?.domElement.removeEventListener('pointerup', handleStageClick)
  renderer?.domElement.removeEventListener('pointerup', finishVehicleDrag)
  renderer?.domElement.removeEventListener('pointercancel', finishVehicleDrag)
  controls?.dispose()
  for (const vehicle of meshes.values()) disposeVehicle(vehicle)
  for (const pad of vehicleDeckPads.values()) disposeVehicleWeightSurface(pad)
  disposeFerry(ferry)
  for (const child of [...(scene?.children ?? [])]) disposeObject(child)
  meshes.clear()
  vehicleDeckPads.clear()
  renderer?.dispose()
  renderer?.domElement.remove()
})

defineExpose({ isAnimationSkipped: () => skipVehicleAnimation.value, playConfirmedBoarding, holdForBoarding, cancelHeldBoarding,
  playConfirmedUnloading, holdForUnloading, cancelHeldUnloading,
  closeRampForDeparture, resumeOperationalRamp })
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
            @click="requestViewMode"

          >
            <VIcon icon="mdi-eye-outline" size="18" />
            <span>보기 모드</span>
          </button>
          <button
            v-if="!readOnly"
            type="button"
            role="tab"
            :disabled="Boolean(editRestriction)"
            :title="editRestriction || '원본을 보존하고 검증된 새 초안을 저장합니다.'"

            :aria-selected="editing"
            :class="['rw-mode-btn', { 'is-active': editing }]"
            @click="editing = true; moveModeActive = true; setFeedback('차량을 마우스로 끌어 이동하세요.', 0)"
          >
            <VIcon icon="mdi-cursor-move" size="18" />
            <span>배치 수정 모드</span>
          </button>
        </div>

        <span class="rw-toolbar-divider" aria-hidden="true" />

        <label v-if="!readOnly" class="rw-toggle-label">
          <span>애니메이션 생략</span>
          <button type="button" role="switch" aria-label="애니메이션 생략"
            :aria-checked="skipVehicleAnimation"
            :class="['rw-switch', { 'is-on': skipVehicleAnimation }]"
            @click="toggleAnimationSkip">
            <span class="rw-switch-thumb" />
          </button>
        </label>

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
        <label class="rw-toggle-label">
          <span>중량 바닥 표시</span>
          <button type="button" role="switch" aria-label="중량 바닥 표시" :aria-checked="showWeightSurfaces"
            :class="['rw-switch', { 'is-on': showWeightSurfaces }]" @click="showWeightSurfaces = !showWeightSurfaces">
            <span class="rw-switch-thumb" />
          </button>
        </label>
        <label class="rw-toggle-label" v-if="dimensions?.layout?.height_zones?.length">
          <span>높이 제한 천장</span>
          <button
            type="button"
            role="switch"
            :aria-checked="showRoof"
            :class="['rw-switch', { 'is-on': showRoof }]"
            @click="showRoof = !showRoof"
          >
            <span class="rw-switch-thumb" />
          </button>
        </label>
      </div>

      <div v-if="!readOnly" class="rw-toolbar-right">
        <button type="button" class="rw-history-btn" :disabled="!undoStack.length" @click="undo">
          <VIcon icon="mdi-undo" size="17" />
          <span>실행 취소</span>
        </button>
        <button type="button" class="rw-history-btn" :disabled="!redoStack.length" @click="redo">
          <VIcon icon="mdi-redo" size="17" />
          <span>다시 실행</span>
        </button>
        <button v-if="dimensions" type="button" class="rw-history-btn" @click="restorePlacements">
          <VIcon icon="mdi-backup-restore" size="17" /><span>조회 배치 복구</span>
        </button>
        <button v-if="dimensions" type="button" class="rw-history-btn rw-save-btn" :disabled="Boolean(editRestriction) || !editing || !placements.length || !placementDirty || unsupportedRotation" @click="emit('save-placement', placements.map(item => ({ ...item })))">
          <VIcon icon="mdi-content-save-outline" size="17" /><span>{{ busy ? '처리 중' : '배치 저장' }}</span>
        </button>
        <button v-if="dimensions" type="button" class="rw-history-btn" :disabled="busy || placementDirty || !plan?.id || plan.status !== 'DRAFT'" @click="emit('validate-placement')">
          <VIcon icon="mdi-shield-check-outline" size="17" /><span>배치 검증</span>
        </button>

        <button v-if="dimensions" type="button" class="rw-history-btn rw-save-btn" :disabled="busy || placementDirty || !plan?.id || plan?.status !== 'DRAFT'" @click="emit('approve-placement')">
          <VIcon icon="mdi-check" size="17" /><span>배치 확정</span>
        </button>
      </div>
      <p v-if="placementFeedback" :role="placementFeedback.error ? 'alert' : 'status'"
        class="rw-operation-hint">{{ placementFeedback.message }}</p>
      <p v-if="!readOnly && editRestriction" class="rw-operation-hint" role="status">{{ editRestriction }}</p>
      <p v-else-if="editing && plan?.status === 'APPROVED'" class="rw-operation-hint" role="status">승인 계획은 유지됩니다. 저장하면 검증된 새 초안이 생성됩니다.</p>
      <p v-if="editing && unsupportedRotation" class="rw-operation-hint" role="status">회전은 미리보기입니다. 현재 서버는 0도만 저장할 수 있습니다. 0도로 복원해 주세요.</p>
      <span v-if="placementDirty" class="rw-operation-hint" role="status">변경된 배치를 먼저 저장해 주세요.</span>
      <span v-else-if="dimensions && plan?.id && plan.status === 'DRAFT' && !canApprove && !busy" class="rw-operation-hint" role="status">배치 확정을 누르면 안전 검증 후 승인합니다.</span>
    </div>

    <section v-if="!readOnly" class="rw-operations-panel" aria-label="램프 및 승하선 관제">
      <div class="rw-ramp-actions">
        <div class="rw-ramp-state" :class="'is-' + rampState.toLowerCase()">
          <span class="rw-state-dot" />
          <strong>램프 · {{ rampStatusLabel }}</strong>
        </div>
        <button
          v-if="sample"
          type="button"
          class="rw-history-btn rw-ramp-btn"
          :disabled="rampBusy || rampCommandBusy || vehicleAnimationActive || (!demoMode && !sample && (finalizedRamp || placementDirty || (rampState === 'CLOSED' && plan?.status !== 'APPROVED')))"

          @click="toggleRamp"
        >
          <VIcon :icon="rampState === 'OPEN' ? 'mdi-arrow-collapse-up' : 'mdi-arrow-expand-down'" size="18" />
          <span>{{ !sample && !demoMode ? '운항 상태 연동' : rampState === 'OPEN' ? '램프 폐쇄' : rampState === 'CLOSED' ? '램프 개방' : '램프 이동 중' }}</span>
        </button>
        <span v-if="finalizedRamp && !demoMode && !sample" class="rw-operation-hint">기항지 배치 종료</span>

        <span v-if="vehicleAnimationActive" class="rw-operation-hint">차량 이동 중에는 램프를 조작할 수 없어요.</span>
      </div>

      <div v-if="allowDemo" class="rw-demo-controls">
        <button v-if="!demoMode" type="button" class="rw-history-btn rw-ramp-btn" :disabled="vehicleAnimationActive || rampBusy || !placements.length" @click="setDemoMode(true)">
          승하선 시연 시작
        </button>
        <span v-if="demoMode" class="rw-demo-safety">{{ sample ? '샘플 시연 모드' : '운항 연동 · 승하선 처리 시 DB에 반영됩니다' }}</span>

        <template v-if="demoMode">
          <button type="button" class="rw-history-btn rw-ramp-btn" @click="toggleFullDemo">
            {{ autoPlaying === 'FULL' ? '전체 시연 중지' : '승선 → 하선 전체 시연' }}
          </button>
          <button type="button" class="rw-history-btn" :aria-pressed="demoVoice" @click="demoVoice = !demoVoice; demoTts.setMuted(!demoVoice)">
            {{ demoVoice ? '시연 음성 끄기' : '시연 음성 켜기' }}
          </button>

          <button type="button" class="rw-history-btn rw-ramp-btn" :disabled="vehicleAnimationActive || demoPreparing || rampBusy" @click="runDemoStep('BOARDING')">
            <VIcon icon="mdi-tray-arrow-down" size="17" /><span>승선 한 대씩 시작</span>
          </button>
          <button type="button" class="rw-history-btn rw-ramp-btn" :disabled="vehicleAnimationActive || demoPreparing || rampBusy" @click="runDemoStep('UNLOADING')">
            <VIcon icon="mdi-tray-arrow-up" size="17" /><span>하선 한 대씩 시작</span>
          </button>
          <button type="button" class="rw-history-btn" @click="toggleAutoPlay('BOARDING')">
            {{ autoPlaying === 'BOARDING' ? '승선 자동 재생 중지' : '승선 자동 재생' }}
          </button>
          <button type="button" class="rw-history-btn" @click="toggleAutoPlay('UNLOADING')">
            {{ autoPlaying === 'UNLOADING' ? '하선 자동 재생 중지' : '하선 자동 재생' }}
          </button>
          <div class="rw-speed-tabs" aria-label="재생 속도">
            <button v-for="speed in [1, 2, 4]" :key="speed" type="button" :class="{ 'is-active': demoSpeed === speed }" @click="demoSpeed = speed">{{ speed }}x</button>
          </div>
          <button v-if="sample" type="button" class="rw-history-btn" :disabled="!demoHistory.length || vehicleAnimationActive" @click="undoDemoStep">1단계 취소</button>
          <button v-if="sample" type="button" class="rw-history-btn" :disabled="vehicleAnimationActive" @click="resetDemo">시연 초기화</button>

          <button type="button" class="rw-history-btn" :disabled="vehicleAnimationActive || demoPreparing || rampBusy" @click="sample ? emit('exit-demo') : setDemoMode(false)">시연 종료</button>
        </template>
      </div>

      <p v-if="demoMode && feedback" class="rw-demo-feedback" role="status">
        <span>{{ feedback }}</span>
      </p>
      <details v-if="showRouteDiagnostics && boardingReport" class="rw-proof-warning">
        <summary>차량 {{ boardingReport.vehicleId }} 승선 경로 진단 · 가상 갑판 재생</summary>
        <p>출발 {{ boardingReport.source }} · 목표 {{ boardingReport.target }} · 최소 이격 {{ boardingReport.requiredGapMm }}mm</p>
        <p v-if="boardingReport.revalidated">현재 점유 및 갑판 형상 재검증 완료</p>
        <p>화면 출발 {{ boardingReport.screenSource }} · 화면 목표 {{ boardingReport.screenTarget }}</p>
        <p v-if="boardingReport.proofReason || boardingReport.reason">{{ boardingReport.proofReason }} {{ boardingReport.reason }}</p>
        <ul>
          <li v-for="row in boardingReport.rows" :key="row.id">
            {{ row.id }} · {{ row.status }} · {{ row.included ? '장애물 포함' : '장애물 제외' }} · {{ row.reason }}
            <span v-if="row.minGapMm != null"> · 최소 이격 {{ Math.round(row.minGapMm) }}mm</span>
          </li>
        </ul>
      </details>
      <p v-if="showRouteDiagnostics && !demoMode && routeProof?.physicalRampStatus === 'UNVERIFIED'" class="rw-proof-warning" role="status">
        경로 proof는 가상 갑판 gate 기준입니다. 승선 재생은 실제 점유를 대조한 가상 갑판 경로입니다. 물리 램프 경로는 미검증입니다.
      </p>
      <details v-if="showRouteDiagnostics && !demoMode && plan" class="rw-proof-warning">
        <summary>경로 검증 상태</summary>
        <p>계획 {{ plan.id }} / revision {{ plan.revision }} · proof {{ routeProof?.planId }} / {{ routeProof?.planRevision }}</p>
        <p>현재 proof {{ plan.routeProofCurrent }} · 가상 재생 {{ plan.virtualPlaybackEligible }} · 사유 {{ plan.routeProofStaleReason }}</p>
      </details>
      <div class="rw-operation-summary">
        <span>승선 <strong>{{ placements.filter(item => item.status === 'LOADED').length }}</strong> / {{ orderedBoardingTotal }}대</span>
        <span>하선 <strong>{{ confirmedUnloadedCount }}</strong> / {{ Math.max(orderedUnloadingTotal, confirmedUnloadedCount) }}대</span>
        <span>다음 승선 <strong>{{ nextBoardingPlate }}</strong></span>
        <span>다음 하선 <strong>{{ nextUnloadingPlate }}</strong></span>
      </div>
    </section>

    <div v-if="!unavailable" class="rw-canvas-stage" :class="{ 'is-move-cursor': moveModeActive, 'is-editing': editing }">
      <div ref="host" class="rw-canvas-host" aria-label="선박 차량 적재 3D 뷰어" />

      <div v-if="generation" class="rw-generation-notice" role="status" aria-live="polite">
        <VIcon icon="mdi-progress-clock" size="24" aria-hidden="true" />
        <div>
          <strong>{{ generation.paused ? '배치 상태 조회가 일시 중지되었습니다' : '배치안을 불러오고 있습니다' }}</strong>
          <p>{{ generationLabel }}</p>
          <p>
            <template v-if="generation.vehicleCount != null">대상 차량 {{ generation.vehicleCount }}대</template>
            <template v-else>대상 차량 확인 중</template>
            <template v-if="generationElapsed != null"> · 경과 {{ generationElapsed }}초</template>
          </p>
          <p v-if="generation.paused">서버 작업은 유지됩니다. 상태 다시 조회를 눌러 확인해 주세요.</p>
        </div>
      </div>

      <div v-if="feedback" class="rw-toast-notice" role="status">
        <span>{{ feedback }}</span>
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
    <p v-if="unavailable && generation" class="rw-proof-warning" role="status">
      배치안을 불러오고 있습니다 · {{ generationLabel }} · {{ generation.vehicleCount == null ? '대상 차량 확인 중' : generation.vehicleCount + '대' }}
    </p>

    <div v-if="validationResult" class="rw-validation-result" :class="{ 'is-invalid': validationResult.valid !== true }" role="status">
      <strong>{{ validationResult.valid ? '배치 검증 통과' : '배치 검증 확인 필요' }}</strong>
      <span v-if="Array.isArray(validationResult.errors) && validationResult.errors.length">
        {{ validationResult.errors.map(item => item.message ?? item.code ?? item).join(' · ') }}
      </span>
      <span v-else-if="validationResult.valid !== true">{{ placementValidationReason(validationResult.reason) }}</span>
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
          <p>램프 폭 {{ rampSpec.widthMm?.toLocaleString('ko-KR') ?? '미등록' }} mm ({{ rampSpec.widthSource === 'DB' ? 'DB 등록' : '미등록' }}) ·
            길이 {{ rampSpec.lengthMm?.toLocaleString('ko-KR') ?? '미등록' }} mm ({{ rampSpec.lengthSource === 'DB' ? 'DB 등록' : '미등록' }}) ·
            {{ rampSpec.physicalVerified ? '물리 검증 등록' : '물리 검증 미확인' }} · 경사 {{ rampSpec.slopeSource === 'DB' ? 'DB 등록' : '미등록(평면 표시)' }}</p>
          <p>빨간 테두리는 주차 금지 구역과 케이싱 안전구역, 회색 선은 선미 높이 제한 경계입니다.</p>
          <p v-for="zone in dimensions.layout?.restricted_zones ?? []" :key="zone.id">
            ⛔ {{ zone.id === 'BOW_MOVEMENT_ZONE' ? '승하선 이동·회전 공간' : (zone.name ?? '배치 제한구역') }}
            <template v-if="Number(zone.z_max_mm) > Number(zone.z_min_mm)">
              · 도면상 길이 {{ (Number(zone.z_max_mm) - Number(zone.z_min_mm)).toLocaleString('ko-KR') }} mm
            </template>
          </p>
          <p>차량·화물 적재는 승인된 화물적재고박지침서를 확인해 주세요.
            <a href="https://www.law.go.kr/법령/선박안전법/제39조" target="_blank" rel="noopener noreferrer">선박안전법 제39조</a>
          </p>
          <p>노란색은 높이 제한 구역입니다. 별도 제한이 없는 구역은 색상을 표시하지 않습니다. 상부 갑판은 위치 확인용 표시입니다. 실제 바닥 높이와 두께는 미확정이며, 선미 3,000 mm는 차량 높이 제한입니다. 차량을 보려면 천장 표시를 꺼 주세요.</p>
          <p v-for="zone in dimensions.heightZones" :key="zone.id">
            {{ zone.name }} · 주차구간 {{ Math.round(zone.share_percent) }}% · 최대 {{ Number(zone.max_height_mm).toLocaleString('ko-KR') }} mm
          </p>
        </template>
        <template v-if="!dimensions">
          <p>붉은 테두리는 선수 주차 금지 구역, 케이싱 주변은 안전구역입니다.</p>
          <p>높이 제한 기준은 천장 아래 구역({{ FERRY_CONFIG.coveredDeckMaxHeightMm.toLocaleString('ko-KR') }} mm)과 상부 개방 구역의 경계입니다.</p>
          <p>갑판 적재 기준 · 차량 간 최소 안전거리 600mm · 선수 회전공간 6m</p>
        </template>
      </div>
    </div>

    <div v-if="selectedVehicle" class="rw-selected-bar">
      <div class="rw-selected-left">
        <div class="rw-selected-title">선택 차량 정보</div>
        <div class="rw-selected-content">
          <div class="rw-info-item">
            <span class="rw-info-label">차량번호</span>
            <strong class="rw-info-value">{{ selectedVehicle.plate || '—' }}</strong>
          </div>

          <div class="rw-info-item">
            <span class="rw-info-label">차종</span>
            <strong class="rw-info-value">{{ selectedVehicle.type || '—' }}</strong>
          </div>

          <div class="rw-info-item">
            <span class="rw-info-label">실측 중량</span>
            <strong class="rw-info-value">
              {{ selectedVehicle.actualWeightKg
                ? `${Number(selectedVehicle.actualWeightKg).toLocaleString('ko-KR')} kg`
                : '미확인' }}
            </strong>
          </div>

          <div class="rw-info-item">
            <span class="rw-info-label">차량 높이</span>
            <strong class="rw-info-value">{{ formatMm(selectedVehicle.heightMm) }}</strong>
          </div>

          <div class="rw-info-item">
            <span class="rw-info-label">배치 구역 높이 제한</span>
            <strong class="rw-info-value">{{ formatMm(selectedHeightLimit) }}</strong>
          </div>

          <div class="rw-info-divider" aria-hidden="true" />

          <div class="rw-info-item">
            <span class="rw-info-label">배치 위치</span>
            <div class="rw-position-value">
              <template v-if="dimensions && selectedVehicle.plannedPosition">
                <span>갑판 X <strong>{{ current?.xMm ?? '—' }}</strong> mm</span>
                <span>갑판 Z <strong>{{ current?.zMm ?? '—' }}</strong> mm</span>
              </template>
              <template v-else>
                <span>X <strong>{{ current?.xMm ?? '—' }}</strong> mm</span>
                <span>Z <strong>{{ current?.zMm ?? '—' }}</strong> mm</span>
                <span class="rw-pos-sep">|</span>
                <span>순서 <strong>{{ selectedVehicle.order ?? '—' }}</strong></span>
              </template>
            </div>
          </div>
        </div>
      </div>

        <section v-if="historicalUnload" aria-label="기록 하선 가상 재생">
          <h3>기록 하선 가상 재생 · 계획 {{ historicalUnload.planId }}</h3>
          <p>승인 계획 좌표와 하선 이력을 사용한 화면 재구성입니다. 재생 중 백엔드 상태는 변경하지 않습니다. 가상 램프는 proof의 게이트 폭으로 표시하며 실제 램프는 검증되지 않았습니다.</p>
          <button type="button" class="rw-action-chip" :disabled="historicalPlaying || vehicleAnimationActive || rampBusy" @click="prepareHistoricalAudit">경로 점검</button>
          <button type="button" class="rw-action-chip" :disabled="historicalPlaying || vehicleAnimationActive || rampBusy" @click="playHistorical()">전체 기록 재생</button>
          <button type="button" class="rw-action-chip" :disabled="historicalPlaying" @click="resetHistorical">초기 화면</button>
          <div v-if="historicalRows.length" style="overflow-x: auto">
            <table>
              <thead><tr><th>순서 / 차량 / 이력</th><th>재생 / 사유</th><th>proof 갑판 X/Y (mm)</th><th>3D 시작 X/Z</th><th>3D 게이트 X/Z</th><th>3D 출구 X/Z</th><th>재생</th></tr></thead>
              <tbody><tr v-for="row in historicalRows" :key="row.id">
                <td>{{ row.order }} / {{ row.id }} / {{ row.eventId }}</td>
                <td>{{ row.state }} {{ row.reason ?? '' }}</td><td>{{ proofPointsText(row.points) }}</td>
                <td>{{ scenePointText(row.start) }}</td><td>{{ scenePointText(row.gate) }}</td><td>{{ scenePointText(row.end) }}</td>
                <td><button type="button" :disabled="historicalPlaying || !row.route" @click="playHistorical(row.id)">차량 재생</button></td>
              </tr></tbody>
            </table>
          </div>
        </section>
        <div v-if="!demoMode && !sample && !historicalUnload" class="rw-selected-actions">
        <label>차량 ID <input v-model="replayVehicleId" :placeholder="String(current?.id ?? '')" aria-label="재생 차량 ID" style="width: 7em; border: 1px solid #94a3b8; padding: 4px" /></label>
          <button v-if="plan" type="button" class="rw-action-chip" :disabled="vehicleAnimationActive || rampBusy" @click="replayBoarding">가상 승선 경로 재생</button>
          <button v-if="unloadTrace" type="button" class="rw-action-chip" :disabled="vehicleAnimationActive || rampBusy" @click="replayUnloading">가상 하선 경로 재생</button>
      </div>
        <details v-if="!demoMode && unloadTrace">
          <summary>차량 {{ unloadTrace.vehicleId }} 하선 proof 조회 내역</summary>
          <p>현재 계획 {{ unloadTrace.currentPlanId ?? '없음' }} · 기항지 ID {{ unloadTrace.stopId }}</p>
          <p v-if="unloadTrace.requestedPlanId">지정 계획 {{ unloadTrace.requestedPlanId }} · 상태 {{ unloadTrace.requestedPlanStatus ?? '조회 불가' }}</p>
          <p>원본 계획 {{ unloadTrace.source?.planId ?? '없음' }} · 하선 이벤트 순번 {{ unloadTrace.source?.event?.eventSequence ?? '없음' }} · {{ unloadTrace.source ? '조회 완료' : unloadTrace.reason }}</p>
          <ul><li v-for="(row, index) in unloadTrace.checkedPlans" :key="index">계획 {{ row.planId ?? '없음' }} · 기항지 {{ row.stopId }} · 이벤트 {{ row.eventSequence ?? '없음' }} · {{ row.reason }}</li></ul>
          <p v-if="unloadTrace.source">저장 위치 · 계획 {{ unloadTrace.source.planId }}의 validationResult.routeProof.events</p>
          <p v-if="unloadTrace.source">갑판 비교 · {{ unloadDeckDiagnostic }}</p>
          <table v-if="unloadTrace.source?.event?.waypoints?.length">
            <thead><tr><th>경로점</th><th>갑판 X / Y (mm)</th><th>화면 X / Z (mm)</th></tr></thead>
            <tbody>
              <tr v-for="(point, index) in unloadTrace.source.event.waypoints" :key="index">
                <td>{{ index }}</td><td>{{ point.xMm }} / {{ point.yMm }}</td>
                <td>{{ resolveScenePosition(dimensions, ...placementLayoutCoordinates(dimensions, point.xMm, point.yMm)).xMm }} / {{ resolveScenePosition(dimensions, ...placementLayoutCoordinates(dimensions, point.xMm, point.yMm)).zMm }}</td>
              </tr>
            </tbody>
          </table>
        </details>
      <div v-if="!demoMode" class="rw-selected-actions">
        <button type="button" class="rw-action-chip" :disabled="vehicleAnimationActive || rampBusy" @click="checkSelectedTransit('BOARDING')">승선 경로 확인</button>
        <button type="button" class="rw-action-chip" :disabled="vehicleAnimationActive || rampBusy || unloadingStopOrder == null" @click="checkSelectedTransit('UNLOADING')">가상 하선 경로 확인</button>
      </div>

      <div v-if="editing" class="rw-selected-actions">
        <button type="button" class="rw-action-chip" :disabled="!current || current.locked || current.status === 'LOADED'"
          @click="rotateSelectedVehicle">차량 90° 회전 미리보기</button>
        <button type="button" class="rw-action-chip" :disabled="!current || current.locked || !current.rotationDeg"
          @click="resetSelectedRotation">0° 복원</button>
        <button
          type="button"
          :class="['rw-action-chip', { 'is-active': moveModeActive }]"
          :disabled="current?.locked"
          @click="triggerMoveMode"
        >
          <VIcon icon="mdi-swap-horizontal" size="18" />
          <span>{{ moveModeActive ? '드래그 이동 중' : '드래그 이동' }}</span>
        </button>
        <button
          type="button"
          :class="['rw-action-chip', { 'is-locked': current?.locked }]"
          :disabled="current?.status === 'LOADED'"
          @click="toggleLockSelectedVehicle"
        >
          <VIcon :icon="current?.locked ? 'mdi-lock' : 'mdi-lock-outline'" size="18" />
          <span>{{ current?.status === 'LOADED' ? '승선 차량 고정' : current?.locked ? '고정됨' : '고정' }}</span>
        </button>
      </div>
    </div>

    <footer class="rw-bottom-legend">
      <p v-if="currentMoments">
        현재 배치 참고 모멘트 · 횡 {{ momentFormatter.format(currentMoments.transverse) }} kg·m · 종 {{ momentFormatter.format(currentMoments.longitudinal) }} kg·m
      </p>
      <div class="rw-legend-line">
        <strong class="rw-legend-head">실측 중량별 점유 바닥:</strong>
        <span class="rw-legend-item">
          <i class="rw-swatch rw-swatch--light-blue" />
          경량 (&lt;5t #BFDBFE)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch rw-swatch--blue" />
          중량 (5~&lt;10t #60A5FA)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch rw-swatch--strong-blue" />
          고중량 (10~&lt;17t #2563EB)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch rw-swatch--dark-blue" />
          초고중량 (≥17t #1D4ED8)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch rw-swatch--gray" />
          계근 미확인
        </span>
      </div>

      <div class="rw-legend-line">
        <strong class="rw-legend-head">Three.js 차량 중량:</strong>
        <span class="rw-legend-item">
          <i class="rw-swatch rw-swatch--white" />
          일반 (&lt;5t #FFFFFF)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch rw-swatch--light-red" />
          중량 (5~&lt;10t #FCA5A5)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch rw-swatch--red" />
          고중량 (10~&lt;17t #EF4444)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch rw-swatch--dark-red" />
          초고중량 (≥17t #991B1B)
        </span>
        <span class="rw-legend-item">
          <i class="rw-swatch rw-swatch--gray" />
          계근 미확인
        </span>
      </div>
      <p>차량 외형 80% · 실제 점유 바닥 100% · 색상은 실측 중량이며 허용 하중 비율이 아닙니다.</p>
    </footer>
    <dialog ref="unsavedDialog" class="rw-unsaved-dialog" aria-labelledby="unsaved-placement-title">
      <h3 id="unsaved-placement-title">배치 변경사항 저장</h3>
      <p>수동으로 변경한 배치가 저장되지 않았습니다. 저장 후 보기 모드로 이동해 주세요.</p>
      <div class="rw-unsaved-actions">
        <button type="button" class="rw-history-btn" @click="unsavedDialog?.close()">계속 수정</button>
        <button type="button" class="rw-history-btn rw-save-btn" :disabled="busy" @click="saveBeforeLeaving">저장</button>
      </div>
    </dialog>

  </section>
</template>

<style scoped src="../../styles/pages/admin/vessel-deck.css"></style>

<style scoped src="../../styles/pages/admin/vessel-deck-preview.css"></style>
