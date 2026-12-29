import * as THREE from 'three'
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js'
import { mergeGeometries, toCreasedNormals } from 'three/addons/utils/BufferGeometryUtils.js'
import { getPhoneDesign } from '../../data/phoneDesigns.js'

const SCENE_SIZE = 6.35
const LAYER = 0.03
const CREASE_ANGLE = 0.22
const SCREEN_CORNER = 0.3
const FOLD_CLEARANCE = 0.08
const WRAP_CLEARANCE = 0.16
const CREASE_HALF_WIDTH = 2.8
const CREASE_STRENGTH = 0.22

const _matrix = new THREE.Matrix4()
const _position = new THREE.Vector3()
const _quaternion = new THREE.Quaternion()
const _euler = new THREE.Euler()
const _unit = new THREE.Vector3(1, 1, 1)

function roundedRectShape(width, height, radii = 0) {
  const [tl, tr, br, bl] = Array.isArray(radii) ? radii : [radii, radii, radii, radii]
  const halfW = width / 2
  const halfH = height / 2
  const shape = new THREE.Shape()
  shape.moveTo(-halfW + bl, -halfH)
  shape.lineTo(halfW - br, -halfH)
  if (br > 0) shape.absarc(halfW - br, -halfH + br, br, -Math.PI / 2, 0, false)
  shape.lineTo(halfW, halfH - tr)
  if (tr > 0) shape.absarc(halfW - tr, halfH - tr, tr, 0, Math.PI / 2, false)
  shape.lineTo(-halfW + tl, halfH)
  if (tl > 0) shape.absarc(-halfW + tl, halfH - tl, tl, Math.PI / 2, Math.PI, false)
  shape.lineTo(-halfW, -halfH + bl)
  if (bl > 0) shape.absarc(-halfW + bl, -halfH + bl, bl, Math.PI, Math.PI * 1.5, false)
  return shape
}

function polygonShape(radius, sides, rotation = 0) {
  const shape = new THREE.Shape()
  for (let index = 0; index < sides; index += 1) {
    const angle = rotation + (index / sides) * Math.PI * 2
    const x = Math.cos(angle) * radius
    const y = Math.sin(angle) * radius
    if (index === 0) shape.moveTo(x, y)
    else shape.lineTo(x, y)
  }
  shape.closePath()
  return shape
}

/** 圆角矩形四角半径，顺序为左上、右上、右下、左下；outer 表示哪一侧是机身外缘。 */
function cornerRadii(radius, outer) {
  switch (outer) {
    case 'left': return [radius, SCREEN_CORNER, SCREEN_CORNER, radius]
    case 'right': return [SCREEN_CORNER, radius, radius, SCREEN_CORNER]
    case 'top': return [radius, radius, SCREEN_CORNER, SCREEN_CORNER]
    case 'bottom': return [SCREEN_CORNER, SCREEN_CORNER, radius, radius]
    case 'none': return [SCREEN_CORNER, SCREEN_CORNER, SCREEN_CORNER, SCREEN_CORNER]
    default: return [radius, radius, radius, radius]
  }
}

/** 沿 z 轴挤出到 [0, height]，轮廓需预先内缩 bevel 以抵消倒角外扩。 */
function extrude(shape, height, bevel = 0.4, curveSegments = 16) {
  const safeBevel = Math.max(0, Math.min(bevel, height / 2 - 0.01))
  const geometry = new THREE.ExtrudeGeometry(shape, {
    depth: height - safeBevel * 2,
    bevelEnabled: safeBevel > 0,
    bevelSize: safeBevel,
    bevelThickness: safeBevel,
    bevelSegments: 3,
    curveSegments,
    steps: 1
  })
  geometry.translate(0, 0, safeBevel)
  return toCreasedNormals(geometry, CREASE_ANGLE)
}

function extrudeCentered(shape, thickness, bevel) {
  const geometry = extrude(shape, thickness, bevel)
  geometry.translate(0, 0, -thickness / 2)
  return geometry
}

function plate(shape) {
  return new THREE.ShapeGeometry(shape, 16)
}

function setUvRect(geometry, minX, minY, width, height) {
  const position = geometry.attributes.position
  const uv = geometry.attributes.uv
  for (let index = 0; index < position.count; index += 1) {
    uv.setXY(index, (position.getX(index) - minX) / width, (position.getY(index) - minY) / height)
  }
  return geometry
}

function roundPlateau(radius, height, bevel) {
  const safeBevel = Math.max(0, Math.min(bevel, height / 2 - 0.01, radius * 0.4))
  const wallHeight = height - safeBevel
  const parts = [new THREE.CylinderGeometry(radius, radius, wallHeight, 56)]
  if (safeBevel > 0) {
    parts.push(new THREE.CylinderGeometry(radius - safeBevel, radius, safeBevel, 56))
  }
  const prepared = parts.map((geometry) => {
    geometry.rotateX(Math.PI / 2)
    return geometry.toNonIndexed()
  })
  prepared[0].translate(0, 0, wallHeight / 2)
  if (prepared[1]) prepared[1].translate(0, 0, wallHeight + safeBevel / 2)
  const merged = mergeGeometries(prepared, false)
  prepared.forEach((geometry) => geometry.dispose())
  parts.forEach((geometry) => geometry.dispose())
  return merged
}

