<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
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
import { addToCompare, isInCompare, removeFromCompare } from '../../utils/compare.js'
import {
  ARTICLE_CATEGORY_MAP,
  CATEGORY_LIST,
  formatDateShort,
  formatPrice,
  normalizeAssetUrl
} from '../../utils/format.js'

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

const stats = ref([])
const brandTree = ref([])
const hotDevices = ref([])
const latestDevices = ref([])
const featuredArticles = ref([])
const loading = ref(true)
const heroIndex = ref(0)
const heroStatus = ref('')
const heroImageFailed = ref(new Set())
const failedLogos = ref(new Set())
const failedCovers = ref(new Set())
const isHovered = ref(false)
const isFocused = ref(false)
const isDocHidden = ref(typeof document !== 'undefined' && document.visibilityState === 'hidden')
const reducedMotion = ref(false)
const userPaused = ref(false)
const cycleKey = ref(0)

const reducedMotionQuery = window.matchMedia('(prefers-reduced-motion: reduce)')
let heroTimer = null
let slideStartedAt = 0
let remainingMs = HERO_INTERVAL_MS

const orderedStats = computed(() => CATEGORY_LIST.map((item) => {
  const hit = stats.value.find((stat) => stat.category === item.value)
  return { ...item, count: hit?.count }
}))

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

const logoBrands = computed(() => {
  const list = []
  collectLogos(brandTree.value, list)
  return list
})

function categoryIcon(value) {
  return CATEGORY_ICON_MAP[value] || Box
}

