<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Grid, List } from '@element-plus/icons-vue'
import gsap from 'gsap'
import { Flip } from 'gsap/Flip'
import { pageDevices } from '../../api/device.js'
import { getBrandTree } from '../../api/brand.js'
import DeviceCard from '../../components/device/DeviceCard.vue'
import BrandFilterPanel from '../../components/device/BrandFilterPanel.vue'
import { CATEGORY_LIST, CATEGORY_MAP } from '../../utils/format.js'
import { theme } from '../../utils/theme.js'

gsap.registerPlugin(Flip)

const VIEW_MODE_KEY = 'deviceListView'
const PRICE_PRESETS = [
  { label: '2000 以下', min: '', max: '2000' },
  { label: '2000–4000', min: '2000', max: '4000' },
  { label: '4000–6000', min: '4000', max: '6000' },
  { label: '6000 以上', min: '6000', max: '' }
]
const YEARS = Array.from({ length: 7 }, (_, index) => String(2020 + index))
const ORDER_OPTIONS = [
  { value: 'released', label: '发布日期' },
  { value: 'priceValue', label: '价格' },
  { value: 'id', label: '收录顺序' }
]
const PAGE_SIZES = [20, 40, 60]

const route = useRoute()
const router = useRouter()

const filters = reactive({
  category: '',
  keyword: '',
  brand: '',
  includeSubBrands: true,
  yearFrom: '',
  yearTo: '',
  minPrice: '',
  maxPrice: '',
  orderBy: 'released',
  isAsc: false,
  page: 1,
  pageSize: 20
})

const minPriceDraft = ref('')
const maxPriceDraft = ref('')
const brandTree = ref([])
const brandFailed = ref(false)
let brandRequest = 0

const activeChips = computed(() => {
  const chips = []
  if (filters.keyword) {
    chips.push({
      key: 'keyword',
      label: `关键词：${filters.keyword}`,
      clear: () => navigate({ keyword: '' })
    })
  }
  if (filters.brand) {
    chips.push({
      key: 'brand',
      label: filters.includeSubBrands ? `品牌：${filters.brand}` : `品牌：${filters.brand}（不含子品牌）`,
      clear: () => navigate({ brand: '', includeSubBrands: true })
    })
  }
  if (filters.yearFrom || filters.yearTo) {
    const label = filters.yearFrom && filters.yearTo
      ? `年份：${filters.yearFrom} 至 ${filters.yearTo}`
      : filters.yearFrom
        ? `年份：${filters.yearFrom} 起`
        : `年份：截至 ${filters.yearTo}`
    chips.push({
      key: 'year',
      label,
      clear: () => navigate({ yearFrom: '', yearTo: '' })
    })
  }
  if (filters.minPrice !== '' || filters.maxPrice !== '') {
    const label = filters.minPrice !== '' && filters.maxPrice !== ''
      ? `价格：¥${filters.minPrice} 至 ¥${filters.maxPrice}`
      : filters.minPrice !== ''
        ? `价格：¥${filters.minPrice} 起`
        : `价格：¥${filters.maxPrice} 以内`
    chips.push({
      key: 'price',
      label,
      clear: () => navigate({ minPrice: '', maxPrice: '' })
    })
  }
  return chips
})
const devices = ref([])
const total = ref(0)
const displayTotal = ref(0)
const loading = ref(true)
const loadFailed = ref(false)
const drawerOpen = ref(false)
const narrow = ref(false)
const compact = ref(false)
const viewMode = ref(readViewMode())
const themeSwitching = ref(false)
const closeButton = ref(null)
const filterButton = ref(null)
const filterPanel = ref(null)
const categoryRailRef = ref(null)
const gridRef = ref(null)

const categoryIndicator = reactive({
  x: 0,
  y: 0,
  width: 0,
  height: 0,
  ready: false,
  animated: false
})

let requestSeq = 0
let brandTreeCategory = null
let totalInitialized = false
let flipTween = null
let countTween = null
let railResizeObserver = null
let themeRaf1 = 0
let themeRaf2 = 0
const countProxy = { value: 0 }
const narrowQuery = window.matchMedia('(max-width: 60rem)')
const compactQuery = window.matchMedia('(max-width: 40rem)')
const reducedMotionQuery = window.matchMedia('(prefers-reduced-motion: reduce)')

const effectiveViewMode = computed(() => (compact.value ? 'grid' : viewMode.value))
const categoryIndicatorStyle = computed(() => ({
  transform: `translate3d(${categoryIndicator.x}px, ${categoryIndicator.y}px, 0)`,
  inlineSize: `${categoryIndicator.width}px`,
  blockSize: `${categoryIndicator.height}px`
}))
const currentTitle = computed(() => (
  filters.category ? CATEGORY_MAP[filters.category] || '设备列表' : '全部机型'
))
const hasActiveFilters = computed(() => (
  activeChips.value.length > 0 || filters.orderBy !== 'released' || filters.isAsc
))
const orderLabel = computed(() => (
  ORDER_OPTIONS.find((item) => item.value === filters.orderBy)?.label || '发布日期'
))

function readViewMode() {
  try {
    const saved = localStorage.getItem(VIEW_MODE_KEY)
    return saved === 'list' ? 'list' : 'grid'
  } catch {
    return 'grid'
  }
}

// 切换网格/列表视图时借助 GSAP Flip 平滑重排卡片位置，连续点击可随时打断并从当前位置反向衔接
async function setViewMode(mode) {
  const nextMode = mode === 'list' ? 'list' : 'grid'
  if (nextMode === viewMode.value) return
  try {
    localStorage.setItem(VIEW_MODE_KEY, nextMode)
  } catch {
  }
  const gridEl = gridRef.value
  const shouldFlip = Boolean(gridEl && !loading.value && !compact.value && !reducedMotionQuery.matches)
  if (!shouldFlip) {
    viewMode.value = nextMode
    return
  }
  const cards = Array.from(gridEl.querySelectorAll('.device-card'))
  if (!cards.length) {
    viewMode.value = nextMode
    return
  }
  if (flipTween) {
    flipTween.kill()
    flipTween = null
    gsap.set(cards, { clearProps: 'transform' })
  }
  const state = Flip.getState(cards, { simple: true })
  viewMode.value = nextMode
  await nextTick()
  flipTween = Flip.from(state, {
    duration: 0.32,
    ease: 'power3.out',
    simple: true,
    prune: true,
    clearProps: 'transform',
    onComplete: () => {
      flipTween = null
    }
  })
}

