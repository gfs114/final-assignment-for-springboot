<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Close, Grid, List, Search } from '@element-plus/icons-vue'
import gsap from 'gsap'
import { Flip } from 'gsap/Flip'
import { pageDevices } from '../../api/device.js'
import { getBrandTree } from '../../api/brand.js'
import DeviceCard from '../../components/device/DeviceCard.vue'
import BrandFilterPanel from '../../components/device/BrandFilterPanel.vue'
import { CATEGORY_LIST, CATEGORY_MAP, DEVICE_KEYWORD_LIMIT, normalizeDeviceKeyword } from '../../utils/core/format.js'
import { theme } from '../../utils/core/theme.js'
import '../../assets/technical-theme.css'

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

const keywordDraft = ref('')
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
let flipTween = null
let railResizeObserver = null
let themeRaf1 = 0
let themeRaf2 = 0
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
function readViewMode() {
  return localStorage.getItem(VIEW_MODE_KEY) === 'list' ? 'list' : 'grid'
}

// 切换网格/列表视图时借助 GSAP Flip 平滑重排卡片位置，连续点击可随时打断并从当前位置反向衔接。
async function setViewMode(mode) {
  const nextMode = mode === 'list' ? 'list' : 'grid'
  if (nextMode === viewMode.value) return
  localStorage.setItem(VIEW_MODE_KEY, nextMode)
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

// 测量当前激活品类胶囊并更新滑动底块位置，首屏不触发滑入动画，切换时仅移动 GPU transform 与宽度。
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

watch(() => filters.category, () => {
  nextTick(() => syncCategoryIndicator(true))
})

// 主题切换瞬间抑制表面过渡 1 帧，消除卡片与胶囊因各元素时长不同产生的中间灰滞感。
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
  const page = typeof query.page === 'string' ? Number(query.page) : 1
  const size = Number(query.size)
  filters.category = typeof route.params.category === 'string' ? route.params.category : ''
  filters.keyword = normalizeDeviceKeyword(query.keyword)
  // 品牌按名称精确筛选，超长参数直接忽略，避免截成其他品牌。
  const brand = typeof query.brand === 'string' ? query.brand.trim() : ''
  filters.brand = brand.length <= 64 ? brand : ''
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
  filters.page = Number.isInteger(page) && page > 0 && page <= 2147483647 ? page : 1
  filters.pageSize = PAGE_SIZES.includes(size) ? size : 20
  keywordDraft.value = filters.keyword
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
    // 快速切换筛选时只接受最后一次请求，避免旧结果覆盖当前机型列表。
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
  }
  if (seq === requestSeq) loading.value = false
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

// 点击当前已选排序项原地切换升/降序；切到新排序项时价格默认低到高、日期与收录默认新到旧。
function selectSort(value) {
  if (filters.orderBy === value) {
    navigate({ isAsc: !filters.isAsc })
    return
  }
  navigate({ orderBy: value, isAsc: value === 'priceValue' })
}

function onKeywordSubmit() {
  const cleaned = normalizeDeviceKeyword(keywordDraft.value)
  keywordDraft.value = cleaned
  if (cleaned !== filters.keyword) navigate({ keyword: cleaned })
}

function clearKeyword() {
  keywordDraft.value = ''
  if (filters.keyword) navigate({ keyword: '' })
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
  if (themeRaf1) window.cancelAnimationFrame(themeRaf1)
  if (themeRaf2) window.cancelAnimationFrame(themeRaf2)
})
</script>

<template>
  <div class="technical-page device-list-page page-enter" :class="{ 'is-dark': theme === 'dark', 'theme-switching': themeSwitching }">
    <header class="catalog-hero" data-enter>
      <div class="catalog-hero-inner">
        <div class="catalog-title-row">
          <h1 class="catalog-heading">{{ currentTitle }}</h1>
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

    <div class="list-page" data-enter>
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
                  popper-class="tech-select-popper"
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
                  popper-class="tech-select-popper"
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
            <div class="sort-group" role="group" aria-label="排序方式">
              <button
                v-for="item in ORDER_OPTIONS"
                :key="item.value"
                type="button"
                class="sort-pill"
                :class="{ active: filters.orderBy === item.value }"
                :aria-pressed="filters.orderBy === item.value"
                :title="filters.orderBy === item.value
                  ? `${item.label}（${filters.isAsc ? '当前升序，点击切为降序' : '当前降序，点击切为升序'}）`
                  : `按${item.label}排序`"
                @click="selectSort(item.value)"
              >
                <span>{{ item.label }}</span>
                <span
                  v-if="filters.orderBy === item.value"
                  class="direction-arrow"
                  :class="{ asc: filters.isAsc }"
                  aria-hidden="true"
                >↓</span>
              </button>
            </div>
            <form class="toolbar-search" role="search" @submit.prevent="onKeywordSubmit">
              <label class="visually-hidden" for="list-inline-search">在当前列表中搜索</label>
              <el-icon class="toolbar-search-icon" aria-hidden="true"><Search /></el-icon>
              <input
                id="list-inline-search"
                v-model="keywordDraft"
                type="search"
                :maxlength="DEVICE_KEYWORD_LIMIT"
                @change="onKeywordSubmit"
              >
              <button
                v-if="keywordDraft"
                type="button"
                class="toolbar-search-clear"
                aria-label="清空搜索关键词"
                @click="clearKeyword"
              >
                <el-icon aria-hidden="true"><Close /></el-icon>
              </button>
            </form>
            <div class="toolbar-controls">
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
                variant="technical"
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
.device-list-page {
  min-block-size: calc(100dvh - var(--header-height));
}

