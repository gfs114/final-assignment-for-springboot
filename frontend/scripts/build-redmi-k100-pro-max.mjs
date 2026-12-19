// 重新生成 REDMI K100 Pro Max 的 3D 模型（GLB）。
//
// 依据小米官网参数（163.49 x 77.94 x 8.45 mm）与官网图片建模，单位为毫米：
// 直边金属中框、2.5D 背板、左上横向大圆角矩形 DECO、2x2 镜头与闪光灯、
// 右侧 Bose 扬声器圆环、底部 REDMI 标识、直屏与居中挖孔前摄。
//
// 用法（在 frontend 目录下）：
//   node scripts/build-redmi-k100-pro-max.mjs [--out <glb 路径>]
//
// 贴图：屏幕自发光贴图沿用 public/models/annual/redmi-k100-pro-max-Wallpaper.jpg，
// 标识与扬声器字样由 render-redmi-decals.ps1 渲染后内嵌进 GLB。

import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
import * as THREE from 'three'
import { GLTFExporter } from 'three/addons/exporters/GLTFExporter.js'
import { RoundedBoxGeometry } from 'three/addons/geometries/RoundedBoxGeometry.js'
import { mergeGeometries, mergeVertices, toCreasedNormals } from 'three/addons/utils/BufferGeometryUtils.js'

// GLTFExporter 在 Node 里只会用到 FileReader（读取 Blob），这里补一个最小实现。
class NodeFileReader {
  readAsArrayBuffer(blob) {
    blob.arrayBuffer().then((buffer) => {
      this.result = buffer
      if (typeof this.onloadend === 'function') this.onloadend()
    })
  }

  readAsDataURL(blob) {
    blob.arrayBuffer().then((buffer) => {
      this.result = `data:${blob.type || 'application/octet-stream'};base64,${Buffer.from(buffer).toString('base64')}`
      if (typeof this.onloadend === 'function') this.onloadend()
    })
  }
}
globalThis.FileReader = NodeFileReader

const here = path.dirname(fileURLToPath(import.meta.url))
const args = process.argv.slice(2)
const outArg = args.indexOf('--out')
const outputPath = path.resolve(outArg >= 0 ? args[outArg + 1] : path.join(here, '../public/models/annual/redmi-k100-pro-max.glb'))
const wallpaperPath = path.join(here, '../public/models/annual/redmi-k100-pro-max-Wallpaper.jpg')

// ---------------------------------------------------------------- 尺寸（毫米）

const W = 77.94
const H = 163.49
const T = 8.45
const R = 9.0
const FRONT_Z = -T / 2
const BACK_Z = T / 2
const GLASS_INSET = 1.0

const SCREEN_W = 73.3
const SCREEN_H = 159.0
const SCREEN_R = 7.2

const ISLAND = { w: 69, h: 43.5, r: 8.6, topGap: 3.6, lift: 2.0, bevel: 0.55 }
const ISLAND_Y = H / 2 - ISLAND.topGap - ISLAND.h / 2
const ISLAND_TOP = BACK_Z + ISLAND.lift

const LENS_RING = 7.5
const LENS_GLASS = 6.55
const COL_LEFT = -21.05
const COL_MID = -3.35
const ROW_TOP = H / 2 - 16.4
const ROW_BOTTOM = H / 2 - 34.3
const SPEAKER = { x: 19.45, y: (ROW_TOP + ROW_BOTTOM) / 2, r: 10.9 }
const LOGO_Y = -45

// ---------------------------------------------------------------- 材质

const standard = (name, options) => new THREE.MeshStandardMaterial({ name, ...options })
const physical = (name, options) => new THREE.MeshPhysicalMaterial({ name, ...options })

