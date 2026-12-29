import { CanvasTexture, LinearFilter, SRGBColorSpace } from 'three'
import { ease } from './journeyTimeline.js'

const W = 1080, H = 720
const white = '#fff', ink = '#252637', red = '#e44b39'

function surface(scale = 1) {
  const canvas = document.createElement('canvas')
  canvas.width = W * scale
  canvas.height = H * scale
  const ctx = canvas.getContext('2d')
  ctx.scale(scale, scale)
  ctx.lineJoin = ctx.lineCap = 'round'
  return ctx
}

function tile(c, x, y, w, h, r, fill) {
  c.fillStyle = fill
  c.beginPath()
  c.roundRect(x, y, w, h, r)
  c.fill()
}

function dot(c, x, y, r, fill) {
  c.fillStyle = fill
  c.beginPath()
  c.arc(x, y, r, 0, Math.PI * 2)
  c.fill()
}

function path(c, d, color = white, width = 0) {
  if (width) {
    c.lineWidth = width
    c.strokeStyle = color
    c.stroke(new Path2D(d))
  } else {
    c.fillStyle = color
    c.fill(new Path2D(d))
  }
}

function text(c, value, x, y, size, color = white, align = 'center', weight = 500) {
  c.fillStyle = color
  c.textAlign = align
  c.font = weight + ' ' + size + 'px Arial, "Microsoft YaHei", sans-serif'
  c.fillText(value, x, y)
}

function gradient(c, y, h, ...colors) {
  const g = c.createLinearGradient(0, y, 0, y + h)
  colors.forEach((color, i) => g.addColorStop(i / (colors.length - 1), color))
  return g
}

