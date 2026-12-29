<script setup>
import { computed, defineAsyncComponent, h, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import '@fontsource-variable/jetbrains-mono'
import {
  ArrowLeft,
  ArrowRight,
  Box,
  Cpu,
  Headset,
  Iphone,
  Monitor,
  Platform,
  VideoPause,
  VideoPlay
} from '@element-plus/icons-vue'
import { getCategoryStats, getHotDevices, pageDevices } from '../../api/device.js'
import { getBrandTree } from '../../api/brand.js'
import { pageArticles } from '../../api/article.js'
import ContentRail from '../../components/layout/ContentRail.vue'
import DeviceCard from '../../components/device/DeviceCard.vue'
import HeroLabCanvas from '../../components/home/HeroLabCanvas.vue'
import { addToCompare, compareCategoryLabel, isCompareCategoryLocked, isInCompare, removeFromCompare } from '../../utils/compare/compare.js'
import { isLoggedIn } from '../../utils/core/auth.js'
import { headerJourneyTone, theme } from '../../utils/core/theme.js'
import {
  ARTICLE_CATEGORY_MAP,
  CATEGORY_LIST,
  CATEGORY_MAP,
  formatDateShort,
  formatPrice,
  normalizeAssetUrl
} from '../../utils/core/format.js'

const props = defineProps({ withJourney: Boolean, seamlessJourney: Boolean, unifiedShowcase: Boolean })
const DeviceJourney = defineAsyncComponent(() => import('../../components/home/DeviceJourney.vue'))
// 保持 /home_backup 不下载漫游脚本，同时通过 0 延迟暗色幕布占位保证进入 / 首帧无白底闪动。
const DeviceJourneySeamless = defineAsyncComponent({
  loader: () => import('../../components/home/DeviceJourneySeamless.vue'),
  delay: 0,
  loadingComponent: {
    render: () => h('section', { class: 'journey-boot-stage', 'aria-hidden': 'true' })
  }
})
const HomeFeatureMatrix = defineAsyncComponent(() => import('../../components/home/HomeFeatureMatrix.vue'))
const seamlessJourneyRef = ref(null)
const HERO_INTERVAL_MS = 6000
const CATEGORY_ICON_MAP = {
  phones: Iphone,
  tablets: Platform,
  laptops: Monitor,
  headphones: Headset,
  'mobile-socs': Cpu,
  cpus: Cpu,
  gpus: Box
}

const pageRef = ref(null)
const billboardRef = ref(null)
const heroVisible = ref(false)
const journeyAvailable = ref(false)
const journeyFailed = ref(false)
const mobileDrawerProgress = ref(0)
const heroFocused = ref(false)
const heroPaused = ref(false)
const keepLatestHero = ref(false)
let heroObserver = null
const heroCopyRef = ref(null)
const heroStageRef = ref(null)
const heroStageFrameRef = ref(null)

const stats = ref([])
const brandTree = ref([])
const categoryHotMap = ref({})
const hotDevices = computed(() => categoryHotMap.value.all || [])
const latestPool = ref([])
const featuredArticles = ref([])
const pending = reactive({ stats: true, brands: true, latest: true, articles: true })
const latestDevices = computed(() => {
  const hotIds = new Set(hotDevices.value.map(item => item.id))
  const distinct = latestPool.value.filter(item => !hotIds.has(item.id))
  return (distinct.length >= 4 ? distinct : latestPool.value).slice(0, 8)
})
const featurePreviewDevices = computed(() => [...hotDevices.value, ...latestPool.value])
// 首页（unifiedShowcase）将「热门榜单」与「最新机型」合并为同一区块内的双视图切换，避免重复商品卡墙堆叠。
const shelfMode = ref('hot')

const heroIndex = ref(0)
const slideDirection = ref(1)
const heroStatus = ref('')
const heroImageFailed = ref(new Set())
const failedLogos = ref(new Set())
const failedCovers = ref(new Set())
const failedRankImages = ref(new Set())

const isCopyHovered = ref(false)
const isStageHovered = ref(false)
const isDocHidden = ref(typeof document !== 'undefined' && document.visibilityState === 'hidden')
const reducedMotionQuery = window.matchMedia('(prefers-reduced-motion: reduce)')
const desktopQuery = window.matchMedia('(min-width: 768px)')
const reducedMotion = ref(reducedMotionQuery.matches)
const desktop = ref(desktopQuery.matches)
const desktopMotion = computed(() => desktop.value && !reducedMotion.value)
// 无缝融合模式启用时由 3D 一镜到底接管首屏，隐藏旧版轮播避免双 WebGL 并存。
const seamlessActive = computed(() => props.seamlessJourney && journeyAvailable.value)
// 桌面端正常动效进入无缝 3D 首页且尚未发生降级失败时，首帧即占位 3D 布局，避免异步初始化期间闪现旧轮播与文档高度跳变。
const seamlessLayoutActive = computed(() => (
  props.seamlessJourney && (journeyAvailable.value || (desktopMotion.value && !journeyFailed.value))
))
// 从其他页面切换至首页顶部时，首帧同步预设暗影棚顶栏态，消除 3D 初始化完成前的白栏闪烁。
const restoredScrollTop = typeof window !== 'undefined' ? Number(window.history.state?.scroll?.top || 0) : 0
if (props.seamlessJourney && desktopMotion.value && !window.location.hash && restoredScrollTop < 120) {
  headerJourneyTone.value = 'dark'
}
const mobileDrawerStyle = computed(() => {
  if (desktop.value || !seamlessActive.value || !props.unifiedShowcase) return undefined
  return { '--mobile-drawer-progress': String(mobileDrawerProgress.value) }
})
// 原首页独立启用轮播背景，测试页复用漫游的 WebGL 检测结果。
const heroMotion = computed(() => desktopMotion.value && !seamlessLayoutActive.value && (!props.withJourney || journeyAvailable.value))
const heroActive = computed(() => heroVisible.value && !isDocHidden.value)
const cycleKey = ref(0)

// 热门榜单按品类筛选状态与前端缓存（复用后端 /api/devices/hot?category=...）
const activeHotCategory = ref('all')
const hotPending = reactive(new Set())
const hotErrors = reactive(new Set())
const hotLoading = computed(() => hotPending.has(activeHotCategory.value))
const hotFailed = computed(() => hotErrors.has(activeHotCategory.value))
const brandPaused = ref(false)
const hotTabsRef = ref(null)
const hotGridRef = ref(null)
const brandWallRef = ref(null)
const hotTabIndicator = reactive({ left: 0, top: 0, width: 0, height: 0, ready: false })
const hotTabIndicatorStyle = computed(() => ({
  transform: `translate3d(${hotTabIndicator.left}px, ${hotTabIndicator.top}px, 0)`,
  width: `${hotTabIndicator.width}px`,
  height: `${hotTabIndicator.height}px`
}))

const finePointerQuery = window.matchMedia('(hover: hover) and (pointer: fine)')

let heroTimer = null
let slideStartedAt = 0
let remainingMs = HERO_INTERVAL_MS
let heroGsapCtx = null
let shelfGsapCtx = null
let hotSwitchMotion = null
let gsap = null
let ScrollTriggerPlugin = null
let gsapPromise = null
let slideMotion = null
let motionRequest = 0
let shelfRequest = 0
let heroIntroPlayed = false
let quickTiltX = null
let quickTiltY = null
let hotTabsObserver = null
let hasSwitchedHotTab = false
const revealedShelves = new Set()
let brandScrollBoost = 0
let lastBrandScrollY = 0
let lastBrandScrollTime = 0
let brandSpeedRaf = 0
let lastBrandRafTime = 0

const hotCategoryTabs = computed(() => [
  { value: 'all', label: '全部' },
  ...CATEGORY_LIST
])

const orderedStats = computed(() => CATEGORY_LIST.map((item) => {
  const hit = stats.value.find((stat) => stat.category === item.value)
  return { ...item, count: hit?.count }
}))

const totalDeviceCount = computed(() => orderedStats.value.reduce(
  (sum, item) => sum + (Number.isFinite(Number(item.count)) ? Number(item.count) : 0),
  0
))

const heroSlides = computed(() => {
  const source = !keepLatestHero.value && hotDevices.value.length ? hotDevices.value : latestPool.value
  const withImage = source.filter((item) => Boolean(item.image))
  const list = withImage.length ? withImage : source
  return list.slice(0, 4)
})

const heroLoading = computed(() => !heroSlides.value.length && (pending.latest || hotPending.has('all')))

// 聚焦时锁定当前机型，避免按下回车前目标已切换。离开首屏后保留剩余轮播时间。
const autoPaused = computed(() => (
  isCopyHovered.value || isStageHovered.value || heroFocused.value || heroPaused.value
  || !heroActive.value || reducedMotion.value
))

const canAutoPlay = computed(() => heroSlides.value.length > 1 && !autoPaused.value)

const activeHero = computed(() => heroSlides.value[heroIndex.value] || null)
const heroImageUrl = computed(() => normalizeAssetUrl(activeHero.value?.image))
const heroDetailPath = computed(() => activeHero.value
  ? `/device/${encodeURIComponent(activeHero.value.slug || '')}`
  : '/devices')
const heroPriceText = computed(() => activeHero.value
  ? formatPrice(activeHero.value.price, activeHero.value.priceValue)
  : '')
const heroInCompare = computed(() => activeHero.value ? isInCompare(activeHero.value.id) : false)
const heroCategoryLabel = computed(() => CATEGORY_MAP[activeHero.value?.category] || '')

const activeHeroSpecs = computed(() => {
  const specs = activeHero.value?.specs
  if (!specs || typeof specs !== 'object') return []
  return Object.entries(specs)
    .filter(([k, v]) => Boolean(k) && v != null && String(v).trim() !== '')
    .slice(0, 3)
    .map(([key, value]) => ({ key, value: String(value).trim() }))
})

// 剔除首屏机型后至少还有四台才去重，并保留原榜单名次。
const displayedHotItems = computed(() => {
  if (activeHotCategory.value === 'all') {
    const heroIds = new Set(heroSlides.value.map((item) => item.id))
    const rankedAll = hotDevices.value.map((device, index) => ({
      device,
      rank: device.realHeat === true ? index + 1 : null
    }))
    const nonHero = rankedAll.filter((entry) => !heroIds.has(entry.device.id))
    // 热度仅覆盖轮播机型时保留这些机型，避免整个榜单只剩补位项。
    const hideAllRanks = rankedAll[0]?.rank && !nonHero[0]?.rank
    const selected = nonHero.length >= 4 && !hideAllRanks ? nonHero : rankedAll
    return selected.slice(0, 7)
  }

  const list = categoryHotMap.value[activeHotCategory.value] || []
  return list.slice(0, 7).map((device, index) => ({
    device,
    rank: device.realHeat === true ? index + 1 : null
  }))
})

// 仅真实热度项保留接口中的名次，去除轮播重复项后也不重新编号。
const hotTitle = computed(() => {
  const entries = displayedHotItems.value
  if (!entries.length || entries.every(entry => entry.rank)) return '热门榜单'
  return entries.some(entry => entry.rank) ? '热门与近期发布' : '近期发布'
})
const hotLeadEntry = computed(() => displayedHotItems.value[0] || null)
const hotRestEntries = computed(() => displayedHotItems.value.slice(1, 7))
const hotLeadSpecs = computed(() => {
  const specs = hotLeadEntry.value?.device?.specs
  if (!specs || typeof specs !== 'object') return []
  return Object.entries(specs)
    .filter(([k, v]) => Boolean(k) && v != null && String(v).trim() !== '')
    .slice(0, 3)
    .map(([key, value]) => ({ key, value: String(value).trim() }))
})

const hotMorePath = computed(() => {
  if (props.unifiedShowcase && shelfMode.value === 'latest') return '/devices'
  return activeHotCategory.value === 'all'
    ? '/devices'
    : `/category/${encodeURIComponent(activeHotCategory.value)}`
})

function switchShelfMode(mode) {
  if (shelfMode.value === mode) return
  shelfMode.value = mode
  hasSwitchedHotTab = true
  if (mode === 'hot') {
    updateHotTabIndicator()
    nextTick(animateHotBoardSwitch)
  } else {
    nextTick(animateLatestGridSwitch)
  }
}

const logoBrands = computed(() => {
  const list = []
  collectLogos(brandTree.value, list)
  return list
})

const useBrandMarquee = computed(() => logoBrands.value.length >= 8 && !reducedMotion.value)
const brandRowTop = computed(() => logoBrands.value.filter((_, idx) => idx % 2 === 0))
const brandRowBottom = computed(() => logoBrands.value.filter((_, idx) => idx % 2 === 1))

const leadArticle = computed(() => featuredArticles.value[0] || null)
const sideArticles = computed(() => featuredArticles.value.slice(1, 3))

function categoryIcon(value) {
  return CATEGORY_ICON_MAP[value] || Box
}

function collectLogos(nodes, list) {
  for (const node of nodes || []) {
    if (node.logo) list.push(node)
    if (node.children?.length) collectLogos(node.children, list)
  }
}

function padTwo(num) {
  return String(num).padStart(2, '0')
}

function deviceDetailPath(device) {
  return device?.slug ? `/device/${encodeURIComponent(device.slug)}` : '/devices'
}

function clearHeroTimer() {
  if (heroTimer !== null) {
    window.clearTimeout(heroTimer)
    heroTimer = null
  }
}

function scheduleHeroTimer(delay = remainingMs) {
  clearHeroTimer()
  if (!canAutoPlay.value) return
  const ms = Math.max(100, delay)
  slideStartedAt = Date.now()
  remainingMs = ms
  heroTimer = window.setTimeout(() => {
    heroTimer = null
    if (!canAutoPlay.value) return
    remainingMs = HERO_INTERVAL_MS
    selectHero(heroIndex.value + 1, false)
    cycleKey.value += 1
    scheduleHeroTimer(HERO_INTERVAL_MS)
  }, ms)
}

function selectHero(index, announce = true) {
  const total = heroSlides.value.length
  if (!total) return
  const current = heroIndex.value
  const next = (index + total) % total
  if (next !== current) {
    slideDirection.value = index < current ? -1 : 1
    heroIndex.value = next
  }
  if (announce) {
    preserveHeroSource()
    const item = heroSlides.value[next]
    heroStatus.value = `第 ${next + 1} 项，共 ${total} 项：${item.name}`
    remainingMs = HERO_INTERVAL_MS
    cycleKey.value += 1
    scheduleHeroTimer(HERO_INTERVAL_MS)
  }
}

// 最新机型先返回时，一旦用户开始操作，就不让迟到的全站榜替换当前展台。
function preserveHeroSource() {
  if (!hotDevices.value.length && activeHero.value) keepLatestHero.value = true
}

function onHeroFocus() {
  heroFocused.value = true
  preserveHeroSource()
}

function toggleHeroPause() {
  heroPaused.value = !heroPaused.value
  // 用户明确选择继续时无需先移走焦点，下次移入其他控件仍会自动暂停。
  if (!heroPaused.value) heroFocused.value = false
}

function onHeroBlur(event) {
  if (!event.currentTarget.contains(event.relatedTarget)) heroFocused.value = false
}

function moveSelection(event, selector, select) {
  if (event.altKey || event.ctrlKey || event.metaKey) return
  const buttons = Array.from(event.currentTarget.querySelectorAll(selector))
  const current = buttons.indexOf(event.target)
  if (current < 0) return
  const last = buttons.length - 1
  const targets = {
    ArrowLeft: current === 0 ? last : current - 1,
    ArrowRight: current === last ? 0 : current + 1,
    Home: 0,
    End: last
  }
  if (!Object.hasOwn(targets, event.key)) return
  event.preventDefault()
  const index = targets[event.key]
  buttons[index].focus()
  select(index)
}

function moveHotTab(index) {
  selectHotCategory(hotCategoryTabs.value[index].value)
}

function onDesktopChange(event) {
  desktop.value = event.matches
}

function onVisibilityChange() {
  isDocHidden.value = document.visibilityState === 'hidden'
}

function onReducedMotionChange(event) {
  reducedMotion.value = event.matches
}

// 仅在支持精细指针且允许动效时启用跟随指针的倾斜效果。
function onStagePointerMove(event) {
  if (!quickTiltX || !quickTiltY || !finePointerQuery.matches || !heroStageRef.value) return
  const rect = heroStageRef.value.getBoundingClientRect()
  if (rect.width <= 0 || rect.height <= 0) return
  const nx = ((event.clientX - rect.left) / rect.width) * 2 - 1
  const ny = ((event.clientY - rect.top) / rect.height) * 2 - 1
  quickTiltY?.(nx * 3.2)
  quickTiltX?.(-ny * 2.4)
}

function onStagePointerLeave() {
  quickTiltX?.(0)
  quickTiltY?.(0)
}

// 每个品类只允许一个在途请求，迟到的响应只能更新自己的列表与加载状态。
async function selectHotCategory(category, fromUser = true) {
  const changed = activeHotCategory.value !== category
  activeHotCategory.value = category
  if (fromUser && changed) hasSwitchedHotTab = true
  updateHotTabIndicator()
  if (hotPending.has(category) || categoryHotMap.value[category]) {
    if (fromUser && changed && !hotPending.has(category)) {
      nextTick(animateHotBoardSwitch)
    }
    return
  }
  hotPending.add(category)
  hotErrors.delete(category)
  try {
    const list = await getHotDevices(category === 'all' ? { limit: 12 } : { category, limit: 7 })
    categoryHotMap.value[category] = list || []
  } catch {
    hotErrors.add(category)
  }
  hotPending.delete(category)
}

function updateHotTabIndicator() {
  nextTick(() => {
    const wrap = hotTabsRef.value
    if (!wrap) return
    const activeEl = wrap.querySelector('.hot-tab.active')
    if (!activeEl) {
      hotTabIndicator.ready = false
      return
    }
    hotTabIndicator.left = activeEl.offsetLeft
    hotTabIndicator.top = activeEl.offsetTop
    hotTabIndicator.width = activeEl.offsetWidth
    hotTabIndicator.height = activeEl.offsetHeight
    hotTabIndicator.ready = activeEl.offsetWidth > 0
  })
}

function applyBrandMarqueeRate(rate) {
  const wall = brandWallRef.value
  if (!wall) return
  const tracks = wall.querySelectorAll('.marquee-track')
  tracks.forEach((track) => {
    for (const anim of track.getAnimations()) {
      anim.playbackRate = rate
    }
  })
}

function stopBrandSpeedDecay(reset = true) {
  if (brandSpeedRaf) {
    cancelAnimationFrame(brandSpeedRaf)
    brandSpeedRaf = 0
  }
  lastBrandRafTime = 0
  brandScrollBoost = 0
  if (reset) applyBrandMarqueeRate(1)
}

function tickBrandMarqueeSpeed(now) {
  brandSpeedRaf = 0
  if (!desktopMotion.value || !useBrandMarquee.value || brandPaused.value || isDocHidden.value) {
    stopBrandSpeedDecay(true)
    return
  }
  const dt = lastBrandRafTime ? Math.min(64, now - lastBrandRafTime) : 16
  lastBrandRafTime = now
  brandScrollBoost *= Math.exp(-dt / 190)
  if (brandScrollBoost < 0.015) {
    brandScrollBoost = 0
    applyBrandMarqueeRate(1)
    lastBrandRafTime = 0
    return
  }
  applyBrandMarqueeRate(1 + brandScrollBoost)
  brandSpeedRaf = requestAnimationFrame(tickBrandMarqueeSpeed)
}

function onBrandScrollVelocity() {
  if (!desktopMotion.value || !useBrandMarquee.value || brandPaused.value || isDocHidden.value) return
  const now = performance.now()
  const y = window.scrollY
  if (lastBrandScrollTime > 0) {
    const dt = Math.max(8, now - lastBrandScrollTime)
    const speed = Math.abs(y - lastBrandScrollY) / dt
    // 仅在有真实滚轮速度时轻度提速，停滚后由阻尼回路平滑回落至匀速。
    const impulse = Math.min(1.65, speed * 0.55)
    if (impulse > brandScrollBoost) brandScrollBoost = Math.min(1.85, brandScrollBoost * 0.35 + impulse * 0.85)
    if (brandScrollBoost > 0.02 && !brandSpeedRaf) {
      lastBrandRafTime = 0
      brandSpeedRaf = requestAnimationFrame(tickBrandMarqueeSpeed)
    }
  }
  lastBrandScrollY = y
  lastBrandScrollTime = now
}

function toggleHeroCompare() {
  if (!activeHero.value) return
  if (heroInCompare.value) removeFromCompare(activeHero.value.id)
  else addToCompare(activeHero.value)
}

function compareButtonTitle(device) {
  if (!device || isInCompare(device.id)) return undefined
  return isCompareCategoryLocked(device.category)
    ? `当前对比栏已锁定【${compareCategoryLabel.value}】，参数对比仅支持同品类设备`
    : undefined
}

function toggleDeviceCompare(device) {
  if (!device?.id) return
  if (isInCompare(device.id)) removeFromCompare(device.id)
  else addToCompare(device)
}

function onHeroImageError(event) {
  // 快速切换时，旧图片的失败事件不能把新机型标成加载失败。
  const image = event.currentTarget
  if (!image.isConnected || image.dataset.deviceId !== String(activeHero.value?.id)) return
  heroImageFailed.value.add(activeHero.value.id)
}

function onRankImageError(id) {
  const next = new Set(failedRankImages.value)
  next.add(id)
  failedRankImages.value = next
}

function onLogoError(name) {
  const next = new Set(failedLogos.value)
  next.add(name)
  failedLogos.value = next
}

function onCoverError(id) {
  const next = new Set(failedCovers.value)
  next.add(id)
  failedCovers.value = next
}

async function ensureGsapLoaded() {
  if (gsap && ScrollTriggerPlugin) return true
  if (!gsapPromise) {
    gsapPromise = Promise.all([import('gsap'), import('gsap/ScrollTrigger')])
      .then(([core, plugin]) => {
        gsap = core.default
        ScrollTriggerPlugin = plugin.ScrollTrigger
        gsap.registerPlugin(ScrollTriggerPlugin)
        return true
      })
      .catch(() => {
        gsapPromise = null
        return false
      })
  }
  return gsapPromise
}

function clearHeroMotion() {
  motionRequest++
  slideMotion?.revert()
  slideMotion = null
  heroGsapCtx?.revert()
  heroGsapCtx = null
  quickTiltX = null
  quickTiltY = null
}

function clearShelfMotion() {
  shelfRequest++
  hotSwitchMotion?.revert()
  hotSwitchMotion = null
  shelfGsapCtx?.revert()
  shelfGsapCtx = null
  revealedShelves.clear()
}

function clearMotion() {
  clearHeroMotion()
  clearShelfMotion()
}

// 首屏轮播专属动效（倾斜与首屏入场），与下半页滚动编排解耦，避免无缝 3D 模式隐藏旧轮播时误杀下半页动效。
async function setupHeroMotion() {
  clearHeroMotion()
  if (seamlessActive.value || !desktopMotion.value || !heroActive.value || !activeHero.value) return
  const request = motionRequest
  const started = performance.now()
  if (!(await ensureGsapLoaded())) return
  if (request !== motionRequest || !pageRef.value || seamlessActive.value || !desktopMotion.value) return

  heroGsapCtx = gsap.context(() => {
    if (heroStageFrameRef.value) {
      quickTiltX = gsap.quickTo(heroStageFrameRef.value, 'rotateX', {
        duration: 0.35,
        ease: 'power2.out'
      })
      quickTiltY = gsap.quickTo(heroStageFrameRef.value, 'rotateY', {
        duration: 0.35,
        ease: 'power2.out'
      })
    }

    if (!heroIntroPlayed && performance.now() - started < 150 && !heroFocused.value) {
      const heroEls = pageRef.value.querySelectorAll('[data-hero-stagger]')
      if (heroEls.length) {
        gsap.from(heroEls, {
          opacity: 0,
          y: 18,
          duration: 0.68,
          stagger: 0.075,
          ease: 'expo.out',
          clearProps: 'transform,opacity'
        })
      }
    }
  }, pageRef.value)
  heroIntroPlayed = true
}

// 下半页分层滚动编排：按各板块真实内容就绪情况独立注册一次触发器，只动 transform/opacity，绝不把卡片锁死在不可见态。
async function refreshShelfMotion() {
  if (!desktopMotion.value || !pageRef.value) {
    clearShelfMotion()
    return
  }
  const request = ++shelfRequest
  if (!(await ensureGsapLoaded())) return
  if (request !== shelfRequest || !pageRef.value || !desktopMotion.value) return

  nextTick(() => {
    if (request !== shelfRequest || !pageRef.value || !desktopMotion.value) return
    if (!shelfGsapCtx) shelfGsapCtx = gsap.context(() => {}, pageRef.value)

    shelfGsapCtx.add(() => {
      const registerOnce = (key, selector, animateFn) => {
        if (revealedShelves.has(key)) return
        const section = pageRef.value?.querySelector(selector)
        if (!section) return
        revealedShelves.add(key)
        ScrollTriggerPlugin.create({
          trigger: section,
          start: 'top 90%',
          once: true,
          onEnter: () => animateFn(section)
        })
      }

      if (props.unifiedShowcase) {
        const sheetEl = pageRef.value?.querySelector('.shelves-sheet-wrap.is-drawer-sheet')
        const matrixEl = pageRef.value?.querySelector('[data-feature-matrix]')
        if (sheetEl && matrixEl && !revealedShelves.has('features-bridge')) {
          revealedShelves.add('features-bridge')
          const cards = Array.from(matrixEl.querySelectorAll('[data-bento-card]'))
          const handleEl = sheetEl.querySelector('.drawer-handle-bar')
          // 上拉抽屉覆盖阶段：整页抽屉从底边直接拉升覆盖钉住的第 8 幕，顶角圆弧逐渐展平、拉手淡隐，4 张卡片错峰展开。
          const tl = gsap.timeline({
            scrollTrigger: {
              trigger: sheetEl,
              start: 'top 98%',
              end: 'top 8%',
              scrub: 0.45
            }
          })
          tl.fromTo(
            sheetEl,
            { borderTopLeftRadius: 32, borderTopRightRadius: 32 },
            { borderTopLeftRadius: 0, borderTopRightRadius: 0, ease: 'power2.in', duration: 0.9 },
            0
          )
          if (handleEl) {
            tl.fromTo(
              handleEl,
              { opacity: 0.9, scaleX: 1 },
              { opacity: 0, scaleX: 0.6, ease: 'power2.in', duration: 0.35 },
              0.55
            )
          }
          if (cards.length) {
            cards.forEach((card, idx) => {
              const row = idx < 2 ? 0 : 1
              const colShift = idx % 2 === 0 ? -10 : 10
              tl.fromTo(
                card,
                {
                  opacity: row === 0 ? 0.52 : 0.32,
                  y: row === 0 ? 34 : 56,
                  x: colShift,
                  scale: row === 0 ? 0.972 : 0.956,
                  rotateX: row === 0 ? 2.6 : 3.6
                },
                {
                  opacity: 1,
                  y: 0,
                  x: 0,
                  scale: 1,
                  rotateX: 0,
                  ease: 'power3.out',
                  duration: 0.65
                },
                row * 0.14 + (idx % 2) * 0.04
              )
            })
          }
        }
      }

      if (!seamlessLayoutActive.value && !pending.stats && orderedStats.value.length) {
        registerOnce('categories', '.category-ruler-section', (sec) => {
          const cells = sec.querySelectorAll('.ruler-cell')
          if (!cells.length) return
          gsap.fromTo(
            cells,
            { opacity: 0.16, y: 14 },
            { opacity: 1, y: 0, duration: 0.44, stagger: 0.035, ease: 'power3.out', clearProps: 'transform,opacity' }
          )
        })
      }

      if (!hotLoading.value && hotLeadEntry.value) {
        registerOnce('hot', '.hot-board-section', (sec) => {
          const lead = sec.querySelector('.hot-lead-card')
          const subs = sec.querySelectorAll('.hot-sub-card')
          if (lead) {
            gsap.fromTo(
              lead,
              { opacity: 0.14, y: 22, scale: 0.985 },
              { opacity: 1, y: 0, scale: 1, duration: 0.52, ease: 'power3.out', clearProps: 'transform,opacity' }
            )
          }
          if (subs.length) {
            gsap.fromTo(
              subs,
              { opacity: 0.14, y: 18 },
              { opacity: 1, y: 0, duration: 0.44, stagger: 0.045, delay: 0.06, ease: 'power2.out', clearProps: 'transform,opacity' }
            )
          }
        })
      }

      if (!pending.latest && latestDevices.value.length) {
        registerOnce('latest', '.latest-rail-wrap', (sec) => {
          const cards = sec.querySelectorAll('.device-rail > li')
          if (!cards.length) return
          gsap.fromTo(
            cards,
            { opacity: 0.14, x: 20 },
            { opacity: 1, x: 0, duration: 0.46, stagger: 0.042, ease: 'power3.out', clearProps: 'transform,opacity' }
          )
        })
      }

      if (!pending.brands && logoBrands.value.length) {
        registerOnce('brands', '.brand-wall-section', (sec) => {
          const wall = sec.querySelector('.brand-marquee-wall, .brand-fallback-grid')
          if (!wall) return
          gsap.fromTo(
            wall,
            { opacity: 0.2, y: 18 },
            { opacity: 1, y: 0, duration: 0.48, ease: 'power2.out', clearProps: 'transform,opacity' }
          )
        })
      }

      if (!pending.articles && featuredArticles.value.length) {
        registerOnce('editorial', '.editorial-section', (sec) => {
          const lead = sec.querySelector('.editorial-lead-card')
          const coverImg = sec.querySelector('.editorial-lead-cover img')
          const sides = sec.querySelectorAll('.editorial-side-card')
          if (lead) {
            gsap.fromTo(
              lead,
              { opacity: 0.14, y: 20 },
              { opacity: 1, y: 0, duration: 0.52, ease: 'power3.out', clearProps: 'transform,opacity' }
            )
          }
          if (coverImg) {
            gsap.fromTo(
              coverImg,
              { scale: 1.055 },
              { scale: 1, duration: 0.78, ease: 'expo.out', clearProps: 'transform' }
            )
          }
          if (sides.length) {
            gsap.fromTo(
              sides,
              { opacity: 0.14, y: 18 },
              { opacity: 1, y: 0, duration: 0.46, stagger: 0.08, delay: 0.06, ease: 'power2.out', clearProps: 'transform,opacity' }
            )
          }
        })
      }
    })
    ScrollTriggerPlugin.refresh()
  })
}

// 切换热门榜单品类 Tab 时的克制微重排，快速连点时先撤销上一次过渡避免位移叠写。
function animateHotBoardSwitch() {
  if (!desktopMotion.value || !gsap || !hotGridRef.value || !hasSwitchedHotTab) return
  hotSwitchMotion?.revert()
  hotSwitchMotion = gsap.context(() => {
    const cards = hotGridRef.value.querySelectorAll('.hot-lead-card, .hot-sub-card')
    if (!cards.length) return
    gsap.fromTo(
      cards,
      { opacity: 0.28, y: 12 },
      {
        opacity: 1,
        y: 0,
        duration: 0.26,
        stagger: 0.026,
        ease: 'power2.out',
        clearProps: 'transform,opacity'
      }
    )
  }, hotGridRef.value)
}

function animateLatestGridSwitch() {
  if (!desktopMotion.value || !gsap || !pageRef.value) return
  const grid = pageRef.value.querySelector('.unified-latest-grid')
  if (!grid) return
  hotSwitchMotion?.revert()
  hotSwitchMotion = gsap.context(() => {
    const cards = grid.querySelectorAll('li')
    if (!cards.length) return
    gsap.fromTo(
      cards,
      { opacity: 0.24, y: 12 },
      { opacity: 1, y: 0, duration: 0.28, stagger: 0.03, ease: 'power2.out', clearProps: 'transform,opacity' }
    )
  }, grid)
}

// 快速切换时先取消上一段动画，避免多次写入同一元素的位移。
function animateHeroSlideTransition() {
  if (!heroGsapCtx || !heroActive.value || !desktopMotion.value) return
  slideMotion?.revert()
  slideMotion = gsap.context(animateCurrentSlide, pageRef.value)
}

function animateCurrentSlide() {
  const dir = slideDirection.value >= 0 ? 1 : -1
  if (heroCopyRef.value) {
    gsap.fromTo(
      heroCopyRef.value,
      { opacity: 0.15, x: dir * 18 },
      {
        opacity: 1,
        x: 0,
        duration: 0.42,
        ease: 'power3.out',
        clearProps: 'transform,opacity'
      }
    )
  }
  if (heroStageFrameRef.value) {
    gsap.fromTo(
      heroStageFrameRef.value,
      { opacity: 0.2, x: dir * 24, scale: 0.97 },
      {
        opacity: 1,
        x: 0,
        scale: 1,
        duration: 0.48,
        ease: 'expo.out',
        clearProps: 'opacity,x,scale'
      }
    )
  }
}

watch(canAutoPlay, (playing) => {
  if (playing) {
    scheduleHeroTimer(remainingMs)
  } else if (heroTimer !== null) {
    const elapsed = Date.now() - slideStartedAt
    remainingMs = Math.max(100, remainingMs - elapsed)
    clearHeroTimer()
  }
})

watch(() => heroSlides.value.map(item => item.id).join(','), () => {
  const length = heroSlides.value.length
  if (heroIndex.value >= length) heroIndex.value = 0
  heroStatus.value = ''
  if (length <= 1) {
    clearHeroTimer()
    remainingMs = HERO_INTERVAL_MS
    return
  }
  remainingMs = HERO_INTERVAL_MS
  cycleKey.value += 1
  if (canAutoPlay.value) scheduleHeroTimer(HERO_INTERVAL_MS)
})

watch(heroIndex, animateHeroSlideTransition, { flush: 'post' })
watch([seamlessLayoutActive, desktopMotion, heroActive, () => Boolean(activeHero.value)], () => {
  if (seamlessLayoutActive.value || !desktopMotion.value || !activeHero.value) clearHeroMotion()
  else if (heroActive.value && !heroGsapCtx) setupHeroMotion()
  else if (!heroActive.value && !heroGsapCtx) motionRequest++
}, { flush: 'post' })

watch(
  [
    desktopMotion,
    seamlessActive,
    () => pending.stats,
    () => pending.latest,
    () => pending.brands,
    () => pending.articles,
    hotLoading
  ],
  ([isDesktopMotion]) => {
    if (!isDesktopMotion) {
      clearShelfMotion()
      stopBrandSpeedDecay(true)
      return
    }
    refreshShelfMotion()
  },
  { flush: 'post' }
)

watch(hotLoading, (loading, prev) => {
  if (prev && !loading && hasSwitchedHotTab) {
    nextTick(animateHotBoardSwitch)
  }
})

watch([activeHotCategory, hotCategoryTabs], () => {
  updateHotTabIndicator()
}, { flush: 'post' })

watch([brandPaused, useBrandMarquee, isDocHidden], ([paused, marquee, hidden]) => {
  if (paused || !marquee || hidden) stopBrandSpeedDecay(true)
})

// 分区独立结束加载，一个慢接口不阻塞其他区域。请求失败由统一拦截器提示。
async function loadSection(key, request, target) {
  try {
    const data = await request
    target.value = Array.isArray(data) ? data : data?.records || []
  } catch {
    target.value = []
  }
  pending[key] = false
}

onMounted(() => {
  reducedMotionQuery.addEventListener('change', onReducedMotionChange)
  desktopQuery.addEventListener('change', onDesktopChange)
  document.addEventListener('visibilitychange', onVisibilityChange)
  window.addEventListener('scroll', onBrandScrollVelocity, { passive: true })
  heroObserver = new IntersectionObserver(([entry]) => {
    heroVisible.value = entry.isIntersecting
  })
  if (billboardRef.value) {
    heroObserver.observe(billboardRef.value)
  }
  if (hotTabsRef.value && typeof ResizeObserver !== 'undefined') {
    hotTabsObserver = new ResizeObserver(updateHotTabIndicator)
    hotTabsObserver.observe(hotTabsRef.value)
  }

  selectHotCategory('all', false)
  updateHotTabIndicator()
  document.fonts?.ready?.then(updateHotTabIndicator)
  loadSection('stats', getCategoryStats(), stats)
  loadSection('brands', getBrandTree(), brandTree)
  loadSection('latest', pageDevices({ pageNum: 1, pageSize: 16, orderBy: 'released', isAsc: false }), latestPool)
  loadSection('articles', pageArticles({ pageNum: 1, pageSize: 3 }), featuredArticles)
  if (desktopMotion.value) refreshShelfMotion()
})

function onSeamlessAvailable(available) {
  journeyAvailable.value = Boolean(available)
  if (available) journeyFailed.value = false
}

function onSeamlessFailed(failed) {
  journeyFailed.value = Boolean(failed)
  if (failed) headerJourneyTone.value = ''
}

function onSeamlessStageTone({ active, dark }) {
  headerJourneyTone.value = active ? (dark ? 'dark' : 'light') : ''
}

function onDrawerProgress(value) {
  mobileDrawerProgress.value = Number(value) || 0
}

function onJourneySelectHotCategory(category) {
  if (props.unifiedShowcase) shelfMode.value = 'hot'
  selectHotCategory(category || 'all', true)
}

function replaySeamlessJourney() {
  seamlessJourneyRef.value?.replay?.()
}

onBeforeUnmount(() => {
  headerJourneyTone.value = ''
  clearHeroTimer()
  stopBrandSpeedDecay(false)
  heroObserver?.disconnect()
  hotTabsObserver?.disconnect()
  window.removeEventListener('scroll', onBrandScrollVelocity)
  reducedMotionQuery.removeEventListener('change', onReducedMotionChange)
  desktopQuery.removeEventListener('change', onDesktopChange)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  clearMotion()
})
</script>

<template>
  <div ref="pageRef" class="home-page home-lab-theme" :class="{ 'is-dark': theme === 'dark' }">
    <DeviceJourney v-if="withJourney" :motion="!reducedMotion" :desktop="desktop" @available="journeyAvailable = $event" />
    <DeviceJourneySeamless
      v-if="seamlessJourney"
      ref="seamlessJourneyRef"
      :motion="!reducedMotion"
      :desktop="desktop"
      :dark-mode="theme === 'dark'"
      :stats="orderedStats"
      :total-count="totalDeviceCount"
      :next-label="unifiedShowcase ? '探索核心功能' : '进入热门榜单'"
      :next-target-id="unifiedShowcase ? 'home-features' : 'home-hot'"
      :drawer-cover="unifiedShowcase"
      @available="onSeamlessAvailable"
      @failed="onSeamlessFailed"
      @stage-tone="onSeamlessStageTone"
      @drawer-progress="onDrawerProgress"
      @select-hot-category="onJourneySelectHotCategory"
    />
    <section
      v-if="!seamlessLayoutActive"
      ref="billboardRef"
      tabindex="-1"
      class="billboard"
      @focusin="onHeroFocus"
      @focusout="onHeroBlur"
      @pointerdown="preserveHeroSource"
      aria-roledescription="轮播"
      aria-label="主推旗舰机型"
    >
      <HeroLabCanvas :active-index="heroIndex" :enabled="heroMotion" :active="heroActive && !!activeHero" />
      <div class="billboard-grain" aria-hidden="true"></div>
      <div class="billboard-guides" aria-hidden="true"></div>

      <div class="billboard-inner">
        <div v-if="heroLoading" class="billboard-skeleton" aria-hidden="true"></div>

        <template v-else-if="activeHero">
          <div class="billboard-grid">
            <div
              ref="heroCopyRef"
              class="billboard-copy"
              @mouseenter="isCopyHovered = true"
              @mouseleave="isCopyHovered = false"
            >
              <div class="hero-kicker" data-hero-stagger>
                <span v-if="heroCategoryLabel" class="hero-cat-pill">{{ heroCategoryLabel }}</span>
                <span class="hero-brand-name">{{ activeHero.brand }}</span>
                <span v-if="activeHero.released" class="hero-released">{{ activeHero.released }}</span>
              </div>

              <h1 class="hero-title" data-hero-stagger>{{ activeHero.name }}</h1>

              <p v-if="activeHero.summary" class="billboard-summary" data-hero-stagger>
                {{ activeHero.summary }}
              </p>

              <dl v-if="activeHeroSpecs.length" class="hero-telemetry" data-hero-stagger>
                <div v-for="spec in activeHeroSpecs" :key="spec.key" class="telemetry-cell">
                  <dt>{{ spec.key }}</dt>
                  <dd :title="spec.value">{{ spec.value }}</dd>
                </div>
              </dl>

              <div class="hero-price-bar" data-hero-stagger>
                <span class="price-label">参考价</span>
                <strong class="billboard-price">{{ heroPriceText }}</strong>
              </div>

              <div class="billboard-actions" data-hero-stagger>
                <router-link :to="heroDetailPath" class="primary-action hero-cta">
                  <span>查看完整参数</span>
                  <el-icon aria-hidden="true"><ArrowRight /></el-icon>
                </router-link>
                <button
                  type="button"
                  class="secondary-action hero-secondary"
                  :class="{ 'is-active': heroInCompare }"
                  :aria-pressed="heroInCompare"
                  @click="toggleHeroCompare"
                >
                  {{ heroInCompare ? '已加入对比' : '加入参数对比' }}
                </button>
              </div>
            </div>

            <div
              ref="heroStageRef"
              class="billboard-stage-wrap"
              data-hero-stagger
              @pointermove="onStagePointerMove"
              @pointerleave="onStagePointerLeave"
              @mouseenter="isStageHovered = true"
              @mouseleave="isStageHovered = false"
            >
              <div ref="heroStageFrameRef" class="billboard-stage-frame">
                <router-link
                  class="billboard-stage"
                  :to="heroDetailPath"
                  :aria-label="activeHero.name + '完整参数'"
                >
                  <span class="stage-corner corner-tl" aria-hidden="true"></span>
                  <span class="stage-corner corner-tr" aria-hidden="true"></span>
                  <span class="stage-corner corner-bl" aria-hidden="true"></span>
                  <span class="stage-corner corner-br" aria-hidden="true"></span>

                  <div class="stage-header-meta">
                    <span>{{ activeHero.brand }}</span>
                  </div>

                  <div class="stage-well">
                    <img
                      v-if="heroImageUrl && !heroImageFailed.has(activeHero.id)"
                      :key="activeHero.id"
                      :data-device-id="activeHero.id"
                      class="lab-specimen-img hero-specimen-img"
                      :src="heroImageUrl"
                      :alt="activeHero.name"
                      @error="onHeroImageError"
                    >
                    <span v-else class="stage-fallback">{{ activeHero.name }}</span>
                  </div>

                  <div class="stage-footer-meta">
                    <span>{{ heroCategoryLabel || '旗舰硬件' }}</span>
                    <span>{{ heroPriceText }}</span>
                  </div>
                </router-link>
              </div>
            </div>
          </div>

          <div v-if="heroSlides.length > 1" class="billboard-dock" data-hero-stagger>
            <nav class="dock-tabs" aria-label="切换主推机型" @keydown="moveSelection($event, '.dock-tab', selectHero)">
              <button
                v-for="(slide, index) in heroSlides"
                :key="slide.id"
                type="button"
                class="dock-tab"
                :aria-label="`切换到第 ${index + 1} 台：${slide.name}`"
                :aria-current="index === heroIndex ? 'true' : undefined"
                @click="selectHero(index)"
              >
                <span class="dock-tab-name">{{ slide.name }}</span>
                <span class="dock-bar" aria-hidden="true">
                  <span
                    v-if="index === heroIndex && heroSlides.length > 1 && !reducedMotion"
                    :key="`${heroIndex}-${cycleKey}`"
                    class="dock-progress"
                    :class="{ paused: autoPaused }"
                  ></span>
                </span>
              </button>
            </nav>

            <div class="billboard-arrows">
              <button
                v-if="!reducedMotion"
                type="button"
                class="hero-arrow"
                :aria-label="heroPaused ? '继续轮播' : '暂停轮播'"
                @click="toggleHeroPause"
              >
                <el-icon aria-hidden="true"><VideoPlay v-if="heroPaused" /><VideoPause v-else /></el-icon>
              </button>
              <button
                type="button"
                class="hero-arrow"
                aria-label="上一台主推机型"
                @click="selectHero(heroIndex - 1)"
              >
                <el-icon aria-hidden="true"><ArrowLeft /></el-icon>
              </button>
              <button
                type="button"
                class="hero-arrow"
                aria-label="下一台主推机型"
                @click="selectHero(heroIndex + 1)"
              >
                <el-icon aria-hidden="true"><ArrowRight /></el-icon>
              </button>
            </div>
          </div>
          <p class="visually-hidden" role="status" aria-live="polite">{{ heroStatus }}</p>
        </template>

        <div v-else class="billboard-copy">
          <h1 class="hero-title">数码硬件图鉴</h1>
          <div class="billboard-actions">
            <router-link to="/devices" class="primary-action hero-cta">浏览全部机型</router-link>
          </div>
        </div>
      </div>
    </section>

    <div
      class="shelves-sheet-wrap"
      :class="{
        'is-seamless-sheet': seamlessLayoutActive && !unifiedShowcase,
        'is-drawer-sheet': seamlessLayoutActive && unifiedShowcase
      }"
      :style="mobileDrawerStyle"
    >
      <div v-if="seamlessLayoutActive && unifiedShowcase" class="drawer-handle-bar" aria-hidden="true">
        <span></span>
      </div>
      <div class="page-container home-shelves" :class="{ 'is-seamless-follow': seamlessLayoutActive }">
      <HomeFeatureMatrix
        v-if="unifiedShowcase"
        :devices="featurePreviewDevices"
        :dark-mode="theme === 'dark'"
      />

      <section v-if="!seamlessLayoutActive" class="home-section category-ruler-section" aria-labelledby="home-categories" data-lab-reveal>
        <div class="section-header">
          <div class="section-heading-group">
            <h2 id="home-categories">按品类探索</h2>
            <span v-if="totalDeviceCount > 0" class="section-stat-chip">已收录 {{ totalDeviceCount }} 款</span>
          </div>
          <router-link to="/devices">全部机型</router-link>
        </div>

        <div v-if="pending.stats" class="category-ruler" aria-hidden="true">
          <div v-for="n in 7" :key="n" class="skeleton-block skeleton-ruler"></div>
        </div>

        <ul v-else class="category-ruler">
          <li v-for="item in orderedStats" :key="item.value">
            <router-link class="ruler-cell" :to="`/category/${item.value}`">
              <div class="ruler-top">
                <el-icon class="ruler-icon" aria-hidden="true">
                  <component :is="categoryIcon(item.value)" />
                </el-icon>
                <span class="ruler-count">{{ item.count == null ? '--' : padTwo(item.count) }}</span>
              </div>
              <span class="ruler-label">{{ item.label }}</span>
            </router-link>
          </li>
        </ul>
      </section>

      <section class="home-section hot-board-section" aria-labelledby="home-hot" data-lab-reveal>
        <div class="section-header hot-board-header">
          <div class="section-heading-group">
            <h2 id="home-hot">{{ unifiedShowcase && shelfMode === 'latest' ? '最新上市' : hotTitle }}</h2>
            <div v-if="unifiedShowcase" class="shelf-mode-switch" role="tablist" aria-label="切换热门或最新视图">
              <button
                type="button"
                role="tab"
                class="shelf-mode-btn"
                :aria-selected="shelfMode === 'hot'"
                :class="{ active: shelfMode === 'hot' }"
                @click="switchShelfMode('hot')"
              >
                热门榜单
              </button>
              <button
                type="button"
                role="tab"
                class="shelf-mode-btn"
                :aria-selected="shelfMode === 'latest'"
                :class="{ active: shelfMode === 'latest' }"
                @click="switchShelfMode('latest')"
              >
                最新上市
              </button>
            </div>
            <button
              v-if="seamlessActive && !unifiedShowcase"
              type="button"
              class="seamless-replay-btn"
              @click="replaySeamlessJourney"
            >
              重播 3D 漫游 ▷
            </button>
          </div>

          <div class="hot-header-right">
            <div
              v-show="!unifiedShowcase || shelfMode === 'hot'"
              ref="hotTabsRef"
              class="hot-tabs"
              :class="{ 'has-indicator': hotTabIndicator.ready }"
              role="tablist"
              aria-label="按品类筛选设备"
              @keydown="moveSelection($event, '.hot-tab', moveHotTab)"
            >
              <span
                class="hot-tab-indicator"
                :class="{ 'is-ready': hotTabIndicator.ready }"
                :style="hotTabIndicatorStyle"
                aria-hidden="true"
              ></span>
              <button
                v-for="tab in hotCategoryTabs"
                :key="tab.value"
                type="button"
                role="tab"
                :id="'hot-tab-' + tab.value"
                :tabindex="activeHotCategory === tab.value ? 0 : -1"
                aria-controls="hot-results"
                class="hot-tab"
                :aria-selected="activeHotCategory === tab.value"
                :class="{ active: activeHotCategory === tab.value }"
                @click="selectHotCategory(tab.value)"
              >
                {{ tab.label }}
              </button>
            </div>
            <router-link :to="hotMorePath">更多</router-link>
          </div>
        </div>

        <div
          v-if="!unifiedShowcase || shelfMode === 'hot'"
          id="hot-results"
          role="tabpanel"
          :aria-labelledby="'hot-tab-' + activeHotCategory"
          :aria-busy="hotLoading"
        >
          <div v-if="hotLoading" class="hot-board-grid" aria-hidden="true">
            <div class="skeleton-block skeleton-hot-lead"></div>
            <div class="hot-sub-grid">
              <div v-for="n in 6" :key="n" class="skeleton-block skeleton-hot-item"></div>
            </div>
          </div>

          <p v-else-if="hotFailed" class="empty-text">
            热门设备加载失败
            <button type="button" @click="selectHotCategory(activeHotCategory)">重新加载</button>
          </p>
          <div v-else-if="hotLeadEntry" ref="hotGridRef" class="hot-board-grid">
            <article class="hot-lead-card">
              <div class="hot-lead-head">
                <span class="rank-pill">{{ hotLeadEntry.rank ? 'NO.' + padTwo(hotLeadEntry.rank) : '近期发布' }}</span>
                <span class="hot-lead-cat">{{ CATEGORY_MAP[hotLeadEntry.device.category] || '设备' }}</span>
              </div>

              <router-link class="hot-lead-media" :to="deviceDetailPath(hotLeadEntry.device)">
                <img
                  v-if="hotLeadEntry.device.image && !failedRankImages.has(hotLeadEntry.device.id)"
                  class="lab-specimen-img"
                  :src="normalizeAssetUrl(hotLeadEntry.device.image)"
                  :alt="hotLeadEntry.device.name"
                  loading="lazy"
                  @error="onRankImageError(hotLeadEntry.device.id)"
                >
                <span v-else class="media-fallback">暂无图片</span>
              </router-link>

              <div class="hot-lead-body">
                <div class="hot-lead-meta">
                  <span>{{ hotLeadEntry.device.brand }}</span>
                  <span v-if="hotLeadEntry.device.released">{{ hotLeadEntry.device.released }}</span>
                </div>
                <h3 class="hot-lead-title">
                  <router-link :to="deviceDetailPath(hotLeadEntry.device)">
                    {{ hotLeadEntry.device.name }}
                  </router-link>
                </h3>
                <p v-if="hotLeadEntry.device.summary" class="hot-lead-summary">
                  {{ hotLeadEntry.device.summary }}
                </p>

                <dl v-if="hotLeadSpecs.length" class="hot-lead-specs">
                  <div v-for="spec in hotLeadSpecs" :key="spec.key">
                    <dt>{{ spec.key }}</dt>
                    <dd :title="spec.value">{{ spec.value }}</dd>
                  </div>
                </dl>

                <div class="hot-lead-foot">
                  <strong class="hot-lead-price">
                    {{ formatPrice(hotLeadEntry.device.price, hotLeadEntry.device.priceValue) }}
                  </strong>
                  <div class="hot-lead-actions">
                    <button
                      type="button"
                      class="rank-compare-btn"
                      :class="{ active: isInCompare(hotLeadEntry.device.id), 'is-category-locked': !isInCompare(hotLeadEntry.device.id) && isCompareCategoryLocked(hotLeadEntry.device.category) }"
                      :aria-pressed="isInCompare(hotLeadEntry.device.id)"
                      :title="compareButtonTitle(hotLeadEntry.device)"
                      @click="toggleDeviceCompare(hotLeadEntry.device)"
                    >
                      {{ isInCompare(hotLeadEntry.device.id) ? '已加对比' : '加入对比' }}
                    </button>
                    <router-link class="rank-detail-link" :to="deviceDetailPath(hotLeadEntry.device)">
                      详情
                    </router-link>
                  </div>
                </div>
              </div>
            </article>

            <ol v-if="hotRestEntries.length" class="hot-sub-grid">
              <li v-for="entry in hotRestEntries" :key="entry.device.id" class="hot-sub-card">
                <span class="sub-rank-num">{{ entry.rank ? padTwo(entry.rank) : '近期' }}</span>

                <router-link
                  class="sub-thumb"
                  :to="deviceDetailPath(entry.device)"
                  tabindex="-1"
                  aria-hidden="true"
                >
                  <img
                    v-if="entry.device.image && !failedRankImages.has(entry.device.id)"
                    class="lab-specimen-img"
                    :src="normalizeAssetUrl(entry.device.image)"
                    :alt="entry.device.name"
                    loading="lazy"
                    @error="onRankImageError(entry.device.id)"
                  >
                  <span v-else class="media-fallback">暂无</span>
                </router-link>

                <div class="sub-info">
                  <span class="sub-brand">{{ entry.device.brand }}</span>
                  <h3 class="sub-name">
                    <router-link :to="deviceDetailPath(entry.device)">{{ entry.device.name }}</router-link>
                  </h3>
                  <div class="sub-bottom">
                    <span class="sub-price">{{ formatPrice(entry.device.price, entry.device.priceValue) }}</span>
                    <button
                      type="button"
                      class="sub-compare-btn"
                      :class="{ active: isInCompare(entry.device.id), 'is-category-locked': !isInCompare(entry.device.id) && isCompareCategoryLocked(entry.device.category) }"
                      :aria-pressed="isInCompare(entry.device.id)"
                      :title="compareButtonTitle(entry.device)"
                      @click="toggleDeviceCompare(entry.device)"
                    >
                      {{ isInCompare(entry.device.id) ? '已选' : '对比' }}
                    </button>
                  </div>
                </div>
              </li>
            </ol>
          </div>

          <p v-else class="empty-text">当前品类暂无热门设备</p>
        </div>

        <div v-else class="unified-latest-panel" :aria-busy="pending.latest">
          <ul v-if="pending.latest || latestDevices.length" class="unified-latest-grid">
            <template v-if="pending.latest">
              <li v-for="n in 8" :key="n" class="skeleton-block skeleton-device" aria-hidden="true"></li>
            </template>
            <template v-else>
              <DeviceCard v-for="device in latestDevices" :key="device.id" :device="device" />
            </template>
          </ul>
          <p v-else class="empty-text">暂无最新设备数据</p>
        </div>
      </section>

      <div v-if="!unifiedShowcase" class="latest-rail-wrap" data-lab-reveal>
        <ContentRail
          title="最新机型"
          heading-id="home-latest"
          more-to="/devices"
          more-label="查看全部"
          aria-label="最新机型横向列表"
        >
          <!-- 保留横向列表节点，让 ContentRail 能持续观察骨架和真实卡片的数量变化。 -->
          <ul v-if="pending.latest || latestDevices.length" class="rail-list device-rail" :aria-busy="pending.latest">
            <template v-if="pending.latest">
              <li v-for="n in 5" :key="n" class="skeleton-block skeleton-device" aria-hidden="true"></li>
            </template>
            <template v-else>
              <DeviceCard v-for="device in latestDevices" :key="device.id" :device="device" />
            </template>
          </ul>
          <p v-else class="empty-text">暂无设备数据</p>
        </ContentRail>
      </div>

      <section class="home-section brand-wall-section" aria-labelledby="home-brands" data-lab-reveal>
        <div class="section-header">
          <div class="section-heading-group">
            <h2 id="home-brands">品牌矩阵</h2>
            <span v-if="logoBrands.length" class="section-stat-chip">{{ logoBrands.length }} 个品牌</span>
          </div>
          <div class="brand-header-actions">
            <button
              v-if="useBrandMarquee"
              type="button"
              class="marquee-toggle"
              :aria-pressed="brandPaused"
              @click="brandPaused = !brandPaused"
            >
              {{ brandPaused ? '继续滚动' : '暂停滚动' }}
            </button>
            <router-link to="/devices">全部品牌</router-link>
          </div>
        </div>

        <div v-if="pending.brands" class="brand-fallback-grid" aria-hidden="true">
          <div v-for="n in 8" :key="n" class="skeleton-block skeleton-brand"></div>
        </div>

        <div
          v-else-if="useBrandMarquee"
          ref="brandWallRef"
          class="brand-marquee-wall"
          :class="{ 'is-paused': brandPaused }"
        >
          <div class="marquee-row">
            <div class="marquee-track">
              <ul class="marquee-group">
                <li v-for="brand in brandRowTop" :key="`t1-${brand.id ?? brand.name}`">
                  <router-link
                    class="brand-card"
                    :to="`/devices?brand=${encodeURIComponent(brand.name)}`"
                    :aria-label="`${brand.name} 设备列表`"
                  >
                    <img
                      v-if="!failedLogos.has(brand.name)"
                      :src="normalizeAssetUrl(brand.logo)"
                      :alt="`${brand.name} 标志`"
                      loading="lazy"
                      @error="onLogoError(brand.name)"
                    >
                    <span v-else class="brand-text">{{ brand.name }}</span>
                  </router-link>
                </li>
              </ul>
              <ul class="marquee-group" aria-hidden="true">
                <li v-for="brand in brandRowTop" :key="`t2-${brand.id ?? brand.name}`">
                  <router-link
                    class="brand-card"
                    :to="`/devices?brand=${encodeURIComponent(brand.name)}`"
                    tabindex="-1"
                  >
                    <img
                      v-if="!failedLogos.has(brand.name)"
                      :src="normalizeAssetUrl(brand.logo)"
                      :alt="`${brand.name} 标志`"
                      loading="lazy"
                      @error="onLogoError(brand.name)"
                    >
                    <span v-else class="brand-text">{{ brand.name }}</span>
                  </router-link>
                </li>
              </ul>
            </div>
          </div>

          <div v-if="brandRowBottom.length" class="marquee-row marquee-reverse">
            <div class="marquee-track">
              <ul class="marquee-group">
                <li v-for="brand in brandRowBottom" :key="`b1-${brand.id ?? brand.name}`">
                  <router-link
                    class="brand-card"
                    :to="`/devices?brand=${encodeURIComponent(brand.name)}`"
                    :aria-label="`${brand.name} 设备列表`"
                  >
                    <img
                      v-if="!failedLogos.has(brand.name)"
                      :src="normalizeAssetUrl(brand.logo)"
                      :alt="`${brand.name} 标志`"
                      loading="lazy"
                      @error="onLogoError(brand.name)"
                    >
                    <span v-else class="brand-text">{{ brand.name }}</span>
                  </router-link>
                </li>
              </ul>
              <ul class="marquee-group" aria-hidden="true">
                <li v-for="brand in brandRowBottom" :key="`b2-${brand.id ?? brand.name}`">
                  <router-link
                    class="brand-card"
                    :to="`/devices?brand=${encodeURIComponent(brand.name)}`"
                    tabindex="-1"
                  >
                    <img
                      v-if="!failedLogos.has(brand.name)"
                      :src="normalizeAssetUrl(brand.logo)"
                      :alt="`${brand.name} 标志`"
                      loading="lazy"
                      @error="onLogoError(brand.name)"
                    >
                    <span v-else class="brand-text">{{ brand.name }}</span>
                  </router-link>
                </li>
              </ul>
            </div>
          </div>
        </div>

        <ul v-else-if="logoBrands.length" class="brand-fallback-grid">
          <li v-for="brand in logoBrands" :key="brand.id ?? brand.name">
            <router-link
              class="brand-card"
              :to="`/devices?brand=${encodeURIComponent(brand.name)}`"
              :aria-label="`${brand.name} 设备列表`"
            >
              <img
                v-if="!failedLogos.has(brand.name)"
                :src="normalizeAssetUrl(brand.logo)"
                :alt="`${brand.name} 标志`"
                loading="lazy"
                @error="onLogoError(brand.name)"
              >
              <span v-else class="brand-text">{{ brand.name }}</span>
            </router-link>
          </li>
        </ul>

        <p v-else class="empty-text">暂无品牌数据</p>
      </section>

      <section
        v-if="pending.articles || featuredArticles.length"
        class="home-section editorial-section"
        aria-labelledby="home-articles"
        data-lab-reveal
      >
        <div class="section-header">
          <div class="section-heading-group">
            <h2 id="home-articles">精选评测</h2>
          </div>
          <div class="editorial-header-links">
            <router-link v-if="unifiedShowcase && isLoggedIn" to="/creator/editor" class="creator-entry-link">
              去创作中心投稿
            </router-link>
            <router-link to="/articles">查看全部</router-link>
          </div>
        </div>

        <div v-if="pending.articles" class="editorial-grid" aria-hidden="true">
          <div class="skeleton-block skeleton-editorial-lead"></div>
          <div class="editorial-side-list">
            <div v-for="n in 2" :key="n" class="skeleton-block skeleton-editorial-side"></div>
          </div>
        </div>

        <div v-else class="editorial-grid">
          <article v-if="leadArticle" class="editorial-lead-card">
            <router-link
              v-if="leadArticle.coverImage && !failedCovers.has(leadArticle.id)"
              class="editorial-lead-cover"
              :to="`/article/${leadArticle.id}`"
              tabindex="-1"
              aria-hidden="true"
            >
              <img
                class="lab-specimen-img"
                :src="normalizeAssetUrl(leadArticle.coverImage)"
                :alt="leadArticle.title"
                loading="lazy"
                @error="onCoverError(leadArticle.id)"
              >
            </router-link>

            <div class="editorial-lead-body">
              <p class="article-meta">
                <span class="article-category">
                  {{ ARTICLE_CATEGORY_MAP[leadArticle.category] || leadArticle.category }}
                </span>
                <span v-if="leadArticle.createdAt">{{ formatDateShort(leadArticle.createdAt) }}</span>
                <span v-if="leadArticle.viewCount != null">阅读 {{ leadArticle.viewCount }}</span>
              </p>
              <h3 class="editorial-lead-title">
                <router-link :to="`/article/${leadArticle.id}`">{{ leadArticle.title }}</router-link>
              </h3>
              <p v-if="leadArticle.summary" class="editorial-lead-summary">{{ leadArticle.summary }}</p>
              <router-link class="editorial-read-link" :to="`/article/${leadArticle.id}`">
                <span>阅读全文</span>
                <el-icon aria-hidden="true"><ArrowRight /></el-icon>
              </router-link>
            </div>
          </article>

          <ul v-if="sideArticles.length" class="editorial-side-list">
            <li v-for="article in sideArticles" :key="article.id">
              <article class="editorial-side-card">
                <router-link
                  v-if="article.coverImage && !failedCovers.has(article.id)"
                  class="editorial-side-cover"
                  :to="`/article/${article.id}`"
                  tabindex="-1"
                  aria-hidden="true"
                >
                  <img
                    class="lab-specimen-img"
                    :src="normalizeAssetUrl(article.coverImage)"
                    :alt="article.title"
                    loading="lazy"
                    @error="onCoverError(article.id)"
                  >
                </router-link>

                <div class="editorial-side-body">
                  <p class="article-meta">
                    <span class="article-category">
                      {{ ARTICLE_CATEGORY_MAP[article.category] || article.category }}
                    </span>
                    <span v-if="article.createdAt">{{ formatDateShort(article.createdAt) }}</span>
                    <span v-if="article.viewCount != null">阅读 {{ article.viewCount }}</span>
                  </p>
                  <h3 class="article-title">
                    <router-link :to="`/article/${article.id}`">{{ article.title }}</router-link>
                  </h3>
                  <p v-if="article.summary" class="article-summary">{{ article.summary }}</p>
                </div>
              </article>
            </li>
          </ul>
        </div>
      </section>
      </div>
    </div>
  </div>
