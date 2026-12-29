import { BoxGeometry, CanvasTexture, ConeGeometry, CylinderGeometry, Float32BufferAttribute, BufferGeometry, Group, Mesh, MeshStandardMaterial, Shape, ShapeGeometry, SphereGeometry, Sprite, SpriteMaterial } from 'three'

// 기항지 표지는 카메라를 향하므로 회전해도 한글이 읽힌다.
function addPortLabel(group, name, x, y, z) {
  if (!name || typeof document === 'undefined') return
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = 256
  const ctx = canvas.getContext('2d')
  if (!ctx) return
  ctx.beginPath()
  ctx.arc(128, 128, 111, 0, Math.PI * 2)
  ctx.fillStyle = '#123c61'
  ctx.fill()
  ctx.lineWidth = 9
  ctx.strokeStyle = '#ffffff'
  ctx.stroke()
  ctx.fillStyle = '#ffffff'
  ctx.font = '700 48px "Malgun Gothic", "Noto Sans KR", sans-serif'
  ctx.textAlign = 'center'
  ctx.textBaseline = 'middle'
  ctx.fillText(name, 128, 130, 192)
  const label = new Sprite(new SpriteMaterial({ map: new CanvasTexture(canvas), depthTest: false, depthWrite: false }))
  label.position.set(x, y, z)
  label.scale.set(5.5, 5.5, 1)
  label.renderOrder = 20
  label.userData.portLabel = true
  group.add(label)
}

// 해안부터 산등성이까지 불규칙한 동심원을 연결해 섬 지형을 만든다.
function islandTerrain(addMesh, tip, profile) {
  const { rx, rz, peak, seed, sand } = profile
  const count = 48
  const rings = [1, .91, .78, .61, .43, .24, .08]
  const vertices = []
  const indices = []
  for (let r = 0; r < rings.length; r++) {
    const radius = rings[r]
    for (let i = 0; i < count; i++) {
      const angle = i / count * Math.PI * 2
      const coast = 1 + .11 * Math.sin(3 * angle + seed) + .06 * Math.cos(5 * angle - seed)
      const x = Math.cos(angle) * rx * radius * coast
      const z = Math.sin(angle) * rz * radius * coast
      const rise = Math.pow(1 - radius, 1.25) * peak
      const ridge = 1 + .26 * Math.sin(2 * angle + seed) + .17 * Math.cos(4 * angle)
      vertices.push(tip + 31 + x, -2.35 + rise * ridge, z)
    }
  }
  const geometry = new BufferGeometry()
  geometry.setAttribute('position', new Float32BufferAttribute(vertices, 3))
  for (let r = 0; r < rings.length - 1; r++) {
    const start = indices.length
    for (let i = 0; i < count; i++) {
      const a = r * count + i, b = r * count + (i + 1) % count
      const c = a + count, d = b + count
      indices.push(a, c, b, b, c, d)
    }
    geometry.addGroup(start, indices.length - start, r < 2 ? 0 : 1)
  }
  const centerStart = indices.length
  const last = (rings.length - 1) * count
  for (let i = 1; i < count - 1; i++) indices.push(last, last + i + 1, last + i)
  geometry.addGroup(centerStart, indices.length - centerStart, 1)
  geometry.setIndex(indices)
  geometry.computeVertexNormals()
  const mesh = new Mesh(geometry, [
    new MeshStandardMaterial({ color: sand, roughness: 1, side: 2 }),
    new MeshStandardMaterial({ color: 0x61885c, roughness: 1, side: 2 }),
  ])
  mesh.receiveShadow = true
  mesh.castShadow = true
  addMesh(mesh)
}