.device-list-page.theme-switching,
.device-list-page.theme-switching * {
  transition: none !important;
}

.catalog-hero {
  border-block-end: 1px solid var(--tech-rule);
  background: var(--tech-page);
}

.catalog-hero-inner {
  inline-size: min(100%, 80rem);
  margin-inline: auto;
  padding: 2rem clamp(1rem, 3vw, 2rem) 1.25rem;
}

.catalog-title-row,
.toolbar,
.toolbar-controls,
.filter-drawer-head {
  display: flex;
  align-items: center;
}

.catalog-title-row {
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 1rem;
}

.catalog-heading {
  margin: 0;
  color: var(--tech-ink);
  font-size: clamp(1.875rem, 3vw, 2.5rem);
  font-weight: 300;
  letter-spacing: 0;
  line-height: 1.15;
}

.category-rail {
  position: relative;
  display: flex;
  align-items: center;
  gap: 0.375rem;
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
  background: var(--tech-ink);
  pointer-events: none;
}

.category-indicator.animated {
  transition:
    transform 240ms var(--ease-out),
    inline-size 240ms var(--ease-out);
}

.category-pill {
  position: relative;
  z-index: 1;
  flex: none;
  min-block-size: 2.5rem;
  padding: 0 1rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  font-size: 0.8125rem;
  font-weight: 400;
  white-space: nowrap;
  cursor: pointer;
  transition:
    transform 140ms var(--ease-out),
    background-color 180ms ease,
    border-color 180ms ease,
    color 180ms ease;
}

.category-pill.selected,
.category-rail.has-indicator .category-pill.selected {
  border-color: var(--tech-ink);
  background: transparent;
  color: var(--tech-page);
}

.category-rail:not(.has-indicator) .category-pill.selected {
  background: var(--tech-ink);
}

.category-pill:active {
  transform: scale(0.96);
}

.list-page {
  inline-size: min(100%, 80rem);
  margin-inline: auto;
  padding: 1.75rem clamp(1rem, 3vw, 2rem) 4rem;
}

.list-layout {
  display: grid;
  grid-template-columns: 14rem minmax(0, 1fr);
  gap: 2rem;
  align-items: start;
}

.filter-mask {
  display: none;
}

.filter-panel {
  position: sticky;
  inset-block-start: calc(var(--header-height) + 1.25rem);
  display: grid;
  gap: 1.5rem;
  max-block-size: calc(100dvh - var(--header-height) - 2.5rem);
  padding: 0.25rem 1.25rem 1.5rem 0;
  border-inline-end: 1px solid var(--tech-rule);
  overflow: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  scrollbar-color: var(--tech-rule-strong) transparent;
}

.filter-drawer-head {
  display: none;
}

.filter-block {
  min-inline-size: 0;
}

.filter-block-ruled {
  padding-block-start: 1.25rem;
  border-block-start: 1px solid var(--tech-rule);
}

.filter-title {
  margin-block-end: 0.75rem;
  color: var(--tech-ink);
  font-size: 0.8125rem;
  font-weight: 500;
  line-height: 1.3;
  letter-spacing: 0;
}

.filter-error-text {
  margin-block-end: 0.75rem;
  color: var(--tech-ink-2);
  font-size: 0.8125rem;
}

.price-presets {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.5rem;
  margin-block-end: 0.75rem;
}

.price-preset-btn {
  min-block-size: 2.25rem;
  padding: 0.25rem 0.5rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.5rem;
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  font-size: 0.75rem;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition:
    transform 100ms ease-out,
    background-color 160ms ease,
    border-color 160ms ease,
    color 160ms ease;
}