// 测量当前激活品类胶囊并更新滑动底块位置，首屏不触发滑入动画，切换时仅移动 GPU transform 与宽度
function syncCategoryIndicator(animate = false) {
  const rail = categoryRailRef.value
  if (!rail) return
  const active = rail.querySelector('.category-pill.selected')
  if (!active) return
  categoryIndicator.animated = animate && categoryIndicator.ready && !reducedMotionQuery.matches
  categoryIndicator.x = active.offsetLeft
  categoryIndicator.y = active.offsetTop
  categoryIndicator.width = active.offsetWidth
  categoryIndicator.height = active.offsetHeight
  categoryIndicator.ready = true
  if (animate) {
    active.scrollIntoView({
      behavior: reducedMotionQuery.matches ? 'auto' : 'smooth',
      block: 'nearest',
      inline: 'nearest'
    })
  }
}

// 筛选导致设备总数变化时平滑滚动数字读数；首次首屏落定与减少动效模式下直接显示终值
watch(total, (next) => {
  const target = Number.isFinite(Number(next)) ? Number(next) : 0
  if (countTween) {
    countTween.kill()
    countTween = null
  }
  if (!totalInitialized || reducedMotionQuery.matches) {
    countProxy.value = target
    displayTotal.value = target
    if (!loading.value || target > 0) totalInitialized = true
    return
  }
  countTween = gsap.to(countProxy, {
    value: target,
    duration: 0.3,
    ease: 'power2.out',
    onUpdate: () => {
      displayTotal.value = Math.round(countProxy.value)
    },
    onComplete: () => {
      displayTotal.value = target
      countTween = null
    }
  })
})

watch(() => filters.category, () => {
  nextTick(() => syncCategoryIndicator(true))
})

// 主题切换瞬间抑制表面过渡 1 帧，消除卡片与胶囊因各元素时长不同产生的中间灰滞感
watch(theme, () => {
  themeSwitching.value = true
  if (themeRaf1) window.cancelAnimationFrame(themeRaf1)
  if (themeRaf2) window.cancelAnimationFrame(themeRaf2)
  themeRaf1 = window.requestAnimationFrame(() => {
    themeRaf2 = window.requestAnimationFrame(() => {
      themeSwitching.value = false
      themeRaf1 = 0
      themeRaf2 = 0
    })
  })
}, { flush: 'sync' })

function isPricePresetActive(preset) {
  return filters.minPrice === preset.min && filters.maxPrice === preset.max
}

function selectPricePreset(preset) {
  minPriceDraft.value = preset.min
  maxPriceDraft.value = preset.max
  onPriceChange()
}

function validYear(value) {
  const text = typeof value === 'string' ? value : ''
  return YEARS.includes(text) ? text : ''
}

function normalizePrice(value) {
  if (typeof value !== 'string' && typeof value !== 'number') return ''
  if (value === '') return ''
  const number = Number(value)
  if (!Number.isFinite(number) || number < 0) return ''
  return String(number)
}

function applyRoute() {
  const query = route.query
  const page = Number.parseInt(query.page, 10)
  const size = Number(query.size)
  filters.category = typeof route.params.category === 'string' ? route.params.category : ''
  filters.keyword = typeof query.keyword === 'string' ? query.keyword.slice(0, 50) : ''
  filters.brand = typeof query.brand === 'string' ? query.brand : ''
  filters.includeSubBrands = query.sub !== '0'
  filters.yearFrom = validYear(query.yearFrom)
  filters.yearTo = validYear(query.yearTo)
  if (filters.yearFrom && filters.yearTo && Number(filters.yearFrom) > Number(filters.yearTo)) {
    const temp = filters.yearFrom
    filters.yearFrom = filters.yearTo
    filters.yearTo = temp
  }
  filters.minPrice = normalizePrice(query.minPrice)
  filters.maxPrice = normalizePrice(query.maxPrice)
  if (filters.minPrice !== '' && filters.maxPrice !== '' && Number(filters.minPrice) > Number(filters.maxPrice)) {
    const temp = filters.minPrice
    filters.minPrice = filters.maxPrice
    filters.maxPrice = temp
  }
  filters.orderBy = ORDER_OPTIONS.some((item) => item.value === query.orderBy) ? query.orderBy : 'released'
  filters.isAsc = query.asc === '1'
  filters.page = Number.isInteger(page) && page > 0 ? page : 1
  filters.pageSize = PAGE_SIZES.includes(size) ? size : 20
  minPriceDraft.value = filters.minPrice
  maxPriceDraft.value = filters.maxPrice
}

function buildQuery(state) {
  const query = {}
  if (state.keyword) query.keyword = state.keyword
  if (state.brand) query.brand = state.brand
  if (!state.includeSubBrands) query.sub = '0'
  if (state.yearFrom) query.yearFrom = state.yearFrom
  if (state.yearTo) query.yearTo = state.yearTo
  if (state.minPrice !== '') query.minPrice = String(state.minPrice)
  if (state.maxPrice !== '') query.maxPrice = String(state.maxPrice)
  if (state.orderBy !== 'released') query.orderBy = state.orderBy
  if (state.isAsc) query.asc = '1'
  if (state.page > 1) query.page = String(state.page)
  if (state.pageSize !== 20) query.size = String(state.pageSize)
  return query
}

function navigate(patch = {}, resetPage = true) {
  const next = { ...filters, ...patch }
  if (resetPage) next.page = 1
  const path = next.category ? `/category/${encodeURIComponent(next.category)}` : '/devices'
  const target = { path, query: buildQuery(next) }
  if (router.resolve(target).fullPath === route.fullPath) {
    applyRoute()
    return
  }
  router.push(target)
}