</template>

<style scoped>
.home-lab-theme {
  --font-mono: "JetBrains Mono Variable", "Cascadia Mono", ui-monospace, SFMono-Regular, Menlo, monospace;
  --bg-page: #f2f3f5;
  --bg-surface: #ffffff;
  --bg-surface-muted: #e8eaee;
  --bg-elevated: #ffffff;
  --bg-image-stage: #ffffff;
  --bg-logo-stage: #ffffff;
  --border-color: #c8cdd8;
  --border-subtle: #e1e4ea;
  --text-primary: #000;
  --text-secondary: #000;
  --text-muted: #000;
  --color-primary: #1d4ed8;
  --color-primary-hover: #1e40af;
  --color-primary-soft: #eff4ff;
  --color-primary-ink: #000;
  --color-on-primary: #eaf8ff;
  --radius-sm: 4px;
  --radius-md: 8px;
  --radius-lg: 12px;
  --shadow-sm: 0 2px 10px rgb(15 17 21 / 5%);
  --shadow-md: 0 18px 42px rgb(15 17 21 / 11%);
  background: var(--bg-page);
  color: var(--text-primary);
  min-block-size: calc(100dvh - var(--header-height));
  overflow-x: clip;
}

.home-lab-theme.is-dark {
  --bg-page: #0a0b0e;
  --bg-surface: #12141a;
  --bg-surface-muted: #1a1d26;
  --bg-elevated: #161922;
  /* 暗色光学冷银展台配合 multiply，无缝融合白底 .jpg 实拍图 */
  --bg-image-stage: #dde2eb;
  --bg-logo-stage: #e4e8f0;
  --border-color: #32384b;
  --border-subtle: #222633;
  --text-primary: #fff;
  --text-secondary: #fff;
  --text-muted: #fff;
  --color-primary: #3b82f6;
  --color-primary-hover: #60a5fa;
  --color-primary-soft: rgba(59, 130, 246, 0.14);
  --color-primary-ink: #fff;
  --color-on-primary: #eaf8ff;
  --shadow-sm: 0 2px 12px rgb(0 0 0 / 34%);
  --shadow-md: 0 22px 54px rgb(0 0 0 / 56%);
}

