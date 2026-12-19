import { box, dot, face, googleMark, gradient, icon, path, text } from './foldIcons.js'
import { dateLabel, harmony, harmonyDock, hyperOS, oneUI, pager, row, status, weather } from './foldHome.js'

const ink = '#202331'
const dock = ['电话', '信息', '浏览器', '相机']
const week = '日一二三四五六'

function gesture(c) {
  box(c, 128, 801, 128, 5, 3, '#ffffffec')
}

function googleSearch(c, y, color) {
  box(c, 18, y, 348, 55, 28, color)
  googleMark(c, 50, y + 28, 0.72)
  box(c, 276, y + 15, 10, 19, 5, ink)
  c.save()
  c.translate(0, y)
  path(c, 'M272 27Q272 38 281 38Q290 38 290 27M281 38V42', ink, 2)
  c.restore()
  box(c, 317, y + 17, 24, 21, 6, ink)
  box(c, 320, y + 20, 18, 15, 4, color)
  dot(c, 329, y + 27, 4, ink)
}

function apple(c, now, time, grid) {
  status(c, 384, '', '#fff')
  text(c, time, 66, 23, 17, '#fff', 650)
  box(c, 25, 66, 154, 148, 32, gradient(c, 66, 148, '#3763a3', '#8fc0ea'))
  text(c, '北京', 44, 92, 17, '#fff', 600, 'left')
  text(c, '25°', 42, 126, 43, '#fff', 400, 'left')
  dot(c, 50, 165, 8, '#ffd84c')
  text(c, '晴', 73, 165, 14)
  text(c, '最高 28°  最低 16°', 101, 190, 13)
  box(c, 205, 66, 154, 148, 32, '#fffffff7')
  text(c, '星期' + week[now.getDay()], 224, 92, 15, '#e84238', 600, 'left')
  text(c, now.getDate(), 221, 129, 47, ink, 400, 'left')
  box(c, 223, 165, 4, 29, 2, '#3d8cf4')
  text(c, (now.getMonth() + 1) + ' 月', 237, 180, 17, '#666874', 500, 'left')
  text(c, '天气', 102, 231, 15)
  text(c, '日历', 282, 231, 15)
  box(c, 153, 663, 78, 29, 15, '#ffffff42')
  text(c, '搜索', 192, 677, 14)
  grid(c, now)
}

function magic(c, now, time, robot) {
  status(c, 384, time)
  text(c, time, 192, 128, 76, '#fff', 350)
  text(c, dateLabel(now), 192, 187, 18)
  box(c, 20, 242, 344, 114, 31, gradient(c, 242, 114, '#ffffff50', '#c3d1ed28'))
  dot(c, 62, 298, 20, '#ffda63')
  text(c, '25°', 120, 283, 33)
  text(c, '北京  晴', 120, 320, 15)
  box(c, 187, 267, 1, 64, 0, '#fff7')
  text(c, '4,350 步', 266, 285, 20, '#fff', 600)
  box(c, 211, 318, 118, 8, 4, '#ffffff52')
  box(c, 211, 318, 83, 8, 4, '#98f0c6')
  row(c, 'magic', now, ['天气', '日历', '图库', '音乐'], robot ? 417 : 464, 58)
  row(c, 'magic', now, ['时钟', '文件', robot ? '便签' : '游戏中心', '设置'], robot ? 514 : 567, 58)
  // Robot Phone 的拍照按钮由 Vue 投影到这个间隙，避免挡住应用入口。
  if (!robot) pager(c, 192, 667)
  box(c, 12, 701, 360, 87, 35, gradient(c, 701, 87, '#e4ebff5e', '#c0d8ff32'))
  row(c, 'magic', now, dock, 744, 57, 384, false)
  gesture(c)
}

function colorOS(c, now, time, plus) {
  const os = plus ? 'oneplus' : 'colorOS'
  status(c, 384, time)
  const x = plus ? 32 : 192
  const align = plus ? 'left' : 'center'
  text(c, dateLabel(now), x, 93, 20, '#fff', 500, align)
  c.save()
  c.shadowColor = '#361e1488'
  c.shadowBlur = 6
  text(c, time, x, 156, 75, '#fff', plus ? 400 : 550, align)
  if (plus && time.startsWith('1')) text(c, '1', x, 156, 75, '#ff3134', 400, align)
  c.restore()
  text(c, '北京   晴   25°', x, 221, 17, '#fff', 500, align)
  if (plus) {
    icon(c, os, '日历', now, 57, 428, 58)
    icon(c, os, '设置', now, 327, 428, 58)
    row(c, os, now, ['图库', '文件', '音乐', '天气', '游戏中心'], 551, 51)
  } else {
    box(c, 22, 321, 340, 107, 28, '#fffdfaeb')
    icon(c, os, '音乐', now, 77, 374, 66, false)
    text(c, '音乐', 132, 360, 19, ink, 650, 'left')
    text(c, '本地播放', 132, 390, 15, '#7c736d', 400, 'left')
    path(c, 'M270 356V392L298 374Z', ink)
    path(c, 'M311 365V383L324 374ZM324 365H327V383H324Z', ink)
    row(c, os, now, ['图库', '日历', '文件', '设置'], 518, 59)
    row(c, os, now, ['天气', '音乐', '时钟', '便签'], 614, 59)
  }
  pager(c, 192, 688)
  row(c, os, now, dock, 750, 59, 384, false)
  gesture(c)
}