.price-preset-btn.selected {
  border-color: var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.price-preset-btn:active {
  transform: scale(0.97);
}

.category-pill:focus-visible,
.price-preset-btn:focus-visible,
.sort-pill:focus-visible,
.toolbar-search-clear:focus-visible,
.view-toggle-btn:focus-visible,
.catalog-btn:focus-visible,
.reset-button:focus-visible,
.filter-chip:focus-visible,
.clear-chips:focus-visible,
.drawer-close:focus-visible {
  outline: 2px solid var(--tech-ink);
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
  color: var(--tech-ink-3);
  font-size: 0.6875rem;
  font-weight: 400;
}

.field-item :deep(.el-input__wrapper),
.field-item :deep(.el-select__wrapper) {
  min-block-size: 2.5rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.625rem;
  background: var(--tech-tile);
  box-shadow: none;
  transition: border-color 160ms ease, box-shadow 160ms ease;
}

.field-item :deep(.el-input__wrapper.is-focus),
.field-item :deep(.el-select__wrapper.is-focused) {
  border-color: var(--tech-ink);
  box-shadow: 0 0 0 1px var(--tech-ink);
}

.field-item :deep(.el-input__inner),
.field-item :deep(.el-select__selected-item) {
  color: var(--tech-ink);
  font-size: 0.8125rem;
}

.field-item :deep(.el-input__inner::placeholder),
.field-item :deep(.el-select__placeholder) {
  color: var(--tech-ink-3);
}

.filter-actions {
  padding-block-start: 1rem;
  border-block-start: 1px solid var(--tech-rule);
}

.reset-button {
  min-block-size: 2.25rem;
  padding: 0.25rem 0;
  border: 0;
  border-radius: 0.375rem;
  background: transparent;
  color: var(--tech-ink-3);
  font-size: 0.8125rem;
  cursor: pointer;
  transition: color 160ms ease, transform 100ms ease-out;
}

.reset-button.active {
  color: var(--tech-ink);
}

.reset-button:active {
  transform: scale(0.97);
}

.result-panel {
  min-inline-size: 0;
}

.toolbar {
  flex-wrap: wrap;
  gap: 0.75rem;
  margin-block-end: 1rem;
  padding: 0.625rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
}

.toolbar-controls {
  flex-wrap: wrap;
  gap: 0.5rem;
  margin-inline-start: auto;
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
  background: var(--tech-ink);
  color: var(--tech-page);
  font-size: 0.6875rem;
  font-variant-numeric: tabular-nums;
}

.sort-group {
  display: inline-flex;
  align-items: center;
  gap: 0.2rem;
  padding: 0.2rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-tile);
  flex: 0 0 auto;
}

.sort-pill {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  min-block-size: 2.1rem;
  padding: 0 0.82rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--tech-ink-2);
  font-size: 0.8125rem;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 160ms ease, color 160ms ease, transform 100ms ease-out;
}

.sort-pill:hover:not(.active) {
  color: var(--tech-ink);
}

.sort-pill.active {
  background: var(--tech-ink);
  color: var(--tech-page);
}

.sort-pill.active .direction-arrow {
  color: currentColor;
  opacity: 0.85;
}

.sort-pill:active {
  transform: scale(0.97);
}

.toolbar-search {
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
  flex: 1 1 13rem;
  min-inline-size: 10.5rem;
  max-inline-size: 24rem;
  min-block-size: 2.5rem;
  padding-inline: 0.85rem 0.55rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-tile);
  transition: border-color 160ms ease, background-color 160ms ease, box-shadow 160ms ease;
}

.toolbar-search:focus-within {
  border-color: var(--tech-ink);
  background: var(--tech-surface);
  box-shadow: 0 0 0 1px var(--tech-ink);
}

.toolbar-search-icon {
  flex: none;
  color: var(--tech-ink-3);
  font-size: 0.9rem;
}

.toolbar-search input {
  flex: 1;
  min-inline-size: 0;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--tech-ink);
  font: inherit;
  font-size: 0.8125rem;
}

.toolbar-search input::placeholder {
  color: var(--tech-ink-3);
}

.toolbar-search input::-webkit-search-cancel-button {
  display: none;
}

.toolbar-search-clear {
  display: inline-grid;
  place-items: center;
  inline-size: 1.5rem;
  block-size: 1.5rem;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--tech-ink-3);
  cursor: pointer;
  transition: background-color 140ms ease, color 140ms ease;
}

.toolbar-search-clear:hover {
  background: var(--tech-tile-strong);
  color: var(--tech-ink);
}

