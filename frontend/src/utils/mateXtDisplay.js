import { CanvasTexture, MathUtils, SRGBColorSpace } from 'three'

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

// 等宽圆角数字，换分钟或折叠时保持字距稳定。
const digits = [
  'M12 0H34Q46 0 46 12V28Q46 40 34 40H12Q0 40 0 28V12Q0 0 12 0Z',
  'M12 9L27 0V40',
  'M1 0H35Q46 0 46 10T35 20H11Q0 20 0 31V40H46',
  'M1 0H35Q45 0 45 10T35 20H12M35 20Q46 20 46 30T35 40H1',
  'M34 40V0H29L0 25V28H46',
  'M45 0H2V19H35Q46 19 46 30Q46 40 35 40H1',
  'M43 0H13Q0 0 0 13V29Q0 40 11 40H35Q46 40 46 30T35 20H0',
  'M0 0H46V4L17 40',
  'M12 20Q2 20 2 10T12 0H34Q44 0 44 10T34 20ZM12 20Q0 20 0 30T12 40H34Q46 40 46 30T34 20Z',
  'M3 40H33Q46 40 46 27V11Q46 0 35 0H11Q0 0 0 10T11 20H46'
].map(path => new Path2D(path))

function drawPair(ctx, value, x, y, scale) {
  ctx.save()
  ctx.translate(x, y)
  ctx.scale(scale, scale)
  ctx.strokeStyle = '#f7f6fc'
  ctx.lineWidth = 7.5
  ctx.lineJoin = 'round'
  ctx.lineCap = 'round'
  ctx.translate(-53, -20)
  ctx.stroke(digits[Math.floor(value / 10)])
  ctx.translate(60, 0)
  ctx.stroke(digits[value % 10])
  ctx.restore()
}

function drawLockScreen(ctx, background, amount, now, cover = false) {
  const center = WIDTH / 2 - PANEL * amount
  const width = WIDTH - PANEL * 1.55 * amount
  ctx.fillStyle = '#0b0911'
  ctx.fillRect(0, 0, WIDTH, HEIGHT)
  ctx.drawImage(background, center - width / 2, 0, width, HEIGHT)
  const stack = MathUtils.smootherstep(amount, 0, 0.57)
  const scale = 0.96 + 0.42 * amount
  const gap = 69 * scale * (1 - MathUtils.smootherstep(amount, 0.48, 1))
  drawPair(ctx, now.getHours(), center - gap, 177 - stack * 12, scale)
  drawPair(ctx, now.getMinutes(), center + gap, 177 + stack * 78, scale)
  ctx.globalAlpha = 1 - stack
  ctx.fillStyle = '#f7f6fc'
  for (const y of [166, 188]) {
    ctx.beginPath()
    ctx.arc(center, y, 4.5, 0, Math.PI * 2)
    ctx.fill()
  }
  ctx.globalAlpha = 1
  if (cover) return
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
  let lastMinute = -1
  let previous = -1
  let brightness = -1
  return function updateDisplay(inner, outer, now = new Date()) {
    const minute = now.getHours() * 60 + now.getMinutes()
    const timeChanged = minute !== lastMinute
    const amount = MathUtils.smootherstep(inner, 48, 156)
    const light = MathUtils.smootherstep(outer, 50, 90)
    if (!timeChanged && amount === previous && brightness === light) return false
    if (timeChanged) {
      drawLockScreen(cover, background, 1, now, true)
      lastMinute = minute
    }
    if (timeChanged || amount !== previous) {
      drawLockScreen(ctx, background, amount, now)
      previous = amount
    }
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
