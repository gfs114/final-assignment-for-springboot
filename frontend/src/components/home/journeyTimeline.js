// 章节入口取在动作前的稳定构图上，直接定位和反向回看使用同一时间轴。
export const chapters = [
  { title: '数码硬件图鉴', mark: 0, start: 0, accent: '#ffab71', glow: '#693620', bg: '#100e10' },
  { title: '小米 17 Pro Max', mark: 19, start: 15, accent: '#8fe4c5', glow: '#104b41', bg: '#071516' },
  { title: 'MatePad Pro Max', mark: 35, start: 30, accent: '#97c6ff', glow: '#234775', bg: '#080f20' },
  { title: 'iPad Pro', mark: 51, start: 45, accent: '#325ba0', glow: '#fcfdff', bg: '#bbcce1' },
  { title: 'AirPods Pro 3', mark: 70, start: 65, accent: '#204e73', glow: '#e6f8ff', bg: '#8fb4ce' },
  { title: 'WH-1000XM6', mark: 86, start: 81, accent: '#b4d6ff', glow: '#354762', bg: '#0d101b' },
  { title: '探索数码世界', mark: 99, start: 92, accent: '#b8d4ff', glow: '#2a3a54', bg: '#0a101b' }
]

export function ease(t, a, b) {
  const u = Math.max(0, Math.min(1, (t - a) / (b - a)))
  return u * u * (3 - 2 * u)
}

export function chapterAt(t) {
  return chapters.findLastIndex(chapter => chapter.start <= t)
}

// 交接区两侧速度归零，文字在中点完全淡出后再换标题。
export function passage(t) {
  const index = chapterAt(t)
  const next = chapters[index + 1]
  const from = next && t >= next.start - 3 ? index : Math.max(0, index - 1)
  const mid = chapters[from + 1].start
  const mix = ease(t, mid - 3, mid + 3)
  const windows = [[-5, -1, 6.15, 7.75], [17, 19, 24, 26], [32.5, 34.3, 36, 38.1],
    [48.4, 50.4, 58, 60], [68.52, 69.42, 70.65, 71.32], [84.4, 85.6, 88.8, 90.8], [97.05, 99.16, 101, 102]]
  let title = chapters[index].title
  let range = windows[index]
  if (index === 4 && t >= 75.35) {
    title = 'FreeClip 2'
    range = [76.65, 77.42, 78, 78.75]
  } else if (index === 4 && t >= 72) {
    title = 'FreeBuds Pro 5'
    range = [73.05, 73.88, 74.6, 75.35]
  }
  const [a, b, c, d] = range
  const field = ease(t, 63.19, 64.19) * (1 - ease(t, 66.35, 67.45))
  return { index, title, from, mix, field, opacity: ease(t, a, b) * (1 - ease(t, c, d)) }
}