async function fetchDevices() {
  const seq = ++requestSeq
  loading.value = true
  loadFailed.value = false
  const query = {
    pageNum: filters.page,
    pageSize: filters.pageSize,
    orderBy: filters.orderBy,
    isAsc: filters.isAsc,
    includeSubBrands: filters.includeSubBrands
  }
  if (filters.category) query.category = filters.category
  if (filters.brand) query.brand = filters.brand
  if (filters.keyword) query.keyword = filters.keyword
  if (filters.yearFrom) query.yearFrom = Number(filters.yearFrom)
  if (filters.yearTo) query.yearTo = Number(filters.yearTo)
  if (filters.minPrice !== '') query.minPrice = Number(filters.minPrice)
  if (filters.maxPrice !== '') query.maxPrice = Number(filters.maxPrice)
  try {
    const data = await pageDevices(query)
    if (seq !== requestSeq) return
    // 分页溢出时后端会返回首页，同步地址栏，避免分享或刷新后页码错位。
    const page = Number(data?.pageNum)
    if (page > 0 && page !== filters.page) {
      filters.page = page
      router.replace({ query: { ...route.query, page: page === 1 ? undefined : String(page) } })
    }
    devices.value = data?.records || []
    total.value = data?.total || 0
  } catch {
    if (seq !== requestSeq) return
    devices.value = []
    total.value = 0
    loadFailed.value = true
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

async function syncBrandTree() {
  if (brandTreeCategory === filters.category) return
  const category = filters.category
  const request = ++brandRequest
  brandFailed.value = false
  brandTreeCategory = category
  brandTree.value = []
  try {
    const tree = await getBrandTree(category || undefined)
    if (request === brandRequest) brandTree.value = tree || []
  } catch {
    if (request !== brandRequest) return
    brandTreeCategory = null
    brandFailed.value = true
  }
}

watch(() => route.fullPath, () => {
  const rawCategory = route.params.category
  if (rawCategory != null && !CATEGORY_LIST.some((item) => item.value === rawCategory)) {
    router.replace({ path: '/devices', query: route.query })
    return
  }
  applyRoute()
  document.title = filters.category ? CATEGORY_MAP[filters.category] || '设备列表' : '全部机型'
  fetchDevices()
  syncBrandTree()
}, { immediate: true })

function selectCategory(category) {
  navigate({ category, brand: '' })
}

function onBrandChange(value) {
  navigate({ brand: value })
}

function onSubBrandChange(value) {
  navigate({ includeSubBrands: value })
}

function onYearChange() {
  let { yearFrom, yearTo } = filters
  if (yearFrom && yearTo && Number(yearFrom) > Number(yearTo)) {
    const temp = yearFrom
    yearFrom = yearTo
    yearTo = temp
  }
  navigate({ yearFrom, yearTo })
}

function onPriceChange() {
  let minPrice = normalizePrice(minPriceDraft.value)
  let maxPrice = normalizePrice(maxPriceDraft.value)
  if (minPrice !== '' && maxPrice !== '' && Number(minPrice) > Number(maxPrice)) {
    const temp = minPrice
    minPrice = maxPrice
    maxPrice = temp
  }
  navigate({ minPrice, maxPrice })
}

function onSortChange(value) {
  navigate({ orderBy: value })
}

function toggleDirection() {
  navigate({ isAsc: !filters.isAsc })
}

function onPageChange(page) {
  navigate({ page }, false)
}

function onSizeChange(size) {
  navigate({ pageSize: size, page: 1 }, false)
}

function resetFilters() {
  navigate({
    keyword: '',
    brand: '',
    includeSubBrands: true,
    yearFrom: '',
    yearTo: '',
    minPrice: '',
    maxPrice: '',
    orderBy: 'released',
    isAsc: false,
    page: 1,
    pageSize: 20
  }, false)
}

function openDrawer() {
  drawerOpen.value = true
  nextTick(() => closeButton.value?.focus())
}

function closeDrawer() {
  if (!drawerOpen.value) return
  drawerOpen.value = false
  filterButton.value?.focus()
}

function onKeydown(event) {
  if (!narrow.value || !drawerOpen.value) return
  if (event.key === 'Escape') {
    closeDrawer()
    return
  }
  if (event.key !== 'Tab') return
  const panel = filterPanel.value
  if (!panel) return
  const focusable = panel.querySelectorAll(
    'button:not([disabled]), input:not([disabled]), select:not([disabled]), a[href]'
  )
  if (!focusable.length) {
    event.preventDefault()
    return
  }
  const first = focusable[0]
  const last = focusable[focusable.length - 1]
  const active = document.activeElement
  if (event.shiftKey && (active === first || !panel.contains(active))) {
    event.preventDefault()
    last.focus()
  } else if (!event.shiftKey && (active === last || !panel.contains(active))) {
    event.preventDefault()
    first.focus()
  }
}

function onNarrowChange(event) {
  narrow.value = event.matches
  if (!event.matches) drawerOpen.value = false
}

function onCompactChange(event) {
  compact.value = event.matches
}

onMounted(() => {
  narrow.value = narrowQuery.matches
  compact.value = compactQuery.matches
  narrowQuery.addEventListener('change', onNarrowChange)
  compactQuery.addEventListener('change', onCompactChange)
  document.addEventListener('keydown', onKeydown)
  nextTick(() => syncCategoryIndicator(false))
  document.fonts?.ready?.then(() => syncCategoryIndicator(false))
  if (typeof ResizeObserver !== 'undefined' && categoryRailRef.value) {
    railResizeObserver = new ResizeObserver(() => syncCategoryIndicator(false))
    railResizeObserver.observe(categoryRailRef.value)
  }
})

onBeforeUnmount(() => {
  narrowQuery.removeEventListener('change', onNarrowChange)
  compactQuery.removeEventListener('change', onCompactChange)
  document.removeEventListener('keydown', onKeydown)
  railResizeObserver?.disconnect()
  railResizeObserver = null
  flipTween?.kill()
  flipTween = null
  countTween?.kill()
  countTween = null
  if (themeRaf1) window.cancelAnimationFrame(themeRaf1)
  if (themeRaf2) window.cancelAnimationFrame(themeRaf2)
})
</script>

<template>
  <div class="catalog-shell" :class="{ 'is-dark': theme === 'dark', 'theme-switching': themeSwitching }">
    <!-- 开放式纯白首部色带：独立呈现主标题、总量与横向品类胶囊导航，减轻左侧筛选栏纵向拥挤 -->
    <header class="catalog-hero">
      <div class="catalog-hero-inner">
        <div class="catalog-title-row">
          <h1 class="catalog-heading">{{ currentTitle }}</h1>
          <p class="catalog-count" aria-live="polite" :aria-label="`共 ${total.toLocaleString()} 款设备`">
            <span class="count-num" aria-hidden="true">{{ displayTotal.toLocaleString() }}</span><span aria-hidden="true"> 款设备</span>
          </p>
        </div>
        <nav
          ref="categoryRailRef"
          class="category-rail"
          :class="{ 'has-indicator': categoryIndicator.ready }"
          aria-label="品类筛选"
        >
          <span
            v-show="categoryIndicator.ready"
            class="category-indicator"
            :class="{ animated: categoryIndicator.animated }"
            :style="categoryIndicatorStyle"
            aria-hidden="true"
          ></span>
          <button
            type="button"
            class="category-pill"
            :class="{ selected: !filters.category }"
            :aria-pressed="!filters.category"
            @click="selectCategory('')"
          >全部品类</button>
          <button
            v-for="item in CATEGORY_LIST"
            :key="item.value"
            type="button"
            class="category-pill"
            :class="{ selected: filters.category === item.value }"
            :aria-pressed="filters.category === item.value"
            @click="selectCategory(item.value)"
          >{{ item.label }}</button>
        </nav>
      </div>
    </header>

    <div class="page-container list-page">
      <div class="list-layout">
        <div
          class="filter-mask"
          :class="{ open: narrow && drawerOpen }"
          aria-hidden="true"
          @click="closeDrawer"
        ></div>
        <aside
          id="device-filter-panel"
          ref="filterPanel"
          class="filter-panel"
          :class="{ open: drawerOpen }"
          :inert="narrow && !drawerOpen ? '' : null"
          :role="narrow ? 'dialog' : null"
          :aria-modal="narrow && drawerOpen ? 'true' : null"
          :aria-labelledby="narrow ? 'filter-drawer-title' : null"
          aria-label="设备筛选"
        >
          <div class="filter-drawer-head">
            <h2 id="filter-drawer-title" class="drawer-title">筛选条件</h2>
            <button
              ref="closeButton"
              type="button"
              class="drawer-close"
              aria-label="关闭筛选"
              @click="closeDrawer"
            >×</button>
          </div>
          <section v-if="brandFailed" class="filter-block" role="status">
            <h2 class="filter-title">品牌</h2>
            <p class="filter-error-text">品牌加载失败</p>
            <button type="button" class="catalog-btn" @click="syncBrandTree">重新加载品牌</button>
          </section>
          <BrandFilterPanel
            v-else
            class="filter-block"
            :brands="brandTree"
            :model-value="filters.brand"
            :include-sub-brands="filters.includeSubBrands"
            @update:model-value="onBrandChange"
            @update:include-sub-brands="onSubBrandChange"
          />
          <section class="filter-block filter-block-ruled">
            <h2 class="filter-title">发布年份</h2>
            <div class="range-fields">
              <div class="field-item">
                <label for="year-from">起始年份</label>
                <el-select
                  id="year-from"
                  v-model="filters.yearFrom"
                  :empty-values="[null, undefined]"
                  placeholder="不限"
                  @change="onYearChange"
                >
                  <el-option value="" label="不限" />
                  <el-option v-for="year in YEARS" :key="year" :value="year" :label="year" />
                </el-select>
              </div>
              <div class="field-item">
                <label for="year-to">截止年份</label>
                <el-select
                  id="year-to"
                  v-model="filters.yearTo"
                  :empty-values="[null, undefined]"
                  placeholder="不限"
                  @change="onYearChange"
                >
                  <el-option value="" label="不限" />
                  <el-option v-for="year in YEARS" :key="year" :value="year" :label="year" />
                </el-select>
              </div>
            </div>
          </section>
          <section class="filter-block filter-block-ruled">
            <h2 class="filter-title">价格区间</h2>
            <div class="price-presets" role="group" aria-label="快捷价格区间">
              <button
                v-for="preset in PRICE_PRESETS"
                :key="preset.label"
                type="button"
                class="price-preset-btn"
                :class="{ selected: isPricePresetActive(preset) }"
                :aria-pressed="isPricePresetActive(preset)"
                @click="selectPricePreset(preset)"
              >{{ preset.label }}</button>
            </div>
            <div class="range-fields">
              <div class="field-item">
                <label for="min-price">最低价</label>
                <el-input
                  id="min-price"
                  v-model="minPriceDraft"
                  type="number"
                  min="0"
                  inputmode="decimal"
                  placeholder="0"
                  @change="onPriceChange"
                  @keydown.enter.prevent="onPriceChange"
                />
              </div>
              <div class="field-item">
                <label for="max-price">最高价</label>
                <el-input
                  id="max-price"
                  v-model="maxPriceDraft"
                  type="number"
                  min="0"
                  inputmode="decimal"
                  placeholder="不限"
                  @change="onPriceChange"
                  @keydown.enter.prevent="onPriceChange"
                />
              </div>
            </div>
          </section>
          <div class="filter-actions">
            <button
              type="button"
              class="reset-button"
              :class="{ active: hasActiveFilters }"
              @click="resetFilters"
            >重置全部筛选</button>
          </div>
        </aside>

        <section
          class="result-panel"
          aria-labelledby="result-title"
          :inert="narrow && drawerOpen ? '' : null"
        >
          <h2 id="result-title" class="visually-hidden">设备列表</h2>
          <div class="toolbar">
            <button
              ref="filterButton"
              type="button"
              class="catalog-btn filter-open"
              aria-controls="device-filter-panel"
              :aria-expanded="drawerOpen"
              @click="openDrawer"
            >
              <span>筛选</span>
              <span v-if="activeChips.length" class="filter-badge">{{ activeChips.length }}</span>
            </button>
            <p class="total-text">
              {{ activeChips.length ? `已筛选 ${activeChips.length} 项 · 共 ${total.toLocaleString()} 款` : `按${orderLabel}${filters.isAsc ? '升序' : '降序'}排列` }}
            </p>
            <div class="toolbar-controls">
              <div class="toolbar-field">
                <label class="visually-hidden" for="list-order">排序方式</label>
                <el-select id="list-order" :model-value="filters.orderBy" @change="onSortChange">
                  <el-option
                    v-for="item in ORDER_OPTIONS"
                    :key="item.value"
                    :value="item.value"
                    :label="item.label"
                  />
                </el-select>
              </div>
              <button
                type="button"
                class="catalog-btn direction-button"
                :aria-label="filters.isAsc ? '当前升序，点击切换为降序' : '当前降序，点击切换为升序'"
                @click="toggleDirection"
              >
                <span class="direction-arrow" :class="{ asc: filters.isAsc }" aria-hidden="true">↓</span>
                <span>{{ filters.isAsc ? '升序' : '降序' }}</span>
              </button>
              <div class="view-toggle" role="group" aria-label="显示方式">
                <span class="view-toggle-thumb" :class="{ 'is-list': viewMode === 'list' }" aria-hidden="true"></span>
                <button
                  type="button"
                  class="view-toggle-btn"
                  :class="{ active: viewMode === 'grid' }"
                  aria-label="网格视图"
                  :aria-pressed="viewMode === 'grid'"
                  @click="setViewMode('grid')"
                >
                  <el-icon aria-hidden="true"><Grid /></el-icon>
                </button>
                <button
                  type="button"
                  class="view-toggle-btn"
                  :class="{ active: viewMode === 'list' }"
                  aria-label="列表视图"
                  :aria-pressed="viewMode === 'list'"
                  @click="setViewMode('list')"
                >
                  <el-icon aria-hidden="true"><List /></el-icon>
                </button>
              </div>
            </div>
          </div>
          <TransitionGroup
            v-if="activeChips.length"
            name="chip"
            tag="div"
            class="active-filters"
            role="region"
            aria-label="已选筛选条件"
          >
            <button
              v-for="chip in activeChips"
              :key="chip.key"
              type="button"
              class="filter-chip"
              :aria-label="`移除筛选 ${chip.label}`"
              @click="chip.clear()"
            >
              <span>{{ chip.label }}</span>
              <span class="chip-close" aria-hidden="true">×</span>
            </button>
            <button
              v-if="activeChips.length >= 2"
              key="__clear__"
              type="button"
              class="clear-chips"
              @click="resetFilters"
            >清空全部</button>
          </TransitionGroup>

          <div v-if="loading" class="device-grid" :class="{ 'list-mode': effectiveViewMode === 'list' }" aria-hidden="true">
            <div v-for="n in 8" :key="n" class="skeleton-card">
              <div class="skeleton-media"></div>
              <div class="skeleton-lines">
                <span class="skeleton-line short"></span>
                <span class="skeleton-line wide"></span>
                <span class="skeleton-line mid"></span>
              </div>
            </div>
          </div>
          <template v-else>
            <ul
              v-if="devices.length"
              ref="gridRef"
              class="device-grid"
              :class="{ 'list-mode': effectiveViewMode === 'list' }"
            >
              <DeviceCard
                v-for="device in devices"
                :key="device.id"
                :device="device"
                :layout="effectiveViewMode"
                variant="catalog"
              />
            </ul>
            <div v-else class="empty-state">
              <p class="empty-title">{{ loadFailed ? '加载失败，请检查网络后重试' : '没有符合条件的设备' }}</p>
              <button v-if="loadFailed" type="button" class="catalog-btn catalog-btn-primary" @click="fetchDevices(); syncBrandTree()">重新加载</button>
              <button v-else type="button" class="catalog-btn catalog-btn-primary" @click="resetFilters">重置筛选</button>
            </div>
          </template>
          <div v-if="!loading && total > 0" class="pagination-bar">
            <el-pagination
              class="list-pagination"
              background
              :layout="narrow ? 'prev, pager, next' : 'prev, pager, next, sizes'"
              :total="total"
              :current-page="filters.page"
              :page-size="filters.pageSize"
              :page-sizes="PAGE_SIZES"
              :pager-count="5"
              @current-change="onPageChange"
              @size-change="onSizeChange"
            />
          </div>
        </section>
      </div>
    </div>
  </div>
</template>

<style scoped>
/* 仅作用于 /devices 目录页的 Apple Liquid Glass + Refactoring UI 中性灰与 Apple 蓝令牌 */
.catalog-shell {
  --alg-canvas: #ffffff;
  --alg-band-alt: #f5f5f7;
  --alg-stage: #f5f5f7;
  --alg-card-bg: #ffffff;
  --alg-hover: #fbfbfd;
  --alg-track: #e8e8ed;
  --alg-text: #1d1d1f;
  --alg-text-body: #424245;
  --alg-text-2: #6e6e73;
  --alg-text-3: #86868b;
  --alg-hairline: rgb(0 0 0 / 8%);
  --alg-hairline-strong: rgb(0 0 0 / 15%);
  --alg-control-border: rgb(0 0 0 / 16%);
  --alg-accent: #0071e3;
  --alg-accent-hover: #0066cc;
  --alg-accent-ink: #0066cc;
  --alg-accent-soft: rgb(0 113 227 / 9%);
  --alg-accent-soft-hover: rgb(0 113 227 / 15%);
  --alg-accent-ring: rgb(0 113 227 / 18%);
  --alg-glass-sheet: rgb(255 255 255 / 84%);
  --alg-glass-btn: rgb(255 255 255 / 82%);
  --alg-sh-glass-edge: inset 0 1px 0 rgb(255 255 255 / 72%);
  --alg-sh-lift: 0 1px 2px rgb(0 0 0 / 4%), 0 12px 32px rgb(0 0 0 / 8%);
  --alg-sh-overlay: 0 2px 8px rgb(0 0 0 / 10%), 0 30px 80px rgb(0 0 0 / 24%);
  --alg-sh-seg: 0 1px 3px rgb(0 0 0 / 9%), 0 1px 1px rgb(0 0 0 / 4%);
  --alg-ease-out: cubic-bezier(0.23, 1, 0.32, 1);
  --alg-ease-drawer: cubic-bezier(0.32, 0.72, 0, 1);

  /* 将本页内部继承的语义变量与 Element Plus 主色收敛为纯中性灰 + Apple 蓝 */
  --text-primary: var(--alg-text);
  --text-secondary: var(--alg-text-2);
  --text-muted: var(--alg-text-3);
  --color-selection: var(--alg-accent);
  --color-selection-strong: var(--alg-accent-ink);
  --color-selection-soft: var(--alg-accent-soft);
  --color-selection-ring: var(--alg-accent-ring);
  --color-on-selection: #ffffff;
  --el-color-primary: var(--alg-accent);
  --el-color-primary-light-3: #3b95ef;
  --el-color-primary-light-9: var(--alg-accent-soft);
  --el-text-color-primary: var(--alg-text);
  --el-text-color-regular: var(--alg-text-body);
  --el-text-color-secondary: var(--alg-text-3);
  --el-border-color: var(--alg-control-border);
  --el-border-color-light: var(--alg-hairline);
  --el-fill-color-blank: var(--alg-canvas);
  --el-fill-color-light: var(--alg-band-alt);
  --el-border-radius-base: 10px;

  min-block-size: calc(100dvh - var(--header-height));
  background: var(--alg-canvas);
  color: var(--alg-text);
  accent-color: var(--alg-accent);
  font-optical-sizing: auto;
}

.catalog-shell.is-dark {
  --alg-canvas: #000000;
  --alg-band-alt: #161618;
  --alg-stage: #e4e4e8;
  --alg-card-bg: #141416;
  --alg-hover: rgb(255 255 255 / 4%);
  --alg-track: #2c2c2e;
  --alg-text: #f5f5f7;
  --alg-text-body: #d2d2d7;
  --alg-text-2: #a1a1a6;
  --alg-text-3: #86868b;
  --alg-hairline: rgb(255 255 255 / 11%);
  --alg-hairline-strong: rgb(255 255 255 / 20%);
  --alg-control-border: rgb(255 255 255 / 20%);
  --alg-accent: #2997ff;
  --alg-accent-hover: #47a6ff;
  --alg-accent-ink: #64b5ff;
  --alg-accent-soft: rgb(41 151 255 / 16%);
  --alg-accent-soft-hover: rgb(41 151 255 / 25%);
  --alg-accent-ring: rgb(41 151 255 / 28%);
  --alg-glass-sheet: rgb(28 28 30 / 84%);
  --alg-glass-btn: rgb(28 28 30 / 72%);
  --alg-sh-glass-edge: inset 0 1px 0 rgb(255 255 255 / 16%);
  --alg-sh-lift: 0 2px 6px rgb(0 0 0 / 35%), 0 16px 36px rgb(0 0 0 / 55%);
  --alg-sh-overlay: 0 4px 12px rgb(0 0 0 / 40%), 0 30px 80px rgb(0 0 0 / 72%);
  --alg-sh-seg: 0 1px 3px rgb(0 0 0 / 45%);
  --el-fill-color-blank: #161618;
  --el-fill-color-light: #242426;
}

.catalog-hero {
  background: var(--alg-canvas);
  border-block-end: 1px solid var(--alg-hairline);
}

.catalog-hero-inner {
  width: min(100%, var(--container-max));
  margin-inline: auto;
  padding: 2rem 1.75rem 1.25rem;
}

.catalog-title-row {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.5rem 1.5rem;
}

.catalog-heading {
  color: var(--alg-text);
  font-size: clamp(2rem, 1.5rem + 1.4vw, 2.75rem);
  font-weight: 700;
  line-height: 1.18;
  letter-spacing: 0;
}

.catalog-count {
  color: var(--alg-text-2);
  font-size: 0.875rem;
  font-weight: 400;
  font-variant-numeric: tabular-nums;
}

.count-num {
  color: var(--alg-text);
  font-weight: 600;
  letter-spacing: -0.015em;
}

.catalog-shell.theme-switching,
.catalog-shell.theme-switching * {
  transition: none !important;
}

.category-rail {
  position: relative;
  display: flex;
  align-items: center;
  gap: 0.5rem;
  margin-block-start: 1.25rem;
  padding-block: 0.125rem;
  overflow-x: auto;
  scrollbar-width: none;
}

.category-rail::-webkit-scrollbar {
  display: none;
}

.category-indicator {
  position: absolute;
  inset-block-start: 0;
  inset-inline-start: 0;
  z-index: 0;
  border-radius: 999px;
  background: var(--alg-accent);
  pointer-events: none;
}

.category-indicator.animated {
  transition:
    transform 240ms var(--alg-ease-out),
    inline-size 240ms var(--alg-ease-out);
}

.category-pill {
  position: relative;
  z-index: 1;
  flex: none;
  min-block-size: 2.25rem;
  padding: 0 1rem;
  border: 0;
  border-radius: 999px;
  background: var(--alg-band-alt);
  color: var(--alg-text-2);
  font-size: 0.875rem;
  font-weight: 500;
  white-space: nowrap;
  -webkit-tap-highlight-color: transparent;
  transition:
    transform 140ms var(--alg-ease-out),
    background-color 180ms var(--alg-ease-out),
    color 180ms var(--alg-ease-out);
}

.category-pill.selected {
  background: var(--alg-accent);
  color: #ffffff;
  font-weight: 600;
}

.category-rail.has-indicator .category-pill.selected {
  background: transparent;
}

.category-pill:active {
  transform: scale(0.96);
}

.list-page {
  padding-block-start: 1.75rem;
}

.list-layout {
  display: grid;
  grid-template-columns: 15rem minmax(0, 1fr);
  gap: 2.5rem;
  align-items: start;
}

.filter-mask {
  display: none;
}

/* 桌面端左侧筛选栏取消白底圆角盒与阴影，直接落于开放白底并以细线分隔，让右侧机型目录居前 */
.filter-panel {
  position: sticky;
  inset-block-start: calc(var(--header-height) + 1.25rem);
  display: grid;
  gap: 1.5rem;
  max-block-size: calc(100dvh - var(--header-height) - 2.5rem);
  padding: 0.25rem 1.5rem 1.5rem 0;
  border: 0;
  border-inline-end: 1px solid var(--alg-hairline);
  border-radius: 0;
  background: transparent;
  box-shadow: none;
  overflow: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  scrollbar-color: var(--alg-hairline-strong) transparent;
}

.filter-drawer-head {
  display: none;
}

.filter-block {
  min-inline-size: 0;
}

.filter-block-ruled {
  padding-block-start: 1.25rem;
  border-block-start: 1px solid var(--alg-hairline);
}

.filter-title {
  margin-block-end: 0.75rem;
  color: var(--alg-text);
  font-size: 0.8125rem;
  font-weight: 600;
  line-height: 1.3;
  letter-spacing: 0;
}

.filter-error-text {
  margin-block-end: 0.75rem;
  color: var(--alg-text-2);
  font-size: 0.8125rem;
}

.price-presets {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.5rem;
  margin-block-end: 0.75rem;
}

.price-preset-btn {
  min-block-size: 2rem;
  padding: 0.25rem 0.5rem;
  border: 0;
  border-radius: 8px;
  background: var(--alg-band-alt);
  color: var(--alg-text-2);
  font-size: 0.75rem;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition:
    transform 100ms ease-out,
    background-color 180ms var(--alg-ease-out),
    color 180ms var(--alg-ease-out);
}

.price-preset-btn.selected {
  background: var(--alg-accent-soft);
  color: var(--alg-accent-ink);
  font-weight: 600;
}

.price-preset-btn:active {
  transform: scale(0.97);
}

.category-pill:focus-visible,
.price-preset-btn:focus-visible,
.view-toggle-btn:focus-visible,
.catalog-btn:focus-visible,
.reset-button:focus-visible,
.filter-chip:focus-visible,
.clear-chips:focus-visible,
.drawer-close:focus-visible {
  outline: 2px solid var(--alg-accent);
  outline-offset: 2px;
}

.range-fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.5rem;
}

.field-item {
  display: grid;
  gap: 0.25rem;
  min-inline-size: 0;
}

.field-item label {
  color: var(--alg-text-3);
  font-size: 0.75rem;
  font-weight: 500;
}

.field-item :deep(.el-input__wrapper),
.field-item :deep(.el-select__wrapper),
.toolbar-field :deep(.el-select__wrapper) {
  min-block-size: 2.25rem;
  border-radius: 10px;
  box-shadow: 0 0 0 1px var(--alg-control-border) inset;
  background: var(--alg-canvas);
  transition: box-shadow 160ms var(--alg-ease-out);
}

.field-item :deep(.el-input__wrapper.is-focus),
.field-item :deep(.el-select__wrapper.is-focused),
.toolbar-field :deep(.el-select__wrapper.is-focused) {
  box-shadow: 0 0 0 1.5px var(--alg-accent) inset;
}

.filter-actions {
  padding-block-start: 1rem;
  border-block-start: 1px solid var(--alg-hairline);
}

.reset-button {
  padding: 0.25rem 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--alg-text-3);
  font-size: 0.8125rem;
  font-weight: 500;
  transition:
    transform 100ms ease-out,
    color 160ms var(--alg-ease-out);
}