function collectLogos(nodes, list) {
  for (const node of nodes || []) {
    if (node.logo) list.push(node)
    if (node.children?.length) collectLogos(node.children, list)
  }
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
  if (!heroSlides.value.length) return
  const next = (index + heroSlides.value.length) % heroSlides.value.length
  heroIndex.value = next
  if (announce) {
    const item = heroSlides.value[next]
    heroStatus.value = `第 ${next + 1} 项，共 ${heroSlides.value.length} 项：${item.name}`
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

function toggleHeroCompare() {
  if (!activeHero.value) return
  if (heroInCompare.value) removeFromCompare(activeHero.value.id)
  else addToCompare(activeHero.value)
}

function onHeroImageError(id) {
  const next = new Set(heroImageFailed.value)
  next.add(id)
  heroImageFailed.value = next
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

onMounted(async () => {
  reducedMotion.value = reducedMotionQuery.matches
  reducedMotionQuery.addEventListener('change', onReducedMotionChange)
  document.addEventListener('visibilitychange', onVisibilityChange)
  const [statsResult, brandsResult, hotResult, latestResult, articlesResult] = await Promise.allSettled([
    getCategoryStats(),
    getBrandTree(),
    getHotDevices({ limit: 8 }),
    pageDevices({ pageNum: 1, pageSize: 16, orderBy: 'released', isAsc: false }),
    pageArticles({ pageNum: 1, pageSize: 3 })
  ])
  if (statsResult.status === 'fulfilled') stats.value = statsResult.value || []
  if (brandsResult.status === 'fulfilled') brandTree.value = brandsResult.value || []
  if (hotResult.status === 'fulfilled') hotDevices.value = hotResult.value || []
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
})

onBeforeUnmount(() => {
  clearHeroTimer()
  reducedMotionQuery.removeEventListener('change', onReducedMotionChange)
  document.removeEventListener('visibilitychange', onVisibilityChange)
})
</script>

<template>
  <div class="home-page">
    <section
      class="billboard"
      aria-roledescription="carousel"
      aria-label="主推旗舰机型"
      @mouseenter="isHovered = true"
      @mouseleave="isHovered = false"
      @focusin="onBillboardFocusIn"
      @focusout="onBillboardFocusOut"
    >
      <div class="billboard-backdrop" aria-hidden="true"></div>
      <div class="billboard-inner">
        <div v-if="loading" class="billboard-skeleton" aria-hidden="true"></div>
        <template v-else-if="activeHero">
          <div class="billboard-copy">
            <h1>{{ activeHero.name }}</h1>
            <p class="billboard-meta">
              <span>{{ activeHero.brand }}</span>
              <span v-if="activeHero.released">{{ activeHero.released }}</span>
              <strong class="billboard-price">{{ heroPriceText }}</strong>
            </p>
            <p v-if="activeHero.summary" class="billboard-summary">{{ activeHero.summary }}</p>
            <div class="billboard-actions">
              <router-link :to="heroDetailPath" class="primary-action hero-cta">查看详情</router-link>
              <button
                type="button"
                class="secondary-action hero-secondary"
                :aria-pressed="heroInCompare"
                @click="toggleHeroCompare"
              >{{ heroInCompare ? '移出对比' : '加入对比' }}</button>
            </div>
            <div v-if="heroSlides.length > 1" class="billboard-nav">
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
              <nav class="billboard-markers" aria-label="切换主推机型">
                <button
                  v-for="(slide, index) in heroSlides"
                  :key="slide.id"
                  type="button"
                  class="hero-marker"
                  :aria-label="`切换到第 ${index + 1} 台：${slide.name}`"
                  :aria-current="index === heroIndex ? 'true' : undefined"
                  @click="selectHero(index)"
                >
                  <span class="marker-bar" aria-hidden="true">
                    <span
                      v-if="index === heroIndex && heroSlides.length > 1 && !reducedMotion"
                      :key="`${heroIndex}-${cycleKey}`"
                      class="marker-progress"
                      :class="{ paused: autoPaused }"
                    ></span>
                  </span>
                </button>
              </nav>
            </div>
            <p class="visually-hidden" role="status" aria-live="polite">{{ heroStatus }}</p>
          </div>
          <router-link
            class="billboard-stage"
            :to="heroDetailPath"
            tabindex="-1"
            aria-hidden="true"
          >
            <img
              v-if="heroImageUrl && !heroImageFailed.has(activeHero.id)"
              :key="activeHero.id"
              class="product-stage-img"
              :src="heroImageUrl"
              :alt="activeHero.name"
              @error="onHeroImageError(activeHero.id)"
            >
          </router-link>
        </template>
        <div v-else class="billboard-copy">
          <h1>数码硬件图鉴</h1>
          <p class="billboard-summary">检索全品类数码硬件规格参数，支持多级品牌谱系筛选与同品类横向对比。</p>
          <div class="billboard-actions">
            <router-link to="/devices" class="primary-action hero-cta">浏览全部机型</router-link>
          </div>
        </div>
      </div>
    </section>

    <div class="page-container home-shelves">
      <section class="home-section" aria-labelledby="home-categories">
        <div class="section-header">
          <h2 id="home-categories">按品类探索</h2>
          <router-link to="/devices">浏览全部</router-link>
        </div>
        <div v-if="loading" class="category-grid" aria-hidden="true">
          <div v-for="n in 7" :key="n" class="skeleton-block skeleton-category"></div>
        </div>
        <ul v-else class="category-grid">
          <li v-for="item in orderedStats" :key="item.value">
            <router-link class="category-card" :to="`/category/${item.value}`">
              <el-icon class="category-icon" aria-hidden="true">
                <component :is="categoryIcon(item.value)" />
              </el-icon>
              <span class="category-label">{{ item.label }}</span>
              <span class="category-count">{{ item.count == null ? '暂无' : `${item.count} 款` }}</span>
            </router-link>
          </li>
        </ul>
      </section>

      <ContentRail
        title="热门榜单"
        heading-id="home-hot"
        more-to="/devices"
        more-label="全部机型"
        aria-label="热门榜单横向列表"
      >
        <div v-if="loading" class="rail-list device-rail" aria-hidden="true">
          <div v-for="n in 5" :key="n" class="skeleton-block skeleton-device"></div>
        </div>
        <ol v-else-if="hotDevices.length" class="rail-list ranked-rail">
          <DeviceCard
            v-for="(device, index) in hotDevices"
            :key="device.id"
            :device="device"
            :rank="index + 1"
          />
        </ol>
        <p v-else class="empty-text">暂无热门设备</p>
      </ContentRail>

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

      <ContentRail
        title="品牌矩阵"
        heading-id="home-brands"
        more-to="/devices"
        more-label="全部品牌"
        aria-label="品牌矩阵横向列表"
      >
        <div v-if="loading" class="rail-list brand-rail" aria-hidden="true">
          <div v-for="n in 8" :key="n" class="skeleton-block skeleton-brand"></div>
        </div>
        <ul v-else-if="logoBrands.length" class="rail-list brand-rail">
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
      </ContentRail>

      <section v-if="loading || featuredArticles.length" class="home-section" aria-labelledby="home-articles">
        <div class="section-header">
          <h2 id="home-articles">精选评测</h2>
          <router-link to="/articles">查看全部</router-link>
        </div>
        <div v-if="loading" class="article-grid" aria-hidden="true">
          <div v-for="n in 3" :key="n" class="skeleton-block skeleton-article"></div>
        </div>
        <ul v-else class="article-grid">
          <li v-for="article in featuredArticles" :key="article.id">
            <article class="article-card">
              <router-link
                v-if="article.coverImage && !failedCovers.has(article.id)"
                class="article-cover"
                :to="`/article/${article.id}`"
                tabindex="-1"
                aria-hidden="true"
              >
                <img
                  class="product-stage-img"
                  :src="normalizeAssetUrl(article.coverImage)"
                  :alt="article.title"
                  loading="lazy"
                  @error="onCoverError(article.id)"
                >
              </router-link>
              <div class="article-body">
                <h3 class="article-title">
                  <router-link :to="`/article/${article.id}`">{{ article.title }}</router-link>
                </h3>
                <p class="article-meta">
                  <span class="article-category">{{ ARTICLE_CATEGORY_MAP[article.category] || article.category }}</span>
                  <span v-if="article.createdAt">{{ formatDateShort(article.createdAt) }}</span>
                  <span v-if="article.viewCount != null">阅读 {{ article.viewCount }}</span>
                </p>
                <p v-if="article.summary" class="article-summary">{{ article.summary }}</p>
              </div>
            </article>
          </li>
        </ul>
      </section>
    </div>
  </div>
</template>

<style scoped>
.billboard {
  position: relative;
  margin-block-start: calc(-1 * var(--header-height));
  padding-block: calc(var(--header-height) + 2.25rem) 2.75rem;
  min-block-size: clamp(23rem, 54dvh, 33rem);
  display: grid;
  align-items: center;
  overflow: clip;
  background: var(--bg-surface);
}

.billboard-backdrop {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(
      ellipse 64% 85% at 76% 42%,
      color-mix(in srgb, var(--color-primary) 20%, transparent),
      transparent 68%
    ),
    linear-gradient(
      to top,
      var(--bg-page) 0%,
      color-mix(in srgb, var(--bg-page) 35%, transparent) 24%,
      transparent 55%
    );
  pointer-events: none;
}

.billboard-inner {
  position: relative;
  z-index: 1;
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(0, 0.95fr);
  align-items: center;
  gap: 2rem 3rem;
  width: min(100%, var(--container-max));
  margin-inline: auto;
  padding-inline: 1.75rem;
}

.billboard-copy {
  display: grid;
  gap: 1rem;
  align-content: center;
  min-inline-size: 0;
}

.billboard-copy h1 {
  font-size: clamp(2rem, 1.5rem + 2.6vw, 3.5rem);
  font-weight: 800;
  line-height: 1.12;
  overflow-wrap: break-word;
}

.billboard-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 0.375rem 1rem;
  color: var(--text-secondary);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.billboard-price {
  color: var(--color-primary-ink);
  font-size: var(--text-base);
  font-weight: 700;
}

.billboard-summary {
  max-inline-size: 46ch;
  color: var(--text-secondary);
  font-size: var(--text-base);
  line-height: 1.6;
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  text-wrap: pretty;
}

.billboard-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem;
  margin-block-start: 0.25rem;
}

.hero-cta {
  display: inline-flex;
  align-items: center;
  min-block-size: 2.75rem;
  padding-inline: 1.5rem;
  text-decoration: none;
}

.hero-secondary {
  min-block-size: 2.75rem;
  padding-inline: 1.25rem;
  background: color-mix(in srgb, var(--bg-surface) 72%, transparent);
}

.billboard-nav {
  display: flex;
  align-items: center;
  gap: 1rem;
  margin-block-start: 0.5rem;
}

.billboard-arrows {
  display: flex;
  gap: 0.375rem;
}

.hero-arrow {
  display: inline-grid;
  place-items: center;
  inline-size: 2rem;
  block-size: 2rem;
  padding: 0;
  border: 1px solid var(--border-color);
  border-radius: 50%;
  background: color-mix(in srgb, var(--bg-surface) 80%, transparent);
  color: var(--text-primary);
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.hero-arrow:focus-visible,
.hero-marker:focus-visible,
.category-card:focus-visible {
  outline: 2px solid var(--color-primary);
  outline-offset: 2px;
}

.hero-arrow:active {
  transform: scale(0.95);
}

.billboard-markers {
  display: flex;
  align-items: center;
  gap: 0.25rem;
}

.hero-marker {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-inline-size: 1.5rem;
  min-block-size: 1.5rem;
  padding: 0.5rem 0.25rem;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  cursor: pointer;
}

.marker-bar {
  position: relative;
  display: block;
  inline-size: 0.75rem;
  block-size: 0.25rem;
  border-radius: 2px;
  background: var(--border-color);
  overflow: hidden;
  transition: inline-size var(--dur-fast) var(--ease-out), background-color var(--dur-fast) ease;
}

.hero-marker[aria-current="true"] .marker-bar {
  inline-size: 2rem;
  background: color-mix(in srgb, var(--color-primary) 28%, var(--border-color));
}

.marker-progress {
  display: block;
  inline-size: 0;
  block-size: 100%;
  border-radius: 2px;
  background: var(--color-primary);
  animation: hero-marker-fill 6s linear forwards;
}

.marker-progress.paused {
  animation-play-state: paused;
}

@keyframes hero-marker-fill {
  from {
    inline-size: 0;
  }

  to {
    inline-size: 100%;
  }
}

.billboard-stage {
  position: relative;
  display: block;
  inline-size: 100%;
  max-inline-size: 27rem;
  justify-self: end;
  aspect-ratio: 4 / 3;
  border-radius: var(--radius-lg);
  background: color-mix(in srgb, var(--bg-image-stage) 86%, transparent);
  border: 1px solid var(--border-subtle);
  box-shadow: var(--shadow-md);
  overflow: clip;
  transition: transform var(--dur-fast) var(--ease-out), border-color var(--dur-fast) ease;
}

.billboard-stage img {
  position: absolute;
  inset: 1rem;
  inline-size: calc(100% - 2rem);
  block-size: calc(100% - 2rem);
  border-radius: var(--radius-sm);
  object-fit: contain;
}

.billboard-skeleton {
  grid-column: 1 / -1;
  min-block-size: 18rem;
  border-radius: var(--radius-lg);
  background: var(--bg-surface-muted);
}

.home-shelves {
  padding-block-start: 1.75rem;
}

.home-section {
  margin-block-end: 2.5rem;
}

.category-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 9rem), 1fr));
  gap: 0.75rem;
  list-style: none;
}