/* 白底实拍图在亮/暗光学展台上均通过正片叠底消除矩形白边 */
.lab-specimen-img {
  mix-blend-mode: multiply;
}

.home-lab-theme.is-dark :deep(.product-stage-img) {
  mix-blend-mode: multiply;
  filter: contrast(1.03);
}

.journey-boot-stage {
  position: relative;
  z-index: 1;
  height: 990svh;
  margin-top: calc(-1 * var(--header-height));
  background: #100e10;
}

.shelves-sheet-wrap.is-seamless-sheet {
  position: relative;
  z-index: 3;
  /* 扣除居中探索卡固定高度，确保 720p / 900p / 1080p 不同屏幕高度下均稳定保持约 45~55px 紧密衔接且零重叠 */
  margin-block-start: calc(-1 * clamp(4rem, 70svh - 20rem, 30rem));
  border-top: 1px solid color-mix(in srgb, var(--border-subtle) 85%, transparent);
  background: var(--bg-page);
  box-shadow: 0 -18px 44px rgb(15 23 42 / 7%);
}

/* 上拉抽屉覆盖模式：直接从屏幕底缘（-100svh）升起，完整覆盖钉住的第 8 幕舞台 */
.shelves-sheet-wrap.is-drawer-sheet {
  position: relative;
  z-index: 4;
  margin-block-start: -100svh;
  min-block-size: 100svh;
  border-top: 1px solid color-mix(in srgb, var(--border-subtle) 92%, transparent);
  border-radius: 2rem 2rem 0 0;
  background: var(--bg-page);
  box-shadow: 0 -24px 64px rgb(15 23 42 / 14%);
  will-change: border-radius;
}