.reset-button.active {
  color: var(--alg-accent-ink);
}

.reset-button:active {
  transform: scale(0.97);
}

.result-panel {
  min-inline-size: 0;
}

.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem;
  margin-block-end: 1.25rem;
}

.toolbar-controls {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.catalog-btn.filter-open {
  display: none;
}

.filter-badge {
  display: inline-grid;
  place-items: center;
  min-inline-size: 1.25rem;
  block-size: 1.25rem;
  padding-inline: 0.25rem;
  border-radius: 999px;
  background: var(--alg-accent);
  color: #ffffff;
  font-size: 0.75rem;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.total-text {
  margin-inline-end: auto;
  color: var(--alg-text-3);
  font-size: 0.8125rem;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}

.toolbar-field {
  inline-size: 7.5rem;
  min-inline-size: 0;
}

.catalog-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.375rem;
  min-block-size: 2.25rem;
  padding: 0 0.875rem;
  border: 1px solid var(--alg-control-border);
  border-radius: 999px;
  background: var(--alg-canvas);
  color: var(--alg-text);
  font-size: 0.8125rem;
  font-weight: 500;
  transition:
    transform 100ms ease-out,
    background-color 160ms var(--alg-ease-out),
    border-color 160ms var(--alg-ease-out),
    color 160ms var(--alg-ease-out);
}

.catalog-btn:active {
  transform: scale(0.97);
}

.catalog-btn-primary {
  border-color: transparent;
  background: var(--alg-accent);
  color: #ffffff;
  font-weight: 600;
}

.direction-arrow {
  display: inline-block;
  color: var(--alg-text-3);
  font-size: 0.875rem;
  line-height: 1;
  transition: transform 200ms var(--alg-ease-out);
}

.direction-arrow.asc {
  transform: rotate(180deg);
}

/* Apple 分段轨道风格视图切换器：底层滑块沿 X 轴平滑移动，可中途打断反向 */
.view-toggle {
  position: relative;
  display: inline-grid;
  grid-template-columns: repeat(2, 2rem);
  align-items: center;
  gap: 2px;
  padding: 3px;
  border: 0;
  border-radius: 10px;
  background: var(--alg-band-alt);
}

.view-toggle-thumb {
  position: absolute;
  inset-block: 3px;
  inset-inline-start: 3px;
  z-index: 0;
  inline-size: 2rem;
  border-radius: 7px;
  background: var(--alg-card-bg);
  box-shadow: var(--alg-sh-seg);
  pointer-events: none;
  transition: transform 200ms var(--alg-ease-out);
}

.view-toggle-thumb.is-list {
  transform: translateX(calc(100% + 2px));
}

.view-toggle-btn {
  position: relative;
  z-index: 1;
  display: inline-grid;
  place-items: center;
  min-inline-size: 2rem;
  min-block-size: 1.875rem;
  padding: 0;
  border: 0;
  border-radius: 7px;
  background: transparent;
  color: var(--alg-text-2);
  cursor: pointer;
  -webkit-tap-highlight-color: transparent;
  transition:
    transform 120ms var(--alg-ease-out),
    color 180ms var(--alg-ease-out);
}

.view-toggle-btn.active {
  color: var(--alg-accent);
}

.view-toggle-btn:active {
  transform: scale(0.94);
}

.active-filters {
  position: relative;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
  margin-block-end: 1.25rem;
}

.chip-enter-active {
  transition:
    opacity 180ms var(--alg-ease-out),
    transform 180ms var(--alg-ease-out),
    filter 180ms var(--alg-ease-out);
}

.chip-leave-active {
  position: absolute;
  pointer-events: none;
  transition:
    opacity 130ms ease-out,
    transform 130ms ease-out,
    filter 130ms ease-out;
}

.chip-enter-from,
.chip-leave-to {
  opacity: 0;
  transform: scale(0.92);
  filter: blur(2px);
}

.chip-move {
  transition: transform 180ms var(--alg-ease-out);
}

.filter-chip {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  min-block-size: 1.875rem;
  padding: 0.1875rem 0.75rem;
  border: 0;
  border-radius: 999px;
  background: var(--alg-accent-soft);
  color: var(--alg-accent-ink);
  font-size: 0.75rem;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  transition:
    transform 100ms ease-out,
    background-color 160ms var(--alg-ease-out);
}

.filter-chip:active {
  transform: scale(0.97);
}

.chip-close {
  font-size: 0.875rem;
  line-height: 1;
  opacity: 0.75;
}

.clear-chips {
  min-block-size: 1.875rem;
  padding: 0.1875rem 0.5rem;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--alg-text-3);
  font-size: 0.75rem;
  font-weight: 500;
  transition: color 160ms var(--alg-ease-out);
}