const M = {
  frame: standard('Frame', { color: '#7a2f3d', metalness: 0.9, roughness: 0.36 }),
  button: standard('Button', { color: '#843544', metalness: 0.9, roughness: 0.28 }),
  antenna: standard('Antenna', { color: '#642430', metalness: 0.1, roughness: 0.65 }),
  backGlass: physical('BackGlass', { color: '#7a303c', metalness: 0.1, roughness: 0.58, clearcoat: 0.18, clearcoatRoughness: 0.5 }),
  island: standard('Island', { color: '#833644', metalness: 0.6, roughness: 0.5 }),
  polished: standard('Polished', { color: '#b76574', metalness: 0.95, roughness: 0.2 }),
  speakerDisc: standard('SpeakerDisc', { color: '#8f4351', metalness: 0.7, roughness: 0.4 }),
  speakerDecal: standard('SpeakerDecal', { color: '#1a090d', metalness: 0.3, roughness: 0.5, transparent: true }),
  logo: standard('LogoDecal', { color: '#d59aa5', metalness: 0.85, roughness: 0.28, transparent: true }),
  lensGlass: physical('LensGlass', { color: '#050608', metalness: 0, roughness: 0.04, clearcoat: 1, clearcoatRoughness: 0.03 }),
  lensBarrel: standard('LensBarrel', { color: '#1a1d24', metalness: 0.8, roughness: 0.35 }),
  lensCavity: standard('LensCavity', { color: '#020305', metalness: 0, roughness: 0.1 }),
  lensIris: standard('LensIris', { color: '#0e1422', metalness: 0.5, roughness: 0.25 }),
  lensCoating: physical('LensCoating', { color: '#0b1636', metalness: 0.5, roughness: 0.1, iridescence: 1, iridescenceIOR: 1.6, iridescenceThicknessMinimum: 180, iridescenceThicknessMaximum: 420 }),
  lensCore: standard('LensCore', { color: '#02040a', metalness: 0.4, roughness: 0.05 }),
  lensGlint: standard('LensGlint', { color: '#9db4e6', metalness: 0, roughness: 0.2, emissive: '#6f8fd0', emissiveIntensity: 0.35 }),
  flash: standard('Flash', { color: '#f3e2b4', metalness: 0, roughness: 0.35, emissive: '#e8c98a', emissiveIntensity: 0.25 }),
  flashCore: standard('FlashCore', { color: '#fff6dc', metalness: 0, roughness: 0.3, emissive: '#ffe9b0', emissiveIntensity: 0.7 }),
  frontGlass: physical('FrontGlass', { color: '#030304', metalness: 0, roughness: 0.05, clearcoat: 1, clearcoatRoughness: 0.03 }),
  // 运行时屏幕材质不做色调映射，高光过强会直接过曝遮住桌面内容，所以屏幕的反光要克制。
  wallpaper: physical('Wallpaper', { color: '#000000', metalness: 0, roughness: 0.32, clearcoat: 0.4, clearcoatRoughness: 0.3, emissive: '#ffffff' }),
  port: standard('Port', { color: '#0a0a0c', metalness: 0.3, roughness: 0.6 }),
}

// ---------------------------------------------------------------- 几何工具

function roundedRect(w, h, r) {
  const s = new THREE.Shape()
  const x = -w / 2
  const y = -h / 2
  s.moveTo(x + r, y)
  s.lineTo(x + w - r, y)
  s.absarc(x + w - r, y + r, r, -Math.PI / 2, 0, false)
  s.lineTo(x + w, y + h - r)
  s.absarc(x + w - r, y + h - r, r, 0, Math.PI / 2, false)
  s.lineTo(x + r, y + h)
  s.absarc(x + r, y + h - r, r, Math.PI / 2, Math.PI, false)
  s.lineTo(x, y + r)
  s.absarc(x + r, y + r, r, Math.PI, Math.PI * 1.5, false)
  return s
}

function circleShape(radius, hole = 0) {
  const s = new THREE.Shape()
  s.absarc(0, 0, radius, 0, Math.PI * 2, false)
  if (hole > 0) {
    const h = new THREE.Path()
    h.absarc(0, 0, hole, 0, Math.PI * 2, true)
    s.holes.push(h)
  }
  return s
}

// 把轮廓沿 z 拉伸成带圆角边的实体，z0..z1 为总厚度范围，壁面保持在原始轮廓上。
function slab(shape, z0, z1, bevel = 0, curveSegments = 20, bevelSegments = 5) {
  const geo = new THREE.ExtrudeGeometry(shape, {
    depth: z1 - z0 - bevel * 2,
    steps: 1,
    curveSegments,
    bevelEnabled: bevel > 0,
    bevelSize: bevel,
    bevelThickness: bevel,
    bevelOffset: -bevel,
    bevelSegments,
  })
  geo.translate(0, 0, z0 + bevel)
  return flatCaps(toCreasedNormals(geo, 0.62))
}