// 图标使用同一套 48 单位的矢量轮廓，避免字符图标在不同系统下换字形。
const icons = {
  文件管理: ['#ffd75b', '#ff9900', c => {
    path(c, 'M5 15Q5 11 9 11H19L23 15H39Q43 15 43 19V34Q43 37 39 37H9Q5 37 5 33Z', '#fff5d5')
    tile(c, 5, 18, 38, 19, 3, white)
  }],
  音乐: ['#fff', '#d6e6ff', c => {
    dot(c, 24, 24, 21, gradient(c, 3, 42, '#349bfa', '#553acd'))
    path(c, 'M18 31V16L33 13V28M18 19L33 16', white, 3)
    dot(c, 14, 32, 4.7, white)
    dot(c, 29, 29, 4.7, white)
  }],
  视频: ['#ffc43a', '#ff7900', c => {
    path(c, 'M14 10L38 24L14 38Z', white, 5)
    path(c, 'M14 10L30 25L14 38Z', '#ffeb9b')
  }],
  阅读: ['#ff767b', '#ed2645', c => {
    path(c, 'M8 12Q17 10 23 14V37Q16 33 8 35ZM40 12Q32 10 25 14V37Q32 33 40 35Z')
  }],
  浏览器: ['#fff', '#d9faff', c => {
    dot(c, 24, 24, 22, gradient(c, 0, 46, '#07cbef', '#1936c8'))
    path(c, 'M6 22C18 8 35 12 42 29M24 3C13 14 14 36 29 45M3 30Q25 43 43 15', '#ebffff', 1.6)
    dot(c, 17, 15, 3.1, white)
  }],
  笔记: ['#fff', '#e3f6ff', c => {
    tile(c, 4, 4, 40, 40, 10, gradient(c, 4, 40, '#418aff', '#06bac6'))
    path(c, 'M14 35L22 12M28 14H35M26 20H33', white, 3)
  }],
  备忘录: ['#ffe65f', '#fffad8', c => {
    tile(c, 0, 12, 48, 36, 3, '#fffce9')
    path(c, 'M21 24H39M21 33H36M7 27L11 32L17 23', '#b78316', 2.7)
  }],
  日历: ['#ff6251', '#d42a18', c => {
    text(c, '星期二', 24, 11, 9)
    tile(c, 0, 14, 48, 34, 3, white)
    text(c, '2', 24, 41, 29, ink, 'center', 700)
  }],
  相机: ['#fff', '#d8dbe7', c => {
    tile(c, 4, 8, 40, 34, 9, '#282a35')
    dot(c, 24, 25, 13, '#bbc2cf')
    dot(c, 24, 25, 11, '#0d1425')
    dot(c, 24, 25, 6, '#283557')
    dot(c, 21, 22, 2.7, '#87a4d8')
    dot(c, 37, 14, 2, white)
  }],
  图库: ['#fff', '#eeeefb', c => {
    c.translate(24, 24)
    for (const color of ['#72b943', '#daef42', '#ffba25', '#fc5951', '#c052ca', '#7855ec', '#378af1', '#28cfbe']) {
      c.rotate(Math.PI / 4)
      tile(c, -7, -20, 14, 21, 7, color + 'eb')
    }
  }],
  设置: ['#d2d8e1', '#818896', c => {
    dot(c, 24, 24, 20, '#202331')
    c.translate(24, 24)
    for (let i = 0; i < 20; i++) {
      c.rotate(Math.PI / 10)
      tile(c, -1, -18, 2, 10, 1, '#dbe0eb')
    }
    dot(c, 0, 0, 10, '#c3c8cd')
    dot(c, 0, 0, 7, '#414450')
  }],
  应用市场: ['#ff4862', '#cb042b', c => {
    path(c, 'M15 6C15 17 33 17 33 6', white, 2)
    text(c, 'App', 24, 28, 14, white, 'center', 700)
    text(c, 'Gallery', 24, 38, 10)
  }],
  游戏中心: ['#fff', '#e9eaed', c => {
    path(c, 'M9 16Q11 9 20 14H28Q37 9 39 16L43 32Q42 44 31 31H17Q6 44 5 32Z', '#242627')
    path(c, 'M12 23H20M16 19V27', white, 2.6)
    dot(c, 30, 24, 2, '#78d2fd')
    dot(c, 35, 21, 2, '#fa8680')
  }],
  天生会画: ['#262732', '#0b0e1c', c => {
    path(c, 'M18 -2L26 23L30 1Z')
    path(c, 'M12 40Q28 30 36 32L14 30', gradient(c, 29, 11, '#f997d3', '#eee557'), 4)
  }],
  电子邮件: ['#53bcff', '#165cf6', c => {
    tile(c, 6, 12, 36, 25, 4, white)
    path(c, 'M6 14L24 27L42 14', '#b0caff', 2)
  }],
  畅连: ['#47e660', '#00a341', c => {
    tile(c, 5, 10, 38, 26, 13, white)
    path(c, 'M13 31L11 41L22 34')
    text(c, 'Mee', 24, 28, 13, '#17b040', 'center', 700)
  }],
  华为商城: ['#fa4955', '#ba092c', c => {
    path(c, 'M9 10L22 29L36 10', white, 6)
    text(c, 'VMALL', 24, 41, 9)
  }],
  主题: ['#fff', '#ededfc', c => path(c, 'M8 7H40V25H26V41H22V25H8Z', gradient(c, 5, 35, '#f0745a', '#6649ad', '#27252b'))],
  智慧生活: ['#377fff', '#2546d2', c => path(c, 'M7 8L12 40M41 8L36 40M15 25Q24 12 33 25M22 23V35', white, 3)],
  手写笔: ['#fff', '#e4e2e5', c => path(c, 'M8 38L12 30L35 7L40 12L17 35Z', '#424452')],
  我的华为: ['#fff', '#f4f2ed', c => path(c, 'M4 19L24 10L44 19L24 28ZM11 24L24 30L37 24V33Q24 41 11 33Z', '#dd493b')],
  多任务: ['#d0a4ff', '#995af1', c => {
    tile(c, 15, 9, 26, 22, 4, '#efceff')
    tile(c, 7, 17, 26, 22, 4, white)
  }],
  启动台: ['#1474c4', '#1356b0', c => {
    for (const x of [6, 26]) for (const y of [6, 26]) tile(c, x, y, 16, 16, 4, '#8fffff')
  }],
  回收站: ['#fff', '#cccfd6', c => path(c, 'M10 12H38L34 42H14ZM8 7H40V10H8Z', gradient(c, 5, 33, '#858994', '#afb4bb'))]
}