// 1. 램프 끝과 연결되는 접안 공간과 섬을 시각적으로 표현한다.
export function createHarborScenery(hingeX, rampLength, portName = '') {
  const harbor = new Group()
  harbor.name = 'VISUAL_HARBOR_SCENERY'
  const tip = hingeX + rampLength * Math.cos(0.18)
  function add(geometry, color, x, y, z, scale = [1, 1, 1]) {
    const mesh = new Mesh(geometry, new MeshStandardMaterial({ color, roughness: 0.9 }))
    mesh.position.set(x, y, z)
    mesh.scale.set(...scale)
    mesh.castShadow = true
    mesh.receiveShadow = true
    harbor.add(mesh)
    return mesh
  }
  // 램프에서 직사각형 부두를 거쳐 섬으로 이어지는 도로를 만든다.
  add(new BoxGeometry(7, 1.3, 6.6), 0x778b99, tip + 3.5, -1.5, 0)
  add(new BoxGeometry(7, .12, 6.6), 0xb6c4ca, tip + 3.5, -.79, 0)
  add(new BoxGeometry(5.5, .025, .1), 0xf6db83, tip + 3.4, -.715, 0)
  const box = (size, color, x, y, z) => add(new BoxGeometry(...size), color, tip + x, y, z)
  box([13, 1.6, 17], 0x718794, 13, -1.65, 0)
  box([13, .16, 17], 0xaebcc3, 13, -.77, 0)
  box([13, .025, 5.6], 0x73838d, 13, -.67, 0)
  for (let x = 8; x <= 18; x += 2.5) box([1.2, .025, .09], 0xf4df98, x, -.645, 0)
  for (const z of [-7.7, 7.7]) {
    for (const x of [8, 12, 16, 19]) {
      add(new CylinderGeometry(.22, .28, .55, 8), 0x42545f, tip + x, -.4, z)
    }
  }
  // 부두 뒤 진입로가 해안 지형 위로 완만하게 이어진다.
  const accessRoad = box([7, .16, 4.8], 0x89969a, 22.5, -.42, 0)
  accessRoad.rotation.z = .075
  const name = String(portName).replace(/\s/g, '')
  // 부두 뒤쪽의 육지를 넓게 연결한다. 카메라 맞춤 범위에서는 제외한다.
  function shoreline(points, color, height) {
    const shape = new Shape()
    points.forEach(([x, z], index) => {
      if (index === 0) shape.moveTo(x, -z)
      else shape.lineTo(x, -z)
    })
    shape.closePath()
    const land = add(new ShapeGeometry(shape), color, tip, height, 0)
    land.rotation.x = -Math.PI / 2
    land.userData.backgroundTerrain = true
  }
  if (name.includes('인천')) {
    shoreline([[20,-65],[18,-45],[21,-28],[20,-15],[22,-8],[21,0],[22,10],[20,24],[23,40],[20,65],[85,65],[85,-65]], 0xc1ac80, -1.98)
    shoreline([[22,-65],[20,-45],[23,-28],[22,-15],[24,-8],[23,0],[24,10],[22,24],[25,40],[22,65],[85,65],[85,-65]], 0x719469, -1.94)
    // 인천은 항만 터미널과 창고, 크레인, 도시 건물로 표현한다.
    box([12, .25, 5], 0x879ca9, 14, -.7, -6)
    box([6, 2.4, 3.8], 0xb8cbd4, 14, .55, -6)
    box([6.4, .25, 4.2], 0x56778e, 14, 1.85, -6)
    for (let i = 0; i < 5; i++) {
      const height = [3.4, 5.6, 4.5, 6.2, 3.8][i]
      box([2.2, height, 2.5], i % 2 ? 0x8fa9b9 : 0xa8bbc5, 25, height / 2 - .8, -10 + i * 4.5)
    }
    for (const z of [5, 7]) {
      box([.22, 3.8, .22], 0xd69a42, 10, 1.2, z)
      box([3.6, .22, .22], 0xd69a42, 8.5, 3, z)
    }
    addPortLabel(harbor, portName, tip + 14, 5.5, 0)
    return harbor
  }
  const profiles = [
    ['자월', { rx: 11, rz: 15, peak: 6.3, seed: 1, sand: 0xdccba1 }],
    ['승봉', { rx: 10, rz: 12, peak: 5.2, seed: 2, sand: 0xe3d2ac }],
    ['대이작', { rx: 11, rz: 10, peak: 6.8, seed: 3, sand: 0xd9c59a }],
    ['소이작', { rx: 9, rz: 9, peak: 4.8, seed: 4, sand: 0xb9ad94 }],
  ]
  const matched = profiles.find(([key]) => name.includes(key))
  const profile = matched?.[1] ?? { rx: 10, rz: 12, peak: 5.5, seed: 0, sand: 0xdccba1 }
  islandTerrain(mesh => harbor.add(mesh), tip, profile)
  // 해안 암석과 숲을 일정한 배치로 구성해 기항지별 실루엣을 유지한다.
  for (let i = 0; i < 18; i++) {
    const angle = i * 2.39996 + profile.seed
    const radius = .34 + (i % 5) * .075
    const x = tip + 31 + Math.cos(angle) * profile.rx * radius
    const z = Math.sin(angle) * profile.rz * radius
    const y = -2.35 + Math.pow(1 - radius, 1.25) * profile.peak
    add(new CylinderGeometry(.08, .12, .6, 5), 0x70563d, x, y, z)
    add(new ConeGeometry(.48, 1.2 + (i % 3) * .18, 7), 0x39744e, x, y + .65, z)
  }
  for (let i = 0; i < 7; i++) {
    const angle = 1.7 + i * .21 + profile.seed * .12
    add(new SphereGeometry(1, 7, 5), 0x858b83,
      tip + 31 + Math.cos(angle) * profile.rx * .95, -2.15,
      Math.sin(angle) * profile.rz * .95, [.7 + (i % 3) * .3, .45 + (i % 2) * .25, .8])
  }
  if (name.includes('대이작')) {
    add(new SphereGeometry(1, 24, 8), 0xdac79c, tip + 24, -2.25, 12, [5, .17, 2.4])
  }
  addPortLabel(harbor, matched?.[0] ?? portName, tip + 31, profile.peak + 1.5, 0)
  return harbor
}