.catalog-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.375rem;
  min-block-size: 2.5rem;
  padding: 0 0.875rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-surface);
  color: var(--tech-ink);
  font-size: 0.8125rem;
  cursor: pointer;
  transition:
    transform 100ms ease-out,
    background-color 160ms ease,
    border-color 160ms ease,
    color 160ms ease;
}

.catalog-btn:active {
  transform: scale(0.97);
}

.catalog-btn-primary {
  border-color: var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.direction-arrow {
  display: inline-block;
  color: var(--tech-ink-3);
  font-size: 0.875rem;
  line-height: 1;
  transition: transform 200ms var(--ease-out);
}

.direction-arrow.asc {
  transform: rotate(180deg);
}

.view-toggle {
  position: relative;
  display: inline-grid;
  grid-template-columns: repeat(2, 2rem);
  align-items: center;
  gap: 2px;
  padding: 3px;
  border: 1px solid var(--tech-rule);
  border-radius: 0.75rem;
  background: var(--tech-tile);
}

.view-toggle-thumb {
  position: absolute;
  inset-block: 3px;
  inset-inline-start: 3px;
  z-index: 0;
  inline-size: 2rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.5rem;
  background: var(--tech-surface);
  pointer-events: none;
  transition: transform 200ms var(--ease-out);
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
  min-block-size: 2rem;
  padding: 0;
  border: 0;
  border-radius: 0.5rem;
  background: transparent;
  color: var(--tech-ink-3);
  cursor: pointer;
  transition: color 160ms ease, transform 120ms var(--ease-out);
}

.view-toggle-btn.active {
  color: var(--tech-ink);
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
  margin-block-end: 1rem;
}

.chip-enter-active {
  transition: opacity 180ms var(--ease-out), transform 180ms var(--ease-out);
}

.chip-leave-active {
  position: absolute;
  pointer-events: none;
  transition: opacity 130ms ease-out, transform 130ms ease-out;
}

.chip-enter-from,
.chip-leave-to {
  opacity: 0;
  transform: scale(0.92);
}

.chip-move {
  transition: transform 180ms var(--ease-out);
}

.filter-chip {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  min-block-size: 2rem;
  padding: 0.1875rem 0.75rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-tile);
  color: var(--tech-ink);
  font-size: 0.75rem;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition: transform 100ms ease-out, background-color 160ms ease;
}

.filter-chip:active {
  transform: scale(0.97);
}

.chip-close {
  font-size: 0.875rem;
  line-height: 1;
  color: var(--tech-ink-3);
}

.clear-chips {
  min-block-size: 2rem;
  padding: 0.1875rem 0.5rem;
  border: 0;
  border-radius: 0.375rem;
  background: transparent;
  color: var(--tech-ink-3);
  font-size: 0.75rem;
  cursor: pointer;
  transition: color 160ms ease;
}

.device-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 14.5rem), 1fr));
  gap: 1rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.device-grid.list-mode {
  grid-template-columns: minmax(0, 1fr);
  gap: 0;
  border-block-start: 1px solid var(--tech-rule-strong);
}

.skeleton-card {
  display: grid;
  gap: 0.75rem;
  padding: 0.5rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
}

.skeleton-media {
  aspect-ratio: 4 / 3;
  border-radius: 0.875rem;
  background: var(--tech-tile);
}

.skeleton-lines {
  display: grid;
  gap: 0.5rem;
  padding: 0.375rem 0.5rem 0.75rem;
}

.skeleton-line {
  display: block;
  block-size: 0.75rem;
  border-radius: 0.25rem;
  background: var(--tech-tile);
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
  padding: 1rem 0.75rem;
  border: 0;
  border-block-end: 1px solid var(--tech-rule);
  border-radius: 0;
}

.device-grid.list-mode .skeleton-media {
  inline-size: 7.5rem;
}

.empty-state {
  display: grid;
  justify-items: center;
  gap: 1rem;
  padding: 4rem 1.5rem;
  border: 1px dashed var(--tech-rule-strong);
  border-radius: 1.125rem;
  color: var(--tech-ink-2);
  text-align: center;
}

.empty-title {
  margin: 0;
  color: var(--tech-ink);
  font-size: 1rem;
  font-weight: 400;
}

.pagination-bar {
  display: flex;
  justify-content: center;
  margin-block-start: 2rem;
  padding-block-start: 1.25rem;
  border-block-start: 1px solid var(--tech-rule);
}