function icon(c, name, x, y, size, caption = false) {
  const [top, bottom, paint] = icons[name]
  c.save()
  c.translate(x - size / 2, y - size / 2)
  c.scale(size / 48, size / 48)
  tile(c, 0, 0, 48, 48, 12, gradient(c, 0, 48, top, bottom))
  c.clip()
  paint(c)
  c.restore()
  if (caption) text(c, name, x, y + size / 2 + 15, 11.5)
}

function status(c, x, y) {
  c.save()
  c.translate(x, y)
  path(c, 'M0 -6L11 5L5 10V-10L11 -5L0 6', white, 1.6)
  path(c, 'M23 -4Q32 -12 41 -4L32 6Z')
  tile(c, 50, -7, 29, 14, 6, '#ffffff88')
  tile(c, 50, -7, 22, 14, 6, white)
  text(c, '75', 63, 4, 10, ink)
  c.restore()
}

function cloud(c, x, y, s) {
  dot(c, x + 3 * s, y - 5 * s, 5 * s, '#ffda89')
  dot(c, x - 2 * s, y, 6 * s, white)
  tile(c, x - 11 * s, y, 20 * s, 7 * s, 4 * s, white)
}

// 两种模式共用六月月历，星期、日期、选中态和桌面图标保持一致。
function calendar(c, x, y, scale) {
  c.save()
  c.translate(x, y)
  c.scale(scale, scale)
  tile(c, 0, 0, 320, 140, 18, '#fffefafc')
  text(c, '星期二', 13, 21, 12, ink, 'left')
  text(c, '2', 12, 56, 38, red, 'left')
  text(c, '今日无日程安排', 13, 126, 11, '#6a6b77', 'left')
  for (const [i, day] of [...'日一二三四五六'].entries()) text(c, day, 151 + i * 25, 21, 11, '#666')
  for (let d = 1; d <= 30; d++) {
    const col = d % 7, dx = 151 + col * 25, dy = 43 + Math.floor(d / 7) * 21
    if (d === 2) dot(c, dx, dy - 5, 10, red)
    text(c, d, dx, dy, 12, d === 2 ? white : col === 0 || col === 6 ? '#aaa' : ink)
  }
  c.restore()
}

function tablet(c) {
  text(c, '01:36', 15, 20, 13, white, 'left')
  const notices = ['畅连', '应用市场', '笔记', '电子邮件']
  notices.forEach((name, i) => icon(c, name, 64 + 15 * i, 15, 12))
  status(c, 984, 16)
  text(c, '01:36', 540, 139, 78, white, 'center', 600)
  text(c, '6月2日 星期二   四月十七', 505, 172, 17)
  cloud(c, 617, 166, 1)
  text(c, '32°', 654, 172, 18)

  tile(c, 104, 331, 326, 142, 24, '#cbdcff44')
  const folder = ['我的华为', '阅读', '多任务', '游戏中心', '图库', '畅连', '浏览器', '华为商城']
  folder.forEach((name, i) => icon(c, name, 144 + 82 * (i % 4), 370 + 65 * Math.floor(i / 4), 47))
  calendar(c, 476, 331, 1.015)
  tile(c, 846, 331, 141, 142, 22, gradient(c, 331, 142, '#ffdc61', '#fffade', '#fffef6'))
  text(c, '全部备忘', 860, 356, 14, '#604219', 'left')
  path(c, 'M958 351H975M966 343V359', '#604219', 1.7)
  text(c, '轻触创建备忘…', 860, 389, 11, '#aa9560', 'left')
  path(c, 'M948 456L970 416L977 421L953 460Z', '#f6d45136')
  text(c, '常用工具', 267, 489, 12)
  text(c, '日历', 638, 489, 12)
  text(c, '备忘录', 917, 489, 12)
  const row = ['应用市场', '游戏中心', '华为商城', '主题', '手写笔', '天生会画', '电子邮件', '智慧生活', '畅连', '设置']
  row.forEach((name, i) => icon(c, name, 129 + 92.5 * i, 539, 49, true))
  for (let i = 0; i < 3; i++) dot(c, 527 + i * 13, 607, 3, i ? '#ffffff66' : white)
  tile(c, 90, 626, 633, 73, 26, '#cedaff35')
  tile(c, 731, 626, 260, 73, 26, '#cedaff35')
  const dock = ['文件管理', '音乐', '视频', '阅读', '浏览器', '笔记', '备忘录', '日历', '相机', '图库']
  dock.forEach((name, i) => icon(c, name, 126 + 62.5 * i, 662, 49))
  const recent = ['设置', '多任务', '天生会画', '游戏中心']
  recent.forEach((name, i) => icon(c, name, 767 + i * 62, 662, 49))
  tile(c, 422, 712, 236, 3, 2, '#ffffff60')
}

