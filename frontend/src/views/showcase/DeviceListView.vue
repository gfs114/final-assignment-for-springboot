<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Grid, List } from '@element-plus/icons-vue'
import { pageDevices } from '../../api/device.js'
import { getBrandTree } from '../../api/brand.js'
import DeviceCard from '../../components/device/DeviceCard.vue'
import BrandFilterPanel from '../../components/device/BrandFilterPanel.vue'
import { CATEGORY_LIST, CATEGORY_MAP } from '../../utils/format.js'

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
const loading = ref(true)
const loadFailed = ref(false)
const drawerOpen = ref(false)
const narrow = ref(false)
const compact = ref(false)
const viewMode = ref(readViewMode())
const closeButton = ref(null)
const filterButton = ref(null)
const filterPanel = ref(null)

let requestSeq = 0
let brandTreeCategory = null
const narrowQuery = window.matchMedia('(max-width: 60rem)')
const compactQuery = window.matchMedia('(max-width: 40rem)')

const effectiveViewMode = computed(() => (compact.value ? 'grid' : viewMode.value))

function readViewMode() {
  try {
    const saved = localStorage.getItem(VIEW_MODE_KEY)
    return saved === 'list' ? 'list' : 'grid'
  } catch {
    return 'grid'
  }
}

function setViewMode(mode) {
  viewMode.value = mode === 'list' ? 'list' : 'grid'
  try {
    localStorage.setItem(VIEW_MODE_KEY, viewMode.value)
  } catch {
  }
}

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
})