/** 按材质归并零件，减少绘制调用。 */
class PartsBin {
  constructor() {
    this.buckets = new Map()
  }

  add(material, geometry, transform = {}) {
    const prepared = geometry.index ? geometry.toNonIndexed() : geometry
    if (prepared !== geometry) geometry.dispose()
    const { x = 0, y = 0, z = 0, rx = 0, ry = 0, rz = 0 } = transform
    _matrix.compose(_position.set(x, y, z), _quaternion.setFromEuler(_euler.set(rx, ry, rz)), _unit)
    prepared.applyMatrix4(_matrix)
    prepared.clearGroups()
    let bucket = this.buckets.get(material)
    if (!bucket) {
      bucket = []
      this.buckets.set(material, bucket)
    }
    bucket.push(prepared)
    return this
  }

  build(target) {
    for (const [material, geometries] of this.buckets) {
      const merged = geometries.length > 1 ? mergeGeometries(geometries, false) : geometries[0]
      if (!merged) {
        for (const geometry of geometries) target.add(new THREE.Mesh(geometry, material))
        continue
      }
      if (merged !== geometries[0]) geometries.forEach((geometry) => geometry.dispose())
      target.add(new THREE.Mesh(merged, material))
    }
    this.buckets.clear()
  }
}

function createScreenMaterial(spec, aspect, creases) {
  const material = new THREE.MeshPhysicalMaterial({
    color: 0x040405,
    roughness: 0.06,
    metalness: 0,
    clearcoat: 1,
    clearcoatRoughness: 0.02,
    envMapIntensity: 1.1
  })
  const colorA = new THREE.Color(spec.a)
  const colorB = new THREE.Color(spec.b)
  const alongX = creases?.axis !== 'y'
  const crease = new THREE.Vector4(
    alongX ? 1 : 0,
    creases?.lines[0] ?? -10,
    creases?.lines[1] ?? -10,
    creases?.width ?? 1
  )
  const creaseStrength = creases?.strength ?? 0
  material.onBeforeCompile = (shader) => {
    shader.uniforms.uScreenA = { value: colorA }
    shader.uniforms.uScreenB = { value: colorB }
    shader.uniforms.uScreenAspect = { value: aspect }
    shader.uniforms.uCrease = { value: crease }
    shader.uniforms.uCreaseStrength = { value: creaseStrength }
    shader.vertexShader = shader.vertexShader
      .replace(
        '#include <common>',
        '#include <common>\nvarying vec2 vSurfaceUv;\nvarying vec3 vCreaseAxis;\nuniform vec4 uCrease;'
      )
      .replace(
        '#include <begin_vertex>',
        '#include <begin_vertex>\nvSurfaceUv = uv;\nvCreaseAxis = normalize(normalMatrix * vec3(uCrease.x, 1.0 - uCrease.x, 0.0));'
      )
    shader.fragmentShader = shader.fragmentShader
      .replace(
        '#include <common>',
        `#include <common>
varying vec2 vSurfaceUv;
varying vec3 vCreaseAxis;
uniform vec3 uScreenA;
uniform vec3 uScreenB;
uniform float uScreenAspect;
uniform vec4 uCrease;
uniform float uCreaseStrength;
vec3 screenWallpaper(vec2 uv) {
  vec2 p = vec2((uv.x - 0.5) * uScreenAspect, uv.y - 0.5);
  vec3 color = mix(uScreenA, uScreenB, smoothstep(0.05, 0.95, uv.y) * 0.8);
  color = mix(color, uScreenB, 0.6 * smoothstep(0.5, 0.0, length(p - vec2(0.16 * uScreenAspect, 0.24))));
  color = mix(color, uScreenA, 0.55 * smoothstep(0.42, 0.0, length(p - vec2(-0.18 * uScreenAspect, -0.26))));
  float wave = sin(p.x * 5.5 + sin(p.y * 3.4) * 1.7 + 0.8);
  color += uScreenB * 0.2 * smoothstep(0.5, 1.0, wave);
  color *= 1.0 - 0.4 * smoothstep(0.3, 0.95, length(p));
  return color;
}
// 折痕只改变法线：屏幕本身没有缝隙，高光经过折线时才会出现浅浅的明暗变化。
float creaseTilt(vec2 uv) {
  float coord = mix(uv.y, uv.x, uCrease.x);
  float da = coord - uCrease.y;
  float db = coord - uCrease.z;
  float q = (abs(da) < abs(db) ? da : db) / uCrease.w;
  return -uCreaseStrength * q * exp(-q * q);
}`
      )
      .replace(
        '#include <emissivemap_fragment>',
        '#include <emissivemap_fragment>\ntotalEmissiveRadiance += screenWallpaper(vSurfaceUv) * 0.9;'
      )
      .replace(
        '#include <clearcoat_normal_fragment_maps>',
        `#include <clearcoat_normal_fragment_maps>
vec3 creaseShift = vCreaseAxis * creaseTilt(vSurfaceUv);
normal = normalize(normal + creaseShift);
#ifdef USE_CLEARCOAT
clearcoatNormal = normalize(clearcoatNormal + creaseShift);
#endif`
      )
  }
  material.customProgramCacheKey = () => 'phone-screen'
  return material
}