function widgets(c) {
  tile(c, 791, 28, 269, 114, 13, gradient(c, 28, 114, '#424f6edd', '#8194bbee'))
  text(c, '朝阳区', 807, 47, 11, white, 'left')
  text(c, '32°', 802, 83, 34, white, 'left', 600)
  cloud(c, 1040, 44, .8)
  text(c, '35° / 22°', 1048, 64, 12, white, 'right')
  text(c, '大风，雷电预警', 1048, 82, 11, white, 'right')
  for (let i = 0; i < 5; i++) {
    const x = 820 + i * 52
    text(c, (13 + i) + ':00', x, 100, 10, '#eef5ff')
    cloud(c, x, 114, .73)
    text(c, [32, 33, 34, 35, 34][i] + '°', x, 135, 11)
  }
  text(c, '天气', 925, 158, 11)
  calendar(c, 791, 177, .84)
  text(c, '日历', 925, 310, 11)

  // 唱片与封面叠放在透明托架上，缩小后仍保留唱片的高光与沟槽。
  dot(c, 887, 379, 39, '#12131e')
  for (let r = 14; r < 39; r += 3) {
    c.strokeStyle = '#ffffff23'
    c.lineWidth = 1
    c.beginPath()
    c.arc(887, 379, r, -1, .8)
    c.stroke()
  }
  for (const [x, size, color, title] of [[813, 78, '#ba4936', 'DUSK'], [925, 65, '#dd6136', 'ECHO'], [992, 50, '#f4c742', 'JAZZ']]) {
    const y = 418 - size
    tile(c, x, y, size, size, 4, gradient(c, y, size, '#282438', color, '#501d29'))
    if (title === 'DUSK') {
      dot(c, 860, 367, 17, '#ffd895bf')
      path(c, 'M813 386L832 370L854 389L877 375L891 386V401H813Z', '#532436af')
      path(c, 'M813 388L835 395L868 383L891 396V405H813Z', '#2b172cbc')
    } else if (title === 'ECHO') {
      for (let j = 0; j < 7; j++) dot(c, 957, 373 + 3 * j, 19 - j * 2, '#ffc58242')
    } else {
      for (let j = 0; j < 8; j++) tile(c, 998 + j * 5, 379, 3, 18 + 6 * Math.sin(j), 1, '#502122')
    }
    text(c, title, x + size / 2, 411, 8)
  }
  tile(c, 802, 418, 247, 8, 4, gradient(c, 418, 8, '#fff', '#868bb3'))
  tile(c, 791, 478, 116, 116, 15, gradient(c, 478, 116, '#ffcfac', '#918ec1', '#28527d'))
  text(c, '精彩技巧', 833, 500, 14)
  dot(c, 870, 530, 21, gradient(c, 510, 40, '#ffd29e', '#8176cb'))
  text(c, '玩转双桌面', 848, 581, 12)
  tile(c, 944, 478, 116, 116, 15, '#fffaf0')
  text(c, '华为阅读', 982, 500, 14, ink)
  text(c, '畅享好书', 975, 516, 10, '#838486')
  path(c, 'M944 558L1004 522L1035 540L966 581Z', '#8ec8dc')
  path(c, 'M976 582L1039 542L1060 554L998 594Z', '#ffaf63')
  text(c, '玩机技巧', 849, 612, 11)
  text(c, '阅读', 1002, 612, 11)
}

