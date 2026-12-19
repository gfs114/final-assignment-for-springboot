// 桌面元素统一用逻辑像素。图标在 64 × 64 的局部坐标内绘制，可复用到文件夹和底栏。
export function box(c, x, y, w, h, radius, color) {
  c.fillStyle = color
  c.beginPath()
  c.roundRect(x, y, w, h, radius)
  c.fill()
}

export function dot(c, x, y, r, color) {
  c.fillStyle = color
  c.beginPath()
  c.arc(x, y, r, 0, 2 * Math.PI)
  c.fill()
}

export function text(c, value, x, y, size, color = '#fff', weight = 500, align = 'center') {
  c.fillStyle = color
  const family = c.canvas.style?.fontFamily || '"Segoe UI", "Microsoft YaHei"'
  c.font = weight + ' ' + size + 'px ' + family + ', sans-serif'
  c.textAlign = align
  c.textBaseline = 'middle'
  c.fillText(value, x, y)
}

export function gradient(c, y, h, top, bottom) {
  const g = c.createLinearGradient(0, y, 0, y + h)
  g.addColorStop(0, top)
  g.addColorStop(1, bottom)
  return g
}

export function path(c, d, color, stroke = 0) {
  const p = new Path2D(d)
  if (stroke) {
    c.lineWidth = stroke
    c.lineCap = 'round'
    c.lineJoin = 'round'
    c.strokeStyle = color
    c.stroke(p)
  } else {
    c.fillStyle = color
    c.fill(p)
  }
}

export function face(c, now) {
  dot(c, 32, 32, 30, '#fff')
  for (let i = 0; i < 60; i++) {
    c.save()
    c.translate(32, 32)
    c.rotate(i * Math.PI / 30)
    if (i % 15 === 0) {
      c.translate(0, -22)
      c.rotate(-i * Math.PI / 30)
      text(c, i / 5 || 12, 0, 0, 7, '#161625', 600)
    } else box(c, -0.45, -28, 0.9, i % 5 ? 1.6 : 4, 0, '#646777')
    c.restore()
  }
  const minutes = now.getMinutes()
  for (const [v, len, width] of [[now.getHours() * 5 + minutes / 12, 13, 2.6], [minutes, 20, 1.8]]) {
    c.save()
    c.translate(32, 32)
    c.rotate(v * Math.PI / 30)
    box(c, -width / 2, -len, width, len + 3, 1, '#121722')
    c.restore()
  }
  dot(c, 32, 32, 1.8, '#f46a36')
}

const blue = '#287aec'
const white = '#fff'
const ink = '#202432'
const green = '#26cc67'
const google = ['#4285f4', '#34a853', '#fbbc04', '#ea4335']

export function googleMark(c, x, y, scale) {
  c.save()
  c.translate(x, y)
  c.scale(scale, scale)
  const stops = [0, 0.28, 0.86, 1.15, 1.76]
  for (let i = 0; i < 4; i++) {
    c.beginPath()
    c.arc(0, 0, 15, Math.PI * stops[i], Math.PI * stops[i + 1])
    c.lineWidth = 7
    c.lineCap = 'butt'
    c.strokeStyle = google[i]
    c.stroke()
  }
  box(c, 0, -3, 18.5, 6, 0, blue)
  c.restore()
}

function petals(c, colors, w, h, r) {
  c.save()
  c.translate(32, 32)
  for (const color of colors) {
    box(c, -w / 2, -25, w, h, r, color)
    c.rotate(Math.PI * 2 / colors.length)
  }
  c.restore()
}

