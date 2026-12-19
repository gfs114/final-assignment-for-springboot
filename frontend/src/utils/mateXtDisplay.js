import { CanvasTexture, MathUtils, SRGBColorSpace } from 'three'
import { harmony, harmonyDock } from './foldHome.js'
import { createValley, drawClock, drawValley } from './mateXtLock.js'
import { desktopFont } from './harmonyFonts.js'

const PANEL = 384
const HEIGHT = 816
const WIDTH = PANEL * 3

function surface(width) {
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = HEIGHT
  return canvas.getContext('2d')
}

function paintLock(ctx, layers, time, inner, outer) {
  // 内翼转到侧面时，时分先错开、再上下对齐，随后跟随取景中心移到左翼。
  const stack = MathUtils.smoothstep(inner, 53, 105)
  const compact = MathUtils.smoothstep(inner, 106, 163)
  const width = WIDTH - PANEL * (MathUtils.smoothstep(inner, 80, 114) + compact)
  ctx.fillStyle = '#080711'
  ctx.fillRect(0, 0, WIDTH, HEIGHT)
  drawValley(ctx, layers, width, compact)
  drawClock(ctx, time, width / 2, stack, compact)
  // 外翼翻过侧面才交接，合盖时内外屏共用同一构图。
  if (outer > 90) {
    ctx.fillStyle = '#050409'
    ctx.fillRect(0, 0, PANEL, HEIGHT)
  }
}

function cameraHole(ctx) {
  ctx.fillStyle = '#030308'
  ctx.beginPath()
  ctx.arc(PANEL / 2, 24, 10, 0, Math.PI * 2)
  ctx.fill()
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
}

export function createMateXtDisplay(scene) {
  const screens = []
  scene.traverse(part => {
    if (part.material?.name === 'silk') screens.push(part)
  })
  if (!screens.length) return null
  const ctx = surface(WIDTH + PANEL)
  const layers = createValley(surface, WIDTH, HEIGHT)
  const background = surface(WIDTH)
  drawValley(background, layers, WIDTH, 0)
  background.fillStyle = '#1009234d'
  background.fillRect(0, 0, WIDTH, HEIGHT)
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
  for (const layer of [cards, dock, cover]) layer.canvas.style.fontFamily = desktopFont
  let lastMinute, lastInner, lastOuter, lastDesktop
  return function updateDisplay(inner, outer, now = new Date(), desktop = false) {
    const time = [now.getHours(), now.getMinutes()].map(n => String(n).padStart(2, '0')).join('')
    const minute = now.toDateString() + time
    const refresh = minute !== lastMinute || desktop !== lastDesktop
    // 锁屏只在构图变化或外翼换面时上传贴图。旋转和折痕仍由实际角度驱动。
    if (!desktop) {
      inner = MathUtils.clamp(inner, 53, 163)
      outer = outer > 90 ? 180 : 0
    }
    if (!refresh && inner === lastInner && outer === lastOuter) return false

    if (refresh) {
      drawValley(cover, layers, PANEL, 1)
      if (desktop) {
        cards.clearRect(0, 0, WIDTH, HEIGHT)
        harmony(cards, now, 3)
        dock.clearRect(0, 0, dock.canvas.width, HEIGHT)
        harmonyDock(dock, now, false)
        cover.fillStyle = '#1009234d'
        cover.fillRect(0, 0, PANEL, HEIGHT)
        harmony(cover, now, 1)
        cover.save()
        cover.translate(21, 0)
        harmonyDock(cover, now, true)
        cover.restore()
      } else {
        drawClock(cover, time, PANEL / 2, 1, 1)
      }
    }

    if (desktop) {
      paintHome(ctx, background.canvas, cards.canvas, dock.canvas, cover.canvas,
        MathUtils.smootherstep(inner, 10, 90), MathUtils.smootherstep(inner, 93, 145),
        MathUtils.smootherstep(outer, 16, 104))
    } else {
      paintLock(ctx, layers, time, inner, outer)
    }
    cameraHole(ctx)
    if (refresh || outer !== lastOuter) {
      ctx.fillStyle = '#050409'
      ctx.fillRect(WIDTH, 0, PANEL, HEIGHT)
      ctx.globalAlpha = desktop ? MathUtils.smootherstep(outer, 16, 104) : Number(outer > 90)
      ctx.drawImage(cover.canvas, WIDTH, 0)
      ctx.globalAlpha = 1
    }
    lastMinute = minute
    lastDesktop = desktop
    lastInner = inner
    lastOuter = outer
    texture.needsUpdate = true
    return true
  }
}