function computer(c) {
  const shortcuts = ['文件管理', '我的华为', '游戏中心', '视频', '音乐', '笔记', '天生会画', '备忘录', '智慧生活', '阅读', '图库']
  shortcuts.forEach((name, i) => icon(c, name, 51 + 73 * Math.floor(i / 8), 47 + 74 * (i % 8), 39, true))
  widgets(c)
  tile(c, 0, 675, W, 45, 0, '#26375ca8')
  tile(c, 0, 675, W, 1, 0, '#e4f2ff47')
  dot(c, 25, 697, 11, '#ecf5ff')
  dot(c, 25, 697, 8, '#3a4864')
  dot(c, 61, 696, 6, '#eee')
  dot(c, 61, 696, 4.5, '#31436a')
  path(c, 'M65 700L70 705', white, 2)
  text(c, '搜索', 78, 702, 12, white, 'left')
  const dock = ['启动台', '多任务', '文件管理', '回收站', '浏览器', '电子邮件', '图库', '备忘录', '应用市场', '设置']
  dock.forEach((name, i) => icon(c, name, 366 + i * 38.7, 697, 30))
  path(c, 'M842 698l5 -5 5 5', white, 1.5)
  text(c, '中', 872, 702, 13)
  status(c, 890, 697)
  text(c, '01:36', 1005, 695, 11)
  text(c, '6月2日', 1005, 708, 10)
  dot(c, 1052, 697, 10, gradient(c, 687, 20, '#f2bbff', '#8a62ff'))
}

// 从原屏幕的蓝紫光弧过渡到视频中的虚焦壁纸。模糊只在创建时计算一次。
function wallpaper(image) {
  const c = surface(1.5)
  c.drawImage(image, 0, 0, W, H)
  c.fillStyle = gradient(c, 0, H, '#04114a77', '#06185e85', '#0a1958e8', '#111e46')
  c.fillRect(0, 0, W, H)
  // 让光带沿椭圆下沿由蓝紫渐变到暖白，保留玻璃两侧的纵向反光。
  const arc = surface(1.5)
  arc.translate(540, 108)
  arc.scale(.86, 1)
  const glow = arc.createRadialGradient(0, 0, 0, 0, 0, 562)
  for (const [stop, color] of [[0, '#000731'], [.31, '#031354e8'], [.57, '#3375eac0'],
    [.77, '#94afffdf'], [.85, '#ddbcffe0'], [.88, '#ffeabc'], [.9, '#cd9feea6'], [1, '#23449200']]) {
    glow.addColorStop(stop, color)
  }
  const mask = arc.createLinearGradient(-465, 0, 465, 0)
  mask.addColorStop(0, '#07154500')
  mask.addColorStop(.5, '#ffffff')
  mask.addColorStop(1, '#07154500')
  arc.fillStyle = glow
  arc.fillRect(-562, -108, 1124, H)
  arc.globalCompositeOperation = 'destination-in'
  arc.fillStyle = mask
  arc.fillRect(-562, -108, 1124, H)
  c.drawImage(arc.canvas, 0, 0, W, H)
  const blur = surface()
  blur.filter = 'blur(42px) saturate(1.6)'
  blur.drawImage(c.canvas, -60, -40, W + 120, H + 80)
  return { clear: c.canvas, soft: blur.canvas }
}

function starSprite() {
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = 32
  const c = canvas.getContext('2d')
  const g = c.createRadialGradient(16, 16, 0, 16, 16, 16)
  g.addColorStop(0, white)
  g.addColorStop(.21, '#fffef9ff')
  g.addColorStop(.35, '#dbeeff90')
  g.addColorStop(1, '#73afff00')
  dot(c, 16, 16, 16, g)
  return canvas
}

