<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { ArrowDown, ArrowRight, Box, Cpu, Headset, Iphone, Monitor, Platform } from '@element-plus/icons-vue'
import { getDeviceBySlug } from '../../api/device.js'
import { formatPrice } from '../../utils/core/format.js'
import { chapters as baseChapters, ease, passage } from './journeyTimeline.js'
import PhoneCaseGame from './PhoneCaseGame.vue'
import JourneyScrollbar from './JourneyScrollbar.vue'
import { PARTING_END, PARTING_EXIT_START, PARTING_SETTLE } from './journeyParting.js'

const emit = defineEmits(['available', 'failed', 'stage-tone', 'select-hot-category', 'drawer-progress'])
const props = defineProps({
  desktop: Boolean,
  motion: Boolean,
  darkMode: Boolean,
  stats: { type: Array, default: () => [] },
  totalCount: { type: Number, default: 0 },
  nextLabel: { type: String, default: '进入热门榜单' },
  nextTargetId: { type: String, default: 'home-hot' },
  drawerCover: Boolean
})

const CATEGORY_ICON_MAP = {
  phones: Iphone,
  tablets: Platform,
  laptops: Monitor,
  headphones: Headset,
  'mobile-socs': Cpu,
  cpus: Cpu,
  gpus: Box
}

const HOVER_KEYS = ['phones', 'tablets', 'headphones', 'laptops', 'mobile-socs', 'cpus', 'gpus']

// 自动播放期间挂到 <html> 上的沉浸式滚动条开关类（样式见 style.css）。
const IMMERSIVE_ROOT_CLASS = 'is-journey-playing'
// 文档级标记：只在首次打开/刷新页面时纠正一次浏览器自带的滚动位置恢复。
const BOOT_RESET_KEY = '__journeyBootReset'

// 悬停不同品类时的柔和光学环境微光，让 7 个品类都具备一致的视觉与空间反馈。
const CATEGORY_GLOW_MAP = {
  phones: 'rgb(59 130 246 / 16%)',
  tablets: 'rgb(14 165 233 / 16%)',
  laptops: 'rgb(99 102 241 / 16%)',
  headphones: 'rgb(16 185 129 / 15%)',
  'mobile-socs': 'rgb(6 182 212 / 16%)',
  cpus: 'rgb(37 99 235 / 17%)',
  gpus: 'rgb(124 58 237 / 16%)'
}

// 按 1~6 幕及子幕标题精确映射真实库内机型 slug，查到实库数据则展示真机直达，否则自动回退至品类胶囊。
const SHOWCASE_MATCH_MAP = {
  '数码硬件图鉴': { slug: 'huawei-pura-x-max', category: 'phones', label: '手机' },
  '小米 17 Pro Max': { slug: 'xiaomi-17-pro-max', category: 'phones', label: '手机' },
  'MatePad Pro Max': { slug: 'huawei-matepad-pro-max', category: 'tablets', label: '平板电脑' },
  'iPad Pro': { slug: 'apple-ipad-pro-13-2025', category: 'tablets', label: '平板电脑' },
  'AirPods Pro 3': { slug: 'apple-airpods-pro-3', category: 'headphones', label: '耳机' },
  'FreeBuds Pro 5': { slug: 'huawei-freebuds-pro-5', category: 'headphones', label: '耳机' },
  'FreeClip 2': { slug: 'huawei-freeclip-2', category: 'headphones', label: '耳机' },
  'WH-1000XM6': { slug: 'sony-wh-1000xm6', category: 'headphones', label: '耳机' }
}

const navChapters = [
  ...baseChapters.map((item) => ({ title: item.title, mark: item.mark })),
  { title: '按品类探索', mark: PARTING_SETTLE }
]

const track = ref(null)
const stage = ref(null)
const canvas = ref(null)
const optedIn = ref(false)
const failed = ref(false)
const enabled = computed(() => props.motion && !failed.value && (props.desktop || optedIn.value))
const playing = ref(false)
// 标签页切到后台或舞台离开视口时暂停自动播放，回到前台后继续。
const autoSuspended = ref(false)
// 自动播放（含后台挂起）时淡出浮动滑块，保持舞台宽度不变。
const immersiveScrollbar = computed(() => playing.value || autoSuspended.value)
const showDown = ref(true)
const ready = ref(false)
const canPlay = ref(false)
const gameOpen = ref(false)
const linksReady = ref(false)
const portalInteractive = ref(false)
const categoryHeading = ref(null)
const skipButtonRef = ref(null)
const skipCurtainCanvas = ref(null)
const skipRippleActive = ref(false)
const skipCardReveal = ref(false)
const chapter = ref(0)
const daylight = ref(false)
const title = ref(baseChapters[0].title)
const hoveredCategory = ref('')

// 动态缓存 1~6 幕在库内查到的真实机型（不存在时记为 null，避免重复请求）。
const matchedDevices = reactive({})
const inflightSlugs = new Set()

const hoverWeights = Object.fromEntries(HOVER_KEYS.map((key) => [key, 0]))

let world, observer, sizing, raf, generation = 0
let last = 0, progress = 0, target = 0, range = 1, top = 0
// 片头（progress = 0）锚定的滚动位置：轨道顶部被负 margin 拉到文档顶部之上时仍取 0，
// 保证打开页面时停在「动画尚未开始」的位置；span 为片头到终点的滚动跨度。
let span = 1
let coverTravel = 0, coverProgress = 0, coverTarget = 0
let px = 0, py = 0, aimX = 0, aimY = 0
let visible = false, observerReady = false, continuous = false
let lastToneKey = ''
let lastDrawerProgress = -1
// 自动播放：进入页面先停在片头，只有向下的鼠标滚轮或点击「向下滚动」才开播；用户接管后交还滚动控制。
let autoEnabled = true
let autoStarted = false
let autoPending = false
let skipRequested = false
// Stringers touch-ripple-scene-transition 光学水波纹跳过转场状态
let skipTransition = null
let skipRevealTimer = null

function smoothstep(edge0, edge1, value) {
  const t = Math.max(0, Math.min(1, (value - edge0) / (edge1 - edge0)))
  return t * t * (3 - 2 * t)
}

function clearSkipTransition() {
  skipTransition = null
  skipRippleActive.value = false
  if (skipRevealTimer !== null) {
    window.clearTimeout(skipRevealTimer)
    skipRevealTimer = null
  }
}

function emitDrawerProgress(val) {
  const clamped = Math.max(0, Math.min(1, Number(val) || 0))
  if (Math.abs(clamped - lastDrawerProgress) < 0.004 && clamped !== 0 && clamped !== 1) return
  if (clamped === lastDrawerProgress) return
  lastDrawerProgress = clamped
  emit('drawer-progress', clamped)
}

function journeyEndMark() {
  return props.drawerCover ? PARTING_SETTLE : PARTING_END
}

const activeShowcaseMeta = computed(() => {
  if (chapter.value >= 6) return null
  return SHOWCASE_MATCH_MAP[title.value] || null
})

async function ensureShowcaseDevice(slug) {
  if (!slug || !enabled.value || Object.hasOwn(matchedDevices, slug) || inflightSlugs.has(slug)) return
  inflightSlugs.add(slug)
  try {
    const data = await getDeviceBySlug(slug)
    matchedDevices[slug] = data?.slug ? data : null
  } catch {
    matchedDevices[slug] = null
  } finally {
    inflightSlugs.delete(slug)
  }
}