.home-lab-theme.is-dark .shelves-sheet-wrap.is-seamless-sheet {
  box-shadow: 0 -20px 48px rgb(0 0 0 / 38%);
}

.home-lab-theme.is-dark .shelves-sheet-wrap.is-drawer-sheet {
  border-top-color: rgb(255 255 255 / 12%);
  box-shadow: 0 -28px 72px rgb(0 0 0 / 60%);
}

.drawer-handle-bar {
  display: flex;
  justify-content: center;
  padding-block: 0.85rem 0.25rem;
}

.drawer-handle-bar span {
  display: block;
  inline-size: 3rem;
  block-size: 0.28rem;
  border-radius: 999px;
  background: color-mix(in srgb, var(--border-color) 90%, transparent);
}

.home-shelves.is-seamless-follow {
  padding-block-start: 1.5rem;
  scroll-margin-top: calc(var(--header-height) + 1rem);
}

.shelves-sheet-wrap.is-drawer-sheet .home-shelves.is-seamless-follow {
  /* 抽屉吸顶贴齐视口顶部（top = 0）时，为上方固定顶栏预留安全高度，保证卡片区恰好落在顶栏正下方 */
  padding-block-start: calc(var(--header-height) - 0.5rem);
}

@media (max-width: 767px) {
  .shelves-sheet-wrap.is-seamless-sheet {
    margin-block-start: 0;
    min-block-size: auto;
    border-top: 0;
    border-radius: 0;
    box-shadow: none;
  }

  /* 移动端仅在用户手动激活 3D 漫游后（seamlessActive 为真才挂载 .is-drawer-sheet）启用轻量上拉抽屉覆盖 */
  .shelves-sheet-wrap.is-drawer-sheet {
    margin-block-start: -100svh;
    min-block-size: 100svh;
    border-radius: calc(1.5rem * (1 - var(--mobile-drawer-progress, 0))) calc(1.5rem * (1 - var(--mobile-drawer-progress, 0))) 0 0;
    box-shadow: 0 -18px 42px rgb(15 23 42 / 14%);
  }

  .home-lab-theme.is-dark .shelves-sheet-wrap.is-drawer-sheet {
    box-shadow: 0 -22px 48px rgb(0 0 0 / 54%);
  }

  .shelves-sheet-wrap.is-drawer-sheet .drawer-handle-bar {
    display: flex;
    opacity: calc(0.9 * (1 - min(1, var(--mobile-drawer-progress, 0) * 1.45)));
    transform: scaleX(calc(1 - 0.35 * var(--mobile-drawer-progress, 0)));
  }

  .shelves-sheet-wrap.is-drawer-sheet .home-shelves.is-seamless-follow {
    padding-block-start: calc(var(--header-height) - 0.75rem);
  }
}