.category-grid li {
  display: grid;
  min-inline-size: 0;
}

.category-card {
  position: relative;
  display: grid;
  gap: 0.25rem;
  min-inline-size: 0;
  padding: 0.875rem 1rem;
  border: 1px solid var(--border-subtle);
  border-inline-start: 3px solid transparent;
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  text-decoration: none;
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.category-card:active {
  transform: scale(0.97);
}

.category-icon {
  margin-block-end: 0.25rem;
  color: var(--text-secondary);
  font-size: 1.75rem;
  transition: color var(--dur-fast) ease;
}

.category-label {
  font-size: var(--text-base);
  font-weight: 700;
  overflow-wrap: break-word;
}

.category-count {
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.rail-list {
  display: flex;
  align-items: stretch;
  gap: 1rem;
  list-style: none;
}

.ranked-rail > * {
  flex: 0 0 clamp(17.5rem, 26vw, 20rem);
  scroll-snap-align: start;
}

.device-rail > * {
  flex: 0 0 clamp(14.5rem, 22vw, 17rem);
  scroll-snap-align: start;
}

.brand-rail > * {
  flex: 0 0 clamp(8.5rem, 13vw, 10.5rem);
  display: grid;
  scroll-snap-align: start;
}

.brand-card {
  display: grid;
  place-items: center;
  aspect-ratio: 5 / 2;
  padding: 0.625rem 0.875rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-logo-stage);
  box-shadow: var(--shadow-sm);
  transition:
    transform var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) ease;
}