function glyph(c, name, os, now) {
  const one = os === 'one'
  const mi = os === 'mi'
  const moto = os === 'moto' || os === 'google'
  const origin = os === 'origin' || os === 'iqoo'
  const colorOS = os === 'colorOS' || os === 'oneplus'
  switch (name) {
    case '电话':
      path(c, 'M13 14Q19 9 24 15L28 24Q29 27 23 30Q27 39 36 42Q39 35 43 37L52 42Q56 45 51 51C39 61 3 26 13 14', moto ? blue : white)
      break
    case '信息':
      if (moto) box(c, 17, 13, 39, 29, 11, '#7dc6ff')
      path(c, 'M32 13C61 13 61 49 32 49L24 48L13 54L16 43C1 29 13 13 32 13', moto ? blue : white)
      if (one) for (const x of [22, 32, 42]) dot(c, x, 31, 2.6, blue)
      break
    case '浏览器':
      dot(c, 32, 32, 19, one ? white : gradient(c, 9, 42, '#77e4ff', '#196af1'))
      path(c, 'M13 33C-18 71 78 27 53 21L50 20', one ? '#ac83ff' : '#99defe', 5)
      break
    case '相机':
      box(c, 8, 16, 48, 35, 10, one ? '#313037' : '#484953')
      box(c, 22, 11, 20, 9, 4, '#42444d')
      dot(c, 32, 33, 15, '#969dac')
      dot(c, 32, 33, 12, '#121829')
      dot(c, 32, 33, 7, '#29335b')
      dot(c, 35, 29, 3, '#a1bcff')
      dot(c, 49, 22, 2, '#ffe4b3')
      break
    case '图库':
      if (origin || colorOS || os === 'magic') {
        dot(c, 22, 17, 6, '#f5ffff')
        path(c, 'M3 45L23 22Q27 18 31 22L60 48Q32 55 3 45', '#d0f3ff')
        path(c, 'M9 47L38 28Q43 24 47 29L61 47Q38 56 9 47', '#44aaf7')
      } else if (one) petals(c, Array(6).fill(white), 10, 20, 6)
      else if (mi) petals(c, ['#57dcfb', '#ab70ff', '#ff566a', '#ffce49', '#5cde9a'], 21, 28, [11, 11, 2, 11])
      else petals(c, ['#56d0e6', '#4278ff', '#b564ef', '#fe4988', '#ff9b3d', '#ffcf3c', '#8fdb54', '#32ca91'], 14, 25, [9, 1, 8, 4])
      break
    case '相册':
      petals(c, ['#e94335', '#4285f4', '#34a853', '#fbbc04'], 24, 24, [12, 12, 0, 0])
      break
    case '设置':
      petals(c, Array(12).fill(one ? white : '#4f5565'), 6, 10, 1)
      dot(c, 32, 32, 20, one ? white : '#555b69')
      dot(c, 32, 32, 13, '#bbbfc7')
      dot(c, 32, 32, 10, one ? '#687694' : '#343745')
      break
    case '日历':
      text(c, '周' + '日一二三四五六'[now.getDay()], 32, 14, 12, one ? green : '#e85239', 700)
      text(c, now.getDate(), 32, 37, 32, ink, 600)
      break
    case '时钟':
      if (origin) {
        dot(c, 32, 32, 26, white)
        c.save()
        c.translate(32, 32)
        c.rotate((now.getHours() + now.getMinutes() / 60) * Math.PI / 6)
        box(c, -2, -16, 4, 18, 2, ink)
        c.rotate(now.getMinutes() * Math.PI / 30 - (now.getHours() + now.getMinutes() / 60) * Math.PI / 6)
        box(c, -1, -23, 2, 25, 1, ink)
        c.restore()
        dot(c, 54, 32, 2, '#ff4155')
      } else face(c, now)
      break
    case '文件':
      path(c, 'M8 18Q8 13 13 13H25L31 19H52Q56 19 56 24V47Q56 51 51 51H13Q8 51 8 47Z', '#ffb420')
      box(c, 8, 23, 48, 27, 4, gradient(c, 23, 27, '#ffe37c', '#ffad02'))
      break
    case '便签':
      path(c, 'M12 43L41 14Q47 8 53 15Q56 19 51 24L22 52L10 54Z', white)
      break
    case '天气':
      dot(c, 39, 23, 11, '#ffcf32')
      dot(c, 25, 33, 11, white)
      box(c, 9, 32, 45, 16, 9, white)
      break
    case '音乐':
      path(c, 'M23 44V19L46 14V39M23 25L46 20', white, 4)
      dot(c, 18, 45, 7, white)
      dot(c, 41, 40, 7, white)
      break
    case '健康':
      path(c, 'M32 53C-13 19 22 3 32 21C42 3 77 19 32 53', white)
      break
    case '商城':
      path(c, 'M17 12Q18 38 47 12', white, 3)
      text(c, 'mi', 32, 41, 18, white, 700)
      break
    case '小米社区':
      text(c, 'mi', 32, 29, 35, white, 700)
      break
    case '手机管家':
      path(c, 'M13 12L31 17L51 12V32Q51 48 32 55Q13 47 13 32Z', '#fff')
      path(c, 'M36 19L23 35H31L28 47L41 30H33Z', '#0fba83')
      break
    case '计算器':
      box(c, 33, 33, 27, 27, 8, '#ff8b09')
      text(c, '+', 18, 16, 23, ink, 700)
      text(c, '−', 46, 16, 23, ink, 700)
      text(c, '×', 18, 44, 23, ink, 700)
      text(c, '=', 46, 44, 23, white, 700)
      break
    case '游戏中心':
      path(c, 'M10 43Q12 11 24 20L40 20Q52 11 54 43Q54 53 41 41H23Q10 53 10 43', white)
      path(c, 'M18 30H28M23 25V35', '#f4633a', 3)
      dot(c, 42, 28, 3, blue)
      dot(c, 37, 33, 3, green)
      break
    case 'Google':
      googleMark(c, 32, 32, 1.1)
      break
    case '地图':
      path(c, 'M32 56Q12 35 12 24A20 20 0 0 1 52 24Q52 35 32 56', google[1])
      path(c, 'M12 25A20 20 0 0 1 46 10L32 25Z', google[3])
      path(c, 'M12 25L26 12L43 12L19 41Z', google[2])
      dot(c, 32, 25, 8, white)
      break
    case '视频':
      path(c, 'M17 15Q32 4 51 19L57 31L51 46Q32 57 17 47L8 31Z', '#ff3749')
      path(c, 'M26 20L45 32L26 44Z', white)
      break
    case '游戏空间':
      path(c, 'M8 11L27 25V54L17 45V32ZM56 11L37 25V54L47 45V32Z', '#ff284a')
      break
    case 'Moto':
      dot(c, 32, 32, 26, '#1a3d80')
      path(c, 'M10 46L23 13L32 35L41 13L54 46Q43 22 32 48Q21 22 10 46', white)
      break
    case 'Play 商店':
      path(c, 'M15 9L40 32L15 55Z', '#42adff')
      path(c, 'M15 9L45 25L34 34Z', google[1])
      path(c, 'M15 55L34 31L45 39Z', google[3])
      path(c, 'M44 25L56 32L44 39L36 32Z', google[2])
      break
    case 'Chrome':
      dot(c, 32, 32, 26, google[3])
      path(c, 'M8 22L28 57A26 26 0 0 1 8 22M26 31L44 35L30 58L24 56Z', google[1])
      path(c, 'M32 21L56 21A26 26 0 0 1 30 58L43 34Z', google[2])
      dot(c, 32, 32, 12, white)
      dot(c, 32, 32, 10, google[0])
      break
  }
}