watch(
  [enabled, () => activeShowcaseMeta.value?.slug],
  ([isOn, slug]) => {
    if (isOn && slug) ensureShowcaseDevice(slug)
  },
  { immediate: true }
)

const chapterCategoryEntry = computed(() => {
  const meta = activeShowcaseMeta.value
  if (!meta) return null
  const found = (props.stats || []).find((item) => item.value === meta.category)
  const device = matchedDevices[meta.slug] || null
  return {
    value: meta.category,
    label: found?.label || meta.label,
    count: found?.count ?? null,
    device: device
      ? {
          name: device.name,
          slug: device.slug,
          priceText: formatPrice(device.price, device.priceValue)
        }
      : null
  }
})

const lastHoverGlow = ref(CATEGORY_GLOW_MAP.phones)
watch(hoveredCategory, (cat) => {
  if (CATEGORY_GLOW_MAP[cat]) lastHoverGlow.value = CATEGORY_GLOW_MAP[cat]
})

function categoryIcon(value) {
  return CATEGORY_ICON_MAP[value] || Box
}

function padTwo(val) {
  const num = Number(val)
  if (!Number.isFinite(num)) return '--'
  return num < 10 ? `0${num}` : String(num)
}

function emitTone(active, dark) {
  const key = `${active ? 1 : 0}:${dark ? 1 : 0}`
  if (key === lastToneKey) return
  lastToneKey = key
  emit('stage-tone', { active, dark })
}

function interrupt(event) {
  if (['PageUp', 'PageDown', 'ArrowUp', 'ArrowDown', 'Home', 'End'].includes(event.key)) takeover()
}

function stop() {
  playing.value = false
}

// 同步播放状态，供页面级滚动条样式使用。
function setImmersiveScrollbar(on) {
  document.documentElement.classList.toggle(IMMERSIVE_ROOT_CLASS, Boolean(on))
}

// 用户主动接管（滚轮、触摸、翻页键、点章节、跳过）后不再自动播放，把漫游控制权交还给滚动。
function takeover() {
  autoEnabled = false
  autoPending = false
  autoSuspended.value = false
  stop()
}

// 标签页切后台或舞台离开视口时仅暂停自动播放，回到前台后继续。
function suspendAuto() {
  if (autoEnabled && playing.value) autoSuspended.value = true
  stop()
}

function resumeAuto() {
  if (!autoSuspended.value) return
  autoSuspended.value = false
  if (!autoEnabled || !world || !ready.value || !visible || document.hidden) return
  playing.value = true
  last = 0
  schedule()
}

// 只在明确的向下滚动意图出现后置位，避免进入首页就自动播放。
function requestAutoPlay() {
  if (!enabled.value || !autoEnabled || autoStarted || autoPending) return
  autoPending = true
  last = 0
  schedule()
}

// 显式点击「向下滚动」按钮时始终允许重新启动自动播放（即使此前已播完、跳过或手动滚回顶部）。
function startAutoPlayFromButton() {
  if (!enabled.value || !world) return
  clearSkipTransition()
  autoEnabled = true
  autoSuspended.value = false
  if (ready.value) {
    autoPending = false
    autoStarted = true
    playing.value = true
    last = 0
  } else {
    autoStarted = false
    autoPending = true
    last = 0
  }
  schedule()
}

// 初始向下滚轮触发播放；开播后再滚轮则接管为滚动定位，保留原有手势控制。
function onWheel(event) {
  if (playing.value) {
    takeover()
    return
  }
  if (event.deltaY > 0) requestAutoPlay()
}

function schedule() {
  if (!raf && visible && world && !document.hidden) raf = requestAnimationFrame(tick)
}

// 片头锚点：轨道顶部在文档顶部之上（负 margin）时取 0，保证页面顶部就是「动画尚未开始」。
function startY() {
  return Math.max(0, top)
}

function seek(u, behavior = 'instant') {
  window.scrollTo({ top: startY() + (u / journeyEndMark()) * span, behavior })
}

function jump(i) {
  takeover()
  seek(navChapters[i].mark, 'smooth')
}

// 暂停在当前镜头，保留进入游戏前的自动播放或手动滚动状态。
function playGame() {
  if (!world || !canPlay.value || !ready.value || gameOpen.value) return
  seek(progress)
  target = progress
  gameOpen.value = true
  world.setPreloadPaused(true)
}

function closeGame() {
  gameOpen.value = false
  last = 0
  world?.setPreloadPaused(false)
  schedule()
}

function enterCorridor() {
  takeover()
  seek(PARTING_SETTLE, 'smooth')
}

function skip(event) {
  takeover()
  skipRequested = true
  if (world) seekToCategoryScene(event)
}

// 捕获当前 3D 画面快照绘制到光学波纹退场幕布，使暗景向第 8 幕过渡具备真实画面折射感。
function paintSkipCurtainSnapshot() {
  const panel = stage.value
  const srcCanvas = canvas.value
  const dstCanvas = skipCurtainCanvas.value
  if (!panel || !srcCanvas || !dstCanvas) return false
  const w = Math.max(1, panel.clientWidth)
  const h = Math.max(1, panel.clientHeight)
  const dpr = Math.min(window.devicePixelRatio || 1, 1.5)
  dstCanvas.width = Math.round(w * dpr)
  dstCanvas.height = Math.round(h * dpr)
  const ctx = dstCanvas.getContext('2d')
  if (!ctx) return false
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  const cs = getComputedStyle(panel)
  const bg = cs.backgroundColor || (props.darkMode ? '#0a0b0e' : '#100e10')
  ctx.fillStyle = bg
  ctx.fillRect(0, 0, w, h)
  try {
    // 同步补绘一帧当前进度，确保 WebGL 后缓冲区在 drawImage 瞬间包含清晰画面。
    const shot = passage(Math.min(100, progress))
    world?.draw(progress, shot, px, py, 0, hoverWeights)
    ctx.drawImage(srcCanvas, 0, 0, w, h)
  } catch {
    // WebGL 上下文异常时保留底色渐变幕布即可
  }
  return true
}

