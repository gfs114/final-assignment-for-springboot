<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Check, CircleCheck, Picture, Plus, Search } from '@element-plus/icons-vue'
import GlassSurface from '../../components/layout/GlassSurface.vue'
import { compareDevices, getDeviceById, pageDevices } from '../../api/device.js'
import {
  addToCompare,
  clearCompare,
  compareIds,
  compareList,
  removeFromCompare
} from '../../utils/compare.js'
import { formatPrice, formatSkuLabel, normalizeAssetUrl } from '../../utils/format.js'

const HIGHLIGHT_BEST_KEY = 'compareHighlightBest'
const METRIC_KEYWORDS = {
  lower: ['重量', '厚度', '价格', '功耗', '制程'],
  higher: ['电池', '容量', '内存', '存储', '显存', '刷新率', '亮度', '像素', '续航', '核心', '频率', '缓存']
}
// 只有单位和字段语义一起匹配才比较，插孔、振膜等尺寸不参与厚度评选。
const METRIC_RULES = [
  [/重量|重约|机重|净重/, ['g', 'kg', '克'], 'lower'],
  [/厚度|机厚/, ['mm', '毫米'], 'lower'],
  [/功耗|耗电/, ['w', '瓦'], 'lower'],
  [/价格|售价/, ['¥', '￥', '元'], 'lower'],
  [/制程/, ['nm'], 'lower'],
  [/电池|电量|容量/, ['mah', 'wh'], 'higher'],
  [/内存|存储|显存|容量|缓存/, ['gb', 'tb', 'mb'], 'higher'],
  [/刷新率|频率|主频|采样率/, ['hz', 'khz', 'mhz', 'ghz'], 'higher'],
  [/亮度/, ['nit', 'nits', '尼特'], 'higher'],
  [/续航|使用时长/, ['小时', 'h'], 'higher'],
  [/核心|流处理器/, ['核', '流处理器'], 'higher'],
  [/算力/, ['tops'], 'higher'],
  [/像素|主摄|摄像头/, ['像素', '万像素', 'mp'], 'higher']
]

function readHighlightBest() {
  try {
    const raw = localStorage.getItem(HIGHLIGHT_BEST_KEY)
    if (raw == null) return true
    const parsed = JSON.parse(raw)
    if (typeof parsed === 'boolean') return parsed
    localStorage.removeItem(HIGHLIGHT_BEST_KEY)
    return true
  } catch {
    try {
      localStorage.removeItem(HIGHLIGHT_BEST_KEY)
    } catch {
    }
    return true
  }
}

// 结合提取出的物理单位与规格名称共同判定优劣方向，防止“重量/电池”“频率/功耗”等复合字段把更大重量或更高功耗标为最优
function resolveMetricDirection(key, unit) {
  if (!key) return null
  if (/型号|特色|类型|架构|连接|说明|描述|基带/.test(key)) return null
  if (unit) {
    const rule = METRIC_RULES.find(([field, units]) => field.test(key) && units.includes(unit))
    return rule?.[2] ?? null
  }
  if (/处理器|芯片|显卡/.test(key)) return null
  if (key.includes('/')) return null
  if (METRIC_KEYWORDS.lower.some((word) => key.includes(word))) return 'lower'
  if (METRIC_KEYWORDS.higher.some((word) => key.includes(word))) return 'higher'
  return null
}

