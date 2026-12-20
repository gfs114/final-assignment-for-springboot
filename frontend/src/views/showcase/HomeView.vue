<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import '@fontsource-variable/jetbrains-mono'
import gsap from 'gsap'
import { ScrollTrigger } from 'gsap/ScrollTrigger'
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
import QuickCompareStrip from '../../components/home/QuickCompareStrip.vue'
import { addToCompare, isInCompare, removeFromCompare } from '../../utils/compare.js'
import { theme } from '../../utils/theme.js'
import {
  ARTICLE_CATEGORY_MAP,
  CATEGORY_LIST,
  CATEGORY_MAP,
  formatDateShort,
  formatPrice,
  normalizeAssetUrl
} from '../../utils/format.js'

gsap.registerPlugin(ScrollTrigger)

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
const heroCopyRef = ref(null)
const heroStageRef = ref(null)
const heroStageFrameRef = ref(null)

const stats = ref([])
const brandTree = ref([])
const hotDevices = ref([])
const latestDevices = ref([])
const featuredArticles = ref([])
const loading = ref(true)

const heroIndex = ref(0)
const slideDirection = ref(1)
const heroStatus = ref('')
const heroImageFailed = ref(new Set())
const failedLogos = ref(new Set())
const failedCovers = ref(new Set())
const failedRankImages = ref(new Set())

const isHovered = ref(false)
const isFocused = ref(false)
const isDocHidden = ref(typeof document !== 'undefined' && document.visibilityState === 'hidden')
const reducedMotion = ref(false)
const userPaused = ref(false)
const cycleKey = ref(0)

// 热门榜单按品类筛选状态与前端缓存（复用后端 /api/devices/hot?category=...）
const activeHotCategory = ref('all')
const hotLoading = ref(false)
const hotFailed = ref(false)
const allHotLoaded = ref(false)
const categoryHotMap = ref({})
let hotRequestSeq = 0

// 品牌跑马灯悬停或手动暂停状态
const brandPaused = ref(false)

const reducedMotionQuery = window.matchMedia('(prefers-reduced-motion: reduce)')
const finePointerQuery = window.matchMedia('(hover: hover) and (pointer: fine)')

let heroTimer = null
let slideStartedAt = 0
let remainingMs = HERO_INTERVAL_MS
let gsapCtx = null
let gsapMm = null
let heroIntroPlayed = false
let quickTiltX = null
let quickTiltY = null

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
  const source = hotDevices.value.length ? hotDevices.value : latestDevices.value
  const withImage = source.filter((item) => Boolean(item.image))
  const list = withImage.length ? withImage : source
  return list.slice(0, 4)
})