.brand-card:active {
  transform: scale(0.97);
}

.brand-card img {
  inline-size: auto;
  block-size: auto;
  max-inline-size: 76%;
  max-block-size: 2.125rem;
  object-fit: contain;
}

.brand-text {
  color: #141414;
  font-size: var(--text-sm);
  font-weight: 700;
  overflow-wrap: break-word;
  text-align: center;
}

.article-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 18rem), 1fr));
  gap: 1rem;
  list-style: none;
}

.article-grid li {
  min-inline-size: 0;
}

.article-card {
  display: grid;
  block-size: 100%;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  box-shadow: var(--shadow-sm);
  overflow: clip;
  transition:
    transform var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
}

.article-cover {
  position: relative;
  display: block;
  aspect-ratio: 16 / 10;
  background: var(--bg-image-stage);
  overflow: clip;
}

.article-cover img {
  position: absolute;
  inset: 0.75rem;
  inline-size: calc(100% - 1.5rem);
  block-size: calc(100% - 1.5rem);
  border-radius: var(--radius-sm);
  object-fit: contain;
}

.article-body {
  display: grid;
  gap: 0.5rem;
  align-content: start;
  padding: 1rem;
}

.article-title {
  min-inline-size: 0;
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
  overflow-wrap: break-word;
  transition: color var(--dur-fast) ease;
}