.list-pagination {
  max-inline-size: 100%;
  overflow-x: auto;
  overscroll-behavior: contain;
  --el-pagination-bg-color: var(--tech-surface);
  --el-pagination-text-color: var(--tech-ink-2);
  --el-pagination-button-color: var(--tech-ink-2);
  --el-pagination-hover-color: var(--tech-ink);
  --el-pagination-active-color: var(--tech-page);
  --el-pagination-active-bg-color: var(--tech-ink);
  --el-pagination-border-color: var(--tech-rule);
  --el-pagination-border-radius: 999px;
}

.list-pagination :deep(.el-pager li),
.list-pagination :deep(.btn-prev),
.list-pagination :deep(.btn-next) {
  min-inline-size: 2.25rem;
  block-size: 2.25rem;
  border-radius: 999px;
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  font-variant-numeric: tabular-nums;
}

.list-pagination :deep(.el-pager li.is-active) {
  background: var(--tech-ink);
  color: var(--tech-page);
}

.list-pagination :deep(.el-select__wrapper) {
  min-block-size: 2.25rem;
  border-color: var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-tile);
  box-shadow: none;
}

@media (max-width: 60rem) {
  .list-layout {
    grid-template-columns: minmax(0, 1fr);
    gap: 1.25rem;
  }

  .catalog-btn.filter-open {
    display: inline-flex;
  }

  .filter-mask {
    position: fixed;
    inset: 0;
    z-index: 120;
    display: block;
    background: light-dark(rgb(0 0 0 / 32%), rgb(0 0 0 / 64%));
    opacity: 0;
    overflow: hidden;
    overscroll-behavior: contain;
    touch-action: none;
    pointer-events: none;
    transition: opacity 200ms ease;
  }

  .filter-mask.open {
    opacity: 1;
    pointer-events: auto;
  }

  .filter-panel {
    position: fixed;
    inset-block: 0;
    inset-inline-start: 0;
    z-index: 130;
    inline-size: min(21rem, 86%);
    max-block-size: none;
    padding: 1.25rem 1.25rem 2rem;
    border-inline-end: 1px solid var(--tech-rule);
    background: var(--tech-surface);
    box-shadow: none;
    transform: translateX(-105%);
    transition: transform 220ms var(--ease-out);
  }

  .filter-panel.open {
    transform: translateX(0);
  }

  .filter-drawer-head {
    display: flex;
    justify-content: space-between;
    gap: 0.75rem;
    padding-block-end: 0.75rem;
    border-block-end: 1px solid var(--tech-rule);
  }

  .drawer-title {
    margin: 0;
    color: var(--tech-ink);
    font-size: 1.125rem;
    font-weight: 300;
    letter-spacing: 0;
  }

  .drawer-close {
    display: inline-grid;
    place-items: center;
    inline-size: 2.5rem;
    block-size: 2.5rem;
    padding: 0;
    border: 1px solid var(--tech-rule);
    border-radius: 50%;
    background: var(--tech-tile);
    color: var(--tech-ink);
    font-size: 1.125rem;
    line-height: 1;
    cursor: pointer;
    transition: transform 100ms ease-out, background-color 160ms ease;
  }

  .drawer-close:active {
    transform: scale(0.95);
  }
}

@media (max-width: 40rem) {
  .catalog-hero-inner {
    padding: 1.25rem 0.75rem 1rem;
  }

  .list-page {
    padding: 1.25rem 0.75rem 2.5rem;
  }

  .toolbar {
    gap: 0.5rem;
  }

  .total-text {
    flex: 1 1 auto;
  }

  .toolbar-controls {
    flex: 1 1 100%;
    justify-content: flex-end;
  }

  .view-toggle {
    display: none;
  }
}

@media (hover: hover) and (pointer: fine) {
  .category-pill:hover:not(.selected),
  .price-preset-btn:hover:not(.selected) {
    border-color: var(--tech-rule-strong);
    background: var(--tech-tile-strong);
    color: var(--tech-ink);
  }

  .catalog-btn:hover:not(.catalog-btn-primary) {
    border-color: var(--tech-rule-strong);
    background: var(--tech-tile);
  }

  .catalog-btn-primary:hover {
    opacity: 0.88;
  }

  .view-toggle-btn:hover:not(.active) {
    color: var(--tech-ink);
  }

  .filter-chip:hover {
    background: var(--tech-tile-strong);
  }

  .reset-button:hover,
  .clear-chips:hover {
    color: var(--tech-ink);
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
  .toolbar-search,
  .sort-pill {
    min-block-size: 2.5rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .filter-panel,
  .filter-mask {
    transition-property: opacity;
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

@media (forced-colors: active) {
  .catalog-hero,
  .filter-panel,
  .toolbar,
  .empty-state,
  .skeleton-card,
  .filter-mask {
    border-color: ButtonText;
  }
}
</style>
