<script setup>
import { computed, defineAsyncComponent, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Check, CircleCheck, Close, Download, Link, Picture, Plus, Search } from '@element-plus/icons-vue'
import { theme } from '../../utils/core/theme.js'
import { downloadComparison } from '../../utils/compare/comparisonImage.js'
import { buildAlignedDetailGroups } from '../../utils/compare/compareDetailSpecs.js'
import { evaluateBestForSpecRow } from '../../utils/compare/compareBestMetric.js'
import CompareVerdictPanel from '../../components/compare/CompareVerdictPanel.vue'
import UpgradeCheckPanel from '../../components/compare/UpgradeCheckPanel.vue'

// 懒加载实验室实测对比面板，仅在多设备具备实测数据时挂载 ECharts 曲线叠加。
const CompareLabPanel = defineAsyncComponent(() => import('../../components/compare/CompareLabPanel.vue'))
import '../../assets/technical-theme.css'
import { compareDevices, getDeviceById, pageDevices } from '../../api/device.js'
import {
  addToCompare,
  clearCompare,
  compareIds,
  compareList,
  parseCompareIds,
  removeFromCompare,
  syncCompareUrl
} from '../../utils/compare/compare.js'
import {
  CATEGORY_LIST,
  CATEGORY_MAP,
  DEVICE_KEYWORD_LIMIT,
  formatPrice,
  formatSkuLabel,
  normalizeAssetUrl,
  normalizeDeviceKeyword
} from '../../utils/core/format.js'

const HIGHLIGHT_BEST_KEY = 'compareHighlightBest'
const SHOW_DETAIL_SPECS_KEY = 'compareShowDetailSpecs'