function createBackMaterial(back) {
  const color = new THREE.Color(back.color)
  let material
  switch (back.finish) {
    case 'leather':
      material = new THREE.MeshPhysicalMaterial({
        color,
        roughness: 0.72,
        metalness: 0,
        sheen: 0.5,
        sheenRoughness: 0.6,
        sheenColor: color.clone().offsetHSL(0, 0, 0.12),
        envMapIntensity: 1
      })
      break
    case 'metal':
      material = new THREE.MeshPhysicalMaterial({
        color,
        roughness: 0.38,
        metalness: 0.85,
        clearcoat: 0.2,
        clearcoatRoughness: 0.3,
        envMapIntensity: 1.15
      })
      break
    case 'ceramic':
      material = new THREE.MeshPhysicalMaterial({
        color,
        roughness: 0.18,
        metalness: 0,
        clearcoat: 1,
        clearcoatRoughness: 0.06,
        envMapIntensity: 1.2
      })
      break
    case 'matte':
      material = new THREE.MeshPhysicalMaterial({
        color,
        roughness: 0.48,
        metalness: 0,
        clearcoat: 0.35,
        clearcoatRoughness: 0.45,
        envMapIntensity: 1.1
      })
      break
    default:
      material = new THREE.MeshPhysicalMaterial({
        color,
        roughness: 0.12,
        metalness: 0,
        clearcoat: 1,
        clearcoatRoughness: 0.05,
        envMapIntensity: 1.25
      })
  }
  if (!back.color2) return material
  const topColor = color
  const bottomColor = new THREE.Color(back.color2)
  material.onBeforeCompile = (shader) => {
    shader.uniforms.uGradientTop = { value: topColor }
    shader.uniforms.uGradientBottom = { value: bottomColor }
    shader.vertexShader = shader.vertexShader
      .replace('#include <common>', '#include <common>\nvarying vec2 vSurfaceUv;')
      .replace('#include <begin_vertex>', '#include <begin_vertex>\nvSurfaceUv = uv;')
    shader.fragmentShader = shader.fragmentShader
      .replace(
        '#include <common>',
        '#include <common>\nvarying vec2 vSurfaceUv;\nuniform vec3 uGradientTop;\nuniform vec3 uGradientBottom;'
      )
      .replace(
        '#include <color_fragment>',
        '#include <color_fragment>\ndiffuseColor.rgb = mix(uGradientBottom, uGradientTop, smoothstep(0.08, 0.92, vSurfaceUv.y));'
      )
  }
  material.customProgramCacheKey = () => 'phone-back-gradient'
  return material
}

function createMaterials(design) {
  const created = []
  const accentCache = new Map()
  const screenCache = new Map()
  const register = (material) => {
    created.push(material)
    return material
  }

  const metal = (color, roughness = 0.3) => register(
    new THREE.MeshPhysicalMaterial({
      color: new THREE.Color(color),
      metalness: 0.92,
      roughness,
      clearcoat: 0.3,
      clearcoatRoughness: 0.3,
      envMapIntensity: 1.2
    })
  )

  const accent = (color, options = {}) => {
    const key = `${color}|${JSON.stringify(options)}`
    if (!accentCache.has(key)) {
      accentCache.set(key, register(new THREE.MeshStandardMaterial({
        color: new THREE.Color(color),
        roughness: 0.45,
        metalness: 0.15,
        ...options
      })))
    }
    return accentCache.get(key)
  }

  const screen = (spec, aspect, creases) => {
    const key = `${spec.a}|${spec.b}|${aspect.toFixed(3)}|${creases ? `${creases.axis}:${creases.lines.join(',')}` : ''}`
    if (!screenCache.has(key)) screenCache.set(key, register(createScreenMaterial(spec, aspect, creases)))
    return screenCache.get(key)
  }

  const camera = design.camera || {}
  const back = register(createBackMaterial(design.back))
  let island = null
  if (camera.finish === 'back') island = back
  else if (camera.finish === 'metal') island = metal(camera.color || '#b9bcc4', 0.34)

  return {
    created,
    metal,
    accent,
    screen,
    frame: metal(design.frame.color, design.frame.roughness ?? 0.3),
    back,
    island,
    ring: camera.ring ? metal(camera.ring.color, 0.24) : null,
    glass: register(new THREE.MeshPhysicalMaterial({
      color: 0x07080a,
      roughness: 0.06,
      metalness: 0,
      clearcoat: 1,
      clearcoatRoughness: 0.02,
      envMapIntensity: 1.2
    })),
    lensGlass: register(new THREE.MeshPhysicalMaterial({
      color: 0x0a0c12,
      roughness: 0.03,
      metalness: 0.3,
      clearcoat: 1,
      clearcoatRoughness: 0.01,
      envMapIntensity: 1.5
    })),
    lensRing: register(new THREE.MeshPhysicalMaterial({
      color: 0x2a2c31,
      metalness: 0.95,
      roughness: 0.25,
      envMapIntensity: 1.3
    })),
    lensIris: register(new THREE.MeshStandardMaterial({
      color: 0x15171c,
      metalness: 0.9,
      roughness: 0.35
    })),
    lensCore: register(new THREE.MeshPhysicalMaterial({
      color: 0x0a1030,
      metalness: 0.5,
      roughness: 0.05,
      clearcoat: 1,
      iridescence: 1,
      iridescenceIOR: 1.8,
      envMapIntensity: 1.6
    })),
    lensGlint: register(new THREE.MeshStandardMaterial({
      color: 0x000000,
      emissive: 0x5f7fe0,
      emissiveIntensity: 0.55,
      roughness: 0.3
    })),
    flash: register(new THREE.MeshStandardMaterial({
      color: 0xfff1cc,
      emissive: 0xffe2a0,
      emissiveIntensity: 0.4,
      roughness: 0.35
    })),
    port: register(new THREE.MeshStandardMaterial({
      color: 0x060608,
      roughness: 0.75,
      metalness: 0.3
    }))
  }
}