// 折痕法线会把顶面边缘的法线带偏，大三角面上会出现不均匀的明暗，这里把顶面/底面改回平面法线。
function flatCaps(geo) {
  const pos = geo.attributes.position
  const nor = geo.attributes.normal
  const caps = geo.groups[0]
  if (!caps) return geo
  for (let i = caps.start; i < caps.start + caps.count; i += 3) {
    const nz = (pos.getX(i + 1) - pos.getX(i)) * (pos.getY(i + 2) - pos.getY(i)) - (pos.getY(i + 1) - pos.getY(i)) * (pos.getX(i + 2) - pos.getX(i))
    for (let j = i; j < i + 3; j++) nor.setXYZ(j, 0, 0, nz >= 0 ? 1 : -1)
  }
  return geo
}

const parts = new Map()
function add(material, geo, { x = 0, y = 0, z = 0, rx = 0, ry = 0, rz = 0 } = {}) {
  const g = geo.index ? geo.toNonIndexed() : geo
  g.applyMatrix4(
    new THREE.Matrix4().compose(
      new THREE.Vector3(x, y, z),
      new THREE.Quaternion().setFromEuler(new THREE.Euler(rx, ry, rz)),
      new THREE.Vector3(1, 1, 1),
    ),
  )
  if (!parts.has(material)) parts.set(material, [])
  parts.get(material).push(g)
}

const disc = (radius, segments = 48) => new THREE.CircleGeometry(radius, segments)
const annulus = (inner, outer, segments = 48) => new THREE.RingGeometry(inner, outer, segments)
const arc = (inner, outer, start, length, segments = 24) => new THREE.RingGeometry(inner, outer, segments, 1, start, length)

// glTF 以 v=0 对应图片顶部，而导出器按原样写出 UV，所以贴花需要把 v 翻过来。
function flipV(geo) {
  const uv = geo.attributes.uv
  for (let i = 0; i < uv.count; i++) uv.setY(i, 1 - uv.getY(i))
  return geo
}

// ---------------------------------------------------------------- 机身

// 中框：直边 + 上下圆角过渡。
add('frame', slab(roundedRect(W, H, R), FRONT_Z + 0.5, BACK_Z - 0.825, 1.0, 24, 6))
// 正面玻璃与 2.5D 背板。
add('frontGlass', slab(roundedRect(W - GLASS_INSET * 2, H - GLASS_INSET * 2, R - GLASS_INSET), FRONT_Z, FRONT_Z + 0.5, 0.18, 24, 3))
add('backGlass', slab(roundedRect(W - GLASS_INSET * 2, H - GLASS_INSET * 2, R - GLASS_INSET), BACK_Z - 1.3, BACK_Z, 0.8, 24, 6))

// 屏幕：朝向 -z，UV 保证正面观看时不镜像、贴图顶部朝上。
{
  const geo = new THREE.ShapeGeometry(roundedRect(SCREEN_W, SCREEN_H, SCREEN_R), 20)
  geo.rotateY(Math.PI)
  const pos = geo.attributes.position
  const uv = geo.attributes.uv
  for (let i = 0; i < pos.count; i++) uv.setXY(i, 0.5 - pos.getX(i) / SCREEN_W, 0.5 - pos.getY(i) / SCREEN_H)
  add('wallpaper', geo, { z: FRONT_Z - 0.05 })
}
// 居中挖孔前摄与听筒缝。
add('lensGlass', disc(1.55, 32), { y: H / 2 - 6.8, z: FRONT_Z - 0.1, ry: Math.PI })
add('port', new THREE.PlaneGeometry(11, 0.4), { y: H / 2 - 1.62, z: FRONT_Z - 0.05, ry: Math.PI })