function readBooleanPref(storageKey, fallback) {
  try {
    const raw = localStorage.getItem(storageKey)
    if (raw == null) return fallback
    const parsed = JSON.parse(raw)
    if (typeof parsed === 'boolean') return parsed
    localStorage.removeItem(storageKey)
    return fallback
  } catch {
    try {
      localStorage.removeItem(storageKey)
    } catch {
    }
    return fallback
  }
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
const highlightBest = ref(readBooleanPref(HIGHLIGHT_BEST_KEY, true))
const showDetailSpecs = ref(readBooleanPref(SHOW_DETAIL_SPECS_KEY, false))
const detailLoading = ref(false)
const detailLoadedKey = ref('')
const expandedDetailCells = ref(new Set())
const exporting = ref(false)
const verdictSnapshot = ref(null)
const failedImages = ref(new Set())
const dialogVisible = ref(false)
const dialogKeyword = ref('')
const dialogCategory = ref('')
const dialogList = ref([])
const dialogLoading = ref(false)

const categoryLabel = computed(() => CATEGORY_MAP[category.value] || category.value)

let requestSeq = 0
let dialogSeq = 0

const activeMode = computed(() => (route.query.mode === 'upgrade' ? 'upgrade' : 'matrix'))
const urlIds = computed(() => parseCompareIds(route.query.ids))

function switchMode(mode) {
  if (mode === activeMode.value) return
  if (mode === 'upgrade') {
    const query = { mode: 'upgrade' }
    if (devices.value.length >= 2) {
      // 从多机横评切入换机体检时，自动按发布时间将较早一款填入旧机、较新一款填入意向新机。
      const sorted = [...devices.value].sort((a, b) => String(a.released || '').localeCompare(String(b.released || '')))
      query.from = sorted[0].slug
      query.to = sorted[sorted.length - 1].slug
    } else if (devices.value.length === 1) {
      query.to = devices.value[0].slug
    }
    router.replace({ path: '/compare', query })
    return
  }
  const query = compareIds.value.length ? { ids: compareIds.value.join(',') } : {}
  router.replace({ path: '/compare', query })
}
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
/** 对任意一行多设备文本计算可评优的胜出设备集合及语义徽章。 */
function computeBestEvaluation(label, entries) {
  if (!highlightBest.value || entries.length < 2) return null
  return evaluateBestForSpecRow(label, entries)
}

// 跨品牌详细规格对齐结果（仅在用户开启「详细规格」开关且数据已就绪时展开渲染）
const alignedDetailData = computed(() => (
  showDetailSpecs.value ? buildAlignedDetailGroups(devices.value) : { hasAnyDetail: false, groups: [] }
))

const detailRowsFlat = computed(() => {
  if (!showDetailSpecs.value || !alignedDetailData.value.hasAnyDetail) return []
  const list = []
  for (const group of alignedDetailData.value.groups) {
    for (const row of group.rows) {
      const cellEntries = devices.value.map((item) => ({
        id: item.id,
        value: row.values.get(item.id) || '暂无'
      }))
      const diff = new Set(cellEntries.map((c) => c.value)).size > 1
      const bestEval = computeBestEvaluation(row.label, cellEntries)
      list.push({
        id: row.id,
        section: group.title,
        label: row.label,
        diff,
        isDetail: true,
        cells: cellEntries.map((entry) => ({
          id: entry.id,
          value: entry.value,
          best: Boolean(bestEval?.winners?.has(entry.id)),
          bestLabel: bestEval?.winners?.has(entry.id) ? bestEval.tag : ''
        }))
      })
    }
  }
  return list
})

const visibleDetailRows = computed(() => (
  onlyDiff.value ? detailRowsFlat.value.filter((row) => row.diff) : detailRowsFlat.value
))

const totalCompareRows = computed(() => (
  specKeys.value.length + (hasSkuComparison.value ? 1 : 0) + detailRowsFlat.value.length
))
const visibleKeys = computed(() => {
  if (!onlyDiff.value) return specKeys.value
  return specKeys.value.filter((key) => hasDiff(key))
})

// 计算每个核心规格行的最优设备集合与语义标签（支持单位自动换算与复合规格提取）。
const bestCellsMap = computed(() => {
  const map = new Map()
  if (!highlightBest.value || devices.value.length < 2) return map
  for (const key of specKeys.value) {
    const bestEval = computeBestEvaluation(
      key,
      devices.value.map((item) => ({ id: item.id, value: specValue(item, key) }))
    )
    if (bestEval) map.set(key, bestEval)
  }
  return map
})

const emptyMessage = computed(() => (
  onlyDiff.value && totalCompareRows.value ? '各设备参数完全一致' : '暂无规格数据'
))

// 核心与详细对比数据行（供长图导出与矩阵统计复用）
const comparisonRows = computed(() => {
  const rows = visibleKeys.value.map((key) => {
    const evalRes = bestCellsMap.value.get(key)
    return {
      id: 'spec:' + key,
      label: key,
      diff: hasDiff(key),
      cells: devices.value.map((item) => {
        const isWinner = Boolean(evalRes?.winners?.has(item.id))
        return {
          id: item.id,
          value: String(specValue(item, key)),
          best: isWinner,
          bestLabel: isWinner ? evalRes.tag : ''
        }
      })
    }
  })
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
  return [...rows, ...visibleDetailRows.value]
})

// 矩阵展示条目：在详细规格各分组前插入语义分组标题行，方便长参数表分段扫读
const matrixEntries = computed(() => {
  const coreRows = comparisonRows.value.filter((row) => !row.isDetail)
  const entries = coreRows.map((row) => ({ kind: 'row', row }))
  let currentSection = ''
  for (const row of visibleDetailRows.value) {
    if (row.section !== currentSection) {
      currentSection = row.section
      entries.push({ kind: 'section', id: `sec:${currentSection}`, title: currentSection })
    }
    entries.push({ kind: 'row', row })
  }
  return entries
})

function isLongDetailText(value) {
  const text = String(value || '')
  return text.length > 72 || text.split('\n').length > 3
}

function toggleExpandCell(cellKey) {
  const next = new Set(expandedDetailCells.value)
  if (next.has(cellKey)) next.delete(cellKey)
  else next.add(cellKey)
  expandedDetailCells.value = next
}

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
      verdict: verdictSnapshot.value,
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

watch(showDetailSpecs, (value) => {
  try {
    localStorage.setItem(SHOW_DETAIL_SPECS_KEY, JSON.stringify(Boolean(value)))
  } catch {
  }
  if (value) {
    ensureDetailSpecsLoaded()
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
  detailLoadedKey.value = ''
  expandedDetailCells.value = new Set()
}

/** 开启「详细规格」开关时按需补拉含 detailSpecs 的对比数据，同组设备只请求一次避免闪烁。 */
async function ensureDetailSpecsLoaded() {
  const ids = urlIds.value
  if (ids.length < 2 || loading.value || loadFailed.value) return
  const key = ids.join(',')
  if (detailLoadedKey.value === key) return
  const seq = requestSeq
  detailLoading.value = true
  try {
    const data = await compareDevices(ids, { includeDetail: true })
    if (seq !== requestSeq) return
    if (Array.isArray(data?.devices) && data.devices.length) {
      devices.value = data.devices
      specKeys.value = data.specKeys || specKeys.value
      detailLoadedKey.value = key
    }
  } catch {
    if (seq === requestSeq) {
      ElMessage.warning('详细规格加载失败，已保留核心参数对比')
    }
  } finally {
    if (seq === requestSeq) detailLoading.value = false
  }
}

function syncLocal() {
  const list = devices.value
  const same = list.length === compareList.value.length
    && list.every((item, index) => compareList.value[index]?.id === item.id)
  if (same) return
  clearCompare()
  for (const item of list) addToCompare(item)
}

// 使用请求序号保证快速切换对比链接时，只有最新一次加载结果会写入页面。
async function load() {
  if (activeMode.value === 'upgrade') return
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
      const wantDetail = showDetailSpecs.value
      const data = await compareDevices(ids, { includeDetail: wantDetail })
      if (seq !== requestSeq) return
      devices.value = data?.devices || []
      specKeys.value = data?.specKeys || []
      category.value = data?.category || devices.value[0]?.category || ''
      detailLoadedKey.value = wantDetail ? ids.join(',') : ''
      expandedDetailCells.value = new Set()
    } else {
      const data = await getDeviceById(ids[0])
      if (seq !== requestSeq) return
      devices.value = data ? [data] : []
      specKeys.value = []
      category.value = data?.category || ''
      detailLoadedKey.value = ''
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

watch(() => [route.query.mode, route.query.ids], load, { immediate: true })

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
      // 旧浏览器不支持异步剪贴板时，通过隐藏文本框保留复制能力。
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
    ElMessage.warning(`仅支持同品类设备对比，当前已锁定【${categoryLabel.value}】`)
    return
  }
  // 当对比页尚未选中任何机型时先清理残留对比栏，防止其他页面的旧品类干扰首次添加
  if (!devices.value.length && compareList.value.length) {
    clearCompare()
  }
  if (!addToCompare(device)) return
  dialogVisible.value = false
  syncCompareUrl(router)
}

function openDialog() {
  if (!canAdd.value) return
  dialogVisible.value = true
  dialogKeyword.value = ''
  dialogCategory.value = category.value || ''
  searchDialog()
}

function selectDialogCategory(value) {
  if (category.value) return
  if (dialogCategory.value === value) return
  dialogCategory.value = value
  searchDialog()
}

// 连续搜索时仅允许最后一次请求更新列表和加载状态；已选机型后强制锁定同品类查询。
async function searchDialog() {
  const seq = ++dialogSeq
  dialogLoading.value = true
  const query = {
    pageNum: 1,
    pageSize: 10,
    orderBy: 'released',
    isAsc: false
  }
  const activeCat = category.value || dialogCategory.value
  if (activeCat) query.category = activeCat
  const keyword = normalizeDeviceKeyword(dialogKeyword.value)
  if (keyword) query.keyword = keyword
  try {
    const data = await pageDevices(query)
    if (seq !== dialogSeq) return
    const records = data?.records || []
    dialogList.value = category.value
      ? records.filter((item) => item.category === category.value)
      : records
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
  <div class="technical-page compare-shell page-enter" :class="{ 'is-dark': theme === 'dark' }">
    <div class="compare-container">
      <header class="compare-head" data-enter>
        <div class="compare-head-main">
          <h1>{{ activeMode === 'upgrade' ? '换机体检' : '参数对比' }}</h1>
          <div class="mode-switch" role="tablist" aria-label="切换对比或换机模式">
            <button
              type="button"
              role="tab"
              class="mode-tab"
              :class="{ 'is-active': activeMode === 'matrix' }"
              :aria-selected="activeMode === 'matrix'"
              @click="switchMode('matrix')"
            >
              多机横评
            </button>
            <button
              type="button"
              role="tab"
              class="mode-tab"
              :class="{ 'is-active': activeMode === 'upgrade' }"
              :aria-selected="activeMode === 'upgrade'"
              @click="switchMode('upgrade')"
            >
              换机体检
            </button>
          </div>
        </div>
        <div v-if="activeMode === 'matrix' && devices.length >= 2" class="compare-head-actions">
          <button
            type="button"
            class="tech-primary export-image"
            :disabled="exporting || loading"
            :aria-busy="exporting"
            @click="exportImage"
          >
            <el-icon aria-hidden="true"><Download /></el-icon>
            {{ exporting ? '生成中…' : '导出长图' }}
          </button>
        </div>
      </header>

      <UpgradeCheckPanel v-if="activeMode === 'upgrade'" data-enter />

      <template v-else>
      <section class="compare-toolbar" aria-label="对比工具" data-enter>
        <div v-if="devices.length >= 2" class="diff-switch">
          <label class="switch-item">
            <input id="only-diff" v-model="onlyDiff" type="checkbox">
            <span class="switch-track" aria-hidden="true"></span>
            <span>仅看不同</span>
          </label>
          <label class="switch-item">
            <input id="highlight-best" v-model="highlightBest" type="checkbox">
            <span class="switch-track" aria-hidden="true"></span>
            <span>标出最优项</span>
          </label>
          <label class="switch-item">
            <input id="show-detail-specs" v-model="showDetailSpecs" type="checkbox">
            <span class="switch-track" aria-hidden="true"></span>
            <span>{{ detailLoading ? '详细规格…' : '详细规格' }}</span>
          </label>
        </div>
        <span v-else class="slot-count">
          <span class="slot-count-dot" aria-hidden="true"></span>
          已选 {{ devices.length }} / 4
        </span>
        <div class="toolbar-actions">
          <button v-if="devices.length >= 2" type="button" :disabled="loading" @click="copyCompareLink">
            <el-icon aria-hidden="true"><Link /></el-icon>复制对比链接
          </button>
          <button v-if="urlIds.length" type="button" :disabled="loading" @click="clearAll">清空对比</button>
          <button v-if="urlIds.length < 4" type="button" class="add-btn" :disabled="!canAdd" @click="openDialog">
            <el-icon aria-hidden="true"><Plus /></el-icon>添加机型
          </button>
        </div>
      </section>

      <div v-if="loading" class="compare-skeleton" aria-hidden="true" data-enter></div>
      <div v-else-if="loadFailed" class="load-error" data-enter>
        <p>{{ errorMessage }}</p>
        <div class="load-error-actions">
          <button type="button" class="tech-secondary" @click="load">重新加载</button>
          <button type="button" class="tech-secondary" @click="clearAll">清空对比</button>
        </div>
      </div>

      <template v-else>
        <div v-if="devices.length < 2" class="slot-grid" data-enter>
          <article v-for="item in devices" :key="item.id" class="slot-card">
            <div class="slot-card-head">
              <button
                type="button"
                class="slot-remove"
                :aria-label="`移除 ${item.name}`"
                @click="removeDevice(item.id)"
              >
                <el-icon aria-hidden="true"><Close /></el-icon>
              </button>
            </div>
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

        <template v-else>
          <CompareVerdictPanel
            :devices="devices"
            :category="category"
            data-enter
            @verdict-change="verdictSnapshot = $event"
          />
          <div
            class="matrix-wrap"
            tabindex="0"
            role="region"
            aria-label="设备参数对比矩阵，可横向滚动"
            data-enter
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
              <template v-for="entry in matrixEntries" :key="entry.kind === 'section' ? entry.id : entry.row.id">
                <tr v-if="entry.kind === 'section'" class="detail-section-row">
                  <th :colspan="devices.length + 1" scope="colgroup">{{ entry.title }}</th>
                </tr>
                <tr v-else :class="{ diff: entry.row.diff, 'is-detail-row': entry.row.isDetail }">
                  <th scope="row" class="row-head">{{ entry.row.label }}</th>
                  <td v-for="cell in entry.row.cells" :key="cell.id" :class="{ 'is-best': cell.best }">
                    <ul v-if="cell.offers?.length" class="compare-sku-list">
                      <li v-for="(offer, idx) in cell.offers" :key="idx">
                        <span class="compare-sku-label">{{ offer.label }}</span>
                        <span class="compare-sku-price">{{ offer.price }}</span>
                      </li>
                    </ul>
                    <div v-else-if="entry.row.isDetail" class="detail-cell-wrap">
                      <span v-if="cell.best" class="best-badge">
                        <el-icon class="best-icon" aria-hidden="true"><CircleCheck /></el-icon>
                        <span>{{ cell.bestLabel || '最优' }}</span>
                      </span>
                      <span
                        class="detail-cell-text"
                        :class="{
                          'is-clamped': isLongDetailText(cell.value) && !expandedDetailCells.has(`${entry.row.id}:${cell.id}`),
                          'is-muted': cell.value === '暂无'
                        }"
                      >
                        {{ cell.value }}
                      </span>
                      <button
                        v-if="isLongDetailText(cell.value)"
                        type="button"
                        class="detail-expand-btn"
                        @click="toggleExpandCell(`${entry.row.id}:${cell.id}`)"
                      >
                        {{ expandedDetailCells.has(`${entry.row.id}:${cell.id}`) ? '收起' : '展开' }}
                      </button>
                    </div>
                    <div v-else class="spec-cell-value">
                      <span v-if="cell.best" class="best-badge">
                        <el-icon class="best-icon" aria-hidden="true"><CircleCheck /></el-icon>
                        <span>{{ cell.bestLabel || '最优' }}</span>
                      </span>
                      <span>{{ cell.value }}</span>
                    </div>
                  </td>
                </tr>
              </template>
              <tr v-if="showDetailSpecs && !detailLoading && detailLoadedKey && !alignedDetailData.hasAnyDetail">
                <td :colspan="devices.length + 1" class="detail-empty-notice">
                  当前对比机型暂未录入扩展详细规格，已展示全部核心参数
                </td>
              </tr>
              <tr v-if="!comparisonRows.length">
                <td :colspan="devices.length + 1" class="matrix-empty">{{ emptyMessage }}</td>
              </tr>
            </tbody>
          </table>
        </div>

        <CompareLabPanel
          v-if="devices.length >= 2"
          :devices="devices"
          :dark-mode="theme === 'dark'"
        />
        </template>
      </template>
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
        <div class="dialog-heading">
          <h2 :id="titleId" class="dialog-title">添加对比机型</h2>
        </div>
      </template>
      <div class="dialog-category-bar" role="group" aria-label="按设备品类筛选">
        <template v-if="category">
          <span class="dialog-lock-pill">已锁定同品类：仅可添加【{{ categoryLabel }}】</span>
        </template>
        <template v-else>
          <button
            type="button"
            class="dialog-cat-chip"
            :class="{ 'is-active': dialogCategory === '' }"
            @click="selectDialogCategory('')"
          >
            全部
          </button>
          <button
            v-for="cat in CATEGORY_LIST"
            :key="cat.value"
            type="button"
            class="dialog-cat-chip"
            :class="{ 'is-active': dialogCategory === cat.value }"
            @click="selectDialogCategory(cat.value)"
          >
            {{ cat.label }}
          </button>
        </template>
      </div>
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
        <button type="submit" class="tech-secondary dialog-search-btn">搜索</button>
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
            <span class="dialog-meta-line">
              <span class="dialog-cat-tag">{{ CATEGORY_MAP[item.category] || item.category }}</span>
              <span class="dialog-price">{{ formatPrice(item.price, item.priceValue) }}</span>
            </span>
          </div>
          <button
            type="button"
            class="dialog-add"
            :aria-label="(isPicked(item.id) ? '已添加 ' : '添加 ') + item.name"
            :disabled="isPicked(item.id) || !canAdd || (Boolean(category) && item.category !== category)"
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
.compare-shell {
  min-block-size: calc(100dvh - var(--header-height));
  padding: 1.75rem clamp(1rem, 3vw, 2rem) 4rem;
}

.compare-container {
  inline-size: min(100%, 76rem);
  margin-inline: auto;
}

.compare-head,
.compare-head-actions,
.compare-toolbar,
.diff-switch,
.switch-item,
.toolbar-actions,
.load-error-actions,
.slot-card-head {
  display: flex;
  align-items: center;
}

.compare-head,
.compare-toolbar {
  justify-content: space-between;
  gap: 1rem;
}

.compare-head {
  flex-wrap: wrap;
  margin-block-end: 1.25rem;
}

.compare-head-main {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 1rem;
}

.mode-switch {
  display: inline-flex;
  align-items: center;
  padding: 0.2rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-tile);
}

.mode-tab {
  height: 2rem;
  padding-inline: 0.9375rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--tech-ink-2);
  font: inherit;
  font-size: 0.8125rem;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 150ms ease, color 150ms ease;
}

.mode-tab:hover:not(.is-active) {
  color: var(--tech-ink);
}

.mode-tab.is-active {
  background: var(--tech-ink);
  color: var(--tech-page);
}

.compare-head h1 {
  margin: 0;
  color: var(--tech-ink);
  font-size: clamp(1.875rem, 3vw, 2.5rem);
  font-weight: 300;
  letter-spacing: 0;
  line-height: 1.15;
}

.compare-head-actions {
  gap: 0.75rem;
}

.tech-primary,
.tech-secondary {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.375rem;
  min-block-size: 2.5rem;
  padding: 0 1rem;
  border-radius: 999px;
  font-family: var(--tech-font-cn);
  font-size: 0.8125rem;
  font-weight: 400;
  line-height: 1;
  cursor: pointer;
  transition: background-color 160ms ease, color 160ms ease, border-color 160ms ease, transform 140ms var(--ease-out);
}

.tech-primary {
  border: 1px solid var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.tech-primary:hover:not(:disabled) {
  opacity: 0.88;
}

.tech-primary:active:not(:disabled),
.tech-secondary:active:not(:disabled) {
  transform: scale(0.98);
}

.tech-primary:disabled,
.tech-secondary:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.tech-secondary {
  border: 1px solid var(--tech-rule);
  background: var(--tech-surface);
  color: var(--tech-ink);
}

.tech-secondary:hover:not(:disabled) {
  border-color: var(--tech-rule-strong);
  background: var(--tech-tile);
}

.tech-primary:focus-visible,
.tech-secondary:focus-visible,
.toolbar-actions button:focus-visible,
.slot-empty:focus-visible,
.slot-remove:focus-visible,
.head-remove:focus-visible,
.dialog-add:focus-visible {
  outline: 2px solid var(--tech-ink);
  outline-offset: 2px;
}

.compare-toolbar {
  position: sticky;
  top: calc(var(--header-height) + 0.375rem);
  z-index: 5;
  flex-wrap: wrap;
  margin-block: 1.5rem 1.25rem;
  padding: 0.5rem 0.625rem 0.5rem 1rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
  color: var(--tech-ink-2);
  font-size: 0.8125rem;
}

.diff-switch {
  gap: 0.25rem 1.25rem;
  flex-wrap: wrap;
}

.slot-count {
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.625rem;
  font-variant-numeric: tabular-nums;
  letter-spacing: 0.04em;
}

.slot-count {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
  min-block-size: 2.75rem;
}

.slot-count-dot {
  inline-size: 0.375rem;
  block-size: 0.375rem;
  border-radius: 50%;
  background: var(--tech-red);
}

.switch-item {
  position: relative;
  gap: 0.5rem;
  min-block-size: 2.75rem;
  color: var(--tech-ink-2);
  cursor: pointer;
  user-select: none;
}

.switch-item input {
  position: absolute;
  inline-size: 1px;
  block-size: 1px;
  opacity: 0;
}

.switch-track {
  position: relative;
  inline-size: 2.25rem;
  block-size: 1.375rem;
  flex: none;
  border: 1px solid var(--tech-rule-strong);
  border-radius: 999px;
  background: var(--tech-tile-strong);
  transition: background-color 180ms ease, border-color 180ms ease;
}

.switch-track::after {
  position: absolute;
  inset-block-start: 0.1875rem;
  inset-inline-start: 0.1875rem;
  inline-size: 1rem;
  block-size: 1rem;
  border-radius: 50%;
  background: var(--tech-page);
  content: '';
  transition: transform 200ms var(--ease-out);
}

.switch-item input:checked + .switch-track {
  border-color: var(--tech-ink);
  background: var(--tech-ink);
}

.switch-item input:checked + .switch-track::after {
  transform: translateX(0.875rem);
}

.switch-item input:focus-visible + .switch-track {
  outline: 2px solid var(--tech-ink);
  outline-offset: 2px;
}

.toolbar-actions {
  flex: none;
  gap: 0.25rem;
}

.toolbar-actions button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.3rem;
  min-block-size: 2.75rem;
  padding: 0 0.75rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--tech-ink-2);
  font-size: 0.75rem;
  line-height: 1;
  cursor: pointer;
  transition: background-color 160ms ease, color 160ms ease, transform 140ms var(--ease-out);
}