.seamless-replay-btn {
  display: inline-flex;
  align-items: center;
  height: 1.75rem;
  padding-inline: 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  background: var(--bg-surface);
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.75rem;
  font-weight: 500;
  cursor: pointer;
  transition: border-color 150ms ease, color 150ms ease, transform 150ms ease;
}

.seamless-replay-btn:hover {
  border-color: var(--color-primary);
  color: var(--color-primary);
  transform: translateY(-1px);
}

/* 首屏轮播 */
.billboard {
  position: relative;
  margin-block-start: calc(-1 * var(--header-height));
  padding-block: calc(var(--header-height) + 2.75rem) 2.25rem;
  min-block-size: clamp(34rem, 74dvh, 45rem);
  display: grid;
  align-items: center;
  border-block-end: 1px solid var(--border-subtle);
  background: var(--bg-page);
  overflow: clip;
}

.journey + .billboard {
  margin-block-start: 0;
  padding-block-start: 2rem;
}

.billboard-grain {
  position: absolute;
  inset: 0;
  pointer-events: none;
  opacity: 0.035;
  background-image: url("data:image/svg+xml,%3Csvg viewBox='0 0 180 180' xmlns='http://www.w3.org/2000/svg'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='0.82' numOctaves='2' stitchTiles='stitch'/%3E%3C/filter%3E%3Crect width='100%25' height='100%25' filter='url(%23n)'/%3E%3C/svg%3E");
}