function addLens(bin, materials, { x, y, z, r, height = 1 }) {
  bin.add(materials.lensRing, roundPlateau(r, height, 0.35), { x, y, z })
  const top = z + height
  bin.add(materials.lensGlass, new THREE.CircleGeometry(r - 0.45, 48), { x, y, z: top + LAYER })
  bin.add(materials.lensIris, new THREE.RingGeometry(r * 0.4, r * 0.6, 48), { x, y, z: top + LAYER * 2 })
  bin.add(materials.lensCore, new THREE.CircleGeometry(r * 0.38, 40), { x, y, z: top + LAYER * 3 })
  bin.add(materials.lensGlint, new THREE.CircleGeometry(r * 0.11, 20), {
    x: x - r * 0.2,
    y: y + r * 0.2,
    z: top + LAYER * 4
  })
}

function addFlash(bin, materials, { x, y, z, r = 1.8, w, h, ring = false }) {
  const geometry = w && h ? plate(roundedRectShape(w, h, Math.min(w, h) / 2)) : new THREE.CircleGeometry(r, 24)
  bin.add(materials.flash, geometry, { x, y, z })
  if (ring) {
    bin.add(materials.lensRing, new THREE.TorusGeometry(r + 0.5, 0.4, 8, 28), { x, y, z: z + 0.3 })
  }
}

function addSensor(bin, materials, { x, y, z, r }) {
  bin.add(materials.lensGlass, new THREE.CircleGeometry(r, 24), { x, y, z })
  bin.add(materials.lensRing, new THREE.RingGeometry(r, r + 0.35, 24), { x, y, z })
}

function addSpeaker(bin, materials, { x, y, z, r }) {
  const grille = materials.metal('#642234', 0.42)
  bin.add(grille, new THREE.TorusGeometry(r, 0.45, 8, 40), { x, y, z })
  bin.add(materials.port, new THREE.CircleGeometry(r - 0.35, 40), { x, y, z: z + 0.05 })
  const spacing = 0.55
  for (let row = -6; row <= 6; row += 1) {
    for (let column = -6; column <= 6; column += 1) {
      const offsetX = column * spacing + (row % 2 ? spacing / 2 : 0)
      const offsetY = row * spacing * 0.866
      if (Math.hypot(offsetX, offsetY) > r - 0.9) continue
      bin.add(grille, new THREE.CircleGeometry(0.16, 8), { x: x + offsetX, y: y + offsetY, z: z + 0.1 })
    }
  }
}

function addGimbal(bin, materials, gimbal, x, y, z) {
  const size = gimbal.size
  const shell = materials.metal('#d8d8dc', 0.25)
  bin.add(shell, extrude(roundedRectShape(size, size, size * 0.2), 2.4, 0.4), { x, y, z })
  bin.add(materials.lensGlass, plate(roundedRectShape(size - 5, size - 5, size * 0.14)), { x, y, z: z + 2.4 + LAYER })
  bin.add(shell, new RoundedBoxGeometry(size - 7, 4.4, 1.5, 3, 0.6), { x, y: y + size / 2 - 5.2, z: z + 2.4 + 0.75 })
  addLens(bin, materials, { x, y: y - 2.6, z: z + 2.4, r: size * 0.24, height: 1.6 })
}