.toolbar-actions button:hover:not(:disabled) {
  background: var(--tech-tile);
  color: var(--tech-ink);
}

.toolbar-actions button:active:not(:disabled) {
  transform: scale(0.97);
}

.toolbar-actions button:disabled {
  cursor: not-allowed;
  opacity: 0.45;
}

.toolbar-actions .el-icon {
  font-size: 1rem;
}

.toolbar-actions .add-btn {
  background: var(--tech-ink);
  color: var(--tech-page);
}

.toolbar-actions .add-btn:hover:not(:disabled) {
  background: var(--tech-ink);
  color: var(--tech-page);
  opacity: 0.88;
}

.slot-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 1rem;
  margin-block-start: 1.75rem;
}

.slot-card {
  display: grid;
  align-content: start;
  gap: 0.75rem;
  min-inline-size: 0;
  padding: 1rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
  color: var(--tech-ink);
  text-align: start;
}

.slot-card-head {
  justify-content: flex-end;
}

.slot-remove,
.head-remove {
  display: grid;
  place-items: center;
  inline-size: 2.25rem;
  block-size: 2.25rem;
  padding: 0;
  border: 1px solid var(--tech-rule);
  border-radius: 50%;
  background: var(--tech-surface);
  color: var(--tech-ink-2);
  cursor: pointer;
  transition: background-color 160ms ease, color 160ms ease, transform 140ms var(--ease-out);
}