// 侧键（从背面看在左侧）。
const SIDE_Z = -0.16
add('button', new RoundedBoxGeometry(1.0, 22.5, 2.4, 4, 0.45), { x: -W / 2 - 0.05, y: H / 2 - 51, z: SIDE_Z })
add('button', new RoundedBoxGeometry(1.0, 10.8, 2.4, 4, 0.45), { x: -W / 2 - 0.05, y: H / 2 - 74.6, z: SIDE_Z })

// 天线隔断条。
const sideHeight = T - 0.5 - 0.825 - 2.0
for (const sx of [-1, 1]) {
  for (const y of [H / 2 - 32, -H / 2 + 34]) {
    add('antenna', new THREE.BoxGeometry(0.12, 0.9, sideHeight), { x: sx * (W / 2 - 0.01), y, z: SIDE_Z })
  }
}
for (const sy of [-1, 1]) {
  for (const x of [-W / 2 + 13, W / 2 - 13]) {
    add('antenna', new THREE.BoxGeometry(0.9, 0.12, sideHeight), { x, y: sy * (H / 2 - 0.01), z: SIDE_Z })
  }
}

// 底部：Type-C 接口、扬声器开孔、麦克风；顶部：麦克风。
{
  const bottom = { y: -H / 2 - 0.03, z: SIDE_Z, rx: Math.PI / 2 }
  add('port', new THREE.ShapeGeometry(roundedRect(8.6, 2.7, 1.35), 12), { ...bottom, x: 0 })
  for (let i = 0; i < 5; i++) add('port', disc(0.6, 16), { ...bottom, x: 12 + i * 2.2 })
  add('port', disc(0.55, 16), { ...bottom, x: -10 })
  add('port', disc(0.55, 16), { x: 14, y: H / 2 + 0.03, z: SIDE_Z, rx: -Math.PI / 2 })
}

// ---------------------------------------------------------------- 镜头模组

const islandGeo = mergeVertices(slab(roundedRect(ISLAND.w, ISLAND.h, ISLAND.r), BACK_Z - 0.4, ISLAND_TOP, ISLAND.bevel, 24, 4), 1e-4)
const islandMesh = new THREE.Mesh(islandGeo, [M.island, M.polished])
islandMesh.name = 'Island'
islandMesh.position.set(0, ISLAND_Y, 0)

function lensBase(cx, cy) {
  add('polished', slab(circleShape(LENS_RING, LENS_GLASS), ISLAND_TOP - 0.1, ISLAND_TOP + 0.5, 0.12, 80, 3), { x: cx, y: cy })
  add('lensGlass', disc(LENS_GLASS + 0.05, 64), { x: cx, y: cy, z: ISLAND_TOP + 0.12 })
  return ISLAND_TOP + 0.18
}

// 主摄：多层镜组，左上有一道月牙形高光。
{
  const [cx, cy] = [COL_LEFT, ROW_TOP]
  const z = lensBase(cx, cy)
  add('lensBarrel', annulus(4.9, 5.6, 64), { x: cx, y: cy, z })
  add('lensCavity', disc(4.9, 64), { x: cx, y: cy, z })
  add('lensIris', annulus(3.2, 4.4, 64), { x: cx, y: cy, z: z + 0.06 })
  add('lensCoating', disc(3.2, 64), { x: cx, y: cy, z: z + 0.06 })
  add('lensCore', disc(1.5, 48), { x: cx, y: cy, z: z + 0.12 })
  add('lensGlint', arc(2.2, 2.8, 1.9, 1.25), { x: cx, y: cy, z: z + 0.18 })
  add('lensGlint', disc(0.3, 16), { x: cx + 0.55, y: cy + 0.65, z: z + 0.18 })
}

// 超广角：小镜组。
{
  const [cx, cy] = [COL_MID, ROW_TOP]
  const z = lensBase(cx, cy)
  add('lensBarrel', annulus(2.0, 2.5, 48), { x: cx, y: cy, z })
  add('lensCavity', disc(2.0, 48), { x: cx, y: cy, z })
  add('lensCoating', disc(1.4, 48), { x: cx, y: cy, z: z + 0.06 })
  add('lensCore', disc(0.6, 32), { x: cx, y: cy, z: z + 0.12 })
  add('lensGlint', arc(0.85, 1.15, 1.9, 1.25), { x: cx, y: cy, z: z + 0.18 })
}