.article-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 0.75rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.article-category {
  color: var(--color-primary-ink);
  font-weight: 700;
}

.article-summary {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  color: var(--text-secondary);
  font-size: var(--text-sm);
  overflow-wrap: break-word;
}

.skeleton-block {
  border-radius: var(--radius-md);
  background: var(--bg-surface-muted);
}

.skeleton-category,
.skeleton-brand {
  aspect-ratio: 5 / 2;
}

.skeleton-device {
  aspect-ratio: 3 / 4;
}

.skeleton-article {
  aspect-ratio: 4 / 3;
}

.empty-text {
  color: var(--text-muted);
  font-size: var(--text-sm);
}

@media (hover: hover) and (pointer: fine) {
  .hero-arrow:hover {
    border-color: var(--color-primary);
    background: var(--color-primary);
    color: var(--color-on-primary);
  }

  .billboard-stage:hover {
    transform: translateY(-3px);
    border-color: var(--border-color);
  }

  .category-card:hover {
    border-inline-start-color: var(--color-primary);
    background: var(--bg-surface-muted);
  }

  .category-card:hover .category-icon {
    color: var(--color-primary);
  }

  .brand-card:hover {
    transform: translateY(-3px);
    border-color: var(--color-primary);
  }

  .article-card:hover {
    transform: translateY(-4px);
    border-color: var(--border-color);
    box-shadow: var(--shadow-md);
  }

  .article-title a:hover {
    color: var(--color-primary-ink);
  }
}

@media (max-width: 56rem) {
  .billboard {
    min-block-size: auto;
    padding-block: calc(var(--header-height) + 1.5rem) 2rem;
  }

  .billboard-inner {
    grid-template-columns: minmax(0, 1fr);
    gap: 1.5rem;
    padding-inline: 1rem;
  }

  .billboard-stage {
    order: -1;
    max-inline-size: none;
    justify-self: stretch;
  }
}

@media (prefers-reduced-motion: reduce) {
  .hero-marker[aria-current="true"] .marker-bar {
    background: var(--color-primary);
  }

  .marker-progress {
    display: none;
    animation: none;
  }

  .hero-arrow,
  .marker-bar,
  .billboard-stage,
  .category-card,
  .brand-card,
  .article-card {
    transition-property: opacity;
  }

  .hero-arrow:active,
  .billboard-stage:hover,
  .category-card:active,
  .brand-card:hover,
  .brand-card:active,
  .article-card:hover {
    transform: none;
  }
}
</style>
