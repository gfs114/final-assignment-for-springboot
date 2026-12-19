import * as THREE from 'three'

function roundedRectShape(width, height, radius) {
  const shape = new THREE.Shape()
  const x = -width / 2
  const y = -height / 2
  const r = Math.min(radius, width / 2, height / 2)
  shape.moveTo(x + r, y)
  shape.lineTo(x + width - r, y)
  shape.quadraticCurveTo(x + width, y, x + width, y + r)
  shape.lineTo(x + width, y + height - r)
  shape.quadraticCurveTo(x + width, y + height, x + width - r, y + height)
  shape.lineTo(x + r, y + height)
  shape.quadraticCurveTo(x, y + height, x, y + height - r)
  shape.lineTo(x, y + r)
  shape.quadraticCurveTo(x, y, x + r, y)
  return shape
}

function roundedPlate(width, height, depth, radius, bevel = 0.00035) {
  const safeBevel = Math.min(bevel, depth / 3, radius / 3)
  const geometry = new THREE.ExtrudeGeometry(roundedRectShape(width, height, radius), {
    depth: depth - safeBevel * 2,
    bevelEnabled: safeBevel > 0,
    bevelSize: safeBevel,
    bevelThickness: safeBevel,
    bevelSegments: 2,
    curveSegments: 12,
    steps: 1
  })
  geometry.translate(0, 0, safeBevel - depth / 2)
  geometry.computeVertexNormals()
  return geometry
}

function cylinder(radius, depth, segments = 48) {
  const geometry = new THREE.CylinderGeometry(radius, radius, depth, segments)
  geometry.rotateX(Math.PI / 2)
  return geometry
}

function createMaterials() {
  return {
    trim: new THREE.MeshPhysicalMaterial({
      color: 0x6f727a,
      metalness: 0.94,
      roughness: 0.24,
      clearcoat: 0.35,
      clearcoatRoughness: 0.2,
      envMapIntensity: 1.35
    }),
    island: new THREE.MeshPhysicalMaterial({
      color: 0x111318,
      metalness: 0.42,
      roughness: 0.24,
      clearcoat: 0.9,
      clearcoatRoughness: 0.08,
      envMapIntensity: 1.25
    }),
    lensRing: new THREE.MeshPhysicalMaterial({
      color: 0x343740,
      metalness: 0.96,
      roughness: 0.2,
      envMapIntensity: 1.5
    }),
    lensGlass: new THREE.MeshPhysicalMaterial({
      color: 0x05070c,
      metalness: 0.25,
      roughness: 0.025,
      clearcoat: 1,
      clearcoatRoughness: 0.01,
      envMapIntensity: 1.7
    }),
    lensIris: new THREE.MeshStandardMaterial({
      color: 0x101828,
      metalness: 0.82,
      roughness: 0.24
    }),
    lensCore: new THREE.MeshPhysicalMaterial({
      color: 0x13224a,
      metalness: 0.45,
      roughness: 0.04,
      clearcoat: 1,
      iridescence: 0.9,
      iridescenceIOR: 1.7,
      envMapIntensity: 1.8
    }),
    glint: new THREE.MeshBasicMaterial({
      color: 0x9fb8ff,
      transparent: true,
      opacity: 0.72,
      toneMapped: false
    }),
    flash: new THREE.MeshStandardMaterial({
      color: 0xfff2d2,
      emissive: 0xffdca0,
      emissiveIntensity: 0.32,
      roughness: 0.38
    }),
    sensor: new THREE.MeshPhysicalMaterial({
      color: 0x050608,
      metalness: 0.2,
      roughness: 0.08,
      clearcoat: 1
    }),
    grille: new THREE.MeshStandardMaterial({
      color: 0x090a0c,
      metalness: 0.5,
      roughness: 0.6
    })
  }
}

function addLens(group, materials, { x, y, z, r }) {
  const ring = new THREE.Mesh(cylinder(r, 0.0015), materials.lensRing)
  ring.position.set(x, y, z)
  group.add(ring)

  const rim = new THREE.Mesh(new THREE.TorusGeometry(r * 0.82, r * 0.07, 8, 48), materials.trim)
  rim.position.set(x, y, z + 0.00095)
  group.add(rim)

  const glass = new THREE.Mesh(new THREE.CircleGeometry(r * 0.76, 48), materials.lensGlass)
  glass.position.set(x, y, z + 0.00105)
  group.add(glass)

  const iris = new THREE.Mesh(new THREE.RingGeometry(r * 0.28, r * 0.48, 48), materials.lensIris)
  iris.position.set(x, y, z + 0.00112)
  group.add(iris)

  const core = new THREE.Mesh(new THREE.CircleGeometry(r * 0.27, 40), materials.lensCore)
  core.position.set(x, y, z + 0.00118)
  group.add(core)

  const glint = new THREE.Mesh(new THREE.CircleGeometry(r * 0.085, 20), materials.glint)
  glint.position.set(x - r * 0.24, y + r * 0.25, z + 0.00124)
  group.add(glint)
}