.device-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 14.5rem), 1fr));
  gap: 1.5rem 1.25rem;
  list-style: none;
}

/* 列表模式采用 Apple 开放细线列表，避免重复套框 */
.device-grid.list-mode {
  grid-template-columns: minmax(0, 1fr);
  gap: 0;
  border-block-start: 1px solid var(--alg-hairline-strong);
}

.skeleton-card {
  display: grid;
  gap: 0.75rem;
  padding: 0.5rem;
}

.skeleton-media {
  aspect-ratio: 4 / 3;
  border-radius: 12px;
  background: var(--alg-band-alt);
}

.skeleton-lines {
  display: grid;
  gap: 0.5rem;
  padding-inline: 0.375rem;
}

.skeleton-line {
  display: block;
  block-size: 0.75rem;
  border-radius: 4px;
  background: var(--alg-band-alt);
}

.skeleton-line.short {
  inline-size: 42%;
}

.skeleton-line.wide {
  inline-size: 86%;
  block-size: 1rem;
}

.skeleton-line.mid {
  inline-size: 60%;
}

.device-grid.list-mode .skeleton-card {
  grid-template-columns: 7.5rem minmax(0, 1fr);
  align-items: center;
  gap: 1.25rem;
  padding: 1rem 0.5rem;
  border-block-end: 1px solid var(--alg-hairline);
}