.slot-remove:hover,
.head-remove:hover {
  background: var(--tech-tile);
  color: var(--tech-danger);
}

.slot-remove:active,
.head-remove:active {
  transform: scale(0.94);
}

.slot-media,
.head-media {
  position: relative;
  display: grid;
  place-items: center;
  inline-size: 100%;
  block-size: clamp(11rem, 22vw, 16rem);
  overflow: hidden;
  border-radius: 0.875rem;
  background: var(--tech-tile);
}

.slot-media img,
.head-media img {
  inline-size: 100%;
  block-size: 100%;
  min-inline-size: 0;
  min-block-size: 0;
  padding: 1.25rem;
  object-fit: contain;
}

.slot-name {
  margin: 0;
  font-size: clamp(1rem, 2vw, 1.25rem);
  font-weight: 400;
  line-height: 1.35;
  overflow-wrap: anywhere;
}

.slot-name a,
.head-name {
  color: var(--tech-ink);
  text-decoration: none;
}

.slot-name a:hover,
.head-name:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}

.slot-price,
.head-price {
  margin: 0;
  color: var(--tech-ink);
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}

.slot-empty {
  place-items: center;
  align-content: center;
  min-block-size: clamp(16rem, 30vw, 22rem);
  border-style: dashed;
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  text-align: center;
  cursor: pointer;
  transition: border-color 160ms ease, background-color 160ms ease, transform 140ms var(--ease-out);
}