function addFlash(group, materials, { x, y, z, r = 0.0032 }) {
  const ring = new THREE.Mesh(cylinder(r * 1.18, 0.0008), materials.lensRing)
  ring.position.set(x, y, z)
  group.add(ring)
  const flash = new THREE.Mesh(new THREE.CircleGeometry(r, 32), materials.flash)
  flash.position.set(x, y, z + 0.00055)
  group.add(flash)
}

function addSensor(group, materials, { x, y, z, r = 0.0022 }) {
  const ring = new THREE.Mesh(new THREE.RingGeometry(r, r * 1.2, 32), materials.lensRing)
  ring.position.set(x, y, z)
  group.add(ring)
  const sensor = new THREE.Mesh(new THREE.CircleGeometry(r, 32), materials.sensor)
  sensor.position.set(x, y, z + 0.0001)
  group.add(sensor)
}

function addLabel(group, text, width, height, color, fontSize = 58) {
  const canvas = document.createElement('canvas')
  canvas.width = 768
  canvas.height = 192
  const context = canvas.getContext('2d')
  context.clearRect(0, 0, canvas.width, canvas.height)
  context.fillStyle = color
  context.font = `600 ${fontSize}px Arial, sans-serif`
  context.textAlign = 'center'
  context.textBaseline = 'middle'
  context.fillText(text, canvas.width / 2, canvas.height / 2)
  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  texture.anisotropy = 4
  const material = new THREE.MeshBasicMaterial({
    map: texture,
    transparent: true,
    depthWrite: false,
    toneMapped: false
  })
  const label = new THREE.Mesh(new THREE.PlaneGeometry(width, height), material)
  label.renderOrder = 4
  return label
}

function hideMaterials(root, names) {
  root.traverse((object) => {
    if (!object.isMesh) return
    if (names.includes(object.material?.name)) object.visible = false
  })
}

function addXiaomiDetails(root) {
  const group = new THREE.Group()
  group.name = 'Xiaomi18ProMaxOfficialDetails'
  group.position.z = 0.003
  const materials = createMaterials()

  const trim = new THREE.Mesh(roundedPlate(0.067, 0.050, 0.0022, 0.0065), materials.trim)
  trim.position.set(0, 0.052, 0.00965)
  group.add(trim)

  const island = new THREE.Mesh(roundedPlate(0.065, 0.048, 0.0032, 0.006), materials.island)
  island.position.set(0, 0.052, 0.01065)
  group.add(island)

  addLens(group, materials, { x: -0.019, y: 0.063, z: 0.01215, r: 0.0096 })
  addLens(group, materials, { x: -0.019, y: 0.040, z: 0.01215, r: 0.0096 })
  addFlash(group, materials, { x: -0.0035, y: 0.040, z: 0.0122, r: 0.0031 })
  addSensor(group, materials, { x: -0.0035, y: 0.063, z: 0.0122, r: 0.0021 })

  const leica = addLabel(group, 'LEICA', 0.018, 0.0045, '#d8d9dc', 62)
  leica.position.set(0.002, 0.0225, 0.00552)
  group.add(leica)
  const lensText = addLabel(group, 'VARIO-SUMMILUX', 0.022, 0.0028, '#9fa2a8', 42)
  lensText.position.set(0.002, 0.0188, 0.00552)
  group.add(lensText)
  const logo = addLabel(group, 'xiaomi', 0.019, 0.0042, '#8f939b', 54)
  logo.position.set(0, -0.066, 0.00552)
  group.add(logo)

  root.traverse((object) => {
    if (object.isMesh && object.material?.name === 'Rear') object.position.z += 0.005
  })
  root.add(group)
}

export function applyAnnualModelDetails(scene, phone) {
  if (phone.slug !== 'xiaomi-18-pro-max') return
  const root = scene.getObjectByName('Frame') || scene
  hideMaterials(root, ['Optical glass', 'Iris', 'Coating', 'Reflection', 'Platinum', 'Strobe', 'Diffuser'])
  addXiaomiDetails(root)
}