.device-grid.list-mode .skeleton-media {
  inline-size: 7.5rem;
}

.empty-state {
  display: grid;
  justify-items: center;
  gap: 0.5rem;
  padding: 4.5rem 1.5rem;
  text-align: center;
}

.empty-title {
  color: var(--alg-text);
  font-size: 1rem;
  font-weight: 600;
}

.pagination-bar {
  display: flex;
  justify-content: center;
  margin-block-start: 2.5rem;
  padding-block-start: 1.5rem;
  border-block-start: 1px solid var(--alg-hairline);
}

.list-pagination {
  max-inline-size: 100%;
  overflow-x: auto;
  overscroll-behavior: contain;
}

.list-pagination :deep(.el-pager li),
.list-pagination :deep(.btn-prev),
.list-pagination :deep(.btn-next) {
  border-radius: 999px;
  background: var(--alg-band-alt);
  color: var(--alg-text-body);
  font-variant-numeric: tabular-nums;
}

.list-pagination :deep(.el-pager li.is-active) {
  background: var(--alg-accent);
  box-shadow: none;
  color: #ffffff;
}

@media (max-width: 60rem) {
  .list-layout {
    grid-template-columns: minmax(0, 1fr);
    gap: 1.5rem;
  }

  .catalog-btn.filter-open {
    display: inline-flex;
  }

  .filter-mask {
    position: fixed;
    inset: 0;
    z-index: 120;
    display: block;
    background: rgb(0 0 0 / 36%);
    opacity: 0;
    overflow: hidden;
    overscroll-behavior: contain;
    touch-action: none;
    pointer-events: none;
    transition: opacity 200ms var(--alg-ease-out);
  }

  .filter-mask.open {
    opacity: 1;
    pointer-events: auto;
  }

  /* 移动端覆盖抽屉存在真实层级叠加，使用克制液态玻璃材质与顶部高光边 */
  .filter-panel {
    position: fixed;
    inset-block: 0;
    inset-inline-start: 0;
    z-index: 130;
    inline-size: min(21rem, 86%);
    max-block-size: none;
    padding: 1.25rem 1.25rem 2rem;
    border-inline-end: 1px solid var(--alg-hairline);
    background: var(--alg-glass-sheet);
    backdrop-filter: saturate(180%) blur(24px);
    -webkit-backdrop-filter: saturate(180%) blur(24px);
    box-shadow: var(--alg-sh-glass-edge), var(--alg-sh-overlay);
    transform: translateX(-105%);
    transition: transform 180ms var(--alg-ease-drawer);
  }

  .filter-panel.open {
    transform: translateX(0);
    transition-duration: 280ms;
  }

  .filter-drawer-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 0.5rem;
    padding-block-end: 0.75rem;
    border-block-end: 1px solid var(--alg-hairline);
  }

  .drawer-title {
    color: var(--alg-text);
    font-size: 1rem;
    font-weight: 600;
  }

  .drawer-close {
    display: inline-grid;
    place-items: center;
    inline-size: 2rem;
    block-size: 2rem;
    padding: 0;
    border: 0;
    border-radius: 999px;
    background: var(--alg-band-alt);
    color: var(--alg-text);
    font-size: 1.125rem;
    line-height: 1;
    transition:
      transform 100ms ease-out,
      background-color 160ms var(--alg-ease-out);
  }

  .drawer-close:active {
    transform: scale(0.95);
  }
}