function parseMetricValue(raw) {
  if (raw == null) return null
  const text = String(raw).trim()
  if (!text || text === '暂无') return null
  // 多个数值通常是范围或复合规格，不能只按第一个数字评优。
  if (text.match(/\d[\d,.]*/g)?.length !== 1) return null
  const match = text.match(/([¥￥])?\s*((?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?)\s*([a-zA-Z%℃Ωω\u4e00-\u9fa5]*)/)
  if (!match) return null
  const prefixUnit = match[1] || ''
  const value = Number(match[2].replace(/,/g, ''))
  if (!Number.isFinite(value)) return null
  const suffixUnit = (match[3] || '').trim()
  const unit = (suffixUnit || prefixUnit).toLowerCase()
  return { value, unit }
}

const route = useRoute()
const router = useRouter()

const devices = ref([])
const specKeys = ref([])
const category = ref('')
const loading = ref(false)
const loadFailed = ref(false)
const errorMessage = ref('')
const onlyDiff = ref(false)
const highlightBest = ref(readHighlightBest())
const failedImages = ref(new Set())
const dialogVisible = ref(false)
const dialogKeyword = ref('')
const dialogList = ref([])
const dialogLoading = ref(false)

let requestSeq = 0
let dialogSeq = 0

const urlIds = computed(() => parseIds(route.query.ids))
const canAdd = computed(() => {
  if (loading.value || urlIds.value.length >= 4) return false
  if (urlIds.value.length === 0) return true
  if (loadFailed.value) return false
  return Boolean(category.value)
})
const hasSkuComparison = computed(() => (
  devices.value.some((item) => Array.isArray(item.skus) && item.skus.length > 0)
))
const hasSkuDiff = computed(() => {
  if (!hasSkuComparison.value) return false
  return new Set(devices.value.map((item) => skuSignature(item))).size > 1
})
const showSkuRow = computed(() => hasSkuComparison.value && (!onlyDiff.value || hasSkuDiff.value))
const totalCompareRows = computed(() => (
  specKeys.value.length + (hasSkuComparison.value ? 1 : 0)
))
const diffCount = computed(() => (
  specKeys.value.filter((key) => hasDiff(key)).length + (hasSkuDiff.value ? 1 : 0)
))
const visibleKeys = computed(() => {
  if (!onlyDiff.value) return specKeys.value
  return specKeys.value.filter((key) => hasDiff(key))
})

// 计算每个数值规格行的最优设备集合：仅当所有对比机型都能解析出数值、单位完全一致、方向明确且存在差异时才标注最优项
const bestCellsMap = computed(() => {
  const map = new Map()
  if (!highlightBest.value || devices.value.length < 2) return map
  for (const key of specKeys.value) {
    const parsedList = devices.value.map((item) => ({
      id: item.id,
      metric: parseMetricValue(specValue(item, key))
    }))
    if (parsedList.some((entry) => !entry.metric)) continue
    const units = new Set(parsedList.map((entry) => entry.metric.unit))
    if (units.size !== 1) continue
    const unit = parsedList[0].metric.unit
    const direction = resolveMetricDirection(key, unit)
    if (!direction) continue
    const numbers = parsedList.map((entry) => entry.metric.value)
    const maxVal = Math.max(...numbers)
    const minVal = Math.min(...numbers)
    if (maxVal === minVal) continue
    const targetVal = direction === 'higher' ? maxVal : minVal
    const winners = new Set(
      parsedList.filter((entry) => entry.metric.value === targetVal).map((entry) => entry.id)
    )
    if (winners.size) map.set(key, winners)
  }
  return map
})

function isBestCell(key, deviceId) {
  return Boolean(bestCellsMap.value.get(key)?.has(deviceId))
}

watch(highlightBest, (value) => {
  try {
    localStorage.setItem(HIGHLIGHT_BEST_KEY, JSON.stringify(Boolean(value)))
  } catch {
  }
})

function skuSignature(device) {
  const list = device.skus || []
  if (!list.length) return formatPrice(device.price, device.priceValue)
  return list.map((sku) => `${formatSkuLabel(sku)}:${formatPrice(sku.price, sku.priceValue)}`).join('|')
}

function parseIds(value) {
  if (typeof value !== 'string' || !value) return []
  return value
    .split(',')
    .map((item) => item.trim())
    .filter((item) => /^\d+$/.test(item))
    .map((item) => Number(item))
    .filter((item, index, list) => list.indexOf(item) === index)
    .slice(0, 4)
}

function specValue(device, key) {
  const value = device.specs?.[key]
  return value == null || value === '' ? '暂无' : value
}

function hasDiff(key) {
  const values = devices.value.map((item) => specValue(item, key))
  return new Set(values).size > 1
}

function detailPath(device) {
  return `/device/${encodeURIComponent(device.slug || '')}`
}

function resetResult() {
  devices.value = []
  specKeys.value = []
  category.value = ''
}

function syncLocal() {
  const list = devices.value
  const same = list.length === compareList.value.length
    && list.every((item, index) => compareList.value[index]?.id === item.id)
  if (same) return
  clearCompare()
  for (const item of list) addToCompare(item)
}

async function load() {
  const seq = ++requestSeq
  const raw = route.query.ids
  if (raw == null || raw === '') {
    loadFailed.value = false
    loading.value = false
    resetResult()
    if (compareIds.value.length) {
      router.replace({ path: '/compare', query: { ids: compareIds.value.join(',') } })
    }
    return
  }
  const ids = parseIds(raw)
  if (!ids.length) {
    loadFailed.value = false
    loading.value = false
    resetResult()
    return
  }
  loading.value = true
  loadFailed.value = false
  errorMessage.value = ''
  failedImages.value = new Set()
  try {
    if (ids.length >= 2) {
      const data = await compareDevices(ids)
      if (seq !== requestSeq) return
      devices.value = data?.devices || []
      specKeys.value = data?.specKeys || []
      category.value = data?.category || devices.value[0]?.category || ''
    } else {
      const data = await getDeviceById(ids[0])
      if (seq !== requestSeq) return
      devices.value = data ? [data] : []
      specKeys.value = []
      category.value = data?.category || ''
    }
    if (seq !== requestSeq) return
    syncLocal()
  } catch (error) {
    if (seq !== requestSeq) return
    resetResult()
    loadFailed.value = true
    errorMessage.value = error?.response?.data?.message || '对比数据加载失败，请检查网络后重试'
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

watch(() => route.query.ids, load, { immediate: true })

onBeforeUnmount(() => {
  requestSeq += 1
  dialogSeq += 1
})

function updateUrl(ids) {
  const query = ids.length ? { ids: ids.join(',') } : {}
  router.replace({ path: '/compare', query })
}

function removeDevice(id) {
  removeFromCompare(id)
  updateUrl(urlIds.value.filter((item) => item !== id))
}

function clearAll() {
  clearCompare()
  updateUrl([])
}

async function copyCompareLink() {
  const url = window.location.href
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(url)
    } else {
      const textarea = document.createElement('textarea')
      textarea.value = url
      textarea.style.position = 'fixed'
      textarea.style.opacity = '0'
      document.body.appendChild(textarea)
      textarea.select()
      document.execCommand('copy')
      document.body.removeChild(textarea)
    }
    ElMessage.success('已复制对比链接')
  } catch {
    ElMessage.error('复制失败，请手动复制浏览器地址栏链接')
  }
}

function isPicked(id) {
  return urlIds.value.includes(id)
}

function addDevice(device) {
  if (!canAdd.value || isPicked(device.id)) return
  if (category.value && device.category !== category.value) {
    ElMessage.warning('仅支持同品类设备对比')
    return
  }
  if (!addToCompare(device)) return
  dialogVisible.value = false
  updateUrl([...urlIds.value, device.id])
}

function openDialog() {
  if (!canAdd.value) return
  dialogVisible.value = true
  dialogKeyword.value = ''
  searchDialog()
}

async function searchDialog() {
  const seq = ++dialogSeq
  dialogLoading.value = true
  const query = {
    pageNum: 1,
    pageSize: 10,
    orderBy: 'released',
    isAsc: false
  }
  if (category.value) query.category = category.value
  const keyword = dialogKeyword.value.trim().slice(0, 50)
  if (keyword) query.keyword = keyword
  try {
    const data = await pageDevices(query)
    if (seq !== dialogSeq) return
    dialogList.value = data?.records || []
  } catch {
    if (seq !== dialogSeq) return
    dialogList.value = []
  } finally {
    if (seq === dialogSeq) dialogLoading.value = false
  }
}

function onImageError(id) {
  const next = new Set(failedImages.value)
  next.add(id)
  failedImages.value = next
}
</script>

<template>
  <div class="page-container compare-page">
    <div class="section-header">
      <h1>参数对比</h1>
    </div>
    <div class="compare-toolbar">
      <div class="diff-switch">
        <span class="switch-item">
          <input id="only-diff" v-model="onlyDiff" type="checkbox">
          <label for="only-diff">仅看不同</label>
        </span>
        <span class="switch-item">
          <input id="highlight-best" v-model="highlightBest" type="checkbox">
          <label for="highlight-best">标出最优项</label>
        </span>
        <span v-if="devices.length >= 2 && totalCompareRows" class="diff-summary">
          共 {{ totalCompareRows }} 项参数，{{ diffCount }} 项存在差异
        </span>
      </div>
      <button
        type="button"
        class="secondary-action"
        :disabled="devices.length < 2"
        @click="copyCompareLink"
      >复制对比链接</button>
      <button
        type="button"
        class="secondary-action"
        :disabled="!canAdd"
        @click="openDialog"
      >添加机型</button>
      <button
        type="button"
        class="secondary-action"
        :disabled="!urlIds.length"
        @click="clearAll"
      >清空对比</button>
    </div>

    <div v-if="loading" class="compare-skeleton" aria-hidden="true"></div>
    <div v-else-if="loadFailed" class="load-error">
      <p>{{ errorMessage }}</p>
      <div class="load-error-actions">
        <button type="button" class="secondary-action" @click="load">重新加载</button>
        <button type="button" class="secondary-action" @click="clearAll">清空对比</button>
      </div>
    </div>
    <template v-else>
      <div v-if="devices.length < 2" class="slot-grid">
        <article v-for="item in devices" :key="item.id" class="slot-card">
          <div class="slot-media">
            <img
              v-if="item.image && !failedImages.has(item.id)"
              class="product-stage-img"
              :src="normalizeAssetUrl(item.image)"
              :alt="item.name"
              @error="onImageError(item.id)"
            >
            <span v-else class="media-fallback">暂无图片</span>
          </div>
          <h2 class="slot-name">
            <router-link :to="detailPath(item)">{{ item.name }}</router-link>
          </h2>
          <p class="slot-price">{{ formatPrice(item.price, item.priceValue) }}</p>
          <button
            type="button"
            class="secondary-action"
            :aria-label="`移除 ${item.name}`"
            @click="removeDevice(item.id)"
          >移除</button>
        </article>
        <button
          v-for="n in 2 - devices.length"
          :key="`empty-${n}`"
          type="button"
          class="slot-card slot-empty"
          :disabled="!canAdd"
          @click="openDialog"
        >
          <span class="slot-plus" aria-hidden="true">+</span>
          <span>添加机型</span>
        </button>
      </div>

      <div
        v-else
        class="matrix-wrap"
        tabindex="0"
        role="region"
        aria-label="设备参数对比矩阵，可横向滚动"
      >
        <table class="compare-table">
          <caption class="visually-hidden">设备参数对比矩阵</caption>
          <thead>
            <tr>
              <th scope="col" class="row-head head-corner">参数</th>
              <th v-for="item in devices" :key="item.id" scope="col" class="device-head">
                <div class="head-media">
                  <img
                    v-if="item.image && !failedImages.has(item.id)"
                    class="product-stage-img"
                    :src="normalizeAssetUrl(item.image)"
                    :alt="item.name"
                    @error="onImageError(item.id)"
                  >
                  <span v-else class="media-fallback">暂无图片</span>
                </div>
                <router-link class="head-name" :to="detailPath(item)">{{ item.name }}</router-link>
                <span class="head-price">{{ formatPrice(item.price, item.priceValue) }}</span>
                <span v-if="item.released" class="head-meta">{{ item.released }}</span>
                <button
                  type="button"
                  class="head-remove"
                  :aria-label="`移除 ${item.name}`"
                  @click="removeDevice(item.id)"
                >移除</button>
              </th>
            </tr>
          </thead>
          <tbody>
            <tr v-if="showSkuRow" :class="{ diff: hasSkuDiff }">
              <th scope="row" class="row-head">版本报价</th>
              <td v-for="item in devices" :key="item.id">
                <ul v-if="item.skus?.length" class="compare-sku-list">
                  <li v-for="(sku, idx) in item.skus" :key="sku.id ?? idx">
                    <span class="compare-sku-label">{{ formatSkuLabel(sku) }}</span>
                    <span class="compare-sku-price">{{ formatPrice(sku.price, sku.priceValue) }}</span>
                  </li>
                </ul>
                <span v-else>{{ formatPrice(item.price, item.priceValue) }}</span>
              </td>
            </tr>
            <tr v-for="key in visibleKeys" :key="key" :class="{ diff: hasDiff(key) }">
              <th scope="row" class="row-head">{{ key }}</th>
              <td
                v-for="item in devices"
                :key="item.id"
                :class="{ 'is-best': isBestCell(key, item.id) }"
              >
                <span class="spec-cell-value">
                  <span>{{ specValue(item, key) }}</span>
                  <template v-if="isBestCell(key, item.id)">
                    <el-icon class="best-icon" aria-hidden="true"><CircleCheck /></el-icon>
                    <span class="visually-hidden">（最优）</span>
                  </template>
                </span>
              </td>
            </tr>
            <tr v-if="!showSkuRow && !visibleKeys.length">
              <td :colspan="devices.length + 1" class="matrix-empty">
                {{ onlyDiff && (specKeys.length || hasSkuComparison) ? '各设备参数完全一致' : '暂无规格数据' }}
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>

    <el-dialog
      v-model="dialogVisible"
      class="compare-dialog"
      modal-class="compare-overlay"
      width="min(34rem, 94vw)"
      align-center
      destroy-on-close
    >
      <template #header="{ titleId }">
        <h2 :id="titleId" class="dialog-title">添加对比机型</h2>
      </template>
      <GlassSurface panel />
      <form class="dialog-search" @submit.prevent="searchDialog">
        <label class="visually-hidden" for="compare-keyword">搜索设备</label>
        <el-input
          id="compare-keyword"
          v-model="dialogKeyword"
          :prefix-icon="Search"
          clearable
          maxlength="50"
          placeholder="搜索设备名称"
          @clear="searchDialog"
          @keydown.enter.prevent="searchDialog"
        />
        <button type="submit" class="secondary-action dialog-search-btn">搜索</button>
      </form>
      <p v-if="dialogLoading" class="dialog-tip" role="status">正在加载</p>
      <ul v-else-if="dialogList.length" class="dialog-list" aria-label="可选机型">
        <li v-for="item in dialogList" :key="item.id">
          <span class="dialog-thumb" aria-hidden="true">
            <img
              v-if="item.image && !failedImages.has(item.id)"
              :src="normalizeAssetUrl(item.image)"
              alt=""
              loading="lazy"
              @error="onImageError(item.id)"
            >
            <el-icon v-else><Picture /></el-icon>
          </span>
          <div class="dialog-info">
            <span class="dialog-name">{{ item.name }}</span>
            <span class="dialog-price">{{ formatPrice(item.price, item.priceValue) }}</span>
          </div>
          <button
            type="button"
            class="dialog-add"
            :aria-label="(isPicked(item.id) ? '已添加 ' : '添加 ') + item.name"
            :disabled="isPicked(item.id) || !canAdd"
            @click="addDevice(item)"
          >
            <el-icon aria-hidden="true"><Check v-if="isPicked(item.id)" /><Plus v-else /></el-icon>
            {{ isPicked(item.id) ? '已添加' : '添加' }}
          </button>
        </li>
      </ul>
      <p v-else class="dialog-tip" role="status">未找到可添加的设备</p>
    </el-dialog>
  </div>
</template>

<style scoped>
.compare-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem;
  margin-block-end: 1.5rem;
}

