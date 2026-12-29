import { box, dot, face, googleMark, gradient, icon, path, text } from './foldIcons.js'

const ink = '#1e2031'
const dock = ['电话', '信息', '浏览器', '相机']
const week = '日一二三四五六'

function dateLabel(now) {
  return (now.getMonth() + 1) + '月' + now.getDate() + '日  星期' + week[now.getDay()]
}

function row(c, os, now, names, y, size, width = 384, labels = true) {
  names.forEach((name, i) => icon(c, os, name, now, (i + 0.5) * width / names.length, y, size, labels))
}

function status(c, width, time, color = '#fff') {
  text(c, time, 30, 22, 16, color, 600, 'left')
  c.save()
  c.translate(width - 91, 15)
  for (let i = 0; i < 4; i++) box(c, i * 4, 10 - i * 3, 3, 3 + i * 3, 1, color)
  path(c, 'M21 4Q30 -3 39 4L30 14Z', color)
  box(c, 45, 2, 22, 11, 3, color)
  box(c, 68, 5, 2, 5, 1, color)
  c.restore()
}

function pager(c, x, y, dark = false) {
  const color = dark ? ink : '#fff'
  box(c, x - 16, y - 3, 14, 6, 3, color)
  for (const dx of [6, 16]) dot(c, x + dx, y, 2.6, color + '88')
}

function search(c, x, y, w, color, foreground) {
  box(c, x, y, w, 34, 17, color)
  const mid = x + w / 2
  dot(c, mid - 17, y + 16, 6, foreground)
  dot(c, mid - 17, y + 16, 4, color)
  text(c, '搜索', mid + 8, y + 17, 14, foreground)
}

function weather(c, x, y, size) {
  box(c, x, y, size, size, 26, gradient(c, y, size, '#4281dfee', '#9ecffaed'))
  dot(c, x + size - 28, y + 29, 10, '#ffe37a')
  text(c, '北京', x + 18, y + 24, 15, '#fff', 500, 'left')
  text(c, '25°', x + 16, y + 57, 43, '#fff', 400, 'left')
  text(c, '晴  空气优', x + 18, y + size - 46, 14, '#fff', 500, 'left')
  text(c, '28° / 16°', x + 18, y + size - 23, 14, '#fff', 500, 'left')
}

// 大屏左页的日历以本地日期为基准，跨月时仍显示完整的一周。
function calendar(c, now, x, y, w, one) {
  box(c, x, y, w, 144, 27, one ? '#ffffffdb' : '#e4efffe8')
  text(c, (now.getMonth() + 1) + '月', x + 24, y + 31, 24, ink, 700, 'left')
  text(c, now.getFullYear(), x + w - 24, y + 31, 17, '#646e80', 500, 'right')
  for (let i = 0; i < 7; i++) {
    const date = new Date(now.getFullYear(), now.getMonth(), now.getDate() - now.getDay() + i)
    const mid = x + 18 + (i + 0.5) * (w - 36) / 7
    const today = i === now.getDay()
    text(c, week[i], mid, y + 70, 14, '#656c7d')
    if (today) dot(c, mid, y + 108, 19, one ? '#23bd68' : '#3288ff')
    text(c, date.getDate(), mid, y + 108, 18, today ? '#fff' : ink, 600)
  }
}

