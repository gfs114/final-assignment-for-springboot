<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Check, CircleCheck, Close, Download, Link, Picture, Plus, Search } from '@element-plus/icons-vue'
import { theme } from '../../utils/theme.js'
import { downloadComparison } from '../../utils/comparisonImage.js'
import GlassSurface from '../../components/layout/GlassSurface.vue'
import { compareDevices, getDeviceById, pageDevices } from '../../api/device.js'
import {
  addToCompare,
  clearCompare,
  compareIds,
  compareList,
  parseCompareIds,
  removeFromCompare,
  syncCompareUrl
} from '../../utils/compare.js'
import { DEVICE_KEYWORD_LIMIT, formatPrice, formatSkuLabel, normalizeAssetUrl, normalizeDeviceKeyword } from '../../utils/format.js'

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
const exporting = ref(false)
const failedImages = ref(new Set())
const dialogVisible = ref(false)
const dialogKeyword = ref('')
const dialogList = ref([])
const dialogLoading = ref(false)

let requestSeq = 0
let dialogSeq = 0

const urlIds = computed(() => parseCompareIds(route.query.ids))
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

const emptyMessage = computed(() => (
  onlyDiff.value && totalCompareRows.value ? '各设备参数完全一致' : '暂无规格数据'
))

// 表格与长图复用同一份已筛选数据，报价、差异行和并列最优项只判定一次。
const comparisonRows = computed(() => {
  const rows = visibleKeys.value.map((key) => ({
    id: 'spec:' + key,
    label: key,
    diff: hasDiff(key),
    cells: devices.value.map((item) => ({
      id: item.id,
      value: String(specValue(item, key)),
      best: Boolean(bestCellsMap.value.get(key)?.has(item.id))
    }))
  }))
  if (showSkuRow.value) {
    rows.unshift({
      id: 'sku',
      label: '版本报价',
      diff: hasSkuDiff.value,
      cells: devices.value.map((item) => ({
        id: item.id,
        value: formatPrice(item.price, item.priceValue),
        offers: item.skus?.map((sku) => ({
          label: formatSkuLabel(sku),
          price: formatPrice(sku.price, sku.priceValue)
        }))
      }))
    })
  }
  return rows
})

async function exportImage() {
  if (exporting.value || loading.value || devices.value.length < 2) return
  exporting.value = true
  try {
    // 在图片异步加载前固定本次对比，防止切换机型后新旧列错位。
    await downloadComparison({
      products: devices.value.map((item) => ({
        name: item.name,
        price: formatPrice(item.price, item.priceValue),
        released: item.released,
        image: item.image ? normalizeAssetUrl(item.image) : ''
      })),
      rows: comparisonRows.value,
      emptyMessage: emptyMessage.value,
      dark: theme.value === 'dark'
    })
  } catch {
    ElMessage.error('长图生成失败，请减少对比机型后重试')
  } finally {
    exporting.value = false
  }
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
      syncCompareUrl(router)
    }
    return
  }
  const ids = urlIds.value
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

function removeDevice(id) {
  removeFromCompare(id)
  syncCompareUrl(router)
}

function clearAll() {
  clearCompare()
  syncCompareUrl(router)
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
  syncCompareUrl(router)
}

function openDialog() {
  if (!canAdd.value) return
  dialogVisible.value = true
  dialogKeyword.value = ''
  searchDialog()
}