function originOS(c, now, time, model) {
  const game = model === 'iqoo'
  const os = game ? 'iqoo' : 'origin'
  status(c, 384, time)
  text(c, time, 192, 132, 83, '#fff', 500)
  text(c, dateLabel(now), 192, 197, 18)
  if (model === 'x300') {
    weather(c, 23, 276, 155)
    box(c, 202, 276, 158, 155, 30, '#fcfff3f5')
    text(c, '星期' + week[now.getDay()], 281, 308, 17, '#428459', 650)
    text(c, now.getDate(), 281, 361, 59, ink, 600)
    text(c, (now.getMonth() + 1) + ' 月', 281, 407, 16, ink)
  } else {
    box(c, 20, 303, 163, 144, 33, game ? '#091327d9' : '#efefffd9')
    box(c, 199, 303, 165, 144, 33, game ? '#101b30dd' : '#d8e9ffdd')
    if (game) {
      text(c, '游戏空间', 101, 337, 18)
      text(c, '144', 88, 389, 41, '#71e4ff', 700)
      text(c, 'Hz', 144, 397, 16)
      text(c, '性能模式', 281, 337, 18)
      for (let i = 0; i < 9; i++) box(c, 223 + i * 13, 414 - i * 6, 8, 10 + i * 6, 3, i < 7 ? '#74dbff' : '#496076')
    } else {
      c.save()
      c.translate(37, 311)
      c.scale(2, 2)
      face(c, now)
      c.restore()
      text(c, '今日步数', 281, 333, 16, '#32405b')
      text(c, '4,350', 281, 374, 33, ink, 700)
      box(c, 224, 407, 115, 10, 5, '#b4cce7')
      box(c, 224, 407, 83, 10, 5, '#288de2')
    }
  }
  row(c, os, now, ['图库', '音乐', '日历', game ? '游戏中心' : '时钟'], 515, 58)
  row(c, os, now, ['天气', '文件', '计算器', '设置'], 613, 58)
  pager(c, 192, 685)
  row(c, os, now, dock, 747, 60, 384, false)
  gesture(c)
}

function android(c, now, time, sony) {
  status(c, 384, time)
  if (sony) {
    text(c, time, 192, 144, 61, '#fff', 300)
    text(c, dateLabel(now), 192, 190, 16)
    icon(c, 'google', '音乐', now, 43, 420, 53)
    icon(c, 'google', '游戏中心', now, 341, 420, 53)
  } else {
    text(c, dateLabel(now), 28, 98, 21, '#fff', 600, 'left')
    dot(c, 39, 139, 10, '#ffda55')
    text(c, '25°C', 85, 139, 18)
    c.save()
    c.translate(191, 320)
    for (let i = 0; i < 12; i++) {
      c.rotate(Math.PI / 6)
      dot(c, 0, -72, 41, '#ffe0c5')
    }
    dot(c, 0, 0, 70, '#ffe0c5')
    dot(c, 0, 86, 6, '#b45a29')
    for (const [a, length, width, color] of [
      [now.getHours() * 30 + now.getMinutes() / 2, 48, 17, '#4b241e'],
      [now.getMinutes() * 6, 76, 11, '#9d4e36']
    ]) {
      c.save()
      c.rotate(a * Math.PI / 180)
      box(c, -width / 2, -length, width, length + 6, width / 2, color)
      c.restore()
    }
    dot(c, 0, 0, 7, '#fda68d')
    c.restore()
  }
  row(c, 'google', now, ['Google', 'Play 商店', '地图', '视频', '日历'], sony ? 519 : 544, 52)
  googleSearch(c, sony ? 605 : 715, sony ? '#f3f4f3' : '#fff1e9')
  row(c, 'google', now, ['电话', '信息', 'Chrome', '相册', '相机'], sony ? 737 : 653, 54, 384, false)
  gesture(c)
}

function redmagic(c, now, time) {
  status(c, 384, time)
  text(c, time, 192, 126, 75, '#fff', 750)
  text(c, dateLabel(now), 192, 184, 18)
  box(c, 28, 484, 328, 82, 13, '#161620ec')
  box(c, 28, 494, 4, 62, 2, '#ff234d')
  icon(c, 'gaming', '游戏空间', now, 74, 525, 58, false)
  text(c, '游戏空间', 118, 511, 18, '#fff', 600, 'left')
  text(c, 'GAME SPACE', 118, 539, 13, '#f3667d', 600, 'left')
  path(c, 'M294 512L307 525L294 538M309 512L322 525L309 538', '#ff3158', 4)
  row(c, 'gaming', now, ['游戏中心', '音乐', '图库', '设置'], 629, 57)
  row(c, 'gaming', now, dock, 750, 57, 384, false)
  gesture(c)
}

// 共用系统复用折叠机单屏布局，按直板屏幕比例调整纵向间距。
export function drawPhoneHome(c, style, now, time, grid) {
  switch (style) {
    case 'ios': return apple(c, now, time, grid)
    case 'harmony':
      harmony(c, now, 1)
      c.translate(21, 0)
      return harmonyDock(c, now, true)
    case 'one':
      c.scale(384 / 410, 816 / 868)
      return oneUI(c, now, time, true, true)
    case 'mi':
    case 'redmi':
      c.scale(1, 816 / 826)
      return hyperOS(c, now, time)
    case 'robot':
    case 'win': return magic(c, now, time, style === 'robot')
    case 'oppo':
    case 'oneplus': return colorOS(c, now, time, style === 'oneplus')
    case 'x300':
    case 'x500':
    case 'iqoo': return originOS(c, now, time, style)
    case 'pixel':
    case 'sony': return android(c, now, time, style === 'sony')
    case 'redmagic': return redmagic(c, now, time)
  }
}