@media (max-width: 40rem) {
  .catalog-hero-inner {
    padding: 1.25rem 0.875rem 1rem;
  }

  .list-page {
    padding-block-start: 1.25rem;
  }

  .view-toggle {
    display: none;
  }
}

@media (hover: hover) and (pointer: fine) {
  .category-pill:hover:not(.selected),
  .price-preset-btn:hover:not(.selected) {
    background: var(--alg-track);
    color: var(--alg-text);
  }

  .catalog-btn:hover:not(.catalog-btn-primary) {
    border-color: var(--alg-hairline-strong);
    background: var(--alg-band-alt);
  }

  .catalog-btn-primary:hover {
    background: var(--alg-accent-hover);
  }

  .view-toggle-btn:hover:not(.active) {
    color: var(--alg-text);
  }

  .filter-chip:hover {
    background: var(--alg-accent-soft-hover);
  }

  .reset-button:hover,
  .clear-chips:hover {
    color: var(--alg-accent);
  }
}

@media (pointer: coarse) {
  .category-pill,
  .price-preset-btn,
  .drawer-close,
  .reset-button,
  .catalog-btn {
    min-block-size: 2.75rem;
  }

  .field-item input,
  .field-item select,
  .toolbar-field input,
  .toolbar-field select {
    min-block-size: 2.75rem;
  }
}

