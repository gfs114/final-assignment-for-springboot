import { MathUtils } from 'three'
import { status as statusBar } from './foldHome.js'
import { bindHandoff } from './foldHandoff.js'

// 静态图标来源 https://www.apple.com/apps/ 。内外屏共用一套本地素材，日历和时钟按设备时间绘制。
const apps = [
  ['facetime', 'FaceTime'], ['calendar', '日历'], ['photos', '照片'], ['camera', '相机'],
  ['mail', '邮件'], ['notes', '备忘录'], ['clock', '时钟'], ['maps', '地图'],
  ['weather', '天气'], ['tv', 'Apple TV'], ['health', '健康'], ['reminders', '提醒事项'],
  ['shortcuts', '快捷指令'], ['app_store', 'App Store'], ['wallet', '钱包'], ['settings', '设置'],
  ['phone'], ['safari'], ['messages'], ['music']
]

const sources = import.meta.glob('../../../assets/iphone-duo/*.png', {
  eager: true, import: 'default', query: '?inline'
})
let iconCache

function loadIcons() {
  if (!iconCache) {
    iconCache = Promise.all(Object.entries(sources).map(async ([path, src]) => {
      const image = new Image()
      image.src = src
      await image.decode()
      return [path.split('/').pop().slice(0, -4), image]
    })).then(entries => new Map(entries))
  }
  return iconCache
}

function box(ctx, x, y, w, h, r, color) {
  ctx.fillStyle = color
  ctx.beginPath()
  ctx.roundRect(x, y, w, h, r)
  ctx.fill()
}

function text(ctx, value, x, y, size, color = '#25283b', weight = 500) {
  ctx.fillStyle = color
  ctx.font = `${weight} ${size}px "Segoe UI", "Microsoft YaHei", sans-serif`
  ctx.fillText(value, x, y)
}

function clockIcon(ctx, now) {
  box(ctx, 0, 0, 40, 40, 10, '#151518')
  box(ctx, 2, 2, 36, 36, 18, '#fafafa')
  ctx.translate(20, 20)
  for (let n = 1; n <= 12; n++) {
    const a = n * Math.PI / 6
    text(ctx, n, 14 * Math.sin(a), 1.8 - 14 * Math.cos(a), 5.5, '#171719', 650)
  }
  const minutes = now.getMinutes()
  for (const [angle, length] of [[now.getHours() * 30 + minutes / 2, 9], [minutes * 6, 14]]) {
    ctx.save()
    ctx.rotate(angle * Math.PI / 180)
    box(ctx, -0.9, -length, 1.8, length + 2, 1, '#171721')
    ctx.restore()
  }
  box(ctx, -1.1, -1.1, 2.2, 2.2, 1.1, '#f79813')
}

function icon(ctx, images, index, x, y, now) {
  const [id, name] = apps[index]
  ctx.save()
  ctx.translate(x - 20, y - 20)
  if (id === 'calendar') {
    box(ctx, 0, 0, 40, 40, 10, '#fff')
    text(ctx, '周' + '日一二三四五六'[now.getDay()], 20, 11, 9, '#dc3240', 650)
    text(ctx, now.getDate(), 20, 34, 24)
  } else if (id === 'clock') {
    clockIcon(ctx, now)
  } else {
    // 官网源图带有不同宽度的透明阴影，按图标主体对齐到同一网格。
    const size = id === 'app_store' ? 42 : id === 'settings' ? 52 : 58
    const offset = (40 - size) / 2
    ctx.drawImage(images.get(id), offset, offset, size, size)
  }
  ctx.restore()
  if (name) {
    ctx.save()
    ctx.shadowColor = '#2e1f19cf'
    ctx.shadowBlur = 4
    ctx.shadowOffsetY = 1
    text(ctx, name, x, y + 35, 11.5, '#fff', 550)
    ctx.restore()
  }
}