// 连续搜索时仅允许最后一次请求更新列表和加载状态。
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
  const keyword = normalizeDeviceKeyword(dialogKeyword.value)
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
  <div class="catalog-shell product-page" :class="{ 'is-dark': theme === 'dark' }">
    <div class="page-container compare-page">
      <div class="compare-heading">
        <h1>参数对比</h1>
        <button
          v-if="devices.length >= 2"
          type="button"
          class="primary-action export-image"
          :disabled="exporting || loading"
          :aria-busy="exporting"
          @click="exportImage"
        >
          <el-icon aria-hidden="true"><Download /></el-icon>
          {{ exporting ? '生成中…' : '导出长图' }}
        </button>
      </div>

      <div class="compare-toolbar">
        <GlassSurface wide :radius="26" />
        <div v-if="devices.length >= 2" class="diff-switch">
          <label class="switch-item">
            <input id="only-diff" v-model="onlyDiff" type="checkbox">
            仅看不同
          </label>
          <label class="switch-item">
            <input id="highlight-best" v-model="highlightBest" type="checkbox">
            标出最优项
          </label>
          <span v-if="totalCompareRows" class="diff-summary">{{ diffCount }} / {{ totalCompareRows }} 项不同</span>
        </div>
        <span v-else class="slot-count">已选 {{ devices.length }} / 4</span>
        <div class="toolbar-actions">
          <button v-if="devices.length >= 2" type="button" :disabled="loading" @click="copyCompareLink">
            <el-icon aria-hidden="true"><Link /></el-icon>复制对比链接
          </button>
          <button v-if="urlIds.length" type="button" :disabled="loading" @click="clearAll">清空对比</button>
          <button v-if="urlIds.length < 4" type="button" class="add-btn" :disabled="!canAdd" @click="openDialog">
            <el-icon aria-hidden="true"><Plus /></el-icon>添加机型
          </button>
        </div>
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
          <el-icon class="slot-plus" aria-hidden="true"><Plus /></el-icon>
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
        <table class="compare-table" :style="{ '--device-count': devices.length }">
          <caption class="visually-hidden">设备参数对比矩阵</caption>
          <thead>
            <tr>
              <th scope="col" class="row-head head-corner">机型</th>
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
                ><el-icon aria-hidden="true"><Close /></el-icon></button>
              </th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in comparisonRows" :key="row.id" :class="{ diff: row.diff }">
              <th scope="row" class="row-head">{{ row.label }}</th>
              <td v-for="cell in row.cells" :key="cell.id" :class="{ 'is-best': cell.best }">
                <ul v-if="cell.offers?.length" class="compare-sku-list">
                  <li v-for="(offer, idx) in cell.offers" :key="idx">
                    <span class="compare-sku-label">{{ offer.label }}</span>
                    <span class="compare-sku-price">{{ offer.price }}</span>
                  </li>
                </ul>
                <span v-else class="spec-cell-value">
                  <span>{{ cell.value }}</span>
                  <template v-if="cell.best">
                    <el-icon class="best-icon" aria-hidden="true"><CircleCheck /></el-icon>
                    <span class="visually-hidden">（最优）</span>
                  </template>
                </span>
              </td>
            </tr>
            <tr v-if="!comparisonRows.length">
              <td :colspan="devices.length + 1" class="matrix-empty">{{ emptyMessage }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>
    </div>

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
          :maxlength="DEVICE_KEYWORD_LIMIT"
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

<style scoped src="../../assets/catalog-theme.css"></style>
<style scoped>
.compare-page {
  width: var(--product-width);
  padding-inline: var(--page-gutter);
  padding-block: 2rem 6rem;
}

.compare-heading, .compare-toolbar, .diff-switch, .switch-item, .toolbar-actions,
.toolbar-actions button, .load-error-actions {
  display: flex;
  align-items: center;
}

.compare-heading, .compare-toolbar {
  justify-content: space-between;
  gap: 1rem;
}

.compare-heading h1 {
  font-size: clamp(2rem, 1.5rem + 1.4vw, 2.75rem);
  letter-spacing: 0;
}

.compare-toolbar {
  position: sticky;
  top: calc(var(--header-height) + 0.375rem);
  isolation: isolate;
  z-index: 5;
  margin-block: 1.625rem 1.25rem;
  padding: 0.375rem 0.5rem 0.375rem 1.25rem;
  color: var(--alg-text-body);
  font-size: 0.875rem;
  font-weight: 500;
  --glass-tint: var(--alg-glass-sheet);
}

.diff-switch {
  flex-wrap: wrap;
  gap: 0 1.5rem;
}

.diff-summary, .slot-count {
  color: var(--alg-text-2);
  font-size: 0.8125rem;
}

.switch-item {
  position: relative;
  gap: 0.5rem;
  min-height: 2.75rem;
  cursor: pointer;
}

.switch-item input {
  margin: 0;
  appearance: none;
  width: 2.25rem;
  height: 1.375rem;
  padding: 0.1875rem;
  border-radius: 1rem;
  background: var(--alg-control-border);
  cursor: pointer;
  transition: background-color 180ms;
}

.switch-item input::after {
  content: '';
  display: block;
  width: 1rem;
  height: 1rem;
  background: white;
  border-radius: 50%;
  box-shadow: 0 1px 3px rgb(0 0 0 / 18%);
  transition: transform 200ms var(--alg-ease-out);
}

.switch-item input:checked { background: var(--alg-accent); }
.switch-item input:checked::after { transform: translateX(0.875rem); }

.toolbar-actions {
  flex: none;
  gap: 0.25rem;
}

.toolbar-actions button, .head-remove, .slot-empty {
  background: transparent;
  border: 0;
  border-radius: 999px;
  color: inherit;
  transition: transform 120ms var(--alg-ease-out), background-color 160ms, color 160ms;
}

.toolbar-actions button {
  gap: 0.3rem;
  min-height: 2.75rem;
  padding: 0 0.875rem;
  justify-content: center;
}

.toolbar-actions .el-icon { font-size: 1.0625rem; }
.toolbar-actions .add-btn {
  color: var(--alg-accent-ink);
  background: var(--alg-accent-soft);
  font-weight: 600;
}

.toolbar-actions button:active:not(:disabled), .head-remove:active, .slot-empty:active {
  transform: scale(0.97);
}

.slot-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: clamp(0.75rem, 3vw, 2rem);
  margin-block-start: 2.5rem;
}