// 粒子按各自的距离和延迟卷入同一圆环，位置只依赖时间轴，滚动倒放不会跳帧。
function switching(c, star, p) {
  const alpha = ease(p, .1, .29) * (1 - ease(p, .77, .91))
  const radius = 198 - 126 * ease(p, .28, .83)
  c.globalCompositeOperation = 'lighter'
  for (let i = 1; i <= 1000; i++) {
    const depth = i * 137 % 997 / 997
    const pull = ease(p, .12 + .23 * depth, .53 + .25 * depth)
    const angle = i * 2.39996 + p * (1 + i % 5 * .17) + .42 * pull
    const r = (90 + 573 * depth) * (1 - pull) + (radius + 11 * Math.sin(i * 32)) * pull
    const size = 3.7 + (i % 7) * 1.42 + (i % 23 === 0 ? 7 : 0)
    c.globalAlpha = alpha * (.52 + .38 * Math.cos(i + p * 35)) * (.38 + .62 * pull)
    c.drawImage(star, Math.cos(angle) * r - size / 2, Math.sin(angle) * r - size / 2, size, size)
  }
  c.globalCompositeOperation = 'source-over'
  c.globalAlpha = ease(p, .08, .2) * (1 - ease(p, .8, .91))
  tile(c, -21, -25, 42, 29, 4, gradient(c, -25, 29, '#e1e7ff', '#fff'))
  tile(c, -26, 6, 52, 4, 2, white)
  text(c, '电脑模式', 0, 34, 16, white, 'center', 600)
  tile(c, -105, 310, 210, 4, 2, '#ffffff63')
  tile(c, -105 + 105 * ease(p, .22, .65), 310, 105, 4, 2, white)
}

function screenTexture(canvas, moving = false) {
  const map = new CanvasTexture(canvas)
  map.colorSpace = SRGBColorSpace
  map.flipY = false
  if (moving) {
    map.generateMipmaps = false
    map.minFilter = LinearFilter
  }
  return map
}

export function createMatePadScreen(model) {
  const material = model.getObjectByName('Display').material
  const original = material.map
  const { clear, soft } = wallpaper(original.image)
  const star = starSprite()
  // 静态桌面保留高清细节和 mipmap，只有切换期间上传较小的动态纹理。
  function desktop(paint) {
    const layer = surface(1.5)
    layer.drawImage(clear, 0, 0, W, H)
    paint(layer)
    return screenTexture(layer.canvas)
  }
  const home = desktop(tablet), pc = desktop(computer)
  const c = surface()
  const transition = screenTexture(c.canvas, true)
  let lastFrame = -1

  function draw(t) {
    const frame = Math.round((t - 40.4) / 1.76 * 144)
    if (frame <= 0 || frame >= 144) {
      material.map = frame <= 0 ? home : pc
      return
    }
    material.map = transition
    if (lastFrame === frame) return
    lastFrame = frame
    const p = frame / 144
    const shrink = ease(p, 0, .19)
    const expand = ease(p, .8, 1)
    const scale = 1 - .18 * (shrink - expand)
    c.fillStyle = '#030b22'
    c.fillRect(0, 0, W, H)
    c.save()
    c.translate(W / 2, H / 2)
    c.globalAlpha = .34 * shrink
    c.drawImage(soft, -W / 2, -H / 2, W, H)
    c.save()
    // 横滑进入时保留轻微的侧向位移，粒子始终围绕屏幕中心收拢。
    c.translate(-42 * Math.sin(Math.PI * shrink), 0)
    c.scale(scale, scale)
    c.beginPath()
    c.roundRect(-W / 2, -H / 2, W, H, 20 * (shrink - expand))
    c.clip()
    c.globalAlpha = 1
    c.drawImage(soft, -W / 2, -H / 2, W, H)
    c.globalAlpha = 1 - ease(p, .02, .18) + ease(p, .82, 1)
    if (c.globalAlpha > 0) c.drawImage(p < .5 ? home.image : pc.image, -W / 2, -H / 2, W, H)
    c.restore()
    if (p > .08 && p < .91) switching(c, star, p)
    c.restore()
    transition.needsUpdate = true
  }

  function restore() {
    material.map = original
  }

  function dispose() {
    restore()
    for (const map of [home, pc, transition]) map.dispose()
  }

  return { draw, restore, dispose }
}