onBeforeUnmount(() => {
  narrowQuery.removeEventListener('change', onNarrowChange)
  compactQuery.removeEventListener('change', onCompactChange)
  document.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <div class="page-container list-page">
    <h1>{{ filters.category ? CATEGORY_MAP[filters.category] || '设备列表' : '全部机型' }}</h1>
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
          <h2 id="filter-drawer-title" class="drawer-title">筛选</h2>
          <button
            ref="closeButton"
            type="button"
            class="drawer-close"
            aria-label="关闭筛选"
            @click="closeDrawer"
          >×</button>
        </div>
        <section class="filter-block">
          <h2 class="filter-title">品类</h2>
          <ul class="category-list">
            <li>
              <button
                type="button"
                class="category-item"
                :class="{ selected: !filters.category }"
                :aria-pressed="!filters.category"
                @click="selectCategory('')"
              >全部品类</button>
            </li>
            <li v-for="item in CATEGORY_LIST" :key="item.value">
              <button
                type="button"
                class="category-item"
                :class="{ selected: filters.category === item.value }"
                :aria-pressed="filters.category === item.value"
                @click="selectCategory(item.value)"
              >{{ item.label }}</button>
            </li>
          </ul>
        </section>
        <section v-if="brandFailed" class="filter-block" role="status">
          <p>品牌加载失败</p>
          <button type="button" class="secondary-action" @click="syncBrandTree">重新加载品牌</button>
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
        <section class="filter-block">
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
        <section class="filter-block">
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
        <button type="button" class="secondary-action reset-button" @click="resetFilters">重置筛选</button>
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
            class="secondary-action filter-open"
            aria-controls="device-filter-panel"
            :aria-expanded="drawerOpen"
            @click="openDrawer"
          >筛选</button>
          <p class="total-text">{{ total.toLocaleString() }} 款设备</p>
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
            class="secondary-action direction-button"
            :aria-label="filters.isAsc ? '当前升序，点击切换为降序' : '当前降序，点击切换为升序'"
            @click="toggleDirection"
          >{{ filters.isAsc ? '升序' : '降序' }}</button>
          <div class="view-toggle" role="group" aria-label="显示方式">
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
        <div v-if="activeChips.length" class="active-filters" role="region" aria-label="已选筛选条件">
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
            type="button"
            class="clear-chips"
            @click="resetFilters"
          >清空全部</button>
        </div>

        <div v-if="loading" class="device-grid" :class="{ 'list-mode': effectiveViewMode === 'list' }" aria-hidden="true">
          <div v-for="n in 8" :key="n" class="skeleton-card"></div>
        </div>
        <template v-else>
          <ul v-if="devices.length" class="device-grid" :class="{ 'list-mode': effectiveViewMode === 'list' }">
            <DeviceCard
              v-for="device in devices"
              :key="device.id"
              :device="device"
              :layout="effectiveViewMode"
            />
          </ul>
          <div v-else class="empty-state">
            <p>{{ loadFailed ? '加载失败，请检查网络后重试' : '没有符合条件的设备' }}</p>
            <button v-if="loadFailed" type="button" class="secondary-action" @click="fetchDevices(); syncBrandTree()">重新加载</button>
            <button v-else type="button" class="secondary-action" @click="resetFilters">重置筛选</button>
          </div>
        </template>
        <el-pagination
          v-if="!loading && total > 0"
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
      </section>
    </div>
  </div>
</template>

<style scoped>
.list-layout {
  display: grid;
  grid-template-columns: 15rem minmax(0, 1fr);
  gap: 1.5rem;
  align-items: start;
  margin-block-start: 1.5rem;
}

.filter-mask {
  display: none;
}

.filter-panel {
  position: sticky;
  inset-block-start: calc(var(--header-height) + 1rem);
  display: grid;
  gap: 1.25rem;
  max-block-size: calc(100dvh - var(--header-height) - 2rem);
  padding: 1rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  box-shadow: var(--shadow-sm);
  overflow: auto;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
}

.filter-drawer-head {
  display: none;
}

.filter-block {
  min-inline-size: 0;
}

.filter-title {
  margin-block-end: 0.5rem;
  font-size: var(--text-sm);
}

.category-list {
  display: grid;
  gap: 0.125rem;
  list-style: none;
}

.category-item {
  inline-size: 100%;
  min-block-size: 1.875rem;
  padding: 0.25rem 0.5rem;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font-size: var(--text-sm);
  text-align: start;
  overflow-wrap: break-word;
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.category-item.selected {
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-selection-strong);
  font-weight: 700;
}

.category-item:active {
  transform: scale(0.97);
}

.price-presets {
  display: flex;
  flex-wrap: wrap;
  gap: 0.375rem;
  margin-block-end: 0.625rem;
}

.price-preset-btn {
  min-block-size: 2rem;
  padding: 0.25rem 0.5rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.price-preset-btn.selected {
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-selection-strong);
  font-weight: 700;
}

.price-preset-btn:active {
  transform: scale(0.97);
}

.price-preset-btn:focus-visible,
.view-toggle-btn:focus-visible {
  outline: 2px solid var(--color-selection);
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
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.field-item :deep(.el-input__wrapper),
.field-item :deep(.el-select__wrapper),
.toolbar-field :deep(.el-select__wrapper) {
  min-block-size: 2.25rem;
}

.reset-button {
  justify-self: start;
}

.result-panel {
  min-inline-size: 0;
}

.toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.625rem;
  margin-block-end: 1.25rem;
}

.filter-open {
  display: none;
}

.total-text {
  margin-inline-end: auto;
  color: var(--text-secondary);
  font-size: 0.875rem;
  font-variant-numeric: tabular-nums;
}

.toolbar-field {
  inline-size: 7.5rem;
  min-inline-size: 0;
}

.view-toggle {
  display: inline-flex;
  align-items: center;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  overflow: hidden;
}

.view-toggle-btn {
  display: inline-grid;
  place-items: center;
  min-inline-size: 2.375rem;
  min-block-size: 2.375rem;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition:
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.view-toggle-btn + .view-toggle-btn {
  border-inline-start: 1px solid var(--border-color);
}

.view-toggle-btn.active {
  background: var(--color-selection-soft);
  box-shadow: inset 0 0 0 2px var(--color-selection-ring);
  color: var(--color-selection-strong);
}

.active-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
  margin-block-end: 1rem;
}

.filter-chip {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  min-block-size: 2rem;
  padding: 0.25rem 0.625rem;
  border: 1px solid var(--color-selection);
  border-radius: var(--radius-sm);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 2px var(--color-selection-ring);
  color: var(--color-selection-strong);
  font-size: var(--text-xs);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  transition: transform var(--dur-press) var(--ease-out), opacity var(--dur-fast) ease;
}

.filter-chip:active {
  transform: scale(0.97);
}

.chip-close {
  font-size: var(--text-sm);
  line-height: 1;
}

.clear-chips {
  min-block-size: 2rem;
  padding: 0.25rem 0.5rem;
  border: 0;
  background: transparent;
  color: var(--text-muted);
  font-size: var(--text-xs);
  transition: color var(--dur-fast) ease;
}

.device-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 15rem), 1fr));
  gap: 1rem;
  list-style: none;
}