.billboard-guides {
  position: absolute;
  inset-block: 0;
  inset-inline: 50%;
  inline-size: min(100%, var(--container-max));
  transform: translateX(-50%);
  border-inline: 1px solid color-mix(in srgb, var(--border-subtle) 70%, transparent);
  pointer-events: none;
}

.billboard-inner {
  position: relative;
  z-index: 2;
  display: grid;
  gap: 2.25rem;
  width: min(100%, var(--container-max));
  margin-inline: auto;
  padding-inline: 1.75rem;
}

.billboard-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.18fr) minmax(0, 0.82fr);
  align-items: center;
  gap: 2rem 3.5rem;
}

.billboard-copy {
  display: grid;
  gap: 1.125rem;
  align-content: center;
  min-inline-size: 0;
}

.hero-kicker {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.625rem 0.875rem;
  font-size: var(--text-xs);
  color: var(--text-secondary);
}

.hero-cat-pill {
  padding: 0.175rem 0.55rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-weight: 600;
}

.hero-brand-name {
  font-weight: 600;
  color: var(--text-primary);
}

.hero-released {
  color: var(--text-muted);
  font-family: var(--font-mono);
  font-variant-numeric: tabular-nums;
}

.hero-title {
  font-size: clamp(2.125rem, 1.45rem + 2.8vw, 3.75rem);
  font-weight: 800;
  line-height: 1.1;
  letter-spacing: 0;
  color: var(--text-primary);
  overflow-wrap: break-word;
}

.billboard-summary {
  max-inline-size: 46ch;
  color: var(--text-secondary);
  font-size: var(--text-base);
  line-height: 1.65;
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  text-wrap: pretty;
}

.hero-telemetry {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 0.875rem;
  max-inline-size: 38rem;
  padding-block: 0.875rem;
  border-block: 1px solid var(--border-subtle);
}

.telemetry-cell {
  display: grid;
  gap: 0.25rem;
  min-inline-size: 0;
}