// 潜望长焦：圆形模组内的圆角矩形窗口。
{
  const [cx, cy] = [COL_LEFT, ROW_BOTTOM]
  const z = lensBase(cx, cy)
  add('lensBarrel', new THREE.ShapeGeometry(roundedRect(7.2, 5.8, 1.6), 10), { x: cx, y: cy, z })
  add('lensCavity', new THREE.ShapeGeometry(roundedRect(6.4, 5.0, 1.2), 10), { x: cx, y: cy, z: z + 0.06 })
  add('lensCoating', new THREE.ShapeGeometry(roundedRect(4.4, 3.2, 0.5), 8), { x: cx, y: cy, z: z + 0.12 })
  add('lensCore', new THREE.ShapeGeometry(roundedRect(2.6, 1.8, 0.3), 6), { x: cx, y: cy, z: z + 0.18 })
  add('lensGlint', new THREE.ShapeGeometry(roundedRect(1.6, 0.32, 0.16), 6), { x: cx - 1.0, y: cy + 1.05, z: z + 0.24 })
}

// 闪光灯。
{
  const [cx, cy] = [COL_MID, ROW_BOTTOM]
  const z = lensBase(cx, cy)
  add('lensBarrel', annulus(1.45, 1.85, 48), { x: cx, y: cy, z })
  add('flash', disc(1.45, 48), { x: cx, y: cy, z })
  add('flashCore', disc(0.65, 32), { x: cx, y: cy, z: z + 0.06 })
}

// Bose 扬声器：抛光外环 + 金属盘面 + 字样与网孔贴花。
{
  const { x, y, r } = SPEAKER
  add('polished', slab(circleShape(r, r - 0.8), ISLAND_TOP - 0.1, ISLAND_TOP + 0.4, 0.12, 96, 3), { x, y })
  add('speakerDisc', disc(r - 0.75, 96), { x, y, z: ISLAND_TOP + 0.1 })
  add('speakerDecal', flipV(disc(r - 0.85, 96)), { x, y, z: ISLAND_TOP + 0.16 })
}

// 底部 REDMI 标识。
add('logo', flipV(new THREE.PlaneGeometry(19, 4.6)), { y: LOGO_Y, z: BACK_Z + 0.05 })

// ---------------------------------------------------------------- 组装与导出

const root = new THREE.Group()
root.name = 'RedmiK100ProMax'
let triangles = 0
for (const [key, geos] of parts) {
  const merged = mergeVertices(geos.length > 1 ? mergeGeometries(geos, false) : geos[0], 1e-4)
  triangles += merged.index.count / 3
  const mesh = new THREE.Mesh(merged, M[key])
  mesh.name = M[key].name
  root.add(mesh)
}
root.add(islandMesh)
triangles += islandGeo.index.count / 3

const bounds = new THREE.Box3().setFromObject(root)
console.log('bounds (mm)', bounds.min.toArray().map((v) => +v.toFixed(2)), bounds.max.toArray().map((v) => +v.toFixed(2)))
console.log('triangles', Math.round(triangles))

const glb = await new Promise((resolve, reject) => {
  new GLTFExporter().parse(root, resolve, reject, { binary: true })
})

// ---------------------------------------------------------------- 贴图内嵌

function readGlb(input) {
  const buffer = Buffer.isBuffer(input) ? input : Buffer.from(input)
  const view = new DataView(buffer.buffer, buffer.byteOffset, buffer.byteLength)
  if (view.getUint32(0, true) !== 0x46546c67) throw new Error('not a GLB file')
  let offset = 12
  let json = null
  let bin = Buffer.alloc(0)
  while (offset < buffer.byteLength) {
    const length = view.getUint32(offset, true)
    const type = view.getUint32(offset + 4, true)
    const chunk = buffer.subarray(offset + 8, offset + 8 + length)
    if (type === 0x4e4f534a) json = JSON.parse(chunk.toString('utf8'))
    else if (type === 0x004e4942) bin = Buffer.from(chunk)
    offset += 8 + length
  }
  return { json, bin }
}