function addCamera(bin, materials, camera, surface) {
  const cx = camera.x ?? 0
  const cy = surface.height / 2 - (camera.fromTop ?? 25)
  const raise = camera.raise ?? 1.6
  const island = materials.island || materials.glass
  let top = 0

  if (camera.shape === 'rect') {
    const bevel = Math.min(0.45, raise * 0.4)
    const radius = Math.max(bevel + 0.2, camera.radius ?? 4)
    const trim = materials.ring ? 1.1 : 0
    if (trim) {
      bin.add(materials.ring, extrude(
        roundedRectShape(camera.width - bevel * 2, camera.height - bevel * 2, radius - bevel),
        raise * 0.72,
        bevel
      ), { x: cx, y: cy })
    }
    bin.add(island, extrude(
      roundedRectShape(camera.width - trim - bevel * 2, camera.height - trim - bevel * 2, Math.max(bevel + 0.1, radius - trim - bevel)),
      raise,
      bevel
    ), { x: cx, y: cy })
    top = raise
  } else if (camera.shape === 'circle') {
    bin.add(island, roundPlateau(camera.r, raise, 0.5), { x: cx, y: cy })
    if (materials.ring) {
      bin.add(materials.ring, new THREE.TorusGeometry(camera.r - 0.35, 0.75, 12, 72), { x: cx, y: cy, z: raise - 0.2 })
    }
    top = raise
  } else if (camera.shape === 'octagon') {
    const bevel = 0.45
    const rotation = Math.PI / 8
    if (materials.ring) {
      const trim = camera.trim ?? 1.5
      bin.add(materials.ring, extrude(polygonShape(camera.r - bevel, 8, rotation), raise * 0.6, bevel), { x: cx, y: cy })
      bin.add(island, extrude(polygonShape(camera.r - trim - bevel, 8, rotation), raise, bevel), { x: cx, y: cy })
    } else {
      bin.add(island, extrude(polygonShape(camera.r - bevel, 8, rotation), raise, bevel), { x: cx, y: cy })
    }
    top = raise
  }

  for (const lens of camera.lenses ?? []) {
    addLens(bin, materials, { x: cx + lens.x, y: cy + lens.y, z: top, r: lens.r, height: lens.h ?? 1 })
  }
  if (camera.flash) {
    const { x, y, r, w, h, ring } = camera.flash
    addFlash(bin, materials, { x: cx + x, y: cy + y, z: top + LAYER, r, w, h, ring })
  }
  if (camera.speaker) {
    const { x, y, r } = camera.speaker
    addSpeaker(bin, materials, { x: cx + x, y: cy + y, z: top + LAYER, r })
  }
  if (camera.mic) {
    bin.add(materials.port, new THREE.CircleGeometry(0.55, 16), { x: cx + camera.mic.x, y: cy + camera.mic.y, z: top + LAYER })
  }
  for (const sensor of camera.sensors ?? []) {
    addSensor(bin, materials, { x: cx + sensor.x, y: cy + sensor.y, z: top + LAYER, r: sensor.r })
  }
  if (camera.badge) {
    const badge = camera.badge
    bin.add(materials.accent(badge.color), plate(roundedRectShape(badge.w, badge.h, badge.radius ?? 1)), {
      x: cx + badge.x,
      y: cy + badge.y,
      z: top + LAYER * 2
    })
  }
  if (camera.display) {
    const display = camera.display
    const geometry = setUvRect(plate(roundedRectShape(display.w, display.h, display.radius ?? 3)), -display.w / 2, -display.h / 2, display.w, display.h)
    bin.add(materials.screen(display, display.w / display.h), geometry, {
      x: cx + display.x,
      y: cy + display.y,
      z: top + LAYER * 2
    })
  }
  if (camera.pill) {
    const pill = camera.pill
    const pillTop = 0.5
    bin.add(materials.glass, extrude(roundedRectShape(pill.w, pill.h, pill.radius ?? pill.h / 2), pillTop, 0.15), {
      x: cx + pill.x,
      y: cy + pill.y
    })
    addFlash(bin, materials, { x: cx + pill.x - pill.w / 4, y: cy + pill.y, z: pillTop + LAYER, r: 1.7 })
    addSensor(bin, materials, { x: cx + pill.x + pill.w / 4, y: cy + pill.y, z: pillTop + LAYER, r: 1.4 })
  }
  if (camera.window) {
    const window = camera.window
    bin.add(materials.accent(window.color, { roughness: 0.2, emissive: window.color, emissiveIntensity: 0.3 }), plate(roundedRectShape(window.w, window.h, window.radius ?? 2)), {
      x: cx + window.x,
      y: cy + window.y,
      z: top + LAYER * 2
    })
  }
  if (camera.gimbal) {
    addGimbal(bin, materials, camera.gimbal, cx + camera.gimbal.x, cy + camera.gimbal.y, top)
  }
  for (const extra of camera.extras ?? []) {
    if (extra.kind === 'flash') addFlash(bin, materials, { x: extra.x, y: extra.y, z: LAYER, r: extra.r, ring: extra.ring })
    else if (extra.kind === 'sensor') addSensor(bin, materials, { x: extra.x, y: extra.y, z: LAYER, r: extra.r })
    else if (extra.kind === 'mic') bin.add(materials.port, new THREE.CircleGeometry(0.55, 16), { x: extra.x, y: extra.y, z: LAYER })
  }
}

function addFanRing(bin, materials, ring) {
  const tube = 1.5
  const glow = { roughness: 0.25, metalness: 0.6, emissive: ring.color, emissiveIntensity: 0.25 }
  bin.add(materials.accent(ring.color, glow), new THREE.TorusGeometry(ring.r, tube, 12, 72), {
    x: ring.x,
    y: ring.y,
    z: tube * 0.4
  })
  bin.add(materials.metal('#b9bcc4', 0.22), new THREE.CircleGeometry(ring.r - tube, 72), { x: ring.x, y: ring.y, z: LAYER * 2 })
  bin.add(materials.accent(ring.color, glow), new THREE.CircleGeometry(2.2, 24), { x: ring.x, y: ring.y, z: LAYER * 4 })
}

function addCutout(bin, materials, cutout, surfaceHeight, z) {
  if (!cutout || cutout.type === 'none') return
  const y = surfaceHeight / 2 - (cutout.fromTop ?? 7.5)
  const x = cutout.x ?? 0
  if (cutout.type === 'punch') {
    const r = cutout.r ?? 1.7
    bin.add(materials.glass, new THREE.CircleGeometry(r, 28), { x, y, z })
    bin.add(materials.lensCore, new THREE.CircleGeometry(r * 0.45, 20), { x, y, z: z + LAYER })
  } else if (cutout.type === 'pill') {
    const width = cutout.width ?? 12
    const height = cutout.height ?? 3.6
    bin.add(materials.glass, plate(roundedRectShape(width, height, height / 2)), { x, y, z })
  } else if (cutout.type === 'triple') {
    const spread = cutout.spread ?? 7
    for (const offset of [-spread, 0, spread]) {
      bin.add(materials.glass, new THREE.CircleGeometry(cutout.r ?? 1.5, 24), { x: x + offset, y, z })
    }
  }
}