function status(ctx, time) {
  ctx.save()
  ctx.shadowColor = '#17375666'
  ctx.shadowBlur = 4
  text(ctx, time, 378, 110, 24, '#fff', 650)
  ctx.translate(378, 143)
  ctx.lineCap = 'round'
  for (const [radius, start, end, opacity] of [
    [20, 0.75, 2.25, 0.42], [20, 0.75, 2.17, 1],
    [12, 1.26, 1.74, 1], [7, 1.26, 1.74, 1]
  ]) {
    ctx.beginPath()
    ctx.arc(0, 0, radius, start * Math.PI, end * Math.PI)
    ctx.strokeStyle = `rgba(255,255,255,${opacity})`
    ctx.lineWidth = 3
    ctx.stroke()
  }
  box(ctx, -2, -4, 4, 4, 2, '#fff')
  for (let j = 0; j < 4; j++) box(ctx, -9 + j * 5, 13 - 2 * j, 3.2, 4 + 2 * j, 1.5, '#fff')
  ctx.restore()
}

function searchIcon(ctx, x, y) {
  ctx.save()
  ctx.translate(x, y)
  ctx.strokeStyle = '#fff'
  ctx.lineWidth = 2.5
  ctx.lineCap = 'round'
  ctx.beginPath()
  ctx.arc(-2, -2, 6.5, 0, Math.PI * 2)
  ctx.moveTo(3, 3)
  ctx.lineTo(9, 9)
  ctx.stroke()
  ctx.restore()
}

function dayCards(ctx, now) {
  box(ctx, 26, 56, 146, 144, 24, '#f9f9ffed')
  box(ctx, 190, 56, 146, 144, 24, '#fffffff0')
  box(ctx, 41, 74, 3, 11, 1.5, '#5450ab')
  box(ctx, 42, 78, 18, 5, 1.5, '#5450ab')
  box(ctx, 45, 74, 5, 3, 1.5, '#5450ab')
  box(ctx, 51, 72, 9, 8, 2, '#5450ab')
  text(ctx, '睡眠', 83, 85, 15, '#5450ab', 650)
  const bars = [3, 4, 4, 2, 3, 5, 1, 2, 2, 4, 3, 2, 3, 5, 4, 4, 2, 2]
  for (let j = 0; j < 5; j++) box(ctx, 41 + j * 29, 96, 1, 51, 0, '#dce1ea')
  bars.forEach((n, j) => box(ctx, 41 + j * 6.5, 94 + n * 8, 6, 10, 2, n > 3 ? '#5861e6' : '#51b4f7'))
  text(ctx, '7 小时 24 分', 98, 180, 18)
  text(ctx, '星期' + '日一二三四五六'[now.getDay()], 235, 85, 16, '#e34b50', 650)
  text(ctx, now.getDate(), 226, 127, 37)
  text(ctx, (now.getMonth() + 1) + ' 月', 288, 122, 18)
  box(ctx, 208, 144, 4, 34, 2, '#498bfb')
  text(ctx, '今日安排', 260, 167, 16)
}

function home(ctx, images, now, time) {
  dayCards(ctx, now)
  status(ctx, time)
  box(ctx, 349, 217, 58, 310, 29, '#ffffff59')
  box(ctx, 350, 218, 56, 308, 28, '#eeeefa40')
  for (let j = 0; j < 16; j++) icon(ctx, images, j, 58 + j % 4 * 82, 252 + Math.floor(j / 4) * 79, now)
  for (let j = 0; j < 4; j++) icon(ctx, images, 16 + j, 378, 254 + j * 79, now)
  for (let j = 0; j < 3; j++) box(ctx, 184 + j * 14, 565, 6, 6, 3, j ? '#ffffff73' : '#fff')
  searchIcon(ctx, 378, 566)
}

function weekCard(ctx, now) {
  box(ctx, 34, 56, 356, 144, 24, '#fffefdee')
  text(ctx, `${now.getMonth() + 1} 月`, 87, 92, 22, '#da5156', 650)
  for (let j = 0; j < 7; j++) {
    const x = 69 + j * 47
    const date = new Date(now.getFullYear(), now.getMonth(), now.getDate() - now.getDay() + j)
    text(ctx, '日一二三四五六'[j], x, 128, 16, '#6b7087')
    if (j === now.getDay()) box(ctx, x - 18, 143, 36, 36, 18, '#f3535b')
    text(ctx, date.getDate(), x, 168, 19, j === now.getDay() ? '#fff' : '#2e3246')
  }
}