function seekToCategoryScene(event = null) {
  const reducedMotion = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches
  const panel = stage.value
  const alreadyNearEnd = progress >= 108

  if (reducedMotion || !panel || alreadyNearEnd || !ready.value) {
    clearSkipTransition()
    seek(PARTING_SETTLE)
    scroll()
    progress = PARTING_SETTLE
    coverProgress = coverTarget
    schedule()
    return
  }

  // 解析点击起波点：鼠标点击取真实落点，键盘/脚本触发取跳过按钮中心。
  const rect = panel.getBoundingClientRect()
  const btnRect = skipButtonRef.value?.getBoundingClientRect()
  const hasPointerCoords = event && typeof event.clientX === 'number' && (event.clientX !== 0 || event.clientY !== 0)
  const cx = hasPointerCoords
    ? Math.max(0, Math.min(rect.width, event.clientX - rect.left))
    : (btnRect ? btnRect.left + btnRect.width / 2 - rect.left : rect.width * 0.9)
  const cy = hasPointerCoords
    ? Math.max(0, Math.min(rect.height, event.clientY - rect.top))
    : (btnRect ? btnRect.top + btnRect.height / 2 - rect.top : rect.height * 0.9)
  const maxR = Math.hypot(Math.max(cx, rect.width - cx), Math.max(cy, rect.height - cy)) + 140

  skipRippleActive.value = true
  skipCardReveal.value = true
  if (skipRevealTimer !== null) window.clearTimeout(skipRevealTimer)
  skipRevealTimer = window.setTimeout(() => {
    skipCardReveal.value = false
    skipRevealTimer = null
  }, 980)

  // 先冻结当前帧并立绘退场幕布，再将 3D 进度切入第 8 幕散阵起点，由波纹扫开并伴随 9 台真机舒展落位。
  const fromU = Math.max(progress, 101.8)
  skipTransition = {
    startMs: performance.now(),
    durationMs: 840,
    fromU,
    toU: PARTING_SETTLE,
    cx,
    cy,
    maxR
  }
  const style = panel.style
  style.setProperty('--ripple-cx', `${cx.toFixed(1)}px`)
  style.setProperty('--ripple-cy', `${cy.toFixed(1)}px`)
  style.setProperty('--ripple-inner', '0px')
  style.setProperty('--ripple-r', '0px')
  style.setProperty('--ripple-outer', '42px')
  style.setProperty('--ripple-echo', '0px')
  style.setProperty('--ripple-fade', '0')
  style.setProperty('--ripple-contact', '1')
  style.setProperty('--ripple-contact-r', '16px')
  style.setProperty('--ripple-curtain-alpha', '1')

  // 在更新滚动和 progress 之前立刻抓拍旧画面到幕布画布，再以抓拍完成时刻为波纹 t=0 起点。
  nextTick(() => {
    if (!skipTransition) return
    paintSkipCurtainSnapshot()
    skipTransition.startMs = performance.now()
    seek(PARTING_SETTLE)
    scroll()
    progress = fromU
    coverProgress = coverTarget
    last = 0
    schedule()
  })
}

function replay() {
  if (!enabled.value) {
    optedIn.value = true
    return
  }
  // 重播等同于回到片头重新自动播放。
  autoEnabled = true
  autoStarted = false
  autoSuspended.value = false
  stop()
  window.scrollTo({ top: 0, behavior: 'smooth' })
  autoPending = true
  schedule()
}

defineExpose({ replay, enterCorridor })

function pointer(event) {
  if (event.pointerType !== 'mouse') return
  const rect = stage.value.getBoundingClientRect()
  aimX = (event.clientX - rect.left) / rect.width - .5
  aimY = (event.clientY - rect.top) / rect.height - .5
  schedule()
}

function leave() {
  aimX = aimY = 0
  schedule()
}

function onHoverCategory(cat) {
  hoveredCategory.value = cat
  schedule()
}

function scroll() {
  // 3D 舞台尚未完成初始化时（如从其他长页面切回首页触发路由 scrollTo(0, 0)），不提前清空暗影棚顶栏态；
  // 若用户已直接滚离 3D 轨道底部进入下方货架区，则及时释放顶栏为浅色态。
  if (!world) {
    const trackRect = track.value?.getBoundingClientRect()
    if (trackRect && trackRect.bottom <= window.innerHeight * 0.35) {
      emitTone(false, false)
    }
    return
  }
  const endMark = journeyEndMark()
  const ratio = (window.scrollY - startY()) / span
  target = Math.max(0, Math.min(endMark, ratio * endMark))
  // 跳过水波纹期间若用户主动滚离第 8 幕，立刻中止波纹并把控制权交还滚动。
  if (skipTransition && Math.abs(target - PARTING_SETTLE) > 1.5) {
    clearSkipTransition()
  }
  // 自动播放期间若滚动位置明显偏离播放进度（拖动滚动条等），视为用户接管。
  if (playing.value && autoEnabled && Math.abs(target - progress) > 2) {
    takeover()
  }
  if (coverTravel > 0) {
    const past = window.scrollY - (top + range)
    coverTarget = Math.max(0, Math.min(1, past / coverTravel))
  } else {
    coverTarget = 0
  }
  if ((observerReady && !visible) || ratio >= 0.96 || coverTarget > 0.02) {
    emitTone(false, false)
  }
  schedule()
}

function resize() {
  const panel = stage.value
  if (!world || !panel) return
  const oldSpan = span
  top = window.scrollY + track.value.getBoundingClientRect().top
  // 上拉抽屉模式预留末尾整屏（100svh）给下一页抽屉直接向上拉升覆盖钉住的第 8 幕，桌面与移动端激活 3D 后统一生效。
  coverTravel = props.drawerCover ? panel.offsetHeight : 0
  range = Math.max(1, track.value.offsetHeight - panel.offsetHeight - coverTravel)
  // 片头锚在文档顶部、终点仍落在轨道末尾（top + range），滚动跨度随之收窄一个顶栏高度。
  span = Math.max(1, top + range - startY())
  world.resize(panel.clientWidth, panel.clientHeight)
  const endMark = journeyEndMark()
  if (visible && ready.value && oldSpan !== span && target > 0 && target < endMark) seek(target)
  scroll()
}