function writeGlb(json, bin) {
  let jsonChunk = Buffer.from(JSON.stringify(json), 'utf8')
  const jsonPad = (4 - (jsonChunk.length % 4)) % 4
  if (jsonPad) jsonChunk = Buffer.concat([jsonChunk, Buffer.alloc(jsonPad, 0x20)])
  const binPad = (4 - (bin.length % 4)) % 4
  const binChunk = binPad ? Buffer.concat([bin, Buffer.alloc(binPad)]) : bin
  const header = Buffer.alloc(12)
  header.writeUInt32LE(0x46546c67, 0)
  header.writeUInt32LE(2, 4)
  header.writeUInt32LE(12 + 8 + jsonChunk.length + 8 + binChunk.length, 8)
  const jsonHeader = Buffer.alloc(8)
  jsonHeader.writeUInt32LE(jsonChunk.length, 0)
  jsonHeader.writeUInt32LE(0x4e4f534a, 4)
  const binHeader = Buffer.alloc(8)
  binHeader.writeUInt32LE(binChunk.length, 0)
  binHeader.writeUInt32LE(0x004e4942, 4)
  return Buffer.concat([header, jsonHeader, jsonChunk, binHeader, binChunk])
}

function embedTextures(buffer, textures) {
  const { json, bin } = readGlb(buffer)
  const chunks = [bin]
  let offset = bin.length
  json.images = json.images || []
  json.textures = json.textures || []
  json.samplers = json.samplers || []

  for (const texture of textures) {
    const pad = (4 - (offset % 4)) % 4
    if (pad) {
      chunks.push(Buffer.alloc(pad))
      offset += pad
    }
    json.bufferViews.push({ buffer: 0, byteOffset: offset, byteLength: texture.data.length })
    chunks.push(texture.data)
    offset += texture.data.length
    json.samplers.push({ magFilter: 9729, minFilter: 9987, wrapS: texture.repeat ? 10497 : 33071, wrapT: texture.repeat ? 10497 : 33071 })
    json.images.push({ bufferView: json.bufferViews.length - 1, mimeType: texture.mimeType, name: texture.name })
    json.textures.push({ sampler: json.samplers.length - 1, source: json.images.length - 1, name: texture.name })
    const index = json.textures.length - 1
    const material = json.materials.find((m) => m.name === texture.material)
    if (!material) throw new Error(`material ${texture.material} not found`)
    if (texture.slot === 'emissive') {
      material.emissiveFactor = [1, 1, 1]
      material.emissiveTexture = { index }
    } else {
      material.pbrMetallicRoughness = material.pbrMetallicRoughness || {}
      material.pbrMetallicRoughness.baseColorTexture = { index }
      material.alphaMode = 'BLEND'
    }
  }

  const merged = Buffer.concat(chunks)
  json.buffers[0].byteLength = merged.length
  return writeGlb(json, merged)
}

// 贴花由 PowerShell + System.Drawing 渲染（Windows 自带字体）。
const decalDir = fs.mkdtempSync(path.join(os.tmpdir(), 'redmi-k100-decals-'))
try {
  execFileSync('powershell', ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', path.join(here, 'render-redmi-decals.ps1'), '-OutDir', decalDir], { stdio: 'inherit' })
  const output = embedTextures(glb, [
    { name: 'Wallpaper', material: 'Wallpaper', slot: 'emissive', mimeType: 'image/jpeg', data: fs.readFileSync(wallpaperPath) },
    { name: 'Logo', material: 'LogoDecal', slot: 'baseColor', mimeType: 'image/png', data: fs.readFileSync(path.join(decalDir, 'logo.png')) },
    { name: 'Speaker', material: 'SpeakerDecal', slot: 'baseColor', mimeType: 'image/png', data: fs.readFileSync(path.join(decalDir, 'speaker.png')) },
  ])
  fs.mkdirSync(path.dirname(outputPath), { recursive: true })
  fs.writeFileSync(outputPath, output)
  console.log(`wrote ${outputPath} (${(output.length / 1024).toFixed(0)} KB)`)
} finally {
  fs.rmSync(decalDir, { recursive: true, force: true })
}
