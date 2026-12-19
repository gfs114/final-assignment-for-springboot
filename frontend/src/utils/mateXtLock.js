// 锦紫锁屏：一次性绘制山谷和前景，在折叠时分别取景。
import { MathUtils } from 'three'
import { clockFont } from './harmonyFonts.js'

const { lerp, smootherstep } = MathUtils

export function createValley(surface, width, height) {
  const sky = surface(width)
  const ground = surface(width)
  let seed = 818
  function random() {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0
    return seed / 4294967296
  }
  const mid = width / 2
  sky.fillStyle = '#100e16'
  sky.fillRect(0, 0, width, height)
  // 从山脊向外铺开亮丝。相邻曲线共享起伏，避免形成均匀条纹。
  for (const side of [-1, 1]) {
    sky.save()
    sky.translate(mid, 0)
    sky.scale(side, 1)
    const colors = ['#e5dcff', '#918cae', '#625b80', '#bca6dc', '#f1ddff', '#aa78dd', '#5c3e92', '#19132e']
    for (let j = 0; j < 560; j++) {
      const t = j / 560
      const end = 441 + 156 * t
      const phase = 22 * t + side
      const grain = random() * 4
      sky.beginPath()
      sky.moveTo(0, end)
      for (let y = end; y >= -4; y -= 4) {
        const f = 1 - y / end
        const ridge = Math.pow(f, 0.68) * (332 + t * 779)
        const swirl = 19 * Math.sin(phase * 0.42 + f * 7) + 12 * Math.cos(13 * f + phase)
          + 5 * Math.sin(0.078 * y + phase * 3) + 3 * Math.cos(0.145 * y + phase * 7)
        const x = ridge + Math.min(1, f * 16) * (swirl + grain + (random() - 0.5) * 9)
        sky.lineTo(x, y)
        if (t > 0.58 && random() < 0.1) {
          sky.fillStyle = 'rgba(248,221,255,0.65)'
          sky.fillRect(x, y, 2, random() * 3)
        }
      }
      const light = 0.5 + 0.5 * Math.cos(61 * t + 2 * Math.sin(23 * t))
      sky.lineWidth = 2 + random() * 8
      sky.strokeStyle = colors[Math.floor(t * colors.length)]
      sky.globalAlpha = 0.17 + random() * 0.35
      sky.stroke()
      sky.lineWidth = 0.6 + random()
      sky.strokeStyle = j % 3 ? '#fff0ff' : '#0c081a'
      sky.globalAlpha = (0.06 + light * 0.22) * random()
      sky.stroke()
    }
    sky.restore()
  }
  const glow = sky.createRadialGradient(mid, 493, 0, mid, 493, 445)
  glow.addColorStop(0, '#ede1ffb8')
  glow.addColorStop(0.46, '#c49bff45')
  glow.addColorStop(1, '#8766ff00')
  sky.fillStyle = glow
  sky.fillRect(0, 0, width, height)
  // 远处的峰线与近处的反光河床。
  for (let j = 0; j < 7; j++) {
    const base = 498 + j * 37
    const ridge = x => base + 12 * Math.sin(x / 104 + j * 1.6)
      + 6 * Math.sin(x / 46 + j) - (174 - 15 * j) * Math.pow(Math.abs(x / mid - 1), 1.5)
    const shade = ground.createLinearGradient(0, base - 142, 0, base + 38)
    shade.addColorStop(0, '#080711')
    shade.addColorStop(0.68, '#181426')
    shade.addColorStop(1, j % 2 ? '#151122' : '#080712')
    ground.fillStyle = shade
    ground.beginPath()
    ground.moveTo(0, height)
    for (let x = 0; x <= width; x += 2) ground.lineTo(x, ridge(x) + random() * 3)
    ground.lineTo(width, height)
    ground.fill()
    ground.fillStyle = '#ddd3ff'
    for (let i = 0; i < 3700; i++) {
      const x = random() * width
      ground.globalAlpha = random() ** 3 * 0.54
      ground.fillRect(x, ridge(x) + random() ** 2 * 112, 0.6 + random() * 2, 1.1)
    }
    ground.globalAlpha = 1
    if (j > 3) continue
    for (let k = 0; k < 115; k++) {
      const t = k / 115
      const x = mid + 100 * Math.sin(j * 2.55) + (t - 0.5) * (125 + j * 82)
      ground.beginPath()
      ground.moveTo(x, base - 8)
      ground.bezierCurveTo(x + 117, base + 10, x - 152, base + 39, x - 51, base + 80)
      ground.lineWidth = 1 + random() * 5
      ground.strokeStyle = k % 3 ? '#ab94df' : '#fff7ff'
      ground.globalAlpha = (0.018 + random() ** 4 * 0.15) * (1 - j * 0.21)
      ground.stroke()
    }
    ground.globalAlpha = 1
  }
  return { sky: sky.canvas, ground: ground.canvas }
}

// 按可见宽度裁取原画，前景移动稍慢，避免将整张壁纸挤成窄条。
export function drawValley(ctx, layers, width, compact) {
  const { sky, ground } = layers
  for (const layer of [sky, ground]) {
    const crop = lerp(width, layer.width, compact * (layer === sky ? 0.28 : 0.13))
    const left = (layer.width - crop) / 2
    ctx.drawImage(layer, left, 0, crop, layer.height, 0, 0, width, layer.height)
  }
}

// 按固定数字间距排版，换分钟时保持时、分两组的中心不变。
export function drawClock(ctx, time, center, stack, compact) {
  ctx.save()
  ctx.translate(center, 173 + 53 * stack - 10 * compact)
  ctx.fillStyle = '#f7f5fb'
  ctx.font = clockFont + ', sans-serif'
  ctx.textAlign = 'center'
  ctx.textBaseline = 'alphabetic'
  const zero = ctx.measureText('0')
  const baseline = (zero.actualBoundingBoxAscent - zero.actualBoundingBoxDescent) / 2
  const size = 0.98 + 0.14 * stack + 0.26 * compact
  const dx = (zero.width + 13) * (1 - smootherstep(stack, 0.25, 1))
  const dy = (45 + 10 * compact) * smootherstep(stack, 0, 0.68)
  for (const sign of [-1, 1]) {
    ctx.save()
    ctx.translate(sign * dx, sign * dy)
    ctx.scale(size, size)
    const start = sign < 0 ? 0 : 2
    ctx.fillText(time[start], -zero.width / 2, baseline)
    ctx.fillText(time[start + 1], zero.width / 2, baseline)
    ctx.restore()
  }
  ctx.globalAlpha = 1 - smootherstep(stack, 0, 0.3)
  const colon = ctx.measureText(':')
  ctx.fillText(':', 0, (colon.actualBoundingBoxAscent - colon.actualBoundingBoxDescent) / 2)
  ctx.restore()
}
