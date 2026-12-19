import { MathUtils } from 'three'
import { box, dot, face, gradient, icon, path, text } from './foldIcons.js'
import { pager, row, status, weather } from './foldHome.js'

const WIDTH = 816
const HEIGHT = 600
const COVER = 392
const { lerp, smootherstep } = MathUtils

// 录屏里的外屏约为 2:3。把上下边框各向中间收 24 mm，保留原有镜头、
// 按键和圆角的尺寸。铰链沿 Y 轴，所有网格顶点的 Y 坐标都相对机身中线。
function fitWideBody(scene) {
  const adjusted = new Set()
  scene.traverse(({ geometry, material }) => {
    if (!geometry || adjusted.has(geometry)) return
    adjusted.add(geometry)
    const { position, uv } = geometry.attributes
    const screen = ['Interior', 'Exterior'].includes(material.name)
    for (let i = 0; i < position.count; i++) {
      const oldY = position.getY(i)
      // 边框、相机岛和底部接口整体平移。中段的侧键和铰链装饰保留原长。
      const sideKey = position.getX(i) > 0.035 && oldY > 0.006 && oldY < 0.041
      let y = oldY
      if (sideKey) y -= 0.012
      else if (Math.abs(oldY) > 0.035) y -= Math.sign(oldY) * 0.024
      position.setY(i, y)
      if (screen) uv.setY(i, 0.5 - y / 0.105)
    }
    position.needsUpdate = true
    if (screen) uv.needsUpdate = true
    geometry.computeBoundingBox()
    geometry.computeBoundingSphere()
  })
}

const apps = [
  '图库', '游戏中心', '计算器', '手机管家',
  '小米社区', '时钟', '商城', '设置',
  'Play 商店', '视频', '健康', '地图',
  '便签', '文件', '天气', '音乐'
]
const extra = [
  '日历', '相册', '录音机', 'Google',
  '指南针', 'Chrome', '邮件', '扫一扫',
  '下载', '钱包', '阅读', '遥控器'
]
const dock = ['电话', '信息', '工具', '相机', '浏览器', '音乐', '文件']

function shortcut(c, name, now, x, y, size, label) {
  if (name === '工具') {
    box(c, x - size / 2, y - size / 2, size, size, 12, '#252337cc')
    const group = ['计算器', '文件', '日历', '天气']
    group.forEach((app, i) => icon(c, 'mi', app, now, x + (i % 2 ? 1 : -1) * size / 4,
      y + (i < 2 ? -1 : 1) * size / 4, size * 0.39, false))
    return
  }
  const symbols = {
    录音机: ['#e84146', 'M10 23V28M16 12V39M23 7V43M30 17V33M37 22V29'],
    指南针: ['#23262f', 'M14 37L22 20L36 11L29 28ZM22 20L29 28'],
    邮件: ['#3772fc', 'M9 13H39V35H9ZM9 13L24 26L39 13'],
    扫一扫: ['#3767ee', 'M9 18V9H18M30 9H39V18M9 30V39H18M30 39H39V30M9 24H39'],
    下载: ['#00bd87', 'M24 9V30M14 21L24 31L34 21M11 37H37'],
    钱包: ['#f58524', 'M9 14H39V36H9ZM9 21H39M15 29H20'],
    阅读: ['#f25c33', 'M24 36Q16 31 8 33V12Q16 10 24 15Q32 10 40 12V33Q32 31 24 36V15'],
    遥控器: ['#3892fa', 'M18 14A13 13 0 1 0 30 14M24 8V23']
  }
  if (!symbols[name]) return icon(c, 'mi', name, now, x, y, size, label)
  c.save()
  c.translate(x - size / 2, y - size / 2)
  c.scale(size / 48, size / 48)
  box(c, 0, 0, 48, 48, 13, symbols[name][0])
  path(c, symbols[name][1], '#fff', 3)
  c.restore()
  if (label) text(c, name, x, y + size / 2 + 14, 13)
}

// 外屏与展开后的左页沿用同一组应用，外屏另有天气、指针时钟和四个底栏入口。
function coverHome(c, time, now) {
  status(c, COVER, time)
  weather(c, 36, 50, 144)
  box(c, 212, 50, 144, 144, 26, gradient(c, 50, 144, '#fffc', '#c4c7eeb8'))
  c.save()
  c.translate(221, 59)
  c.scale(1.97, 1.97)
  face(c, now)
  c.restore()
  for (let i = 0; i < 3; i++) {
    row(c, 'mi', now, apps.slice(i * 4, i * 4 + 4), 240 + i * 88, 51, COVER)
  }
  pager(c, COVER / 2, 488)
  dock.slice(0, 4).forEach((name, i) => shortcut(c, name, now, 49 + i * 98, 544, 54, false))
  box(c, 134, 586, 124, 5, 3, '#fff')
}