function oneUI(c, now, time, cover, tall = false) {
  const w = 410
  const card = '#ffffffe0'
  const width = cover ? w : 2 * w
  status(c, width, time, ink)
  if (!cover) {
    calendar(c, now, 22, 69, 366, true)
    box(c, 22, 232, 366, 168, 32, card)
    text(c, '每日活动', 52, 269, 20, ink, 700, 'left')
    const colors = ['#22ce8e', '#47bcff', '#fa70b7']
    c.save()
    c.translate(110, 331)
    colors.forEach((color, i) => {
      const s = 1 - i * 0.24
      c.save()
      c.scale(s, s)
      path(c, 'M0 43C-88 -9 -29 -64 0 -29C29 -64 88 -9 0 43Z', color, 8 / s)
      c.restore()
      dot(c, 85, -33 + i * 32, 6, color)
      text(c, ['4,350 步', '35 分钟', '168 千卡'][i], 102, -33 + i * 32, 18, ink, 600, 'left')
    })
    c.restore()
    row(c, 'one', now, ['日历', '文件', '音乐', '健康'], 468, 57, w)
    row(c, 'one', now, ['计算器', '便签', '天气', '时钟'], 586, 60, w, false)
    c.translate(w, 0)
  }
  box(c, 22, 69, 366, 144, 30, card)
  text(c, time, 44, 116, 49, ink, 650, 'left')
  text(c, dateLabel(now), 44, 174, 17, ink, 600, 'left')
  box(c, 227, 91, 5, 42, 3, '#f7a92e')
  text(c, '09:30', 245, 100, 16, ink, 600, 'left')
  text(c, '晨间计划', 245, 123, 15, '#505369', 500, 'left')
  box(c, 227, 151, 5, 33, 3, '#6e88ed')
  text(c, '18:00  散步', 245, 167, 15, ink, 500, 'left')
  box(c, 22, 232, 174, 168, 32, card)
  text(c, '步数', 44, 262, 17, '#139c49', 700, 'left')
  text(c, '4,350', 42, 308, 38, ink, 700, 'left')
  text(c, '/ 6,000 步', 44, 338, 14, '#696d80', 500, 'left')
  box(c, 42, 362, 132, 17, 9, '#d4e3d7')
  box(c, 42, 362, 96, 17, 9, '#2bd049')
  box(c, 212, 232, 176, 76, 38, '#519df6')
  dot(c, 252, 270, 18, '#ffdc57')
  text(c, '25°', 320, 260, 26, '#fff', 700)
  text(c, '晴  北京', 317, 287, 14)
  box(c, 212, 324, 176, 76, 38, card)
  dot(c, 252, 362, 26, '#fff')
  text(c, now.getDate(), 252, 361, 24, ink, 700)
  text(c, '星期' + week[now.getDay()], 326, 362, 17, ink, 600)
  if (tall) {
    search(c, 25, 440, 360, '#ffffffc9', '#4e5160')
    row(c, 'one', now, ['日历', '文件', '音乐', '健康'], 549, 57, w)
    c.translate(0, 208)
  }
  row(c, 'one', now, ['图库', '时钟', '设置', 'Play 商店'], 468, 57, w)
  row(c, 'one', now, dock, 586, 60, w, false)
  c.translate(cover ? 0 : -w, 0)
  pager(c, width / 2, 536, true)
  box(c, width / 2 - 58, 643, 116, 5, 3, ink)
}

function hyperOS(c, now, time) {
  status(c, 384, time)
  text(c, dateLabel(now), 192, 94, 18)
  text(c, time, 192, 160, 82, '#fff', 600)
  weather(c, 22, 267, 158)
  text(c, '天气', 101, 442, 13)
  box(c, 204, 267, 158, 158, 28, '#d9e7fa88')
  icon(c, 'mi', '日历', now, 246, 308, 56, false)
  icon(c, 'mi', '便签', now, 320, 308, 56, false)
  icon(c, 'mi', '文件', now, 246, 382, 56, false)
  const tools = ['时钟', '相机', '计算器', '天气']
  tools.forEach((name, i) =>
    icon(c, 'mi', name, now, 305 + i % 2 * 30, 367 + Math.floor(i / 2) * 30, 26, false))
  text(c, '系统工具', 283, 442, 13)
  row(c, 'mi', now, ['图库', '游戏中心', '计算器', '手机管家'], 506, 57)
  row(c, 'mi', now, ['小米社区', '浏览器', '商城', '设置'], 604, 57)
  search(c, 150, 676, 84, '#ffffff45', '#fff')
  row(c, 'mi', now, dock, 765, 59, 384, false)
  box(c, 132, 811, 120, 5, 3, '#ffffffda')
}

function motorola(c, now, time, cover, reversed) {
  // 合盖时双摄位于右下方，摊开看背面时位于左上方。
  if (reversed) c.translate(0, 138)
  if (!cover) status(c, 384, time)
  const x = cover ? 192 : 32
  const align = cover ? 'center' : 'left'
  const y = cover ? 107 : 181
  text(c, dateLabel(now), x, y - 61, 18, '#fff', 500, align)
  text(c, time, x, y, 84, '#fff', 700, align)
  dot(c, cover ? 148 : 44, y + 64, 11, '#ffd569')
  text(c, '25°  晴', cover ? 206 : 100, y + 64, 21)
  const apps = ['电话', '信息', 'Chrome', '相机']
  if (cover) {
    row(c, 'moto', now, apps, 235, 52, 384, false)
    pager(c, 192, 285)
    return
  }
  box(c, 23, 327, 338, 58, 29, '#fffffff0')
  googleMark(c, 55, 356, 0.75)
  box(c, 277, 343, 10, 18, 6, '#4384eb')
  path(c, 'M273 355Q274 374 291 360M282 366V371', '#35b86d', 3)
  box(c, 308, 344, 26, 24, 7, '#4384eb')
  box(c, 311, 347, 20, 18, 4, '#fff')
  dot(c, 321, 356, 5, '#4384eb')
  dot(c, 333, 366, 4, '#24ba7b')
  row(c, 'moto', now, ['Moto', '相册', '日历', 'Play 商店'], 641, 60)
  path(c, 'M185 734L192 728L199 734', '#fff', 2)
  row(c, 'moto', now, apps, 794, 62, 384, false)
  box(c, 127, 861, 130, 5, 3, '#fff')
}

export const desktops = {
  'samsung-galaxy-z-fold-wide': { width: 410, height: 660, draw: oneUI },
  'motorola-razr-70-ultra': { width: 384, height: 440, draw: motorola }
}