.device-grid.list-mode {
  grid-template-columns: minmax(0, 1fr);
}

.skeleton-card {
  aspect-ratio: 3 / 4;
  border-radius: var(--radius-lg);
  background: var(--bg-surface-muted);
}

.device-grid.list-mode .skeleton-card {
  aspect-ratio: auto;
  min-block-size: 7rem;
}

.empty-state {
  display: grid;
  justify-items: center;
  gap: 1rem;
  padding: 4rem 1rem;
  color: var(--text-muted);
}

.list-pagination {
  margin-block-start: 1.5rem;
  max-inline-size: 100%;
  overflow-x: auto;
  overscroll-behavior: contain;
}

@media (max-width: 60rem) {
  .list-layout {
    grid-template-columns: minmax(0, 1fr);
  }

  .filter-open {
    display: inline-flex;
    align-items: center;
  }

  .filter-mask {
    position: fixed;
    inset: 0;
    z-index: 120;
    display: block;
    background: rgb(0 0 0 / 45%);
    opacity: 0;
    overflow: hidden;
    overscroll-behavior: contain;
    touch-action: none;
    pointer-events: none;
    transition: opacity var(--dur-fast) ease;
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
    inline-size: min(20rem, 85%);
    max-block-size: none;
    border-radius: 0;
    transform: translateX(-105%);
    transition: transform 160ms var(--ease-drawer);
  }

  .filter-panel.open {
    transform: translateX(0);
    transition-duration: var(--dur-normal);
  }

  .filter-drawer-head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 0.5rem;
  }

  .drawer-title {
    font-size: 1rem;
  }

  .drawer-close {
    min-inline-size: 2rem;
    min-block-size: 2rem;
    padding: 0.25rem;
    border: 1px solid var(--border-color);
    border-radius: var(--radius-sm);
    background: var(--bg-surface);
    color: var(--text-primary);
    font-size: 1.125rem;
    line-height: 1;
    transition:
      transform var(--dur-press) var(--ease-out),
      border-color var(--dur-fast) ease;
  }

  .drawer-close:active {
    transform: scale(0.97);
  }
}

@media (max-width: 40rem) {
  .view-toggle {
    display: none;
  }
}

@media (hover: hover) and (pointer: fine) {
  .category-item:hover:not(.selected),
  .price-preset-btn:hover:not(.selected) {
    background: var(--bg-surface-muted);
    color: var(--text-primary);
  }

  .view-toggle-btn:hover:not(.active) {
    background: var(--bg-surface-muted);
    color: var(--text-primary);
  }
}

@media (pointer: coarse) {
  .category-item,
  .drawer-close,
  .reset-button,
  .filter-open,
  .direction-button,
  .empty-state button {
    min-block-size: 2.75rem;
  }

  .field-item input,
  .field-item select,
  .toolbar-field input,
  .toolbar-field select {
    min-block-size: 2.75rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .filter-panel {
    transition: none;
  }

  .category-item,
  .price-preset-btn,
  .drawer-close {
    transition-property: background-color, border-color, color;
  }

  .category-item:active,
  .price-preset-btn:active,
  .drawer-close:active {
    transform: none;
  }
}
</style>