.slot-empty:hover:not(:disabled) {
  border-color: var(--tech-ink-3);
  background: var(--tech-tile-strong);
  color: var(--tech-ink);
}

.slot-empty:active:not(:disabled) {
  transform: scale(0.99);
}

.slot-empty:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.slot-plus {
  inline-size: 3rem;
  block-size: 3rem;
  border: 1px solid var(--tech-rule);
  border-radius: 50%;
  background: var(--tech-surface);
  color: var(--tech-ink);
  font-size: 1.25rem;
}

.matrix-wrap {
  overflow-x: auto;
  overscroll-behavior-inline: contain;
  scrollbar-width: thin;
  scroll-padding-inline-start: var(--label-width);
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
  --label-width: clamp(7rem, 13vw, 10rem);
  --column-min: 13rem;
}

.compare-table {
  table-layout: fixed;
  inline-size: 100%;
  min-inline-size: calc(var(--label-width) + var(--column-min) * var(--device-count));
  border-collapse: separate;
  border-spacing: 0;
  color: var(--tech-ink);
  font-size: 0.9375rem;
  line-height: 1.55;
}

.compare-table th,
.compare-table td {
  padding: 1.125rem clamp(0.75rem, 1.5vw, 1.5rem);
  border-block-end: 1px solid var(--tech-rule);
  text-align: start;
  vertical-align: top;
  overflow-wrap: anywhere;
}