function tick(now) {
  raf = 0
  if (!visible || !world || document.hidden || gameOpen.value) return
  const dt = last ? Math.min(64, now - last) : 16
  last = now

  if (skipTransition) {
    // 沿 Stringers touch-ripple-scene-transition 的 ee = x*(1.55 - 0.55*x) 推进光学波峰，
    // 并同步用三阶缓出推动 9 台 3D 设备从中心顺势散开至第 8 幕稳态。
    const elapsed = Math.max(0, now - skipTransition.startMs)
    const x = Math.min(1, elapsed / skipTransition.durationMs)
    const ee = x * (1.55 - 0.55 * x)
    const R = skipTransition.maxR * ee
    const feather = Math.max(42, skipTransition.maxR * 0.085)
    const inner = Math.max(0, R - feather)
    const outer = R + feather * 0.45
    const fade = (1 - smoothstep(0.76, 1.0, x)) * smoothstep(0.0, 0.06, x)
    const tr = elapsed / 1000
    const partT = Math.min(1, elapsed / 760)
    const partEase = 1 - Math.pow(1 - partT, 3.2)
    progress = skipTransition.fromU + (skipTransition.toU - skipTransition.fromU) * partEase

    const panelStyle = stage.value.style
    panelStyle.setProperty('--ripple-inner', `${inner.toFixed(1)}px`)
    panelStyle.setProperty('--ripple-r', `${R.toFixed(1)}px`)
    panelStyle.setProperty('--ripple-outer', `${outer.toFixed(1)}px`)
    panelStyle.setProperty('--ripple-echo', `${Math.max(0, R - 58).toFixed(1)}px`)
    panelStyle.setProperty('--ripple-fade', fade.toFixed(3))
    panelStyle.setProperty('--ripple-contact', Math.exp(-tr * 6.5).toFixed(3))
    panelStyle.setProperty('--ripple-contact-r', `${(16 + tr * 185).toFixed(1)}px`)
    panelStyle.setProperty('--ripple-curtain-alpha', (1 - smoothstep(0.84, 1.0, x)).toFixed(3))

    if (x >= 1) {
      progress = skipTransition.toU
      skipTransition = null
      skipRippleActive.value = false
    }
  } else if (playing.value && ready.value) {
    // 自动播放完成 7 幕后在全家福平滑停驻，保留用户自主向下探索第 8 幕破壁走廊的掌控权。
    // 翻到正面后给电脑模式留出展示时间，过渡前后仍沿用原有章节锚点。
    const desktopHold = ease(progress, 38.9, 40.1) - ease(progress, 42.45, 43.75)
    progress = Math.min(100, progress + dt / (400 + 1150 * desktopHold))
    seek(progress)
    if (progress >= 100) takeover()
  } else {
    progress += (target - progress) * (1 - Math.exp(-dt / 86))
    if (Math.abs(progress - target) < .008) progress = target
  }

  px += (aimX - px) * (1 - Math.exp(-dt / 180))
  py += (aimY - py) * (1 - Math.exp(-dt / 180))
  coverProgress += (coverTarget - coverProgress) * (1 - Math.exp(-dt / 70))
  if (Math.abs(coverTarget - coverProgress) < 0.002) coverProgress = coverTarget

  // 全部 7 个品类悬停权重阻尼插值，驱动 3D 对应真机前探或全场聚能呼应
  let hoverMoving = false
  const hoverDecay = 1 - Math.exp(-dt / 130)
  for (const key of HOVER_KEYS) {
    const hoverAllowed = props.drawerCover ? (progress >= 104 && coverProgress < 0.2) : (progress >= 104 && progress < PARTING_EXIT_START + 2.5)
    const goal = hoveredCategory.value === key && hoverAllowed ? 1 : 0
    hoverWeights[key] += (goal - hoverWeights[key]) * hoverDecay
    if (Math.abs(goal - hoverWeights[key]) > 0.004) hoverMoving = true
    else hoverWeights[key] = goal
  }

  const clampedT = Math.min(100, progress)
  const shot = passage(clampedT)
  const inParting = progress >= 101.5
  chapter.value = inParting ? 7 : shot.index
  title.value = shot.title

  // 第 7 幕标题在 u = 100.5~104.5 随破壁过程柔和上浮淡出，避免与第 8 幕品类矩阵重叠
  const finaleFadeOut = 1 - ease(progress, 100.5, 104.8)
  const copyOpacity = progress > 100 ? shot.opacity * finaleFadeOut : shot.opacity
  canPlay.value = chapter.value === 1 && copyOpacity > .3
  linksReady.value = progress >= 97.5 && progress < 103.5
  showDown.value = progress < 9

  const partBgMix = ease(progress, 100.8, 112.5)
  const portalEnter = ease(progress, 106.8, 113.2)
  const exitMix = props.drawerCover ? coverProgress : ease(progress, PARTING_EXIT_START, PARTING_END)
  const coverEase = coverProgress * coverProgress * (3 - 2 * coverProgress)
  const transportAlpha = 1 - ease(progress, 109.5, 114.2)
  portalInteractive.value = props.drawerCover
    ? (portalEnter > 0.65 && coverProgress < 0.25)
    : (portalEnter > 0.65)
  if (skipRequested && portalInteractive.value) {
    skipRequested = false
    nextTick(() => categoryHeading.value?.focus({ preventScroll: true }))
  }

  const style = stage.value.style
  style.setProperty('--ink', String(copyOpacity))
  style.setProperty('--field', String(shot.field))
  if (props.drawerCover) {
    // 上拉抽屉覆盖阶段：钉住的第 8 幕随抽屉向上拉起平滑缩小退远并柔暗，形成真实纵深层次。
    style.setProperty('--portal-alpha', String(portalEnter * (1 - 0.62 * coverEase)))
    style.setProperty('--portal-shift', `${(1 - portalEnter) * 28 - coverEase * 36}px`)
    style.setProperty('--portal-scale', String(1 - 0.08 * coverEase))
    style.setProperty('--canvas-alpha', String(1 - 0.85 * coverEase))
    style.setProperty('--cover-dim', String(coverEase))
    style.setProperty('--exit-mix', String(Math.min(1, coverEase * 2.4)))
  } else {
    style.setProperty('--portal-alpha', String(portalEnter))
    style.setProperty('--portal-shift', `${(1 - portalEnter) * 28 - exitMix * 24}px`)
    style.setProperty('--portal-scale', String(1 - 0.028 * exitMix))
    style.setProperty('--canvas-alpha', String(1 - 0.92 * exitMix))
    style.setProperty('--cover-dim', '0')
    style.setProperty('--exit-mix', String(exitMix))
  }
  style.setProperty('--transport-alpha', String(transportAlpha))
  style.setProperty('--finale-shift', `${(1 - finaleFadeOut) * -24}px`)

  const baseLight = ease(clampedT, 46.7, 49.5) * (1 - ease(clampedT, 78, 84))
  const endLight = props.darkMode ? 0 : partBgMix
  const light = Math.max(baseLight, endLight)
  daylight.value = light >= 0.5
  style.setProperty('--day', light * 100 + '%')
  style.setProperty('--spot', shot.from === 5 ? 67 - 17 * shot.mix + '%' : '67%')

  if (progress <= 100.2) {
    const a = baseChapters[shot.from], b = baseChapters[shot.from + 1]
    for (const key of ['bg', 'glow', 'accent']) {
      const blend = key === 'accent' && shot.from === 2 ? baseLight : shot.mix
      style.setProperty('--' + key, 'color-mix(in oklab, ' + a[key] + ', ' + b[key] + ' ' + blend * 100 + '%)')
    }
  } else {
    const finaleChapter = baseChapters[6]
    const targetBg = props.darkMode ? '#0a0b0e' : '#f2f3f5'
    const targetAccent = props.darkMode ? '#60a5fa' : '#1d4ed8'
    style.setProperty('--bg', `color-mix(in oklab, ${finaleChapter.bg}, ${targetBg} ${partBgMix * 100}%)`)
    style.setProperty('--glow', `color-mix(in oklab, ${finaleChapter.glow}, transparent ${partBgMix * 100}%)`)
    style.setProperty('--accent', `color-mix(in oklab, ${finaleChapter.accent}, ${targetAccent} ${partBgMix * 100}%)`)
  }

  // 同步通知顶部导航栏当前 3D 舞台处于暗影棚还是亮色/正文区（目标已离开第 8 幕或抽屉已拉起时立刻释放顶栏）
  const stageStillInView = visible && coverTarget < 0.02 && target < PARTING_EXIT_START && progress < 113.5
  emitTone(stageStillInView, stageStillInView && !daylight.value)
  emitDrawerProgress(props.drawerCover ? coverEase : 0)

  // 已完全被上拉抽屉覆盖或已离开第 8 幕时跳过 WebGL 重绘并暂停后台预取，释放主线程与显存带宽。
  if ((props.drawerCover && coverProgress >= 0.96 && coverTarget >= 0.96)
    || (!props.drawerCover && progress >= PARTING_END - 0.02 && target >= PARTING_END - 0.02)) {
    world?.setPreloadPaused?.(true)
    continuous = false
    return
  }
  world?.setPreloadPaused?.(false)

  try {
    ready.value = world.draw(progress, shot, px, py, continuous ? dt : 0, hoverWeights)
  } catch {
    fallback()
    return
  }

  // 只有用户向下滚轮或点击「向下滚动」后才开播；等待模型加载期间保持挂起。
  if (autoEnabled && autoPending && !autoStarted && ready.value && window.scrollY - startY() < span * 0.03) {
    autoPending = false
    autoStarted = true
    playing.value = true
    last = 0
  }

  continuous = (playing.value && ready.value)
    || Boolean(skipTransition)
    || progress !== target
    || Math.abs(coverTarget - coverProgress) > 0.002
    || Math.abs(aimX - px) + Math.abs(aimY - py) > .001
    || hoverMoving
  if (continuous) schedule()
}