const autoPaused = computed(() => (
  userPaused.value
  || isHovered.value
  || isFocused.value
  || isDocHidden.value
  || reducedMotion.value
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

// 直接消费后端 DeviceBriefVO.specs 提取前 3 项关键参数用于首屏遥测格
const activeHeroSpecs = computed(() => {
  const specs = activeHero.value?.specs
  if (!specs || typeof specs !== 'object') return []
  return Object.entries(specs)
    .filter(([k, v]) => Boolean(k) && v != null && String(v).trim() !== '')
    .slice(0, 3)
    .map(([key, value]) => ({ key, value: String(value).trim() }))
})

// 热门榜单展示列表：在「全部」下自动避开首屏已主推的 4 台旗舰（当数据充足时），彻底消除视觉撞车
const displayedHotItems = computed(() => {
  if (activeHotCategory.value === 'all') {
    const heroIds = new Set(heroSlides.value.map((item) => item.id))
    const rankedAll = hotDevices.value.map((device, index) => ({
      device,
      rank: index + 1
    }))
    const nonHero = rankedAll.filter((entry) => !heroIds.has(entry.device.id))
    const selected = nonHero.length >= 4 ? nonHero : rankedAll
    return selected.slice(0, 7)
  }

  const list = categoryHotMap.value[activeHotCategory.value] || []
  return list.slice(0, 7).map((device, index) => ({
    device,
    rank: index + 1
  }))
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

const hotMorePath = computed(() => (
  activeHotCategory.value === 'all'
    ? '/devices'
    : `/category/${encodeURIComponent(activeHotCategory.value)}`
))

// 同品类旗舰快比数据池：合并当前热榜与最新机型，交由 QuickCompareStrip 纯前端配对
const comparePool = computed(() => [...hotDevices.value, ...latestDevices.value])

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
    const item = heroSlides.value[next]
    heroStatus.value = `第 ${next + 1} 项，共 ${total} 项：${item.name}`
    remainingMs = HERO_INTERVAL_MS
    cycleKey.value += 1
    scheduleHeroTimer(HERO_INTERVAL_MS)
  }
}

function toggleHeroPause() {
  userPaused.value = !userPaused.value
}

function onBillboardFocusIn() {
  isFocused.value = true
}

function onBillboardFocusOut(event) {
  const nextTarget = event.relatedTarget
  if (!nextTarget || !event.currentTarget.contains(nextTarget)) {
    isFocused.value = false
  }
}

function onVisibilityChange() {
  isDocHidden.value = document.visibilityState === 'hidden'
}

function onReducedMotionChange(event) {
  reducedMotion.value = event.matches
}

// 桌面精细指针下为首屏产品展台提供极克制的 3D 微倾视差，触控或减弱动效自动跳过
function onStagePointerMove(event) {
  if (reducedMotion.value || !finePointerQuery.matches || !heroStageRef.value) return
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

async function selectHotCategory(category) {
  if (activeHotCategory.value === category && !hotFailed.value) return
  const seq = ++hotRequestSeq
  hotLoading.value = false
  hotFailed.value = false
  activeHotCategory.value = category
  if (category === 'all' ? allHotLoaded.value : categoryHotMap.value[category]) return

  hotLoading.value = true
  try {
    const list = await getHotDevices(category === 'all' ? { limit: 12 } : { category, limit: 7 })
    if (seq !== hotRequestSeq) return
    if (category === 'all') {
      hotDevices.value = list || []
      allHotLoaded.value = true
    } else {
      categoryHotMap.value = { ...categoryHotMap.value, [category]: list || [] }
    }
  } catch {
    // 只缓存成功响应。失败时允许原地重试，切走后也不会留下空榜缓存。
    if (seq === hotRequestSeq) hotFailed.value = true
  } finally {
    if (seq === hotRequestSeq) hotLoading.value = false
  }
}

function toggleHeroCompare() {
  if (!activeHero.value) return
  if (heroInCompare.value) removeFromCompare(activeHero.value.id)
  else addToCompare(activeHero.value)
}

function toggleDeviceCompare(device) {
  if (!device?.id) return
  if (isInCompare(device.id)) removeFromCompare(device.id)
  else addToCompare(device)
}

function onHeroImageError(id) {
  const next = new Set(heroImageFailed.value)
  next.add(id)
  heroImageFailed.value = next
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

// 统一初始化 GSAP 首屏入场编排、3D 展台微倾和下方货架滚动显隐
function setupGsapMotion() {
  if (!pageRef.value) return
  gsapCtx?.revert()
  gsapMm?.revert()

  gsapMm = gsap.matchMedia()
  gsapMm.add('(prefers-reduced-motion: no-preference)', () => {
    gsapCtx = gsap.context(() => {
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

      if (!heroIntroPlayed) {
        heroIntroPlayed = true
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

      const revealSections = pageRef.value.querySelectorAll('[data-lab-reveal]')
      revealSections.forEach((section) => {
        gsap.fromTo(
          section,
          { opacity: 0.72, y: 18 },
          {
            opacity: 1,
            y: 0,
            duration: 0.48,
            ease: 'power2.out',
            immediateRender: false,
            clearProps: 'transform,opacity',
            scrollTrigger: {
              trigger: section,
              start: 'top 92%',
              once: true
            }
          }
        )
      })
    }, pageRef.value)
  })
}

// 轮播切镜过渡：取消旧动画后由切换方向平滑推入新主推文案与产品图
function animateHeroSlideTransition() {
  if (reducedMotion.value || !heroIntroPlayed) return
  const dir = slideDirection.value >= 0 ? 1 : -1
  if (heroCopyRef.value) {
    gsap.killTweensOf(heroCopyRef.value)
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
    gsap.killTweensOf(heroStageFrameRef.value)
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

watch(() => heroSlides.value.length, (length) => {
  if (length <= 1) {
    clearHeroTimer()
    remainingMs = HERO_INTERVAL_MS
    return
  }
  if (heroIndex.value >= length) heroIndex.value = 0
  remainingMs = HERO_INTERVAL_MS
  cycleKey.value += 1
  if (canAutoPlay.value) scheduleHeroTimer(HERO_INTERVAL_MS)
})

watch(heroIndex, async () => {
  await nextTick()
  animateHeroSlideTransition()
})

onMounted(async () => {
  reducedMotion.value = reducedMotionQuery.matches
  reducedMotionQuery.addEventListener('change', onReducedMotionChange)
  document.addEventListener('visibilitychange', onVisibilityChange)

  const [statsResult, brandsResult, hotResult, latestResult, articlesResult] = await Promise.allSettled([
    getCategoryStats(),
    getBrandTree(),
    getHotDevices({ limit: 12 }),
    pageDevices({ pageNum: 1, pageSize: 16, orderBy: 'released', isAsc: false }),
    pageArticles({ pageNum: 1, pageSize: 3 })
  ])

  if (statsResult.status === 'fulfilled') stats.value = statsResult.value || []
  if (brandsResult.status === 'fulfilled') brandTree.value = brandsResult.value || []
  if (hotResult.status === 'fulfilled') {
    hotDevices.value = hotResult.value || []
    allHotLoaded.value = true
  } else if (activeHotCategory.value === 'all' && !hotLoading.value && !allHotLoaded.value) {
    hotFailed.value = true
  }
  if (latestResult.status === 'fulfilled') {
    const pool = latestResult.value?.records || []
    const hotIds = new Set(hotDevices.value.map((item) => item.id))
    const distinct = pool.filter((item) => !hotIds.has(item.id))
    latestDevices.value = (distinct.length >= 4 ? distinct : pool).slice(0, 8)
  }
  if (articlesResult.status === 'fulfilled') {
    featuredArticles.value = articlesResult.value?.records || []
  }

  loading.value = false
  await nextTick()
  setupGsapMotion()
})

onBeforeUnmount(() => {
  clearHeroTimer()
  reducedMotionQuery.removeEventListener('change', onReducedMotionChange)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  gsapCtx?.revert()
  gsapMm?.revert()
  quickTiltX = null
  quickTiltY = null
})
</script>

<template>
  <div ref="pageRef" class="home-page home-lab-theme" :class="{ 'is-dark': theme === 'dark' }">
    <!-- 区域 1：工业精密实验室首屏旗舰展示舞台 -->
    <section
      class="billboard"
      aria-roledescription="carousel"
      aria-label="主推旗舰机型"
      @mouseenter="isHovered = true"
      @mouseleave="isHovered = false"
      @focusin="onBillboardFocusIn"
      @focusout="onBillboardFocusOut"
    >
      <HeroLabCanvas :active-index="heroIndex" />
      <div class="billboard-grain" aria-hidden="true"></div>
      <div class="billboard-guides" aria-hidden="true"></div>

      <div class="billboard-inner">
        <div v-if="loading" class="billboard-skeleton" aria-hidden="true"></div>

        <template v-else-if="activeHero">
          <div class="billboard-grid">
            <div ref="heroCopyRef" class="billboard-copy">
              <div class="hero-kicker" data-hero-stagger>
                <span class="hero-seq">{{ padTwo(heroIndex + 1) }} / {{ padTwo(heroSlides.length) }}</span>
                <span v-if="heroCategoryLabel" class="hero-cat-pill">{{ heroCategoryLabel }}</span>
                <span class="hero-brand-name">{{ activeHero.brand }}</span>
                <span v-if="activeHero.released" class="hero-released">{{ activeHero.released }}</span>
              </div>

              <h1 class="hero-title" data-hero-stagger>{{ activeHero.name }}</h1>

              <p v-if="activeHero.summary" class="billboard-summary" data-hero-stagger>
                {{ activeHero.summary }}
              </p>

              <!-- 实装后端 DeviceBriefVO.specs 前 3 项核心规格遥测条 -->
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
            >
              <div ref="heroStageFrameRef" class="billboard-stage-frame">
                <router-link
                  class="billboard-stage"
                  :to="heroDetailPath"
                  tabindex="-1"
                  aria-hidden="true"
                >
                  <span class="stage-corner corner-tl" aria-hidden="true"></span>
                  <span class="stage-corner corner-tr" aria-hidden="true"></span>
                  <span class="stage-corner corner-bl" aria-hidden="true"></span>
                  <span class="stage-corner corner-br" aria-hidden="true"></span>

                  <div class="stage-header-meta">
                    <span>{{ activeHero.brand }}</span>
                    <span>{{ padTwo(heroIndex + 1) }}</span>
                  </div>

                  <div class="stage-well">
                    <img
                      v-if="heroImageUrl && !heroImageFailed.has(activeHero.id)"
                      :key="activeHero.id"
                      class="lab-specimen-img hero-specimen-img"
                      :src="heroImageUrl"
                      :alt="activeHero.name"
                      @error="onHeroImageError(activeHero.id)"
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

          <!-- 底部精密缩略切换条（所有交互热区 >= 44px） -->
          <div v-if="heroSlides.length > 1" class="billboard-dock" data-hero-stagger>
            <nav class="dock-tabs" aria-label="切换主推机型">
              <button
                v-for="(slide, index) in heroSlides"
                :key="slide.id"
                type="button"
                class="dock-tab"
                :aria-label="`切换到第 ${index + 1} 台：${slide.name}`"
                :aria-current="index === heroIndex ? 'true' : undefined"
                @click="selectHero(index)"
              >
                <span class="dock-tab-index">{{ padTwo(index + 1) }}</span>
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
              <button
                type="button"
                class="hero-arrow"
                :aria-label="userPaused ? '继续自动轮播' : '暂停自动轮播'"
                :aria-pressed="userPaused"
                @click="toggleHeroPause"
              >
                <el-icon aria-hidden="true">
                  <VideoPlay v-if="userPaused" />
                  <VideoPause v-else />
                </el-icon>
              </button>
            </div>
          </div>
          <p class="visually-hidden" role="status" aria-live="polite">{{ heroStatus }}</p>
        </template>

        <div v-else class="billboard-copy">
          <h1 class="hero-title">数码硬件图鉴</h1>
          <p class="billboard-summary">检索全品类数码硬件规格参数，支持多级品牌谱系筛选与同品类横向对比。</p>
          <div class="billboard-actions">
            <router-link to="/devices" class="primary-action hero-cta">浏览全部机型</router-link>
          </div>
        </div>
      </div>
    </section>

    <div class="page-container home-shelves">
      <!-- 区域 2：紧凑品类标尺条（取代旧版占高过大的方块网格） -->
      <section class="home-section category-ruler-section" aria-labelledby="home-categories" data-lab-reveal>
        <div class="section-header">
          <div class="section-heading-group">
            <span class="section-index" aria-hidden="true">01</span>
            <h2 id="home-categories">按品类探索</h2>
            <span v-if="totalDeviceCount > 0" class="section-stat-chip">已收录 {{ totalDeviceCount }} 款</span>
          </div>
          <router-link to="/devices">全部机型</router-link>
        </div>

        <div v-if="loading" class="category-ruler" aria-hidden="true">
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

      <!-- 区域 3：热门榜单重构（品类实时切换 + 首屏去重 + 非对称焦点排布） -->
      <section class="home-section hot-board-section" aria-labelledby="home-hot" data-lab-reveal>
        <div class="section-header hot-board-header">
          <div class="section-heading-group">
            <span class="section-index" aria-hidden="true">02</span>
            <h2 id="home-hot">热门榜单</h2>
          </div>

          <div class="hot-header-right">
            <div class="hot-tabs" role="tablist" aria-label="按品类筛选热门榜单">
              <button
                v-for="tab in hotCategoryTabs"
                :key="tab.value"
                type="button"
                role="tab"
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

        <div v-if="loading || hotLoading" class="hot-board-grid" aria-hidden="true">
          <div class="skeleton-block skeleton-hot-lead"></div>
          <div class="hot-sub-grid">
            <div v-for="n in 6" :key="n" class="skeleton-block skeleton-hot-item"></div>
          </div>
        </div>

        <p v-else-if="hotFailed" class="empty-text">
          热门设备加载失败
          <button type="button" @click="selectHotCategory(activeHotCategory)">重新加载</button>
        </p>
        <div v-else-if="hotLeadEntry" class="hot-board-grid">
          <!-- 左侧焦点主推卡 -->
          <article class="hot-lead-card">
            <div class="hot-lead-head">
              <span class="rank-pill">NO.{{ padTwo(hotLeadEntry.rank) }}</span>
              <span class="hot-lead-cat">{{ CATEGORY_MAP[hotLeadEntry.device.category] || '热门设备' }}</span>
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
                    :class="{ active: isInCompare(hotLeadEntry.device.id) }"
                    :aria-pressed="isInCompare(hotLeadEntry.device.id)"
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

          <!-- 右侧 2x3 精密排行卡片矩阵 -->
          <ol v-if="hotRestEntries.length" class="hot-sub-grid">
            <li v-for="entry in hotRestEntries" :key="entry.device.id" class="hot-sub-card">
              <span class="sub-rank-num" aria-hidden="true">{{ padTwo(entry.rank) }}</span>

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
                    :class="{ active: isInCompare(entry.device.id) }"
                    :aria-pressed="isInCompare(entry.device.id)"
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
      </section>

      <!-- 区域 4：同品类旗舰快比（纯前端自动配对，直达 /compare） -->
      <div data-lab-reveal>
        <QuickCompareStrip :devices="comparePool" :loading="loading" />
      </div>

      <!-- 区域 5：最新机型（保留全页唯一的横向设备轨道，彻底消除双轨疲劳） -->
      <div class="latest-rail-wrap" data-lab-reveal>
        <ContentRail
          title="最新机型"
          heading-id="home-latest"
          more-to="/devices"
          more-label="查看全部"
          aria-label="最新机型横向列表"
        >
          <div v-if="loading" class="rail-list device-rail" aria-hidden="true">
            <div v-for="n in 5" :key="n" class="skeleton-block skeleton-device"></div>
          </div>
          <ul v-else-if="latestDevices.length" class="rail-list device-rail">
            <DeviceCard v-for="device in latestDevices" :key="device.id" :device="device" />
          </ul>
          <p v-else class="empty-text">暂无设备数据</p>
        </ContentRail>
      </div>

      <!-- 区域 6：品牌矩阵（双排边缘渐隐慢速标尺墙，悬停或聚焦即停，减弱动效自动回退静轨） -->
      <section class="home-section brand-wall-section" aria-labelledby="home-brands" data-lab-reveal>
        <div class="section-header">
          <div class="section-heading-group">
            <span class="section-index" aria-hidden="true">05</span>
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

        <div v-if="loading" class="brand-fallback-grid" aria-hidden="true">
          <div v-for="n in 8" :key="n" class="skeleton-block skeleton-brand"></div>
        </div>

        <div
          v-else-if="useBrandMarquee"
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

      <!-- 区域 7：精选评测（1 主推 + 2 侧栏不对称杂志网格，适配 160x212 竖版白底实拍图不裁切） -->
      <section
        v-if="loading || featuredArticles.length"
        class="home-section editorial-section"
        aria-labelledby="home-articles"
        data-lab-reveal
      >
        <div class="section-header">
          <div class="section-heading-group">
            <span class="section-index" aria-hidden="true">06</span>
            <h2 id="home-articles">精选评测</h2>
          </div>
          <router-link to="/articles">查看全部</router-link>
        </div>

        <div v-if="loading" class="editorial-grid" aria-hidden="true">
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
              <span class="cover-issue-tag">专题 01</span>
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
            <li v-for="(article, idx) in sideArticles" :key="article.id">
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
                    <span class="article-seq">{{ padTwo(idx + 2) }}</span>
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
</template>

<style scoped>
/* 首页专属：工业精密实验室风双主题 Token（冷灰纸底 / 石墨碳黑 + 精密实验室钴蓝） */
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
  --text-primary: #1d6f96;
  --text-secondary: #2f83a8;
  --text-muted: #5b96b2;
  --color-primary: #1d4ed8;
  --color-primary-hover: #1e40af;
  --color-primary-soft: #eff4ff;
  --color-primary-ink: #1d6f96;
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
  --text-primary: #b9e6ff;
  --text-secondary: #8ed0f0;
  --text-muted: #65a8cb;
  --color-primary: #3b82f6;
  --color-primary-hover: #60a5fa;
  --color-primary-soft: rgba(59, 130, 246, 0.14);
  --color-primary-ink: #7dd3fc;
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

/* =========================================================
   区域 1：首屏旗舰舞台（MotionSites 工艺 + Three.js + GSAP）
   ========================================================= */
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

.hero-seq {
  color: var(--color-primary);
  font-family: var(--font-mono);
  font-weight: 700;
  letter-spacing: 0.08em;
  font-variant-numeric: tabular-nums;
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

/* 遵循项目规范：中文主标题不使用负 letter-spacing */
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

.billboard-price {
  color: var(--color-primary-ink);
  font-family: var(--font-mono);
  font-size: clamp(1.25rem, 1rem + 0.6vw, 1.55rem);
  font-weight: 700;
  letter-spacing: -0.02em;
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

.dock-tab-index {
  color: var(--text-muted);
  font-family: var(--font-mono);
  font-size: 0.7rem;
  font-weight: 700;
  letter-spacing: 0.08em;
}

.dock-tab[aria-current="true"] .dock-tab-index {
  color: var(--color-selection);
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
  inline-size: 0;
  block-size: 100%;
  background: var(--color-selection);
  animation: hero-dock-fill 6s linear forwards;
}

.dock-progress.paused {
  animation-play-state: paused;
}

@keyframes hero-dock-fill {
  from {
    inline-size: 0;
  }

  to {
    inline-size: 100%;
  }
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

/* =========================================================
   公共货架标题标尺与容器节奏
   ========================================================= */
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

.section-index {
  color: var(--color-primary);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 700;
  letter-spacing: 0.08em;
  font-variant-numeric: tabular-nums;
}

.section-stat-chip {
  color: var(--text-muted);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

/* =========================================================
   区域 2：紧凑品类标尺条
   ========================================================= */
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

/* =========================================================
   区域 3：热门榜单重构（品类 Tab + 非对称焦点网格）
   ========================================================= */
.hot-board-header {
  flex-wrap: wrap;
  align-items: center;
}

.hot-header-right {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem 1rem;
}

.hot-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 0.35rem;
}

.hot-tab {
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
  color: var(--color-primary);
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
  letter-spacing: -0.03em;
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

/* =========================================================
   区域 5：最新机型（保留唯一横向设备轨道）
   ========================================================= */
.latest-rail-wrap :deep(.rail-section) {
  margin-block-end: 3rem;
}

.latest-rail-wrap :deep(#home-latest) {
  display: inline-flex;
  align-items: baseline;
  gap: 0.625rem;
}

.latest-rail-wrap :deep(#home-latest)::before {
  content: "04";
  color: var(--color-primary);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 700;
  letter-spacing: 0.08em;
  font-variant-numeric: tabular-nums;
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

/* =========================================================
   区域 6：品牌矩阵（双排慢速边缘渐隐标尺墙）
   ========================================================= */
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

/* =========================================================
   区域 7：精选评测（1 主推 + 2 副栏不对称编辑网格）
   ========================================================= */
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

.cover-issue-tag {
  position: absolute;
  inset-block-start: 0.85rem;
  inset-inline-start: 0.85rem;
  padding: 0.2rem 0.55rem;
  border: 1px solid color-mix(in srgb, #0f1115 16%, transparent);
  border-radius: var(--radius-sm);
  background: rgb(255 255 255 / 86%);
  color: #1d6f96;
  font-family: var(--font-mono);
  font-size: 0.72rem;
  font-weight: 700;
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

.editorial-side-card {
  display: grid;
  grid-template-columns: 8.5rem minmax(0, 1fr);
  block-size: 100%;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  overflow: hidden;
  transition:
    border-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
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

.article-seq {
  color: var(--text-muted);
  font-weight: 700;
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
    border-color: var(--color-primary);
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
    color: var(--color-primary);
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
    border-color: var(--color-primary);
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
    border-color: var(--color-primary);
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