// Mate XT 的三栏和双栏模式共享左边的时钟与服务卡，最右栏只在三屏展开时出现。
function gallery(c, x, y, width) {
  c.save()
  c.translate(x, y)
  c.scale(width / 320, 1)
  box(c, 0, 0, 320, 174, 24, gradient(c, 0, 165, '#71b6ef', '#ffdfb8'))
  c.clip()
  dot(c, 229, 62, 29, '#fff0bb')
  path(c, 'M0 122L70 68L108 92L144 63L208 113L320 90V174H0Z', '#9381a2')
  path(c, 'M0 124L113 102L194 127L320 76V174H0Z', '#4d547b')
  path(c, 'M0 134Q110 103 320 140V174H0Z', '#efb55d')
  path(c, 'M0 174L195 132Q211 124 157 117Q242 126 216 135L128 174Z', '#357ad1')
  c.restore()
}

export function harmony(c, now, panels) {
  const time = [now.getHours(), now.getMinutes()].map(n => String(n).padStart(2, '0')).join(':')
  const width = 384 * panels
  status(c, width, time)
  text(c, time, 192, 147, 83, '#fff', 300)
  text(c, dateLabel(now), 192, 218, 18)
  box(c, 24, 294, 155, 166, 23, '#ffffffef')
  c.save()
  c.translate(49, 304)
  c.scale(1.65, 1.65)
  face(c, now)
  c.restore()
  text(c, '北京', 102, 434, 17, ink, 600)
  text(c, '时钟', 102, 478, 14)
  if (panels === 1) {
    weather(c, 205, 294, 155)
    text(c, '天气', 282, 478, 14)
  } else {
    search(c, 205, 294, 155, '#fffffff0', '#3c414f')
    icon(c, 'harmony', '音乐', now, 242, 418, 58)
    icon(c, 'harmony', '文件', now, 325, 418, 58)
  }
  row(c, 'harmony', now, ['便签', '健康', '设置', '图库'], 554, 56)
  if (panels >= 2) {
    c.save()
    c.translate(384, 0)
    gallery(c, 24, 68, 336)
    text(c, '图库', 192, 259, 14)
    box(c, 24, 294, 336, 166, 23, '#c7dcedce')
    weather(c, 30, 300, 154)
    box(c, 192, 300, 162, 73, 19, '#fffc')
    text(c, '4,350 步', 254, 336, 18, ink, 600)
    dot(c, 326, 336, 15, '#ff863a')
    text(c, '♥', 326, 336, 16)
    box(c, 192, 381, 162, 73, 19, '#fffc')
    icon(c, 'harmony', '音乐', now, 228, 418, 46, false)
    text(c, '音乐', 281, 418, 16, ink)
    text(c, '▶', 327, 418, 17, ink)
    text(c, '组合卡片', 192, 478, 14)
    row(c, 'harmony', now, ['日历', '天气', '计算器', '时钟'], 554, 56)
    c.restore()
  }
  if (panels === 3) {
    c.save()
    c.translate(768, 0)
    calendar(c, now, 24, 84, 336, false)
    text(c, '日历', 192, 255, 14)
    box(c, 24, 294, 155, 166, 23, '#fff9d6')
    box(c, 24, 294, 155, 44, [23, 23, 0, 0], '#ffdb65')
    text(c, '全部笔记', 101, 315, 17, ink, 600)
    text(c, '旅行清单', 101, 369, 19, ink, 600)
    text(c, '相机  ·  耳机', 101, 413, 15, '#776953')
    box(c, 205, 294, 155, 166, 23, '#fffc')
    const tools = ['文件', '天气', '时钟', '计算器', '音乐', '日历', '信息', '相机', '图库']
    tools.forEach((name, i) => icon(c, 'harmony', name, now, 236 + i % 3 * 46, 326 + Math.floor(i / 3) * 50, 39, false))
    text(c, '备忘录', 101, 478, 14)
    text(c, '实用工具', 282, 478, 14)
    row(c, 'harmony', now, dock, 554, 56)
    c.restore()
  }
}

// 底栏独立于卡片，折叠时随可见屏宽居中移动。
export function harmonyDock(c, now, compact) {
  const width = compact ? 342 : 700
  pager(c, width / 2, 662)
  box(c, 0, 703, 342, 82, 24, '#e2e7f5aa')
  row(c, 'harmony', now, dock, 744, 56, 342, false)
  if (!compact) {
    c.translate(358, 0)
    box(c, 0, 703, 342, 82, 24, '#e2e7f5aa')
    row(c, 'harmony', now, ['图库', '设置', '天气', '时钟'], 744, 56, 342, false)
    c.translate(-358, 0)
  }
  box(c, width / 2 - 63, 801, 126, 5, 3, '#fff')
}

export { dateLabel, hyperOS, oneUI, pager, row, status, weather }
