import { CanvasTexture, MathUtils, SRGBColorSpace } from 'three'
import { harmony, harmonyDock } from './foldHome.js'

const PANEL = 384
const HEIGHT = 816
const WIDTH = PANEL * 3

function surface(width) {
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = HEIGHT
  return canvas.getContext('2d')
}

// 只绘制一次远山与流光，折叠时沿山谷中心重新取景。
function wallpaper() {
  const ctx = surface(WIDTH)
  let seed = 818
  function random() {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0
    return seed / 4294967296
  }
  const sky = ctx.createLinearGradient(0, 0, 0, HEIGHT)
  sky.addColorStop(0, '#0c0a12')
  sky.addColorStop(0.55, '#211332')
  sky.addColorStop(1, '#08070e')
  ctx.fillStyle = sky
  ctx.fillRect(0, 0, WIDTH, HEIGHT)
  for (const side of [-1, 1]) {
    ctx.save()
    ctx.translate(WIDTH / 2, 0)
    ctx.scale(side, 1)
    ctx.globalCompositeOperation = 'lighter'
    for (let i = 0; i < 630; i++) {
      const t = i / 630
      const curl = Math.sin(27 * t) * 18 + Math.cos(49 * t) * 7
      const light = 0.4 + 0.6 * Math.cos(17 * t + side) ** 2
      ctx.beginPath()
      ctx.moveTo(-100, 523 + 72 * t)
      ctx.bezierCurveTo(196, 464 + 123 * t + curl, 171 + 312 * t, 210 + curl, 300 + 790 * t, -130 + 650 * t)
      ctx.strokeStyle = t < 0.23 ? '#e6dcff' : t < 0.62 ? '#ad7de8' : '#7b42da'
      ctx.globalAlpha = (0.018 + random() ** 4 * 0.16) * light
      ctx.lineWidth = 0.45 + random() ** 3 * 5
      ctx.stroke()
    }
    ctx.restore()
  }
  for (let layer = 0; layer < 6; layer++) {
    const base = 469 + layer * 48
    const ridge = x => base + Math.sin(x / 154 + layer * 1.3) * 24
      - 90 * (x / WIDTH - 0.5) ** 2 + 9 * Math.cos(x / 73 + layer)
    const shade = ctx.createLinearGradient(0, base - 40, 0, base + 65)
    shade.addColorStop(0, layer % 2 ? '#765594' : '#3f2a62')
    shade.addColorStop(0.4, '#211734')
    shade.addColorStop(1, '#090911')
    ctx.fillStyle = shade
    ctx.beginPath()
    ctx.moveTo(0, HEIGHT)
    for (let x = 0; x <= WIDTH; x += 2) ctx.lineTo(x, ridge(x) + random() * 3)
    ctx.lineTo(WIDTH, HEIGHT)
    ctx.fill()
    ctx.fillStyle = '#e6d9ff'
    for (let i = 0; i < 4200; i++) {
      const x = random() * WIDTH
      ctx.globalAlpha = random() * (0.5 - layer * 0.06)
      ctx.fillRect(x, ridge(x) + random() ** 3 * 46, random() * 2, 1)
    }
    ctx.globalAlpha = 1
  }
  return ctx.canvas
}

// 缓存整页和底栏。拖动关节时仅需合成少量图层，无需逐帧重画所有图标。
function paintHome(ctx, background, cards, dock, cover, inner, compact, outer) {
  const width = WIDTH - PANEL * inner
  ctx.fillStyle = '#0b0911'
  ctx.fillRect(0, 0, WIDTH, HEIGHT)
  ctx.drawImage(background, 0, 0, width, HEIGHT)
  ctx.globalAlpha = 1 - outer
  ctx.drawImage(cards, 0, 0, 2 * PANEL, HEIGHT, 0, 0, 2 * PANEL, HEIGHT)
  if (inner < 1) {
    const scale = 1 - inner * 0.18
    ctx.globalAlpha *= 1 - inner
    ctx.drawImage(cards, PANEL * 2, 0, PANEL, HEIGHT, PANEL * 2, HEIGHT * (1 - scale) / 2, PANEL * scale, HEIGHT * scale)
  }
  ctx.globalAlpha = 1 - outer
  ctx.drawImage(dock, (width - dock.width) / 2, 0)
  // 右翼越过直角后会遮住中板，左栏提前切换为完整的单屏桌面。
  if (compact > 0) {
    ctx.globalAlpha = compact
    ctx.drawImage(cover, 0, 0)
    ctx.globalAlpha = compact * outer
    ctx.fillStyle = '#050409'
    ctx.fillRect(0, 0, PANEL, HEIGHT)
  }
  ctx.globalAlpha = 1
  ctx.fillStyle = '#030308'
  ctx.beginPath()
  ctx.arc(PANEL / 2, 24, 10, 0, Math.PI * 2)
  ctx.fill()
}

export function createMateXtDisplay(scene) {
  const screens = []
  scene.traverse(part => {
    if (part.material?.name === 'silk') screens.push(part)
  })
  if (!screens.length) return null
  const ctx = surface(WIDTH + PANEL)
  const background = wallpaper()
  const texture = new CanvasTexture(ctx.canvas)
  texture.flipY = false
  texture.colorSpace = SRGBColorSpace
  texture.anisotropy = 4
  // GLB 将外屏与左侧内屏合并为同一网格。按法线分配图集，内屏前三格，外屏独占末格。
  for (const part of screens) {
    const { normal, uv } = part.geometry.attributes
    for (let i = 0; i < uv.count; i++) {
      const u = uv.getX(i)
      uv.setX(i, normal.getZ(i) > 0 ? (3 + u) / 4 : 0.75 * u)
    }
    uv.needsUpdate = true
    const material = part.material
    if (material.emissiveMap === texture) continue
    material.emissiveMap?.dispose()
    material.emissiveMap = texture
    material.toneMapped = false
  }
  const cover = surface(PANEL)
  const cards = surface(WIDTH)
  const dock = surface(700)
  let lastMinute = -1
  let previous = -1
  let previousCompact = -1
  let brightness = -1
  return function updateDisplay(inner, outer, now = new Date()) {
    const minute = now.toDateString() + now.getHours() + ':' + now.getMinutes()
    const timeChanged = minute !== lastMinute
    const amount = MathUtils.smootherstep(inner, 10, 90)
    const compact = MathUtils.smootherstep(inner, 93, 145)
    const light = MathUtils.smootherstep(outer, 16, 104)
    if (!timeChanged && amount === previous && compact === previousCompact && brightness === light) return false
    if (timeChanged) {
      cards.clearRect(0, 0, WIDTH, HEIGHT)
      harmony(cards, now, 3)
      dock.clearRect(0, 0, dock.canvas.width, HEIGHT)
      harmonyDock(dock, now, false)
      cover.drawImage(background, -PANEL / 4, 0, PANEL * 1.5, HEIGHT)
      harmony(cover, now, 1)
      cover.save()
      cover.translate(21, 0)
      harmonyDock(cover, now, true)
      cover.restore()
      lastMinute = minute
    }
    paintHome(ctx, background, cards.canvas, dock.canvas, cover.canvas, amount, compact, light)
    previous = amount
    previousCompact = compact
    if (timeChanged || brightness !== light) {
      brightness = light
      ctx.fillStyle = '#050409'
      ctx.fillRect(WIDTH, 0, PANEL, HEIGHT)
      ctx.globalAlpha = light
      ctx.drawImage(cover.canvas, WIDTH, 0)
      ctx.globalAlpha = 1
    }
    texture.needsUpdate = true
    return true
  }
}