.telemetry-cell dt {
  color: var(--text-muted);
  font-size: 0.75rem;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.telemetry-cell dd {
  margin: 0;
  color: var(--text-primary);
  font-family: var(--font-mono);
  font-size: var(--text-sm);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.hero-price-bar {
  display: flex;
  align-items: baseline;
  gap: 0.625rem;
}

.price-label {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

/* 价格可能带“起”或显示“暂无报价”，中文沿用正常字距。 */
.billboard-price,
.stage-footer-meta,
.hot-lead-price,
.sub-price {
  letter-spacing: normal;
}

.home-page :is(a, button):focus-visible {
  outline: 2px solid var(--color-primary-ink);
  outline-offset: 2px;
}

.billboard-price {
  color: var(--color-primary-ink);
  font-family: var(--font-mono);
  font-size: clamp(1.25rem, 1rem + 0.6vw, 1.55rem);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.billboard-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem;
}

.hero-cta {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
  min-block-size: 2.875rem;
  padding-inline: 1.5rem;
  border-radius: var(--radius-sm);
  text-decoration: none;
}

.hero-secondary {
  display: inline-flex;
  align-items: center;
  min-block-size: 2.875rem;
  padding-inline: 1.25rem;
  border-radius: var(--radius-sm);
  background: color-mix(in srgb, var(--bg-surface) 88%, transparent);
}

.hero-secondary.is-active {
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-selection-strong);
}

.billboard-stage-wrap {
  perspective: 960px;
  justify-self: end;
  inline-size: 100%;
  max-inline-size: 28rem;
}

.billboard-stage-frame {
  transform-style: preserve-3d;
}

.billboard-stage {
  position: relative;
  display: grid;
  grid-template-rows: auto 1fr auto;
  gap: 0.75rem;
  padding: 1rem 1.125rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  box-shadow: var(--shadow-md);
  text-decoration: none;
  transition: border-color var(--dur-fast) ease;
}

.stage-corner {
  position: absolute;
  inline-size: 10px;
  block-size: 10px;
  pointer-events: none;
}

.corner-tl {
  inset-block-start: -1px;
  inset-inline-start: -1px;
  border-block-start: 2px solid var(--color-primary);
  border-inline-start: 2px solid var(--color-primary);
  border-start-start-radius: var(--radius-sm);
}

.corner-tr {
  inset-block-start: -1px;
  inset-inline-end: -1px;
  border-block-start: 2px solid var(--border-color);
  border-inline-end: 2px solid var(--border-color);
  border-start-end-radius: var(--radius-sm);
}

.corner-bl {
  inset-block-end: -1px;
  inset-inline-start: -1px;
  border-block-end: 2px solid var(--border-color);
  border-inline-start: 2px solid var(--border-color);
  border-end-start-radius: var(--radius-sm);
}

.corner-br {
  inset-block-end: -1px;
  inset-inline-end: -1px;
  border-block-end: 2px solid var(--color-primary);
  border-inline-end: 2px solid var(--color-primary);
  border-end-end-radius: var(--radius-sm);
}

.stage-header-meta,
.stage-footer-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  color: var(--text-muted);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-variant-numeric: tabular-nums;
}

.stage-well {
  position: relative;
  display: grid;
  place-items: center;
  aspect-ratio: 4 / 3;
  padding: 1.25rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-image-stage);
  overflow: hidden;
}

.stage-well::after {
  content: "";
  position: absolute;
  inset-inline: 22%;
  inset-block-end: 0.85rem;
  block-size: 0.75rem;
  border-radius: 50%;
  background: radial-gradient(ellipse at center, rgb(15 17 21 / 14%), transparent 70%);
  pointer-events: none;
}

/* 限制主图最大放大尺寸，保障 160x212 手机图依然锐利不发糊 */
.hero-specimen-img {
  position: relative;
  z-index: 1;
  max-inline-size: 88%;
  max-block-size: min(88%, 17.5rem);
  inline-size: auto;
  block-size: auto;
  object-fit: contain;
}

.stage-fallback {
  color: var(--text-muted);
  font-size: var(--text-sm);
}

.billboard-dock {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 1rem;
  padding-block-start: 1rem;
  border-block-start: 1px solid var(--border-subtle);
}

.dock-tabs {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 0.625rem;
}

.dock-tab {
  display: grid;
  gap: 0.375rem;
  min-inline-size: 0;
  min-block-size: 2.75rem;
  padding: 0.55rem 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-sm);
  background: color-mix(in srgb, var(--bg-surface) 84%, transparent);
  color: var(--text-secondary);
  text-align: start;
  transition:
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.dock-tab[aria-current="true"] {
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-selection-strong);
  font-weight: 700;
}

.dock-tab-name {
  font-size: var(--text-xs);
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.dock-bar {
  position: relative;
  display: block;
  inline-size: 100%;
  block-size: 2px;
  border-radius: 1px;
  background: var(--border-subtle);
  overflow: hidden;
}

.dock-progress {
  display: block;
  transform-origin: left;
  block-size: 100%;
  background: var(--color-selection);
  animation: hero-dock-fill 6s linear forwards;
}

.dock-progress.paused {
  animation-play-state: paused;
}

@keyframes hero-dock-fill {
  from { transform: scaleX(0); }
  to { transform: scaleX(1); }
}

.billboard-arrows {
  display: flex;
  align-items: center;
  gap: 0.5rem;
}

/* 保证桌面与触控热区均 >= 44px */
.hero-arrow {
  display: inline-grid;
  place-items: center;
  inline-size: 2.75rem;
  block-size: 2.75rem;
  padding: 0;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-primary);
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.hero-arrow:active {
  transform: scale(0.95);
}

.billboard-skeleton {
  min-block-size: 23rem;
  border-radius: var(--radius-lg);
  background: var(--bg-surface-muted);
}

/* 首页区块布局 */
.home-shelves {
  padding-block-start: 2.25rem;
}

.home-section {
  margin-block-end: 3rem;
}

.section-heading-group {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 0.625rem;
}

.section-stat-chip {
  color: var(--text-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

/* 品类导航 */
.category-ruler {
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  list-style: none;
  overflow: hidden;
}

.category-ruler li {
  min-inline-size: 0;
  border-inline-end: 1px solid var(--border-subtle);
}

.category-ruler li:last-child {
  border-inline-end: 0;
}

.ruler-cell {
  position: relative;
  display: grid;
  gap: 0.4rem;
  min-block-size: 4.5rem;
  padding: 0.85rem 0.95rem;
  color: var(--text-primary);
  text-decoration: none;
  transition: background-color var(--dur-fast) ease;
}

.ruler-cell::after {
  content: "";
  position: absolute;
  inset-inline: 0;
  inset-block-end: 0;
  block-size: 2px;
  background: var(--color-primary);
  transform: scaleX(0);
  transform-origin: left;
  transition: transform var(--dur-fast) var(--ease-out);
}

.ruler-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.ruler-icon {
  color: var(--text-secondary);
  font-size: 1.25rem;
  transition: color var(--dur-fast) ease;
}

.ruler-count {
  color: var(--text-muted);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.ruler-label {
  font-size: var(--text-sm);
  font-weight: 700;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.skeleton-ruler {
  min-block-size: 4.5rem;
  border-radius: 0;
}

/* 热门榜单 */
.hot-board-header {
  flex-wrap: wrap;
  align-items: center;
}

.shelf-mode-switch {
  display: inline-flex;
  align-items: center;
  gap: 0.2rem;
  padding: 0.2rem;
  border-radius: 999px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface-muted);
}

.shelf-mode-btn {
  min-block-size: 1.7rem;
  padding-inline: 0.72rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.75rem;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 150ms ease, color 150ms ease, box-shadow 150ms ease;
}

.shelf-mode-btn.active {
  background: var(--bg-surface);
  color: var(--color-primary);
  box-shadow: 0 1px 4px rgb(15 23 42 / 10%);
}

.unified-latest-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 1rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.editorial-header-links {
  display: flex;
  align-items: center;
  gap: 0.875rem;
}

.creator-entry-link {
  padding: 0.22rem 0.65rem;
  border-radius: 999px;
  border: 1px solid var(--border-color);
  background: var(--bg-surface);
  font-size: var(--text-xs);
}

@media (max-width: 68rem) {
  .unified-latest-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 40rem) {
  .unified-latest-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

.hot-header-right {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem 1rem;
}

.hot-tabs {
  position: relative;
  display: flex;
  flex-wrap: wrap;
  gap: 0.35rem;
}

.hot-tab-indicator {
  position: absolute;
  inset-block-start: 0;
  inset-inline-start: 0;
  z-index: 0;
  border-radius: var(--radius-sm);
  background: var(--color-selection);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  opacity: 0;
  pointer-events: none;
  transition:
    transform 260ms cubic-bezier(0.22, 1, 0.36, 1),
    width 260ms cubic-bezier(0.22, 1, 0.36, 1),
    height 260ms cubic-bezier(0.22, 1, 0.36, 1),
    opacity 150ms ease;
}

.hot-tab-indicator.is-ready {
  opacity: 1;
}

.hot-tab {
  position: relative;
  z-index: 1;
  min-block-size: 2rem;
  padding: 0.25rem 0.65rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
  transition:
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.hot-tab.active {
  border-color: var(--color-selection);
  background: var(--color-selection);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-on-selection);
}

.hot-tabs.has-indicator .hot-tab.active {
  border-color: transparent;
  background: transparent;
  box-shadow: none;
}

.hot-board-grid {
  display: grid;
  grid-template-columns: minmax(0, 5fr) minmax(0, 7fr);
  gap: 1rem;
  align-items: stretch;
}

.hot-lead-card {
  display: grid;
  grid-template-rows: auto auto 1fr;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  overflow: hidden;
}

.hot-lead-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0.75rem 1rem;
  border-block-end: 1px solid var(--border-subtle);
  background: color-mix(in srgb, var(--bg-surface-muted) 45%, var(--bg-surface));
}

.rank-pill {
  color: var(--text-primary);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 700;
  letter-spacing: 0.08em;
}

.hot-lead-cat {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.hot-lead-media {
  display: grid;
  place-items: center;
  aspect-ratio: 16 / 10;
  padding: 1rem;
  background: var(--bg-image-stage);
  border-block-end: 1px solid var(--border-subtle);
  text-decoration: none;
}

.hot-lead-media img {
  max-inline-size: 82%;
  max-block-size: 11.5rem;
  object-fit: contain;
}

.hot-lead-body {
  display: grid;
  gap: 0.65rem;
  align-content: space-between;
  padding: 1.125rem;
}

.hot-lead-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem 0.875rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-family: var(--font-mono);
}

.hot-lead-title {
  font-size: 1.25rem;
  line-height: 1.28;
}

.hot-lead-title a {
  color: var(--text-primary);
  text-decoration: none;
}

.hot-lead-summary {
  color: var(--text-secondary);
  font-size: var(--text-sm);
  line-height: 1.55;
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
}

.hot-lead-specs {
  display: grid;
  gap: 0.4rem;
  padding-block: 0.65rem;
  border-block: 1px solid var(--border-subtle);
}

.hot-lead-specs > div {
  display: grid;
  grid-template-columns: 5.5rem minmax(0, 1fr);
  gap: 0.5rem;
  font-size: var(--text-xs);
}

.hot-lead-specs dt {
  color: var(--text-muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.hot-lead-specs dd {
  margin: 0;
  color: var(--text-primary);
  font-family: var(--font-mono);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.hot-lead-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  padding-block-start: 0.25rem;
}

.hot-lead-price {
  color: var(--color-primary-ink);
  font-family: var(--font-mono);
  font-size: 1.125rem;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.hot-lead-actions {
  display: flex;
  align-items: center;
  gap: 0.5rem;
}

.rank-compare-btn,
.rank-detail-link {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-block-size: 2.25rem;
  padding: 0 0.85rem;
  border-radius: var(--radius-sm);
  font-size: var(--text-xs);
  font-weight: 600;
  text-decoration: none;
  transition:
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.rank-compare-btn {
  border: 1px solid var(--border-color);
  background: var(--bg-surface);
  color: var(--text-primary);
}

.rank-compare-btn.active {
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-selection-strong);
}

.rank-detail-link {
  border: 1px solid var(--color-primary);
  background: var(--color-primary);
  color: var(--color-on-primary);
}

.hot-sub-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.875rem;
  list-style: none;
}

.hot-sub-card {
  position: relative;
  display: grid;
  grid-template-columns: auto 4.75rem minmax(0, 1fr);
  align-items: center;
  gap: 0.75rem;
  padding: 0.85rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  transition:
    border-color var(--dur-fast) ease,
    transform var(--dur-fast) var(--ease-out),
    box-shadow var(--dur-fast) ease;
}

.sub-rank-num {
  align-self: start;
  color: var(--text-muted);
  font-family: var(--font-mono);
  font-size: 0.85rem;
  font-weight: 700;
  letter-spacing: normal;
  font-variant-numeric: tabular-nums;
}

.sub-thumb {
  display: grid;
  place-items: center;
  inline-size: 4.75rem;
  block-size: 4.75rem;
  padding: 0.35rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-sm);
  background: var(--bg-image-stage);
  text-decoration: none;
}

.sub-thumb img {
  max-inline-size: 100%;
  max-block-size: 4rem;
  object-fit: contain;
}

.sub-info {
  display: grid;
  gap: 0.25rem;
  min-inline-size: 0;
}

.sub-brand {
  color: var(--text-muted);
  font-size: 0.75rem;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.sub-name {
  font-size: var(--text-sm);
  line-height: 1.32;
}

.sub-name a {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  color: var(--text-primary);
  text-decoration: none;
}

.sub-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  margin-block-start: 0.2rem;
}

.sub-price {
  color: var(--color-primary-ink);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.sub-compare-btn {
  min-block-size: 1.75rem;
  padding: 0 0.55rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.75rem;
  font-weight: 600;
}

.sub-compare-btn.active {
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-selection-strong);
}

.media-fallback {
  color: var(--text-muted);
  font-size: 0.75rem;
}

.skeleton-hot-lead {
  min-block-size: 26rem;
}

.skeleton-hot-item {
  min-block-size: 7.5rem;
}

/* 最新机型 */
.latest-rail-wrap :deep(.rail-section) {
  margin-block-end: 3rem;
}

.rail-list {
  display: flex;
  align-items: stretch;
  gap: 1rem;
  list-style: none;
}

.device-rail > * {
  flex: 0 0 clamp(14.5rem, 22vw, 17rem);
  scroll-snap-align: start;
}

/* 品牌列表 */
.brand-header-actions {
  display: flex;
  align-items: center;
  gap: 0.875rem;
}

.marquee-toggle {
  min-block-size: 2rem;
  padding: 0 0.65rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
}

.brand-marquee-wall {
  display: grid;
  gap: 0.75rem;
  mask-image: linear-gradient(
    to right,
    transparent,
    #000 5%,
    #000 95%,
    transparent
  );
  overflow: hidden;
}

.marquee-row {
  overflow: hidden;
}

.marquee-track {
  display: flex;
  inline-size: max-content;
  animation: lab-marquee 38s linear infinite;
}

.marquee-reverse .marquee-track {
  animation-direction: reverse;
  animation-duration: 44s;
}

.brand-marquee-wall:hover .marquee-track,
.brand-marquee-wall:focus-within .marquee-track,
.brand-marquee-wall.is-paused .marquee-track {
  animation-play-state: paused;
}

/* 键盘进入时把真实品牌链接展开，避免焦点落在被裁切的滚动区或重复副本上。 */
.brand-marquee-wall:has(:focus-visible) {
  mask-image: none;
  overflow: visible;
}

.brand-marquee-wall:has(:focus-visible) .marquee-row {
  overflow: visible;
}

.brand-marquee-wall:has(:focus-visible) .marquee-row .marquee-track {
  animation: none;
  inline-size: auto;
}

.brand-marquee-wall:has(:focus-visible) .marquee-row .marquee-group {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(8.5rem, 1fr));
  inline-size: 100%;
  padding-inline-end: 0;
}

.brand-marquee-wall:has(:focus-visible) .marquee-row .marquee-group[aria-hidden] {
  display: none;
}

@keyframes lab-marquee {
  from {
    transform: translate3d(0, 0, 0);
  }

  to {
    transform: translate3d(-50%, 0, 0);
  }
}

.marquee-group {
  display: flex;
  align-items: stretch;
  gap: 0.75rem;
  padding-inline-end: 0.75rem;
  list-style: none;
}

.marquee-group li {
  flex: 0 0 9.5rem;
}

.brand-fallback-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(8.5rem, 1fr));
  gap: 0.75rem;
  list-style: none;
}

.brand-card {
  display: grid;
  place-items: center;
  aspect-ratio: 5 / 2;
  padding: 0.55rem 0.8rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-logo-stage);
  text-decoration: none;
  transition:
    border-color var(--dur-fast) ease,
    transform var(--dur-fast) var(--ease-out);
}

.brand-card img {
  inline-size: auto;
  block-size: auto;
  max-inline-size: 76%;
  max-block-size: 2rem;
  object-fit: contain;
  filter: grayscale(100%) opacity(0.76);
  transition: filter var(--dur-fast) ease;
}

.brand-text {
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 700;
  text-align: center;
}

/* 精选评测 */
.editorial-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.3fr) minmax(0, 1fr);
  gap: 1rem;
  align-items: stretch;
}