.diff-switch {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem 1rem;
  margin-inline-end: auto;
  color: var(--text-secondary);
  font-size: var(--text-sm);
}

.switch-item {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
}

.diff-summary {
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.diff-switch input {
  inline-size: 1rem;
  block-size: 1rem;
  margin: 0;
}

.diff-switch input:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.slot-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 14rem), 1fr));
  gap: 1rem;
}

.slot-card {
  display: grid;
  gap: 0.625rem;
  justify-items: start;
  min-inline-size: 0;
  padding: 1rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
}

.slot-media {
  position: relative;
  display: block;
  inline-size: 100%;
  aspect-ratio: 4 / 3;
  border-radius: var(--radius-md);
  background: var(--bg-image-stage);
  overflow: clip;
}

.slot-media img {
  position: absolute;
  inset: 0.5rem;
  inline-size: calc(100% - 1rem);
  block-size: calc(100% - 1rem);
  border-radius: var(--radius-sm);
  object-fit: contain;
}

.slot-name {
  min-inline-size: 0;
  font-size: var(--text-base);
}

.slot-name a {
  color: var(--text-primary);
  text-decoration: none;
  overflow-wrap: break-word;
}

.slot-price {
  color: var(--color-primary-ink);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  overflow-wrap: break-word;
}

.slot-empty {
  place-content: center;
  justify-items: center;
  min-block-size: 14rem;
  border-style: dashed;
  color: var(--text-muted);
  font-size: 0.9375rem;
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.slot-empty:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.slot-empty:active {
  transform: scale(0.97);
}

.slot-plus {
  font-size: 2rem;
  line-height: 1;
}

.matrix-wrap {
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  overflow-x: auto;
  overscroll-behavior: contain;
}

.compare-table {
  inline-size: 100%;
  min-inline-size: 36rem;
  border-collapse: separate;
  border-spacing: 0;
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.compare-table th,
.compare-table td {
  padding: 0.75rem;
  border-block-end: 1px solid var(--border-subtle);
  text-align: start;
  vertical-align: top;
  overflow-wrap: break-word;
}

.row-head {
  position: sticky;
  inset-inline-start: 0;
  z-index: 2;
  inline-size: 10rem;
  min-inline-size: 8rem;
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-weight: 500;
}

.head-corner {
  z-index: 3;
  vertical-align: bottom;
}

.device-head {
  min-inline-size: 11rem;
  font-weight: 400;
}

.head-media {
  position: relative;
  display: block;
  inline-size: 7rem;
  max-inline-size: 100%;
  aspect-ratio: 1 / 1;
  margin-block-end: 0.625rem;
  border-radius: var(--radius-md);
  background: var(--bg-image-stage);
  overflow: clip;
}

.head-media img {
  position: absolute;
  inset: 0.375rem;
  inline-size: calc(100% - 0.75rem);
  block-size: calc(100% - 0.75rem);
  border-radius: var(--radius-sm);
  object-fit: contain;
}

.head-name {
  display: block;
  margin-block-end: 0.375rem;
  color: var(--text-primary);
  font-weight: 600;
  text-decoration: none;
  overflow-wrap: break-word;
  transition: color var(--dur-fast) ease;
}

.head-price {
  display: block;
  color: var(--color-primary-ink);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.head-meta {
  display: block;
  margin-block-start: 0.25rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.head-remove {
  margin-block-start: 0.5rem;
  min-inline-size: 3rem;
  min-block-size: 1.75rem;
  padding: 0.125rem 0.625rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: 0.8125rem;
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.head-remove:active {
  transform: scale(0.97);
}

.compare-table tr.diff td,
.compare-table tr.diff .row-head {
  background: var(--color-diff-bg);
}

.compare-table td.is-best {
  color: var(--color-success);
  font-weight: 700;
}

.spec-cell-value {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
}

.best-icon {
  flex: none;
  color: var(--color-success);
  font-size: 0.95rem;
}

.compare-sku-list {
  display: grid;
  gap: 0.35rem;
  list-style: none;
}

.compare-sku-list li {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.25rem 0.625rem;
  padding-block-end: 0.25rem;
  border-block-end: 1px dashed var(--border-subtle);
  font-size: var(--text-xs);
}

.compare-sku-list li:last-child {
  padding-block-end: 0;
  border-block-end: 0;
}

.compare-sku-label {
  color: var(--text-secondary);
  overflow-wrap: break-word;
}

.compare-sku-price {
  color: var(--color-primary-ink);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.matrix-empty {
  padding: 2rem 1rem;
  color: var(--text-muted);
  text-align: center;
}

.media-fallback {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  padding: 0.25rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.compare-skeleton {
  aspect-ratio: 16 / 7;
  border-radius: var(--radius-lg);
  background: var(--bg-surface-muted);
}

.load-error {
  display: grid;
  justify-items: center;
  gap: 1rem;
  padding: 4rem 1rem;
  color: var(--text-muted);
}

.load-error-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 0.75rem;
}

:deep(.compare-overlay) {
  background: light-dark(rgb(25 31 45 / 26%), rgb(4 6 12 / 46%));
}

:deep(.compare-dialog) {
  --el-dialog-bg-color: transparent;
  --el-dialog-box-shadow: none;
  --el-dialog-padding-primary: clamp(1rem, 4vw, 1.5rem);
  --picker-ink: light-dark(#171d28, #fafbff);
  --picker-muted: light-dark(#414e60, #d0d9e7);
  --picker-line: light-dark(rgb(34 53 82 / 13%), rgb(255 255 255 / 16%));
  --picker-fill: light-dark(rgb(255 255 255 / 48%), rgb(255 255 255 / 10%));
  isolation: isolate;
  border-radius: 30px;
  display: flex;
  flex-direction: column;
  block-size: min(34rem, 100dvh - 2rem);
}

.compare-dialog .glass-panel {
  --glass-tint: light-dark(rgb(247 250 255 / 64%), rgb(20 24 34 / 70%));
}

.compare-dialog .glass-panel:not(:has(svg)) {
  --glass-tint: light-dark(rgb(247 250 255 / 88%), rgb(20 24 34 / 90%));
}

:deep(.compare-dialog .el-dialog__header) {
  padding-block-end: 0.75rem;
  padding-inline-end: 3rem;
}

.dialog-title {
  display: flex;
  align-items: center;
  min-block-size: 2.75rem;
  font-size: 1.25rem;
  color: var(--picker-ink);
}

:deep(.compare-dialog .el-dialog__headerbtn) {
  inset: var(--el-dialog-padding-primary) var(--el-dialog-padding-primary) auto auto;
  width: 2.75rem;
  height: 2.75rem;
  border-radius: 50%;
  background: var(--picker-fill);
  box-shadow: inset 0 0 0 1px var(--picker-line);
}

:deep(.compare-dialog .el-dialog__close) {
  color: var(--picker-ink);
  font-size: 1.125rem;
}

:deep(.compare-dialog .el-dialog__headerbtn:focus-visible) {
  outline: 2px solid var(--color-selection);
}

/* 只滚动结果列表，避免搜索和加载时弹窗高度变化、反复生成折射贴图。 */
:deep(.compare-dialog .el-dialog__body) {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-block-size: 0;
  color: var(--picker-ink);
}

.dialog-search {
  display: flex;
  flex: none;
  gap: 0.5rem;
  margin-block-end: 0.75rem;
}

.dialog-search :deep(.el-input) {
  --el-input-bg-color: var(--picker-fill);
  --el-input-border-color: var(--picker-line);
  --el-input-text-color: var(--picker-ink);
  --el-input-placeholder-color: var(--picker-muted);
  --el-input-icon-color: var(--picker-muted);
  --el-input-focus-border-color: var(--color-selection);
  flex: 1;
  min-inline-size: 0;
}

.dialog-search :deep(.el-input__wrapper) {
  min-block-size: 2.75rem;
  padding-inline: 0.875rem;
  border-radius: 2rem;
}

.dialog-search-btn {
  flex: none;
  border: 0;
  border-radius: 2rem;
  background: light-dark(#195e84, #a6dfff);
  color: light-dark(#fff, #10273a);
  box-shadow: inset 0 1px 2px rgb(255 255 255 / 32%);
}

.dialog-list {
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  list-style: none;
  border-radius: 1rem;
}

.dialog-list li {
  display: flex;
  align-items: center;
  gap: clamp(0.5rem, 2vw, 0.875rem);
  padding: 0.625rem 0.375rem;
}

.dialog-list li + li {
  border-block-start: 1px solid var(--picker-line);
}

.dialog-thumb {
  display: grid;
  place-items: center;
  flex: none;
  width: 2.75rem;
  height: 2.75rem;
  padding: 0.25rem;
  border-radius: 0.875rem;
  background: light-dark(rgb(255 255 255 / 70%), rgb(255 255 255 / 18%));
  box-shadow: inset 0 0 0 1px var(--picker-line);
  box-sizing: border-box;
}

.dialog-thumb img {
  width: 2.25rem;
  height: 2.25rem;
  object-fit: contain;
}

.dialog-info {
  flex: 1;
  min-inline-size: 0;
  overflow-wrap: anywhere;
}

.dialog-name {
  font-weight: 600;
}

.dialog-price {
  display: block;
  color: var(--picker-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.dialog-add {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.25rem;
  flex: none;
  min-inline-size: 4.75rem;
  min-block-size: 2.25rem;
  padding: 0.25rem 0.5rem;
  border: 1px solid var(--picker-line);
  border-radius: 2rem;
  background: var(--picker-fill);
  color: var(--picker-ink);
  font-size: var(--text-xs);
  font-weight: 600;
  transition:
    transform var(--dur-press) var(--ease-out),
    background-color var(--dur-fast) ease;
}

.dialog-add:disabled {
  background: transparent;
  border-color: transparent;
  color: var(--picker-muted);
  cursor: not-allowed;
}

.dialog-add:active:not(:disabled) {
  transform: scale(0.97);
}

.dialog-tip {
  margin-block: auto;
  color: var(--picker-muted);
  font-size: var(--text-sm);
  text-align: center;
}

@media (max-height: 26rem) {
  :deep(.compare-dialog) {
    --el-dialog-padding-primary: 0.875rem;
    block-size: calc(100dvh - 1rem);
  }

  :deep(.compare-dialog .el-dialog__header) {
    padding-block-end: 0.5rem;
  }

  .dialog-search { margin-block-end: 0.25rem; }
}

@media (forced-colors: active) {
  :deep(.compare-dialog),
  .dialog-search-btn { outline: 1px solid ButtonText; }
}

@media (hover: hover) and (pointer: fine) {
  .slot-empty:hover:not(:disabled) {
    border-color: var(--color-primary);
    color: var(--color-primary-ink);
  }

  .head-name:hover {
    color: var(--color-primary-ink);
  }

  .head-remove:hover {
    border-color: var(--color-danger);
    color: var(--color-primary-ink);
  }

  .dialog-search-btn:hover:not(:disabled) {
    background: light-dark(#124e70, #c4ebff);
  }

  .dialog-add:hover:not(:disabled),
  :deep(.compare-dialog .el-dialog__headerbtn:hover) {
    background: color-mix(in srgb, var(--color-selection) 20%, var(--picker-fill));
  }
}

@media (pointer: coarse) {
  .compare-toolbar button,
  .head-remove,
  .dialog-add {
    min-block-size: 2.75rem;
  }

  .diff-switch label {
    display: inline-flex;
    align-items: center;
    min-block-size: 2.75rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .slot-empty,
  .head-remove,
  .dialog-add {
    transition-property: background-color, border-color, color, opacity;
  }

  .slot-empty:active,
  .head-remove:active,
  .dialog-add:active:not(:disabled) {
    transform: none;
  }
}
</style>