export function icon(c, os, name, now, x, y, size, label = true) {
  const colors = {
    电话: '#24d653', 信息: os === 'mi' ? '#20d93c' : '#1899ff',
    浏览器: os === 'one' ? '#6354e6' : white, 相机: '#e1e3e8',
    图库: os === 'one' ? '#ff455d' : white, 天气: blue,
    设置: os === 'one' ? '#707e9c' : '#cdd1d8', 便签: '#ffbd12',
    音乐: os === 'harmony' ? '#7364fa' : '#fa427d', 健康: '#ff7040',
    商城: '#ff7625', 小米社区: '#ff5b00', 手机管家: '#00ca83', 游戏中心: '#f98442'
  }
  const theme = {
    origin: { 图库: '#42ceff', 设置: '#d9dce5', 电话: '#00c688', 时钟: '#e8e9ec', 音乐: '#ff775a' },
    iqoo: { 图库: '#1a2936', 设置: '#1c1f2a', 电话: '#0fba89', 时钟: '#373b48', 音乐: '#ff6c19' },
    magic: { 图库: '#2f83f8', 信息: '#1cc570', 音乐: '#ee4d66', 天气: '#2caaff' },
    colorOS: { 图库: '#10cfa2', 信息: '#08bf6c', 浏览器: '#fff', 文件: '#fff3d2' },
    oneplus: { 图库: '#1283f4', 信息: '#197ff9', 音乐: '#eb3044' },
    gaming: { 游戏空间: '#20232c', 设置: '#494858', 音乐: '#d72244', 图库: '#353644' },
    google: { 音乐: '#8041e5', 相机: '#32353f' }
  }[os]
  const color = theme?.[name] || (os === 'moto' || os === 'google' ? white : colors[name] || white)
  c.save()
  c.translate(x - size / 2, y - size / 2)
  c.scale(size / 64, size / 64)
  c.shadowColor = '#12091c33'
  c.shadowBlur = 4
  c.shadowOffsetY = 2
  const radius = { one: 24, harmony: 15, moto: 32, mi: 17, google: 32, magic: 19, origin: 17, iqoo: 15, colorOS: 20, oneplus: 16, gaming: 8 }[os]
  box(c, 0, 0, 64, 64, radius, color)
  c.shadowColor = 'transparent'
  box(c, 0, 0, 64, 64, radius, gradient(c, 0, 64, '#ffffff42', '#00000008'))
  glyph(c, name, os, now)
  c.restore()
  if (label) {
    c.save()
    const dark = os === 'one'
    c.shadowColor = dark ? '#ffffffb0' : '#08031ad9'
    c.shadowBlur = 4
    text(c, name, x, y + size / 2 + 14, 13, dark ? ink : white)
    c.restore()
  }
}