function dispose(preserveBootTone = false) {
  emit('available', false)
  if (!preserveBootTone) {
    emitTone(false, false)
  } else {
    // 保留首帧预设的暗影棚顶栏态，并重置去重键确保初始化完成后首次 emitTone 正常下发。
    lastToneKey = ''
  }
  emitDrawerProgress(0)
  generation++
  stop()
  clearSkipTransition()
  skipCardReveal.value = false
  setImmersiveScrollbar(false)
  cancelAnimationFrame(raf)
  raf = 0
  visible = observerReady = continuous = ready.value = false
  gameOpen.value = canPlay.value = false
  skipRequested = false
  observer?.disconnect()
  sizing?.disconnect()
  world?.dispose()
  world = null
}

function fallback() {
  if (window.scrollY > top && window.scrollY < top + range) seek(0)
  failed.value = true
  emit('failed', true)
}

async function start() {
  // 处于正常启用态初始化 3D 场景时保留暗色首帧顶栏态，避免异步加载 Three.js 期间顶栏闪白。
  dispose(enabled.value)
  // 每次重建 3D 世界都视为一次全新的片头，自动播放重新待命。
  autoEnabled = true
  autoStarted = false
  autoPending = false
  autoSuspended.value = false
  if (!enabled.value) return
  emit('failed', false)
  // 打开/刷新页面时浏览器会恢复上次的滚动位置，可能直接落在动画中段；
  // 这里统一回到文档顶部，保证初始位置停在「动画尚未开始」的状态。
  // 仅在文档首次加载时执行一次，带锚点的深链与应用内路由跳转不受影响。
  if (!window[BOOT_RESET_KEY] && !window.location.hash) {
    window[BOOT_RESET_KEY] = true
    if (window.scrollY > 0) window.scrollTo({ top: 0, behavior: 'instant' })
  }
  const token = generation
  try {
    const { WebGLRenderer } = await import('./heroLabThree.js')
    if (token !== generation) return
    const gl = canvas.value.getContext('webgl2', { alpha: true, antialias: false })
    if (!gl) return fallback()
    const { createSeamlessJourney } = await import('./journeySceneSeamless.js')
    if (token !== generation) return
    const renderer = new WebGLRenderer({ canvas: canvas.value, context: gl, alpha: true })
    world = createSeamlessJourney(renderer, schedule, fallback)
    emit('available', true)
    sizing = new ResizeObserver(resize)
    sizing.observe(stage.value)
    sizing.observe(track.value)
    resize()
    progress = target
    if (skipRequested) seekToCategoryScene()
    observer = new IntersectionObserver(([entry]) => {
      observerReady = true
      visible = entry.isIntersecting
      if (!visible) {
        suspendAuto()
        world?.setPreloadPaused?.(true)
        emitTone(false, false)
      } else {
        world?.setPreloadPaused?.(false)
        resumeAuto()
        scroll()
      }
    })
    observer.observe(stage.value)
  } catch {
    if (token === generation) fallback()
  }
}

function visibility() {
  if (document.hidden) suspendAuto()
  else {
    resumeAuto()
    scroll()
  }
}

watch(enabled, start, { flush: 'post' })
watch(() => props.darkMode, () => schedule())
watch(immersiveScrollbar, (on) => setImmersiveScrollbar(on), { immediate: true })

onMounted(() => {
  window.addEventListener('scroll', scroll, { passive: true })
  window.addEventListener('wheel', onWheel, { passive: true })
  window.addEventListener('touchmove', takeover, { passive: true })
  window.addEventListener('keydown', interrupt)
  document.addEventListener('visibilitychange', visibility)
  start()
})

onBeforeUnmount(() => {
  dispose()
  window.removeEventListener('scroll', scroll)
  window.removeEventListener('wheel', onWheel)
  window.removeEventListener('touchmove', takeover)
  window.removeEventListener('keydown', interrupt)
  document.removeEventListener('visibilitychange', visibility)
})
</script>

<template>
  <section
    v-if="enabled"
    ref="track"
    class="journey-seamless"
    :class="{ 'is-drawer-cover': drawerCover }"
    aria-label="数码设备一镜到底漫游"
  >
    <div
      ref="stage"
      class="cinema"
      :class="{ daylight, finale: chapter === 6, parting: chapter === 7, 'is-dark-theme': darkMode, 'is-drawer-cover': drawerCover }"
      :style="{ '--hover-glow': lastHoverGlow }"
      @pointermove="pointer"
      @pointerleave="leave"
    >
      <canvas ref="canvas" aria-hidden="true" @webglcontextlost.prevent="fallback"></canvas>
      <div class="corridor-ambient-glow" :class="{ 'is-active': Boolean(hoveredCategory) }" aria-hidden="true"></div>
      <div v-if="!drawerCover" class="exit-handoff-veil" aria-hidden="true"></div>
      <div v-if="drawerCover" class="drawer-cover-scrim" aria-hidden="true"></div>

      <!-- 第 1~7 幕文案与实库真机/品类直达胶囊（第 7 幕全家福不显示标题，直接呈现 4 个主操作按钮） -->
      <div
        v-show="chapter < 7 || !portalInteractive"
        class="copy"
        :class="{ backlit: chapter === 2 }"
        :inert="chapter === 6 && !linksReady"
      >
        <h2 v-if="chapter < 6">{{ title }}</h2>

        <div v-if="chapter < 6 && chapterCategoryEntry" class="chapter-pill-row">
          <router-link
            v-if="chapterCategoryEntry.device"
            class="chapter-live-pill"
            :to="`/device/${encodeURIComponent(chapterCategoryEntry.device.slug)}`"
          >
            <span>{{ chapterCategoryEntry.device.name }}</span>
            <span v-if="chapterCategoryEntry.device.priceText" class="pill-count">{{ chapterCategoryEntry.device.priceText }}</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </router-link>
          <router-link
            v-else
            class="chapter-live-pill"
            :to="`/category/${chapterCategoryEntry.value}`"
          >
            <span>{{ chapterCategoryEntry.label }}</span>
            <span v-if="chapterCategoryEntry.count != null" class="pill-count">{{ chapterCategoryEntry.count }} 款</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </router-link>
          <button v-if="canPlay && ready" type="button" class="chapter-live-pill game-entry" @click="playGame">
            试玩游戏壳
          </button>
        </div>

        <div v-if="chapter === 6" class="explore">
          <router-link to="/devices">浏览全部机型</router-link>
          <router-link to="/compare">参数对比</router-link>
          <router-link to="/chip-map">芯片图谱</router-link>
          <button type="button" class="explore-continue" @click="enterCorridor">
            <span>继续探索</span>
            <el-icon aria-hidden="true"><ArrowDown /></el-icon>
          </button>
        </div>
      </div>

      <!-- 第 8 幕破壁通道：全家福向左右散阵让位后，真实「按品类探索」面板直接浮现于 3D 中央空间 -->
      <div
        class="corridor-portal"
        :class="{ 'is-ready': portalInteractive, 'is-skip-reveal': skipCardReveal }"
        :inert="!portalInteractive"
      >
        <div class="corridor-card">
          <div class="corridor-head">
            <h2 id="home-categories" ref="categoryHeading" tabindex="-1">按品类探索</h2>
            <router-link class="corridor-all-link" to="/devices">
              <span>全部机型</span>
              <el-icon aria-hidden="true"><ArrowRight /></el-icon>
            </router-link>
          </div>

          <ul class="corridor-ruler" aria-label="按品类筛选设备">
            <li v-for="(item, idx) in stats" :key="item.value" :style="{ '--cell-i': idx }">
              <router-link
                class="corridor-cell"
                :class="{ 'is-hovered': hoveredCategory === item.value }"
                :to="`/category/${item.value}`"
                @mouseenter="onHoverCategory(item.value)"
                @mouseleave="onHoverCategory('')"
                @focus="onHoverCategory(item.value)"
                @blur="onHoverCategory('')"
              >
                <div class="cell-top">
                  <el-icon class="cell-icon" aria-hidden="true">
                    <component :is="categoryIcon(item.value)" />
                  </el-icon>
                  <span class="cell-count">{{ item.count == null ? '--' : padTwo(item.count) }}</span>
                </div>
                <span class="cell-label">{{ item.label }}</span>
              </router-link>
            </li>
          </ul>
        </div>
      </div>

      <nav class="chapter-dots" aria-label="漫游章节">
        <button
          v-for="(item, i) in navChapters"
          :key="item.title"
          type="button"
          :aria-label="item.title"
          :title="item.title"
          :aria-current="chapter === i ? 'step' : undefined"
          @click="jump(i)"
        ><span /></button>
      </nav>

      <div class="transport" :inert="chapter === 7 && portalInteractive">
        <button ref="skipButtonRef" type="button" class="skip" @click="skip">跳过动画 <span aria-hidden="true">↓</span></button>
      </div>

      <!-- 光学水波纹跳过转场层（基于 Stringers touch-ripple-scene-transition，播完自动卸载零常驻开销） -->
      <div v-if="skipRippleActive" class="skip-ripple-layer" aria-hidden="true">
        <div class="skip-curtain">
          <canvas ref="skipCurtainCanvas" class="skip-curtain-canvas" />
        </div>
        <div class="skip-wave-ring" />
        <div class="skip-wave-echo" />
        <div class="skip-contact-mark" />
      </div>

      <div v-if="!ready" class="loading" role="status" aria-label="正在载入模型"></div>
      <button v-else-if="chapter === 0 && !playing && showDown" type="button" class="down" @click="startAutoPlayFromButton">
        向下滚动 <span aria-hidden="true">↓</span>
      </button>
    </div>
    <PhoneCaseGame v-if="gameOpen" :render-shell="world.renderGameShell" @exit="closeGame" />
    <JourneyScrollbar v-if="desktop" @seek="takeover" />
  </section>
  <button v-else-if="motion && !failed" type="button" class="enter-mobile" @click="optedIn = true">
    播放 3D 一镜到底漫游 ▷
  </button>