.slot-card {
  display: grid;
  align-content: start;
  justify-items: center;
  text-align: center;
  gap: 0.75rem;
}

.slot-name {
  font-size: clamp(1rem, 2vw, 1.375rem);
  overflow-wrap: anywhere;
}

.slot-empty {
  align-content: center;
  background: var(--alg-band-alt);
  border-radius: 1.5rem;
  min-height: clamp(14rem, 27vw, 21rem);
  color: var(--alg-accent-ink);
  font-weight: 600;
}

.slot-plus {
  border-radius: 50%;
  width: 3rem;
  height: 3rem;
  background: var(--alg-accent-soft);
  font-size: 1.375rem;
}

.matrix-wrap {
  overflow-x: auto;
  overscroll-behavior-inline: contain;
  scrollbar-width: thin;
  scroll-padding-inline-start: var(--label-width);
  --label-width: clamp(7rem, 13vw, 10rem);
  --column-min: 13rem;
}

.compare-table {
  table-layout: fixed;
  width: 100%;
  min-width: calc(var(--label-width) + var(--column-min) * var(--device-count));
  border-collapse: separate;
  border-spacing: 0;
  color: var(--alg-text-body);
  font-size: 1rem;
  line-height: 1.55;
}

.compare-table th, .compare-table td {
  padding: 1.375rem clamp(0.75rem, 1.5vw, 1.5rem);
  border-bottom: 1px solid var(--alg-hairline);
  text-align: left;
  vertical-align: top;
  overflow-wrap: anywhere;
}

/* 横向滚动时首列必须不透明，才能遮住后方移动的规格文本。 */
.compare-table .row-head {
  position: sticky;
  left: 0;
  z-index: 2;
  width: var(--label-width);
  padding-inline: 0.625rem;
  background: var(--alg-canvas);
  font-weight: 500;
  color: var(--alg-text-2);
}

.compare-table thead th {
  vertical-align: top;
  border-bottom: 2px solid var(--alg-text);
  padding-block: 0.75rem 1.75rem;
}

.compare-table .head-corner { vertical-align: bottom; }

.device-head {
  position: relative;
  font-weight: 400;
}

.head-media, .slot-media {
  isolation: isolate;
  position: relative;
  background: var(--alg-stage);
  border-radius: 1.25rem;
  width: 100%;
  height: clamp(10rem, 19vw, 15.5rem);
  display: grid;
  place-items: center;
}

.head-media img, .slot-media img {
  position: absolute;
  inset: 0;
  box-sizing: border-box;
  filter: none;
  width: 100%;
  height: 100%;
  min-width: 0;
  min-height: 0;
  padding: 1.25rem;
  object-fit: contain;
  mix-blend-mode: multiply;
}

.head-name, .slot-name a {
  color: var(--alg-text);
  text-decoration: none;
  font-weight: 600;
  line-height: 1.3;
  font-size: clamp(1.0625rem, 1.6vw, 1.375rem);
}

.head-name {
  display: block;
  min-block-size: 2.6em;
  margin-block: 1.125rem 0.5rem;
}

.head-price, .slot-price {
  font-weight: 600;
  color: var(--alg-text);
}

.head-meta {
  display: inline-block;
  margin-inline-start: 0.625rem;
  color: var(--alg-text-2);
  font-size: 0.8125rem;
}

.head-remove {
  position: absolute;
  top: 1.25rem;
  right: calc(clamp(0.75rem, 1.5vw, 1.5rem) + 0.5rem);
  display: grid;
  place-items: center;
  width: 2rem;
  height: 2rem;
  color: #343438;
  background: rgb(255 255 255 / 85%);
  box-shadow: 0 1px 5px rgb(0 0 0 / 8%);
}

.compare-table tr.diff .row-head {
  color: var(--alg-accent-ink);
  font-weight: 600;
  box-shadow: inset 3px 0 var(--alg-accent);
}

.compare-table tr.diff td {
  background: color-mix(in srgb, var(--alg-accent-soft) 35%, transparent);
}

.spec-cell-value {
  display: inline-flex;
  align-items: baseline;
  gap: 0.35rem;
  max-width: 100%;
  white-space: pre-line;
}