/* 横向滚动时首列保持不透明，避免后方规格文字穿透。 */
.compare-table .row-head {
  position: sticky;
  inset-inline-start: 0;
  z-index: 2;
  inline-size: var(--label-width);
  padding-inline: 0.75rem;
  background: var(--tech-surface);
  color: var(--tech-ink-2);
  font-weight: 400;
}

.compare-table thead th {
  padding-block: 0.75rem 1.5rem;
  border-block-end: 2px solid var(--tech-ink);
  vertical-align: top;
}

.compare-table .head-corner {
  vertical-align: bottom;
}

.device-head {
  position: relative;
  font-weight: 400;
}

.head-name {
  display: block;
  min-block-size: 2.6em;
  margin-block: 0.875rem 0.375rem;
  font-size: clamp(1rem, 1.6vw, 1.25rem);
  font-weight: 500;
  line-height: 1.3;
}

.head-meta {
  display: inline-block;
  margin-inline-start: 0.5rem;
  color: var(--tech-ink-3);
  font-size: 0.75rem;
  font-variant-numeric: tabular-nums;
}

.head-remove {
  position: absolute;
  inset-block-start: 0.75rem;
  inset-inline-end: 0.75rem;
}

.compare-table tr.diff .row-head {
  background: var(--tech-tile);
  color: var(--tech-ink);
  font-weight: 500;
  box-shadow: inset 3px 0 var(--tech-ink);
}

.compare-table tr.diff td {
  background: var(--tech-tile);
}

.spec-cell-value {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 0.35rem;
  max-inline-size: 100%;
  white-space: pre-line;
}

.compare-table td.is-best {
  background: rgb(16 185 129 / 7%);
}

.compare-shell.is-dark .compare-table td.is-best {
  background: rgb(16 185 129 / 14%);
}

.is-best .spec-cell-value {
  color: var(--tech-ink);
  font-weight: 600;
}

.best-badge {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  inline-size: fit-content;
  padding: 0.14rem 0.5rem;
  border-radius: 999px;
  background: rgb(16 185 129 / 14%);
  color: #047857;
  font-size: 0.6875rem;
  font-weight: 600;
  line-height: 1.35;
  white-space: nowrap;
}

.compare-shell.is-dark .best-badge {
  background: rgb(16 185 129 / 22%);
  color: #34d399;
}

.best-icon {
  flex: none;
  font-size: 0.8125rem;
}

.compare-sku-list {
  margin: 0;
  padding: 0;
  list-style: none;
}

.compare-sku-list li {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.125rem 0.625rem;
  font-size: 0.875rem;
}

.compare-sku-list li + li {
  margin-block-start: 0.625rem;
  padding-block-start: 0.625rem;
  border-block-start: 1px solid var(--tech-rule);
}

.compare-sku-price {
  color: var(--tech-ink);
  font-weight: 500;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.compare-table .matrix-empty,
.load-error {
  padding: 3rem 1rem;
  color: var(--tech-ink-2);
  text-align: center;
}

.media-fallback {
  color: var(--tech-ink-3);
  font-size: 0.75rem;
}

.compare-skeleton {
  min-block-size: 18rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-tile);
}

.load-error-actions {
  justify-content: center;
  gap: 0.75rem;
  margin-block-start: 1rem;
  flex-wrap: wrap;
}