function activityCards(ctx) {
  // 电量、提醒和地图为桌面演示数据，不读取设备隐私信息。
  box(ctx, 34, 220, 168, 146, 24, '#353a394d')
  ctx.save()
  ctx.lineWidth = 5
  ctx.lineCap = 'round'
  ctx.strokeStyle = '#73ec81'
  ctx.beginPath()
  ctx.arc(118, 264, 27, -Math.PI / 2, 1.44 * Math.PI)
  ctx.stroke()
  ctx.restore()
  box(ctx, 109, 250, 18, 28, 4, '#fff')
  box(ctx, 115, 275, 6, 1.5, 1, '#678278')
  text(ctx, '97%', 118, 343, 43, '#fff')
  box(ctx, 222, 220, 168, 146, 24, '#ffffffed')
  text(ctx, '提醒事项', 275, 251, 17, '#4070bd', 650)
  text(ctx, '3', 360, 252, 23, '#4070bd', 650)
  const reminders = ['晨间散步', '整理相册', '阅读计划']
  reminders.forEach((label, j) => {
    box(ctx, 240, 270 + 28 * j, 14, 14, 7, '#afb6c5')
    box(ctx, 241.5, 271.5 + 28 * j, 11, 11, 6, '#fff')
    text(ctx, label, 297, 283 + 28 * j, 15)
  })
}

function mapCard(ctx) {
  box(ctx, 34, 386, 356, 144, 24, '#eef0e8')
  ctx.save()
  ctx.clip()
  ctx.translate(210, 450)
  ctx.rotate(-0.38)
  for (let j = -7; j <= 7; j++) {
    box(ctx, j * 32, -200, 2, 400, 0, '#fff')
    box(ctx, -230, j * 27, 460, 2, 0, '#fff')
  }
  for (let j = -3; j <= 3; j++) {
    box(ctx, j * 75, -200, 9, 400, 0, '#fff')
    box(ctx, -230, j * 55, 460, 8, 0, '#fff')
  }
  box(ctx, 94, -170, 39, 350, 10, '#b6d6fc')
  box(ctx, -190, 33, 70, 56, 9, '#c8e4b8')
  box(ctx, -115, -46, 101, 45, 8, '#b8dbaa')
  box(ctx, -230, 16, 460, 10, 0, '#ffe0a4')
  box(ctx, -14, -14, 28, 28, 14, '#fff')
  box(ctx, -10, -10, 20, 20, 10, '#2684fb')
  ctx.restore()
  text(ctx, '公园', 137, 462, 13, '#498665')
  box(ctx, 56, 471, 40, 40, 20, '#838b9a')
  searchIcon(ctx, 76, 491)
  box(ctx, 104, 471, 40, 40, 20, '#ff9030')
  for (let j = 0; j < 3; j++) box(ctx, 115 + j * 3.5, 480, 2, 9, 1, '#fff')
  box(ctx, 115, 487, 9, 4, 2, '#fff')
  box(ctx, 118, 489, 3, 13, 1.5, '#fff')
  box(ctx, 128, 480, 4, 22, 2, '#fff')
  box(ctx, 126, 481, 5, 12, 2, '#fff')
}