.is-best .spec-cell-value {
  color: var(--alg-accent-ink);
  font-weight: 600;
}

.best-icon { flex: none; align-self: center; }
.compare-sku-list { list-style: none; }
.compare-sku-list li {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.125rem 0.625rem;
  font-size: 0.9375rem;
}

.compare-sku-list li + li {
  border-top: 1px solid var(--alg-hairline);
  padding-block-start: 0.625rem;
  margin-block-start: 0.625rem;
}

.compare-sku-price {
  font-weight: 600;
  color: var(--alg-text);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.compare-table .matrix-empty, .load-error {
  padding: 3rem 1rem;
  color: var(--alg-text-2);
  text-align: center;
}

.media-fallback { color: #535357; }
.compare-skeleton {
  min-height: 15rem;
  background: var(--alg-band-alt);
}

.load-error-actions {
  gap: 0.75rem;
  margin-top: 1rem;
  justify-content: center;
  flex-wrap: wrap;
}

@media (max-width: 58rem) {
  .compare-toolbar {
    flex-wrap: wrap;
    gap: 0.25rem;
    padding: 0.5rem 0.75rem;
  }
  .diff-switch {
    flex: 1 0 100%;
    justify-content: space-between;
    gap: 0.25rem;
    padding-inline: 0.25rem;
  }
  .toolbar-actions {
    flex: 1;
    justify-content: flex-end;
  }
  .toolbar-actions button { padding-inline: 0.625rem; }
  .compare-toolbar:has(.diff-switch) .toolbar-actions {
    border-top: 1px solid var(--alg-hairline);
    padding-block-start: 0.375rem;
    justify-content: space-between;
  }
  .matrix-wrap {
    --label-width: 6rem;
    --column-min: 10.5rem;
  }
}

@media (max-width: 40rem) {
  .compare-page { padding-block-start: 1.25rem; }
  .compare-toolbar {
    margin-block: 1.125rem;
    font-size: 0.8125rem;
  }
  .compare-heading { gap: 0.5rem; }
  .compare-heading h1 { font-size: 1.75rem; }
  .compare-heading .export-image { padding-inline: 0.875rem; }
  .toolbar-actions { flex-wrap: wrap; }
  .toolbar-actions button { padding-inline: 0.375rem; }
  .diff-summary { font-size: 0.75rem; }
  .matrix-wrap {
    --label-width: 4.75rem;
    --column-min: 8.125rem;
  }
  .compare-table { font-size: 0.875rem; }
  .compare-table :is(td, th) { padding: 0.875rem 0.375rem; }
  .compare-table .row-head {
    padding-inline: 0.5rem 0.25rem;
    font-size: 0.8125rem;
  }
  .head-media, .slot-media {
    height: 8.5rem;
    border-radius: 0.875rem;
  }
  .head-media img, .slot-media img { padding: 1rem 0.375rem; }
  .head-name, .slot-name a { font-size: 0.9375rem; }
  .head-meta { display: block; margin: 0.25rem 0 0; }
  .head-remove { right: 0.5rem; top: 1rem; width: 1.875rem; height: 1.875rem; }
  .head-remove::after { content: ''; position: absolute; inset: -0.4375rem; }
  /* 窄屏列宽受限，统一纵向排布配置名与报价，避免同列内部分换行、部分同行。 */
  .compare-sku-list li {
    flex-direction: column;
    align-items: flex-start;
    gap: 0.125rem;
    font-size: 0.8125rem;
  }
}

@media (max-height: 36rem) {
  .compare-toolbar { position: relative; top: auto; }
}

@media (prefers-reduced-motion: reduce) {
  .switch-item input::after { transition: none; }
  .toolbar-actions button:active:not(:disabled) { transform: none; }
}

@media (forced-colors: active) {
  .switch-item input { appearance: auto; }
  .switch-item input::after { display: none; }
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
  background: var(--alg-accent);
  color: var(--color-on-primary);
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
  .toolbar-actions button:hover:not(:disabled), .slot-empty:hover:not(:disabled) {
    background: var(--alg-accent-soft-hover);
    color: var(--alg-accent-ink);
  }

  .head-name:hover {
    color: var(--color-primary-ink);
  }

  .head-remove:hover {
    background: #fff;
    color: var(--color-danger);
  }

  .dialog-search-btn:hover:not(:disabled) {
    background: var(--alg-accent-hover);
  }

  .dialog-add:hover:not(:disabled),
  :deep(.compare-dialog .el-dialog__headerbtn:hover) {
    background: color-mix(in srgb, var(--color-selection) 20%, var(--picker-fill));
  }
}

@media (pointer: coarse) {
  .dialog-add {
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