:deep(.compare-overlay) {
  background: light-dark(rgb(0 0 0 / 32%), rgb(0 0 0 / 64%));
}

:deep(.compare-dialog) {
  --picker-surface: light-dark(#ffffff, #181818);
  --picker-ink: light-dark(#040404, #ffffff);
  --picker-muted: light-dark(#595a5a, #b1b3b3);
  --picker-line: light-dark(#d8d9d9, #2c2c2c);
  --picker-fill: light-dark(#f4f4f4, #232323);
  --tech-font-mono: "Geist Mono", "SFMono-Regular", "Cascadia Mono", Consolas, monospace;
  --el-dialog-bg-color: var(--picker-surface);
  --el-dialog-box-shadow: none;
  --el-dialog-padding-primary: clamp(1rem, 4vw, 1.5rem);
  overflow: hidden;
  border: 1px solid var(--picker-line);
  border-radius: 1.625rem;
  color: var(--picker-ink);
}

:deep(.compare-dialog .el-dialog__header) {
  margin: 0;
  padding-block-end: 0.75rem;
  padding-inline-end: 3rem;
}

.dialog-heading {
  min-inline-size: 0;
}

.dialog-title {
  margin: 0;
  color: var(--picker-ink);
  font-size: 1.25rem;
  font-weight: 300;
  letter-spacing: 0;
  line-height: 1.3;
}

:deep(.compare-dialog .el-dialog__headerbtn) {
  inset: var(--el-dialog-padding-primary) var(--el-dialog-padding-primary) auto auto;
  inline-size: 2.75rem;
  block-size: 2.75rem;
  border: 1px solid var(--picker-line);
  border-radius: 50%;
  background: var(--picker-fill);
}

:deep(.compare-dialog .el-dialog__close) {
  color: var(--picker-ink);
  font-size: 1.125rem;
}

:deep(.compare-dialog .el-dialog__headerbtn:hover) {
  background: var(--picker-line);
}

:deep(.compare-dialog .el-dialog__headerbtn:focus-visible) {
  outline: 2px solid var(--picker-ink);
  outline-offset: 2px;
}

/* 只滚动结果列表，搜索区与弹窗尺寸保持稳定。 */
:deep(.compare-dialog .el-dialog__body) {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-block-size: 0;
  color: var(--picker-ink);
}

.detail-section-row th {
  padding: 0.75rem 1.25rem;
  border-block-start: 1px solid var(--tech-rule);
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  font-size: 0.75rem;
  font-weight: 600;
  text-align: start;
  letter-spacing: 0.04em;
}

.detail-cell-wrap {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 0.35rem;
}

.detail-cell-text {
  white-space: pre-line;
  line-height: 1.55;
  overflow-wrap: anywhere;
}

.detail-cell-text.is-clamped {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
  line-clamp: 3;
  overflow: hidden;
}

.detail-cell-text.is-muted {
  color: var(--tech-ink-3);
}

.detail-best-mark {
  display: inline-flex;
  align-items: center;
}

.detail-expand-btn {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--color-primary-ink, #0066cc);
  font-size: 0.75rem;
  font-weight: 500;
  cursor: pointer;
}

.detail-expand-btn:hover {
  text-decoration: underline;
}

.detail-empty-notice {
  padding: 1.15rem 1.25rem;
  color: var(--tech-ink-3);
  font-size: 0.8125rem;
  text-align: center;
}

.dialog-category-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.4rem;
  flex: none;
  margin-block-end: 0.75rem;
}

.dialog-lock-pill {
  display: inline-flex;
  align-items: center;
  min-block-size: 1.85rem;
  padding: 0 0.75rem;
  border: 1px solid var(--picker-line);
  border-radius: 999px;
  background: var(--picker-fill);
  color: var(--picker-ink);
  font-size: 0.75rem;
  font-weight: 500;
}

.dialog-cat-chip {
  min-block-size: 1.85rem;
  padding: 0 0.7rem;
  border: 1px solid var(--picker-line);
  border-radius: 999px;
  background: transparent;
  color: var(--picker-muted);
  font-size: 0.75rem;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 150ms ease, border-color 150ms ease, color 150ms ease;
}

.dialog-cat-chip:hover {
  border-color: var(--picker-ink);
  color: var(--picker-ink);
}

.dialog-cat-chip.is-active {
  border-color: var(--picker-ink);
  background: var(--picker-ink);
  color: var(--picker-surface);
}

.dialog-meta-line {
  display: flex;
  align-items: center;
  gap: 0.45rem;
  margin-block-start: 0.2rem;
}

.dialog-cat-tag {
  display: inline-flex;
  align-items: center;
  padding: 0.05rem 0.4rem;
  border: 1px solid var(--picker-line);
  border-radius: 4px;
  background: var(--picker-fill);
  color: var(--picker-muted);
  font-size: 0.6875rem;
  line-height: 1.4;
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
  --el-input-focus-border-color: var(--picker-ink);
  flex: 1;
  min-inline-size: 0;
}

.dialog-search :deep(.el-input__wrapper) {
  min-block-size: 2.75rem;
  padding-inline: 0.875rem;
  border: 1px solid var(--picker-line);
  border-radius: 0.5rem;
  background: var(--picker-fill);
  box-shadow: none;
}

.dialog-search :deep(.el-input__wrapper.is-focus) {
  border-color: var(--picker-ink);
  box-shadow: 0 0 0 1px var(--picker-ink);
}

.dialog-search :deep(.el-input__inner) {
  color: var(--picker-ink);
  font-size: 0.875rem;
}

.dialog-search :deep(.el-input__inner::placeholder) {
  color: var(--picker-muted);
}

.dialog-search-btn {
  flex: none;
  border-color: var(--picker-ink);
  background: var(--picker-ink);
  color: var(--picker-surface);
}

.dialog-search-btn:hover:not(:disabled) {
  border-color: var(--picker-ink);
  background: var(--picker-ink);
  opacity: 0.88;
}

.dialog-list {
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  margin: 0;
  padding: 0;
  list-style: none;
}

.dialog-list li {
  display: flex;
  align-items: center;
  gap: clamp(0.5rem, 2vw, 0.75rem);
  padding: 0.625rem 0.25rem;
}

.dialog-list li + li {
  border-block-start: 1px solid var(--picker-line);
}

.dialog-thumb {
  display: grid;
  place-items: center;
  inline-size: 2.75rem;
  block-size: 2.75rem;
  flex: none;
  padding: 0.25rem;
  border: 1px solid var(--picker-line);
  border-radius: 0.5rem;
  background: var(--picker-fill);
}

.dialog-thumb img {
  inline-size: 2.25rem;
  block-size: 2.25rem;
  object-fit: contain;
}

.dialog-info {
  flex: 1;
  min-inline-size: 0;
  overflow-wrap: anywhere;
}

.dialog-name {
  color: var(--picker-ink);
  font-size: 0.875rem;
  font-weight: 500;
}

.dialog-price {
  color: var(--picker-muted);
  font-size: 0.6875rem;
  font-variant-numeric: tabular-nums;
}

.dialog-add {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.25rem;
  min-inline-size: 4.75rem;
  min-block-size: 2.5rem;
  flex: none;
  padding: 0.25rem 0.625rem;
  border: 1px solid var(--picker-line);
  border-radius: 999px;
  background: var(--picker-fill);
  color: var(--picker-ink);
  font-size: 0.75rem;
  line-height: 1;
  cursor: pointer;
  transition: background-color 160ms ease, color 160ms ease, transform 140ms var(--ease-out);
}

.dialog-add:hover:not(:disabled) {
  border-color: var(--picker-ink);
  background: var(--picker-ink);
  color: var(--picker-surface);
}

.dialog-add:active:not(:disabled) {
  transform: scale(0.97);
}

.dialog-add:disabled {
  border-color: transparent;
  background: transparent;
  color: var(--picker-muted);
  cursor: not-allowed;
}

.dialog-tip {
  margin-block: auto;
  color: var(--picker-muted);
  font-size: 0.8125rem;
  text-align: center;
}

@media (max-width: 58rem) {
  .compare-toolbar {
    gap: 0.25rem;
    padding: 0.5rem 0.75rem;
  }

  .diff-switch {
    flex: 1 0 100%;
    justify-content: space-between;
    padding-inline: 0.25rem;
  }

  .toolbar-actions {
    flex: 1;
    justify-content: flex-end;
  }

  .compare-toolbar:has(.diff-switch) .toolbar-actions {
    justify-content: space-between;
    padding-block-start: 0.375rem;
    border-block-start: 1px solid var(--tech-rule);
  }

  .matrix-wrap {
    --label-width: 6rem;
    --column-min: 10.5rem;
  }
}

@media (max-width: 40rem) {
  .compare-shell {
    padding: 1.25rem 0.75rem 2.5rem;
  }

  .compare-head-actions {
    inline-size: 100%;
    justify-content: flex-start;
  }

  .compare-toolbar {
    margin-block: 1rem;
  }

  .toolbar-actions {
    flex-wrap: wrap;
  }

  .toolbar-actions button {
    padding-inline: 0.5rem;
  }

  .slot-grid {
    grid-template-columns: 1fr;
  }

  .matrix-wrap {
    --label-width: 4.75rem;
    --column-min: 8.125rem;
  }

  .compare-table {
    font-size: 0.8125rem;
  }

  .compare-table :is(td, th) {
    padding: 0.875rem 0.375rem;
  }

  .compare-table .row-head {
    padding-inline: 0.5rem 0.25rem;
    font-size: 0.75rem;
  }

  .slot-media,
  .head-media {
    block-size: 8.5rem;
  }

  .slot-media img,
  .head-media img {
    padding: 0.875rem 0.375rem;
  }

  .head-name,
  .slot-name a {
    font-size: 0.9375rem;
  }

  .head-meta {
    display: block;
    margin: 0.25rem 0 0;
  }

  .head-remove {
    inset-inline-end: 0.375rem;
  }

  /* 窄屏列宽受限，报价名称与价格统一纵向排列。 */
  .compare-sku-list li {
    flex-direction: column;
    align-items: flex-start;
    gap: 0.125rem;
    font-size: 0.75rem;
  }
}

@media (max-height: 36rem) {
  .compare-toolbar {
    position: relative;
    top: auto;
  }
}

@media (prefers-reduced-motion: reduce) {
  .switch-track,
  .switch-track::after,
  .toolbar-actions button,
  .slot-empty,
  .slot-remove,
  .head-remove,
  .dialog-add {
    transition: none;
  }

  .toolbar-actions button:active:not(:disabled),
  .slot-empty:active:not(:disabled),
  .slot-remove:active,
  .head-remove:active,
  .dialog-add:active:not(:disabled) {
    transform: none;
  }
}

@media (forced-colors: active) {
  .switch-item input {
    appearance: auto;
  }

  .switch-track,
  .switch-track::after {
    display: none;
  }

  .compare-toolbar,
  .matrix-wrap,
  .slot-card,
  .compare-dialog {
    border: 1px solid ButtonText;
  }
}
</style>