.editorial-lead-card {
  display: grid;
  grid-template-rows: auto 1fr;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  overflow: hidden;
  transition:
    border-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
}

.editorial-lead-cover {
  position: relative;
  display: grid;
  place-items: center;
  min-block-size: 15.5rem;
  padding: 1.25rem;
  border-block-end: 1px solid var(--border-subtle);
  background: var(--bg-image-stage);
  text-decoration: none;
}

.editorial-lead-cover img {
  max-inline-size: 78%;
  max-block-size: 13rem;
  object-fit: contain;
  transition: transform 320ms var(--ease-out);
}

.editorial-lead-body {
  display: grid;
  gap: 0.7rem;
  align-content: start;
  padding: 1.25rem;
}

.editorial-lead-title {
  font-size: 1.35rem;
  line-height: 1.3;
}

.editorial-lead-title a {
  color: var(--text-primary);
  text-decoration: none;
}

.editorial-lead-summary {
  color: var(--text-secondary);
  font-size: var(--text-sm);
  line-height: 1.65;
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
  line-clamp: 3;
  overflow: hidden;
}

.editorial-read-link {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  margin-block-start: 0.25rem;
  color: var(--color-primary-ink);
  font-size: var(--text-sm);
  font-weight: 600;
  text-decoration: none;
}

.editorial-side-list {
  display: grid;
  grid-template-rows: repeat(2, minmax(0, 1fr));
  gap: 1rem;
  list-style: none;
}

.editorial-side-list li {
  min-inline-size: 0;
}

.editorial-lead-card:not(:has(.editorial-lead-cover)) {
  grid-template-rows: 1fr;
}

.editorial-lead-card:not(:has(.editorial-lead-cover)) .editorial-lead-body {
  align-content: space-between;
}

.editorial-side-card {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  block-size: 100%;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  overflow: hidden;
  transition:
    border-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
}

.editorial-side-card:has(.editorial-side-cover) {
  grid-template-columns: 8.5rem minmax(0, 1fr);
}

.editorial-side-cover {
  display: grid;
  place-items: center;
  padding: 0.85rem;
  border-inline-end: 1px solid var(--border-subtle);
  background: var(--bg-image-stage);
}

.editorial-side-cover img {
  max-inline-size: 100%;
  max-block-size: 7.25rem;
  object-fit: contain;
}

.editorial-side-body {
  display: grid;
  gap: 0.5rem;
  align-content: center;
  padding: 1rem 1.125rem;
  min-inline-size: 0;
}

.article-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.35rem 0.75rem;
  color: var(--text-muted);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-variant-numeric: tabular-nums;
}

.article-category {
  color: var(--color-primary-ink);
  font-family: inherit;
  font-weight: 700;
}

.article-title {
  font-size: var(--text-base);
  line-height: 1.4;
}

.article-title a {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  color: var(--text-primary);
  text-decoration: none;
}

.article-summary {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  color: var(--text-secondary);
  font-size: var(--text-sm);
  line-height: 1.55;
}

.skeleton-block {
  border-radius: var(--radius-md);
  background: linear-gradient(
    90deg,
    var(--bg-surface-muted) 25%,
    color-mix(in srgb, var(--border-subtle) 75%, var(--bg-surface-muted)) 50%,
    var(--bg-surface-muted) 75%
  );
  background-size: 200% 100%;
  animation: lab-shimmer 1.6s ease-in-out infinite;
}

@keyframes lab-shimmer {
  0% {
    background-position: 200% 0;
  }

  100% {
    background-position: -200% 0;
  }
}

.skeleton-device {
  aspect-ratio: 3 / 4;
}

.skeleton-brand {
  aspect-ratio: 5 / 2;
}

.skeleton-editorial-lead {
  min-block-size: 24rem;
}

.skeleton-editorial-side {
  min-block-size: 11.5rem;
}

.empty-text {
  color: var(--text-muted);
  font-size: var(--text-sm);
}

/* 桌面端精细指针悬停反馈 */
@media (hover: hover) and (pointer: fine) {
  .billboard-stage:hover {
    border-color: var(--border-color);
  }

  .dock-tab:hover {
    border-color: var(--border-color);
    color: var(--text-primary);
  }

  .hero-arrow:hover {
    border-color: var(--text-primary);
    background: var(--color-primary);
    color: var(--color-on-primary);
  }

  .ruler-cell:hover {
    background: color-mix(in srgb, var(--bg-surface-muted) 55%, var(--bg-surface));
  }

  .ruler-cell:hover::after {
    transform: scaleX(1);
  }

  .ruler-cell:hover .ruler-icon {
    color: var(--text-primary);
  }

  .hot-tab:hover:not(.active) {
    border-color: var(--border-color);
    color: var(--text-primary);
  }

  .hot-lead-title a:hover,
  .sub-name a:hover,
  .editorial-lead-title a:hover,
  .article-title a:hover {
    color: var(--color-primary-ink);
  }

  .rank-compare-btn:hover,
  .sub-compare-btn:hover {
    border-color: var(--text-primary);
    color: var(--color-primary-ink);
  }

  .rank-detail-link:hover {
    border-color: var(--color-primary-hover);
    background: var(--color-primary-hover);
  }

  .hot-sub-card:hover {
    border-color: var(--border-color);
    box-shadow: var(--shadow-sm);
    transform: translateY(-2px);
  }

  .brand-card:hover {
    border-color: var(--text-primary);
    transform: translateY(-2px);
  }

  .brand-card:hover img {
    filter: none;
  }

  .editorial-lead-card:hover,
  .editorial-side-card:hover {
    border-color: var(--border-color);
    box-shadow: var(--shadow-sm);
  }

  .editorial-lead-card:hover .editorial-lead-cover img {
    transform: scale(1.03);
  }
}

/* 矮屏笔记本保护：保证 768px 高度下首屏完整露出操作区与切换条 */
@media (max-height: 780px) and (min-width: 60rem) {
  .billboard {
    min-block-size: auto;
    padding-block: calc(var(--header-height) + 1.5rem) 1.5rem;
  }

  .billboard-inner {
    gap: 1.35rem;
  }

  .stage-well {
    aspect-ratio: 16 / 10;
  }

  .hero-specimen-img {
    max-block-size: 13rem;
  }
}

@media (max-width: 64rem) {
  .category-ruler {
    display: flex;
    overflow-x: auto;
    scroll-snap-type: x proximity;
  }

  .category-ruler li {
    flex: 0 0 8.5rem;
    scroll-snap-align: start;
  }

  .hot-board-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .editorial-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 56rem) {
  .billboard {
    min-block-size: auto;
    padding-block: calc(var(--header-height) + 1.5rem) 1.75rem;
  }

  .billboard-inner {
    padding-inline: 1rem;
    gap: 1.5rem;
  }

  .billboard-grid {
    grid-template-columns: minmax(0, 1fr);
    gap: 1.5rem;
  }

  .billboard-stage-wrap {
    order: -1;
    max-inline-size: none;
    justify-self: stretch;
  }

  .hero-telemetry {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .billboard-dock {
    grid-template-columns: minmax(0, 1fr);
  }

  .dock-tabs {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .hot-sub-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 40rem) {
  .editorial-side-card {
    grid-template-columns: minmax(0, 1fr);
  }

  .editorial-side-cover {
    border-inline-end: 0;
    border-block-end: 1px solid var(--border-subtle);
  }

  .billboard-actions > * {
    flex: 1 1 auto;
    justify-content: center;
  }
}

.rank-compare-btn.is-category-locked,
.sub-compare-btn.is-category-locked {
  border-style: dashed;
  opacity: 0.56;
}

@media (prefers-reduced-motion: reduce) {
  .dock-progress,
  .marquee-track,
  .skeleton-block {
    animation: none;
  }

  .dock-tab[aria-current="true"] .dock-bar {
    background: var(--color-selection);
  }

  .ruler-cell::after,
  .hot-tab-indicator,
  .hot-sub-card,
  .brand-card,
  .editorial-lead-cover img,
  .hero-arrow {
    transition: none;
  }

  .hot-sub-card:hover,
  .brand-card:hover,
  .editorial-lead-card:hover .editorial-lead-cover img,
  .hero-arrow:active {
    transform: none;
  }
}
</style>