</template>

<style scoped>
.journey-seamless {
  position: relative;
  z-index: 1;
  height: 910svh;
  margin-top: calc(-1 * var(--header-height));
  background: #100e10;
  overflow-anchor: none;
}

.journey-seamless.is-drawer-cover {
  height: 990svh;
}

.cinema {
  --accent: #ffab71;
  --glow: #693620;
  --bg: #100e10;
  --hover-glow: transparent;
  --ink: 1;
  --portal-alpha: 0;
  --portal-shift: 28px;
  --portal-scale: 1;
  --canvas-alpha: 1;
  --cover-dim: 0;
  --exit-mix: 0;
  --transport-alpha: 1;
  --finale-shift: 0px;
  position: sticky;
  top: 0;
  isolation: isolate;
  overflow: clip;
  height: 100svh;
  color: #fff9f3;
  background: radial-gradient(ellipse 57% 76% at var(--spot, 67%) 44%, var(--glow), transparent 94%), var(--bg);
  transition: color 180ms ease;
}

.cinema.daylight {
  color: color-mix(in srgb, #10253c, #f6fdff calc(100% * var(--field, 0)));
}

.cinema::after {
  content: '';
  position: absolute;
  inset: 0;
  pointer-events: none;
  opacity: calc((1 - var(--field, 0)) * (1 - var(--portal-alpha, 0)) * (1 - var(--exit-mix, 0)));
  background: linear-gradient(transparent 79%, color-mix(in srgb, rgb(2 8 19 / 46%), rgb(221 239 250 / 65%) var(--day, 0%)));
}

canvas {
  width: 100%;
  height: 100%;
  display: block;
  opacity: var(--canvas-alpha, 1);
}

/* 第 8 幕的模型加载期间隐藏上一帧，品类入口仍可使用。 */
.cinema.parting:has(> .loading) > canvas {
  opacity: 0;
}

.corridor-ambient-glow {
  position: absolute;
  inset: 0;
  z-index: 1;
  pointer-events: none;
  opacity: 0;
  background: radial-gradient(ellipse 54% 48% at 50% 50%, var(--hover-glow, transparent), transparent 72%);
  transition: opacity 260ms ease;
}

.corridor-ambient-glow.is-active {
  opacity: calc(var(--portal-alpha, 0) * (1 - var(--exit-mix, 0)));
}

.exit-handoff-veil {
  position: absolute;
  inset: 0;
  z-index: 1;
  pointer-events: none;
  opacity: var(--exit-mix, 0);
  background: linear-gradient(180deg, transparent 0%, color-mix(in srgb, #f2f3f5 76%, transparent) 55%, #f2f3f5 100%);
}

.cinema.is-dark-theme .exit-handoff-veil {
  background: linear-gradient(180deg, transparent 0%, color-mix(in srgb, #0a0b0e 76%, transparent) 55%, #0a0b0e 100%);
}

.drawer-cover-scrim {
  position: absolute;
  inset: 0;
  z-index: 3;
  pointer-events: none;
  opacity: var(--cover-dim, 0);
  background: rgb(15 23 42 / 14%);
}

.cinema.is-dark-theme .drawer-cover-scrim {
  background: rgb(0 0 0 / 50%);
}

.chapter-dots,
.copy,
.transport,
.corridor-portal {
  z-index: 2;
}

button,
.explore a,
.chapter-live-pill {
  font: inherit;
  background: transparent;
  border: 0;
  padding: 0;
  color: inherit;
  text-decoration: none;
  cursor: pointer;
  touch-action: manipulation;
}

.copy {
  position: absolute;
  top: 47%;
  left: 7.5%;
  width: 35%;
  transform: translateY(calc(-50% + var(--finale-shift)));
  opacity: var(--ink);
  pointer-events: none;
}

.copy h2 {
  color: inherit;
  margin: 0;
  font-size: clamp(2rem, 4.55vw, 5.75rem);
  font-weight: 630;
  line-height: 1.14;
  letter-spacing: 0;
  text-wrap: balance;
}

.backlit h2 {
  text-shadow: 0 2px 14px rgb(7 26 53 / 62%);
}

.chapter-pill-row {
  margin-top: 1.15rem;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
  pointer-events: auto;
}

.chapter-live-pill {
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
  padding: 0.45rem 0.95rem;
  border-radius: 999px;
  border: 1px solid color-mix(in srgb, currentColor 28%, transparent);
  background: color-mix(in srgb, currentColor 10%, transparent);
  backdrop-filter: blur(12px);
  font-size: 0.84rem;
  font-weight: 500;
  transition: background-color 180ms ease, border-color 180ms ease, transform 180ms ease;
}

.chapter-live-pill:hover {
  border-color: var(--accent);
  background: color-mix(in srgb, var(--accent) 22%, transparent);
  transform: translateX(3px);
}

.game-entry {
  background: var(--accent);
  color: #071c18;
  font-weight: 600;
}

.game-entry:hover { background: #bcffe5; }

.pill-count {
  font-family: "JetBrains Mono Variable", ui-monospace, monospace;
  font-size: 0.78rem;
  opacity: 0.85;
}

.finale .copy,
.parting .copy {
  top: 76.5%;
  left: 10%;
  width: 80%;
  text-align: center;
}

.explore {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 0.7rem;
  margin-top: 0;
  pointer-events: auto;
}

.explore a,
.explore-continue,
.down {
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  font-size: 0.88rem;
  border-radius: 999px;
  padding: 0.62rem 1.25rem;
  border: 1px solid color-mix(in srgb, currentColor 38%, transparent);
  transition: background-color 160ms ease, color 160ms ease, border-color 160ms ease;
}

.explore a:first-child {
  background: #f4f6ff;
  color: #132239;
  border-color: #f4f6ff;
  font-weight: 600;
}

.explore a:hover,
.explore-continue:hover,
.down:hover {
  background: var(--accent);
  border-color: var(--accent);
  color: var(--bg);
}

.down,
.loading {
  position: absolute;
  top: 64%;
  left: 7.5%;
}

.down {
  opacity: var(--ink);
  gap: 0.85rem;
}

.loading {
  width: 3rem;
  height: 2px;
  background: var(--accent);
  animation: breathe 1.3s ease-in-out infinite alternate;
}

/* ==================== 第 8 幕：3D 破壁走廊中的真实「按品类探索」面板 ==================== */
.corridor-portal {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: calc(var(--header-height) + 1rem) clamp(1rem, 4vw, 3rem) clamp(5.5rem, 15svh, 10rem);
  opacity: var(--portal-alpha);
  transform: translate3d(0, var(--portal-shift), 0) scale(var(--portal-scale, 1));
  transform-origin: center top;
  pointer-events: none;
  will-change: transform, opacity;
}

.cinema.is-drawer-cover .corridor-portal {
  padding: calc(var(--header-height) + 0.75rem) clamp(1rem, 4vw, 3rem) calc(var(--header-height) - 0.5rem);
  transform-origin: center center;
}

.corridor-portal.is-ready {
  pointer-events: auto;
}

.corridor-portal.is-skip-reveal .corridor-card {
  animation: skip-card-settle 560ms cubic-bezier(0.22, 1, 0.36, 1) both;
}

.corridor-portal.is-skip-reveal .corridor-ruler li {
  animation: skip-cell-rise 460ms cubic-bezier(0.22, 1, 0.36, 1) both;
  animation-delay: calc(150ms + var(--cell-i, 0) * 28ms);
}

@keyframes skip-card-settle {
  from {
    opacity: 0;
    transform: translate3d(0, 18px, 0) scale(0.95);
    filter: blur(5px);
  }
  to {
    opacity: 1;
    transform: translate3d(0, 0, 0) scale(1);
    filter: blur(0);
  }
}

@keyframes skip-cell-rise {
  from {
    opacity: 0;
    transform: translate3d(0, 10px, 0);
  }
  to {
    opacity: 1;
    transform: translate3d(0, 0, 0);
  }
}

/* ==================== 触控水波纹光学跳过转场（Stringers touch-ripple-scene-transition） ==================== */
.skip-ripple-layer {
  position: absolute;
  inset: 0;
  z-index: 6;
  pointer-events: none;
  overflow: hidden;
}

.skip-curtain {
  position: absolute;
  inset: 0;
  opacity: var(--ripple-curtain-alpha, 1);
  -webkit-mask-image: radial-gradient(
    circle at var(--ripple-cx, 90%) var(--ripple-cy, 90%),
    transparent var(--ripple-inner, 0px),
    rgb(0 0 0 / 52%) var(--ripple-r, 0px),
    #000 var(--ripple-outer, 42px)
  );
  mask-image: radial-gradient(
    circle at var(--ripple-cx, 90%) var(--ripple-cy, 90%),
    transparent var(--ripple-inner, 0px),
    rgb(0 0 0 / 52%) var(--ripple-r, 0px),
    #000 var(--ripple-outer, 42px)
  );
  will-change: opacity, mask-image;
}

.skip-curtain-canvas {
  width: 100%;
  height: 100%;
  display: block;
}

/* 主折射波峰：沿扩散半径施加局部光学折射模糊与冰蓝焦散高光 */
.skip-wave-ring {
  position: absolute;
  inset: 0;
  opacity: var(--ripple-fade, 0);
  backdrop-filter: blur(5px) saturate(148%) brightness(1.06);
  -webkit-backdrop-filter: blur(5px) saturate(148%) brightness(1.06);
  background: radial-gradient(
    circle at var(--ripple-cx, 90%) var(--ripple-cy, 90%),
    transparent calc(var(--ripple-r, 0px) - 34px),
    rgb(191 235 255 / 34%) calc(var(--ripple-r, 0px) - 6px),
    rgb(255 255 255 / 58%) var(--ripple-r, 0px),
    rgb(191 235 255 / 24%) calc(var(--ripple-r, 0px) + 12px),
    transparent calc(var(--ripple-r, 0px) + 34px)
  );
  -webkit-mask-image: radial-gradient(
    circle at var(--ripple-cx, 90%) var(--ripple-cy, 90%),
    transparent calc(var(--ripple-r, 0px) - 44px),
    #000 var(--ripple-r, 0px),
    transparent calc(var(--ripple-r, 0px) + 36px)
  );
  mask-image: radial-gradient(
    circle at var(--ripple-cx, 90%) var(--ripple-cy, 90%),
    transparent calc(var(--ripple-r, 0px) - 44px),
    #000 var(--ripple-r, 0px),
    transparent calc(var(--ripple-r, 0px) + 36px)
  );
  will-change: opacity;
}

.cinema.is-dark-theme .skip-wave-ring {
  backdrop-filter: blur(5px) saturate(140%) brightness(1.14);
  -webkit-backdrop-filter: blur(5px) saturate(140%) brightness(1.14);
  background: radial-gradient(
    circle at var(--ripple-cx, 90%) var(--ripple-cy, 90%),
    transparent calc(var(--ripple-r, 0px) - 34px),
    rgb(147 197 253 / 28%) calc(var(--ripple-r, 0px) - 6px),
    rgb(224 242 254 / 42%) var(--ripple-r, 0px),
    rgb(147 197 253 / 18%) calc(var(--ripple-r, 0px) + 12px),
    transparent calc(var(--ripple-r, 0px) + 34px)
  );
}

/* 跟随主波峰的次级水波余韵 */
.skip-wave-echo {
  position: absolute;
  inset: 0;
  opacity: calc(var(--ripple-fade, 0) * 0.65);
  background: radial-gradient(
    circle at var(--ripple-cx, 90%) var(--ripple-cy, 90%),
    transparent calc(var(--ripple-echo, 0px) - 18px),
    rgb(191 235 255 / 26%) var(--ripple-echo, 0px),
    transparent calc(var(--ripple-echo, 0px) + 18px)
  );
}

/* 起波瞬间在点击按钮处绽放的触控光环与核心光点 */
.skip-contact-mark {
  position: absolute;
  inset: 0;
  opacity: var(--ripple-contact, 0);
  background:
    radial-gradient(
      circle at var(--ripple-cx, 90%) var(--ripple-cy, 90%),
      rgb(230 245 255 / 55%) 0px,
      rgb(191 235 255 / 20%) 22px,
      transparent 44px
    ),
    radial-gradient(
      circle at var(--ripple-cx, 90%) var(--ripple-cy, 90%),
      transparent calc(var(--ripple-contact-r, 16px) - 5px),
      rgb(230 245 255 / 62%) var(--ripple-contact-r, 16px),
      transparent calc(var(--ripple-contact-r, 16px) + 6px)
    );
}

.corridor-card {
  inline-size: min(calc(100% - 1.5rem), clamp(34rem, 57vw, 45rem));
  display: flex;
  flex-direction: column;
  gap: 0.9375rem;
  padding: clamp(1.1rem, 2.1vw, 1.45rem) clamp(1.1rem, 2.2vw, 1.55rem);
  border-radius: 1.25rem;
  border: 1px solid rgb(15 23 42 / 11%);
  background: rgb(255 255 255 / 84%);
  backdrop-filter: blur(22px) saturate(140%);
  box-shadow: 0 24px 64px rgb(15 23 42 / 10%);
  color: #090b10;
}

.is-dark-theme .corridor-card {
  border-color: rgb(255 255 255 / 12%);
  background: rgb(16 19 27 / 78%);
  box-shadow: 0 28px 70px rgb(0 0 0 / 50%);
  color: #f5f7fb;
}

.corridor-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
}

.corridor-head h2 {
  margin: 0;
  font-size: clamp(1.375rem, 2.2vw, 1.875rem);
  font-weight: 600;
  letter-spacing: 0;
  line-height: 1.2;
}

.corridor-all-link {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  font-size: 0.875rem;
  font-weight: 500;
  color: #1d4ed8;
  text-decoration: none;
}

.is-dark-theme .corridor-all-link {
  color: #93c5fd;
}

.corridor-all-link:hover {
  text-decoration: underline;
}

.corridor-ruler {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 0.5rem;
}

.corridor-cell {
  display: flex;
  flex-direction: column;
  gap: 0.45rem;
  padding: 0.7rem 0.45rem;
  border: 1px solid rgb(15 23 42 / 10%);
  border-radius: 0.75rem;
  background: rgb(255 255 255 / 90%);
  color: inherit;
  text-decoration: none;
  transition: border-color 160ms ease, transform 160ms ease, box-shadow 160ms ease, background-color 160ms ease;
}

.is-dark-theme .corridor-cell {
  border-color: rgb(255 255 255 / 10%);
  background: rgb(24 28 40 / 82%);
}

.corridor-cell:hover,
.corridor-cell.is-hovered {
  border-color: #1d4ed8;
  transform: translateY(-2px);
  box-shadow: 0 10px 24px rgb(29 78 216 / 12%);
}

.is-dark-theme .corridor-cell:hover,
.is-dark-theme .corridor-cell.is-hovered {
  border-color: #60a5fa;
  box-shadow: 0 12px 26px rgb(0 0 0 / 40%);
}

.cell-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.cell-icon {
  font-size: 1.125rem;
  color: #1d4ed8;
}

.is-dark-theme .cell-icon {
  color: #60a5fa;
}

.cell-count {
  font-family: "JetBrains Mono Variable", ui-monospace, monospace;
  font-size: 0.8125rem;
  font-weight: 600;
  opacity: 0.72;
}

.cell-label {
  font-size: 0.78rem;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* ==================== 章节圆点与电影进度条 ==================== */
.chapter-dots {
  position: absolute;
  top: 50%;
  right: 1.8%;
  transform: translateY(-50%);
  display: flex;
  flex-direction: column;
  opacity: calc(1 - var(--exit-mix, 0));
  transition: opacity 180ms ease;
}

.chapter-dots button {
  width: 40px;
  height: min(5.5svh, 38px);
  display: grid;
  place-items: center;
}

.chapter-dots span {
  width: 5px;
  height: 5px;
  border-radius: 9px;
  background: currentColor;
  opacity: 0.42;
  transition: height 280ms ease;
}

.chapter-dots button[aria-current] span,
.chapter-dots button:hover span {
  opacity: 1;
  background: var(--accent);
  height: 22px;
}

.transport {
  position: absolute;
  left: 7.5%;
  right: max(8%, 6rem);
  bottom: max(1rem, 4svh);
  display: flex;
  gap: clamp(0.7rem, 1.8vw, 2rem);
  align-items: center;
  justify-content: space-between;
  opacity: var(--transport-alpha);
  transition: opacity 160ms ease;
}

/* 跳过动画按钮固定在底栏右侧 */
.skip {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  min-height: 42px;
  padding: 0.5rem 1.15rem;
  font-size: 0.86rem;
  border: 1px solid color-mix(in srgb, currentColor 38%, transparent);
  border-radius: 999px;
  transition: background-color 160ms ease, color 160ms ease, border-color 160ms ease;
}

.skip:hover {
  background: var(--accent);
  border-color: var(--accent);
  color: var(--bg);
}

.enter-mobile {
  display: block;
  position: relative;
  z-index: 1;
  margin: 0 auto;
  padding: 0.65rem 1rem;
  font-size: 0.88rem;
  color: var(--color-primary);
}

@keyframes breathe {
  from { opacity: 0.22; transform: scaleX(0.5); }
  to { opacity: 1; transform: scaleX(1.4); }
}

@media (max-width: 1180px) and (min-width: 768px) {
  .corridor-card {
    gap: 0.72rem;
    padding: 0.95rem 1.05rem;
  }

  .corridor-ruler {
    gap: 0.375rem;
  }

  .corridor-cell {
    padding: 0.56rem 0.36rem;
    gap: 0.35rem;
  }

  .cell-icon {
    font-size: 1rem;
  }

  .cell-count {
    font-size: 0.74rem;
  }

  .cell-label {
    font-size: 0.72rem;
  }
}

@media (max-width: 960px) {
  .corridor-ruler { grid-template-columns: repeat(4, minmax(0, 1fr)); }
}

@media (max-aspect-ratio: 6/5), (max-width: 767px) {
  .journey-seamless { height: 740svh; }
  .journey-seamless.is-drawer-cover { height: 840svh; }
  .copy { top: 15%; text-align: center; left: 5%; width: 90%; }
  .copy h2 { font-size: clamp(1.5rem, 6.8vw, 3rem); }
  .chapter-pill-row { justify-content: center; }
  .down, .loading { left: 50%; top: 76%; transform: translateX(-50%); }
  .transport { left: 5%; right: 4.8rem; bottom: max(1rem, 4svh); }
  .chapter-dots { right: 0; }
  .chapter-dots button { width: 30px; }
  .cinema.parting .chapter-dots { opacity: 0; pointer-events: none; }
  .finale .copy, .parting .copy { top: 72%; }

  /* 竖屏第 8 幕改为上下分区：上半屏展示 9 台 3D 真机，探索卡紧凑沉底停靠下半屏，互不遮挡 */
  .corridor-portal,
  .cinema.is-drawer-cover .corridor-portal {
    align-items: flex-end;
    padding: calc(var(--header-height) + 0.5rem) 0.75rem max(2rem, 5svh);
    transform-origin: center bottom;
  }

  .corridor-card {
    inline-size: min(100%, 34rem);
    gap: 0.72rem;
    padding: 0.95rem 0.95rem;
    border-radius: 1.125rem;
  }

  .corridor-head h2 {
    font-size: 1.2rem;
  }

  .corridor-ruler {
    grid-template-columns: repeat(4, minmax(0, 1fr));
    gap: 0.375rem;
  }

  .corridor-cell {
    padding: 0.55rem 0.38rem;
    gap: 0.35rem;
    border-radius: 0.625rem;
  }

  .cell-icon {
    font-size: 0.98rem;
  }

  .cell-count,
  .cell-label {
    font-size: 0.72rem;
  }
}
</style>