// t = 0 为顺时针 90° 的单页，t = 1 为横排双页。转正时原有图标移到左页，
// 右页由外侧进入，底栏从短边移到长边，壁纸和挖孔始终跟随机身。
function innerHome(c, time, now, t) {
  c.save()
  c.translate(WIDTH / 2, HEIGHT / 2)
  c.rotate((1 - t) * Math.PI / 2)
  // 斜向时收拢图标间距，避免顶角和底栏被屏幕边缘裁掉。
  const scale = 1 - 0.35 * Math.sin(t * Math.PI)
  c.scale(scale, scale)
  const w = lerp(HEIGHT, WIDTH, t)
  const h = lerp(WIDTH, HEIGHT, t)
  c.save()
  c.translate(-w / 2, -h / 2)
  status(c, w, time)
  c.restore()
  const size = lerp(62, 48, t)
  apps.forEach((name, i) => {
    const col = i % 4
    const line = Math.floor(i / 4)
    const x = lerp((col - 1.5) * 133, col * 91 - 339, t)
    const y = lerp(line * 154 - 282, line * 107 - 214, t)
    icon(c, 'mi', name, now, x, y, size)
  })
  if (t > 0) {
    c.globalAlpha = smootherstep(t, 0.18, 0.96)
    extra.forEach((name, i) => {
      const x = 66 + i % 4 * 91 + (1 - t) * 254
      shortcut(c, name, now, x, Math.floor(i / 4) * 107 - 214, 48, true)
    })
    c.globalAlpha = 1
  }
  pager(c, 0, h / 2 - 115)
  dock.forEach((name, i) => shortcut(c, name, now, (i - 3) * 76, h / 2 - 61, 53, false))
  box(c, -78, h / 2 - 14, 156, 5, 3, '#fff')
  c.restore()
}

function configure({ ctx, material }, width) {
  ctx.canvas.width = width * 2
  ctx.canvas.height = HEIGHT * 2
  ctx.scale(2, 2)
  // 熄屏时仍保留玻璃对环境光的反射。
  material.color.set('#192039')
  material.roughness = 0.24
}

function draw(screen, time, now, progress) {
  const { ctx, cover, background, texture } = screen
  const width = cover ? COVER : WIDTH
  ctx.drawImage(background, 0, 0, width, HEIGHT)
  box(ctx, 0, 0, width, HEIGHT, 0, gradient(ctx, 0, HEIGHT, '#200b2499', '#100e24a6'))
  if (cover) coverHome(ctx, time, now)
  else innerHome(ctx, time, now, progress)
  texture.needsUpdate = true
}

export function createXiaomiFold(scene, screens) {
  fitWideBody(scene)
  const outer = screens.find(screen => screen.cover)
  const inner = screens.find(screen => !screen.cover)
  configure(outer, COVER)
  configure(inner, WIDTH)
  let lastAngle = -1
  let lastMinute = ''
  let progress = 1
  let time
  let now

  // 角度来自实体铰链。合拢为 180°，展开为 0°。中段两屏均熄灭，
  // 内屏亮起时左右两页同步，拖动折页或中途反向时也遵循同样的阈值。
  function updateDisplay(angle, date = new Date()) {
    const clock = [date.getHours(), date.getMinutes()].map(n => String(n).padStart(2, '0')).join(':')
    const minute = date.toDateString() + clock
    if (minute === lastMinute && angle === lastAngle) return false
    lastAngle = angle
    outer.material.emissiveIntensity = smootherstep(angle, 105, 144)
    inner.material.emissiveIntensity = 1 - smootherstep(angle, 22, 48)
    if (minute !== lastMinute) {
      time = clock
      now = date
      draw(outer, time, now, 0)
      draw(inner, time, now, progress)
      lastMinute = minute
    }
    return true
  }

  // 铰链只控制亮度。只有用户把整机转过 45°，内屏才开始从双页收成竖屏单页。
  function setOrientation(turn) {
    const next = 1 - smootherstep(turn, 0.5, 1)
    if (progress === next) return
    progress = next
    draw(inner, time, now, progress)
  }
  return { updateDisplay, setOrientation }
}