function addButtons(bin, materials, buttons, { width, thickness }) {
  for (const button of buttons) {
    const direction = button.side === 'left' ? -1 : 1
    const depth = button.flush ? 0.3 : 0.95
    const sink = button.flush ? 0.18 : 0.3
    const geometry = new RoundedBoxGeometry(depth, button.length, thickness * 0.36, 3, Math.min(0.3, depth * 0.45))
    bin.add(materials.frame, geometry, { x: direction * (width / 2 + depth / 2 - sink), y: button.y })
  }
}

function addPorts(bin, materials, ports, { height }) {
  if (!ports) return
  const face = { y: -height / 2 - LAYER, rx: Math.PI / 2 }
  if (ports.usb !== false) {
    bin.add(materials.port, plate(roundedRectShape(8.4, 2.6, 1.3)), face)
  }
  const hole = (x) => bin.add(materials.port, new THREE.CircleGeometry(0.6, 16), { ...face, x })
  if (ports.speaker === 'right' || ports.speaker === 'both') {
    for (let index = 0; index < 5; index += 1) hole(12 + index * 2.2)
  }
  if (ports.speaker === 'left' || ports.speaker === 'both') {
    for (let index = 0; index < 4; index += 1) hole(-12 - index * 2.2)
  }
  bin.add(materials.port, new THREE.CircleGeometry(0.5, 12), { ...face, x: -7.5 })
}

function addCoverScreen(bin, materials, design, { width, height, radius, outer }) {
  const cover = design.cover
  const bezel = design.bezel ?? 1.6
  const coverW = width - bezel * 2
  const fullH = height - bezel * 2
  const coverH = cover.height ? Math.min(cover.height, fullH) : fullH
  const centerY = height / 2 - bezel - coverH / 2
  const radii = cornerRadii(Math.max(0.3, radius - bezel), outer)
  const coverRadii = cover.height ? [radii[0], radii[1], SCREEN_CORNER, SCREEN_CORNER] : radii
  const geometry = setUvRect(plate(roundedRectShape(coverW, coverH, coverRadii)), -coverW / 2, -coverH / 2, coverW, coverH)
  bin.add(materials.screen(cover, coverW / coverH), geometry, { y: centerY, z: LAYER * 2 })
  addCutout(bin, materials, cover.cutout, height, LAYER * 3)
}

function createBackSurface(materials, design, { width, height, radius, panelIndex, outer }) {
  const group = new THREE.Group()
  group.rotation.y = Math.PI
  const bin = new PartsBin()
  const radii = cornerRadii(radius, outer)
  const geometry = setUvRect(plate(roundedRectShape(width, height, radii)), -width / 2, -height / 2, width, height)
  bin.add(materials.back, geometry)

  const band = design.back.band
  if (band) {
    bin.add(
      materials.accent(band.color, { roughness: 0.3 }),
      plate(roundedRectShape(width, band.height, [0, 0, radii[2], radii[3]])),
      { y: -height / 2 + band.height / 2, z: LAYER }
    )
  }
  if (design.camera && (design.camera.panel ?? 0) === panelIndex) {
    addCamera(bin, materials, design.camera, { width, height })
  }
  if (design.fanRing && panelIndex === 0) addFanRing(bin, materials, design.fanRing)
  if (design.cover && design.cover.panel === panelIndex) {
    addCoverScreen(bin, materials, design, { width, height, radius, outer })
  }
  bin.build(group)
  return group
}

function buildSlab(design, materials) {
  const { width, height, thickness, radius, edge } = design.body
  const bevel = edge === 'round' ? Math.min(thickness * 0.3, 2.4) : 0.7
  const group = new THREE.Group()
  const bin = new PartsBin()

  bin.add(
    materials.frame,
    extrudeCentered(roundedRectShape(width - bevel * 2, height - bevel * 2, Math.max(0.2, radius - bevel)), thickness, bevel)
  )

  const inset = bevel + 0.3
  const glassW = width - inset * 2
  const glassH = height - inset * 2
  const glassR = Math.max(0.2, radius - inset)
  bin.add(materials.glass, plate(roundedRectShape(glassW, glassH, glassR)), { z: thickness / 2 + LAYER })

  const bezel = design.bezel ?? 1.5
  const screenW = glassW - bezel * 2
  const screenH = glassH - bezel * 2
  const screenGeometry = setUvRect(
    plate(roundedRectShape(screenW, screenH, Math.max(0.2, glassR - bezel))),
    -screenW / 2,
    -screenH / 2,
    screenW,
    screenH
  )
  bin.add(materials.screen(design.screen, screenW / screenH), screenGeometry, { z: thickness / 2 + LAYER * 2 })
  addCutout(bin, materials, design.cutout, height, thickness / 2 + LAYER * 3)

  const back = createBackSurface(materials, design, {
    width: glassW,
    height: glassH,
    radius: glassR,
    panelIndex: 0,
    outer: 'all'
  })
  back.position.z = -(thickness / 2 + LAYER)
  group.add(back)

  addButtons(bin, materials, design.buttons ?? [], { width, thickness })
  addPorts(bin, materials, design.ports, { height })
  bin.build(group)
  return group
}