@media (prefers-reduced-transparency: reduce) {
  @media (max-width: 60rem) {
    .filter-panel {
      background: var(--alg-canvas);
      backdrop-filter: none;
      -webkit-backdrop-filter: none;
    }
  }
}

@media (prefers-contrast: more) {
  .catalog-shell {
    --alg-hairline: rgb(0 0 0 / 24%);
    --alg-hairline-strong: rgb(0 0 0 / 48%);
    --alg-control-border: rgb(0 0 0 / 48%);
  }

  .catalog-shell.is-dark {
    --alg-hairline: rgb(255 255 255 / 28%);
    --alg-hairline-strong: rgb(255 255 255 / 52%);
    --alg-control-border: rgb(255 255 255 / 52%);
  }
}

@media (prefers-reduced-motion: reduce) {
  .filter-panel,
  .filter-mask {
    transition: opacity 200ms ease;
  }

  .category-indicator.animated,
  .view-toggle-thumb,
  .direction-arrow,
  .chip-move {
    transition: none;
  }

  .chip-enter-active,
  .chip-leave-active {
    transition: opacity 150ms ease;
  }

  .chip-enter-from,
  .chip-leave-to {
    transform: none;
    filter: none;
  }

  .category-pill,
  .price-preset-btn,
  .catalog-btn,
  .view-toggle-btn,
  .filter-chip,
  .reset-button,
  .drawer-close {
    transition-property: background-color, border-color, color, opacity;
  }

  .category-pill:active,
  .price-preset-btn:active,
  .catalog-btn:active,
  .view-toggle-btn:active,
  .filter-chip:active,
  .reset-button:active,
  .drawer-close:active {
    transform: none;
  }
}
</style>