// 竖屏时将两页的卡片分成两行，避开横向折痕，右侧 Dock 移到底部。
function portraitHome(ctx, images, now, time) {
  ctx.save()
  statusBar(ctx, 610, time)
  ctx.restore()
  function placeCard(draw, x, y, left, top, scale) {
    ctx.save()
    ctx.translate(x, y)
    ctx.scale(scale, scale)
    ctx.translate(-left, -top)
    draw(ctx, now)
    ctx.restore()
  }
  placeCard(weekCard, 27, 57, 34, 56, 0.78)
  placeCard(dayCards, 320, 53, 26, 56, 0.85)
  placeCard(activityCards, 27, 191, 34, 220, 0.78)
  placeCard(mapCard, 320, 194, 34, 386, 0.74)
  box(ctx, 93, 726, 424, 86, 39, '#ffffff65')
  for (let i = 0; i < apps.length; i++) {
    const inDock = i >= 16
    ctx.save()
    ctx.translate(inDock ? 152 + i % 4 * 102 : 95 + i % 4 * 140,
      inDock ? 769 : 360 + Math.floor(i / 4) * 94)
    const size = inDock ? 1.45 : 1.32
    ctx.scale(size, size)
    icon(ctx, images, i, 0, 0, now)
    ctx.restore()
  }
  for (let i = 0; i < 3; i++) box(ctx, 287 + i * 15, 697, 6, 6, 3, i ? '#ffffff73' : '#fff')
  box(ctx, 233, 827, 144, 5, 3, '#fff')
}

function innerHome(ctx, images, now, time, turn) {
  ctx.translate(420, 305)
  ctx.rotate(turn * Math.PI / 2)
  const scale = 1 - 0.35 * Math.sin(turn * Math.PI)
  ctx.scale(scale, scale)
  // 保持壁纸贴合机身，两种布局交叉淡入淡出，手动停在中间也不会只剩壁纸。
  const blend = MathUtils.smoothstep(turn, 0.32, 0.68)
  if (blend < 1) {
    ctx.save()
    ctx.globalAlpha = 1 - blend
    ctx.translate(-420, -305)
    weekCard(ctx, now)
    activityCards(ctx)
    mapCard(ctx)
    ctx.translate(420, 0)
    home(ctx, images, now, time)
    ctx.restore()
  }
  if (blend > 0) {
    ctx.globalAlpha = blend
    ctx.translate(-305, -420)
    portraitHome(ctx, images, now, time)
  }
}

export async function createDuoScreen(material, ctx, background, cover) {
  const images = await loadIcons()
  const angle = bindHandoff(material, cover)
  const width = cover ? 420 : 840
  const height = 610
  ctx.canvas.width = width * 2
  ctx.canvas.height = height * 2
  ctx.scale(2, 2)
  ctx.textAlign = 'center'
  let previous = ''
  let turn = 0
  let time
  let now
  function draw() {
    ctx.drawImage(background, 0, 0, width, height)
    const sky = ctx.createLinearGradient(0, 0, 0, 390)
    sky.addColorStop(0, '#7998d9d9')
    sky.addColorStop(0.68, '#fff4ee66')
    sky.addColorStop(1, '#f6d4c100')
    box(ctx, 0, 0, width, height, 0, sky)
    ctx.save()
    if (cover) home(ctx, images, now, time)
    else innerHome(ctx, images, now, time, turn)
    ctx.restore()
    material.emissiveMap.needsUpdate = true
  }
  function paint(clock, degrees, date) {
    const moved = angle.value !== degrees
    angle.value = degrees
    const key = date.toDateString() + clock
    if (previous === key) return moved
    previous = key
    time = clock
    now = date
    draw()
    return true
  }
  function setOrientation(value) {
    const next = MathUtils.smootherstep(value, 0.5, 1)
    if (turn === next) return
    turn = next
    draw()
  }
  return cover ? { paint } : { paint, setOrientation }
}

// 直板机的图标沿用同一组本地素材，底栏单独排成横向一行。
export async function createIphoneGrid() {
  const images = await loadIcons()
  return (ctx, now) => {
    ctx.save()
    ctx.textAlign = 'center'
    ctx.textBaseline = 'alphabetic'
    box(ctx, 13, 706, 358, 92, 38, '#ffffff52')
    for (let i = 0; i < apps.length; i++) {
      ctx.save()
      ctx.translate(57 + i % 4 * 90, i >= 16 ? 752 : 298 + Math.floor(i / 4) * 99)
      ctx.scale(1.42, 1.42)
      icon(ctx, images, i, 0, 0, now)
      ctx.restore()
    }
    ctx.restore()
  }
}