function buildPanel(design, materials, context) {
  const { index, count, axis, panelW, panelH, thickness, radius, center, inner, creases } = context
  const last = count - 1
  const bevel = 0.45
  const outerFront = axis === 'x'
    ? (index === 0 ? 'left' : index === last ? 'right' : 'none')
    : (index === 0 ? 'top' : index === last ? 'bottom' : 'none')
  const outerBack = axis === 'x'
    ? (index === 0 ? 'right' : index === last ? 'left' : 'none')
    : outerFront

  const panel = new THREE.Group()
  const bin = new PartsBin()

  const bodyRadii = cornerRadii(radius, outerFront).map((value) => Math.max(bevel + 0.05, value - bevel))
  bin.add(
    materials.frame,
    extrudeCentered(roundedRectShape(panelW - bevel * 2, panelH - bevel * 2, bodyRadii), thickness, bevel)
  )

  const inset = bevel + 0.3
  const glassRadius = Math.max(0.2, radius - inset)
  const bezel = design.bezel ?? 1.6
  const hingeMin = axis === 'x' ? index > 0 : index < last
  const hingeMax = axis === 'x' ? index < last : index > 0
  // 铰链一侧的玻璃和屏幕一直铺到折线，相邻两块在折线处对接，内屏中间不留边框。
  const frontRect = (pad) => {
    const min = hingeMin ? 0 : pad
    const max = hingeMax ? 0 : -pad
    return axis === 'x'
      ? { minX: -panelW / 2 + min, maxX: panelW / 2 + max, minY: -panelH / 2 + pad, maxY: panelH / 2 - pad }
      : { minX: -panelW / 2 + pad, maxX: panelW / 2 - pad, minY: -panelH / 2 + min, maxY: panelH / 2 + max }
  }
  const frontShape = (rect, cornerRadius) => {
    const radii = [...cornerRadii(cornerRadius, outerFront)]
    if (axis === 'x') {
      if (hingeMin) { radii[0] = 0; radii[3] = 0 }
      if (hingeMax) { radii[1] = 0; radii[2] = 0 }
    } else {
      if (hingeMin) { radii[2] = 0; radii[3] = 0 }
      if (hingeMax) { radii[0] = 0; radii[1] = 0 }
    }
    return roundedRectShape(rect.maxX - rect.minX, rect.maxY - rect.minY, radii)
  }
  const placement = (rect, z) => ({
    x: (rect.minX + rect.maxX) / 2,
    y: (rect.minY + rect.maxY) / 2,
    z
  })

  const glassRect = frontRect(inset)
  bin.add(materials.glass, plate(frontShape(glassRect, glassRadius)), placement(glassRect, thickness / 2 + LAYER))

  const screenRect = frontRect(inset + bezel)
  const screenPlace = placement(screenRect, thickness / 2 + LAYER * 2)
  const piece = setUvRect(
    plate(frontShape(screenRect, Math.max(0.3, glassRadius - bezel))),
    inner.minX - center.x - screenPlace.x,
    inner.minY - center.y - screenPlace.y,
    inner.width,
    inner.height
  )
  bin.add(materials.screen(design.screen, inner.width / inner.height, creases), piece, screenPlace)

  const cutout = design.innerCutout
  if (cutout && cutout.panel === index) {
    bin.add(materials.glass, new THREE.CircleGeometry(cutout.r, 28), { x: cutout.x, y: cutout.y, z: thickness / 2 + LAYER * 3 })
    bin.add(materials.lensCore, new THREE.CircleGeometry(cutout.r * 0.45, 20), { x: cutout.x, y: cutout.y, z: thickness / 2 + LAYER * 4 })
  }

  const back = createBackSurface(materials, design, {
    width: panelW - inset * 2,
    height: panelH - inset * 2,
    radius: glassRadius,
    panelIndex: index,
    outer: outerBack
  })
  back.position.z = -(thickness / 2 + LAYER)
  panel.add(back)

  addButtons(
    bin,
    materials,
    (design.buttons ?? []).filter((button) => (button.panel ?? 0) === index),
    { width: panelW, thickness }
  )
  if ((design.ports?.panel ?? 0) === index) addPorts(bin, materials, design.ports, { height: panelH })
  bin.build(panel)
  return panel
}

function buildFoldable(design, materials) {
  const fold = design.fold
  const axis = fold.type === 'flip' ? 'y' : 'x'
  const count = fold.type === 'tri' ? 3 : 2
  const panelW = fold.panelWidth
  const panelH = axis === 'y' ? fold.panelHeight : fold.height
  const thickness = fold.thickness
  const span = axis === 'y' ? panelH : panelW
  const step = span
  const total = count * span
  const staticIndex = fold.type === 'tri' ? 1 : count - 1
  const outerPad = 0.75 + (design.bezel ?? 1.6)
  const inner = axis === 'x'
    ? { minX: -total / 2 + outerPad, minY: -panelH / 2 + outerPad, width: total - outerPad * 2, height: panelH - outerPad * 2 }
    : { minX: -panelW / 2 + outerPad, minY: -total / 2 + outerPad, width: panelW - outerPad * 2, height: total - outerPad * 2 }

  const offsetOf = (index) => (index - (count - 1) / 2) * step
  const towardStatic = (index) => Math.sign(offsetOf(staticIndex) - offsetOf(index))
  const lines = []
  for (let index = 0; index < count; index += 1) {
    if (index === staticIndex) continue
    const along = offsetOf(index) + towardStatic(index) * step / 2
    lines.push(axis === 'x'
      ? (along - inner.minX) / inner.width
      : (-along - inner.minY) / inner.height)
  }
  const creases = {
    axis,
    lines,
    width: CREASE_HALF_WIDTH / (axis === 'x' ? inner.width : inner.height),
    strength: CREASE_STRENGTH
  }

  // 转轴放在屏幕面上方：合上后两块屏幕面对面留一条细缝，不会互相穿过。
  const screenZ = thickness / 2 + LAYER * 2
  const foldZ = screenZ + FOLD_CLEARANCE
  // 三折外侧那块要盖过已经合上的那块，轴位要抬到整叠厚度之上。
  const wrapZ = (2 * foldZ + thickness / 2 + LAYER + WRAP_CLEARANCE + screenZ) / 2

  const group = new THREE.Group()
  const hinges = []
  for (let index = 0; index < count; index += 1) {
    const offset = offsetOf(index)
    const center = axis === 'x' ? new THREE.Vector3(offset, 0, 0) : new THREE.Vector3(0, -offset, 0)
    const panel = buildPanel(design, materials, {
      index,
      count,
      axis,
      panelW,
      panelH,
      thickness,
      radius: fold.radius,
      center,
      inner,
      creases
    })
    if (index === staticIndex) {
      panel.position.copy(center)
      group.add(panel)
      continue
    }
    const direction = towardStatic(index)
    const wraps = fold.type === 'tri' && index === 0
    const pivotZ = wraps ? wrapZ : foldZ
    const pivotPosition = axis === 'x'
      ? new THREE.Vector3(center.x + direction * step / 2, 0, pivotZ)
      : new THREE.Vector3(0, center.y - direction * step / 2, pivotZ)
    const pivot = new THREE.Group()
    pivot.position.copy(pivotPosition)
    const content = new THREE.Group()
    content.position.copy(center).sub(pivotPosition)
    content.add(panel)
    pivot.add(content)
    group.add(pivot)
    hinges.push({ pivot, rotationAxis: axis === 'x' ? 'y' : 'x', rotationSign: direction, wraps })
  }

  const smooth = (from, to, value) => {
    const t = Math.min(1, Math.max(0, (value - from) / (to - from)))
    return t * t * (3 - 2 * t)
  }
  group.userData.setFold = (progress) => {
    for (const hinge of hinges) {
      // 三折先合内侧那块，再把外侧那块盖上去，两块外板不会在半空中交叉。
      const turn = fold.type !== 'tri' ? progress : hinge.wraps ? smooth(0.5, 1, progress) : smooth(0, 0.5, progress)
      hinge.pivot.rotation[hinge.rotationAxis] = hinge.rotationSign * Math.PI * turn
    }
  }
  group.userData.setFold(0)
  return group
}

/**
 * 按机型规格构建 3D 手机模型：金属中框、玻璃与屏幕、背板、镜头模组、按键与接口。
 * 返回的 Group 带有 userData.foldable / setFold / recenter，供页面控制折叠与取景。
 */
export function buildPhoneModel(phone) {
  const design = getPhoneDesign(phone.slug)
  const materials = createMaterials(design)
  const content = design.fold ? buildFoldable(design, materials) : buildSlab(design, materials)
  const holder = new THREE.Group()
  holder.add(content)
  const root = new THREE.Group()
  root.add(holder)

  const bounds = new THREE.Box3().setFromObject(root)
  const size = bounds.getSize(new THREE.Vector3())
  content.scale.setScalar(SCENE_SIZE / Math.max(size.x, size.y, size.z))

  const center = new THREE.Vector3()
  const recenter = () => {
    const rotation = root.rotation.clone()
    root.rotation.set(0, 0, 0)
    root.updateMatrixWorld(true)
    const box = new THREE.Box3().setFromObject(holder)
    root.rotation.copy(rotation)
    root.updateMatrixWorld(true)
    holder.position.sub(box.getCenter(center))
    return box.getSize(new THREE.Vector3())
  }

  let fold = 0
  const turn = design.fold?.type === 'flip' ? Math.PI : 0
  root.userData = {
    foldable: Boolean(design.fold),
    materials: materials.created,
    setFold(value) {
      fold = Math.min(1, Math.max(0, value))
      content.userData.setFold?.(fold)
      root.rotation.z = turn * fold
    },
    getFold: () => fold,
    recenter
  }
  recenter()
  return root
}

/** 递归释放模型相关的几何体、材质与纹理资源。 */
export function disposePhoneModel(object) {
  if (!object) return
  object.userData.release?.()
  object.traverse((child) => {
    if (child.geometry) child.geometry.dispose()
    if (child.material) {
      const materials = Array.isArray(child.material) ? child.material : [child.material]
      for (const material of materials) {
        for (const key of Object.keys(material)) {
          const value = material[key]
          if (value && value.isTexture) value.dispose()
        }
        material.dispose()
      }
    }
  })
  for (const material of object.userData?.materials ?? []) material.dispose()
}
