<script setup>
import { computed, defineAsyncComponent, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { ArrowRight, Check, Cpu, Picture, Search, Switch } from '@element-plus/icons-vue'
import { theme } from '../../utils/theme.js'
import { getChipGraph } from '../../api/decision.js'
import { CATEGORY_MAP, formatPrice, normalizeAssetUrl } from '../../utils/format.js'

// 按需懒加载天梯与 ECharts 能效工作台，保证仅浏览芯片谱系时不拉取图表分包。
const ChipRankingBoard = defineAsyncComponent(() => import('../../components/chip/ChipRankingBoard.vue'))
const EfficiencyWorkbench = defineAsyncComponent(() => import('../../components/chip/EfficiencyWorkbench.vue'))

const VIEW_TABS = [
  { value: 'spectrum', label: '芯片谱系' },
  { value: 'ranking', label: '性能天梯' },
  { value: 'efficiency', label: '能效分析' }
]

const CHIP_CATEGORIES = [
  { value: 'mobile-socs', label: '手机处理器' },
  { value: 'cpus', label: '电脑处理器' },
  { value: 'gpus', label: '显卡' }
]

const route = useRoute()
const router = useRouter()

function normalizeViewMode(raw) {
  const val = typeof raw === 'string' ? raw.trim() : ''
  return VIEW_TABS.some((item) => item.value === val) ? val : 'spectrum'
}

const activeView = ref(normalizeViewMode(route.query.view))
const efficiencyFocusModel = ref(typeof route.query.model === 'string' ? route.query.model : '')
const activeCategory = ref(normalizeChipCategory(route.query.category))
const graph = ref(null)
const loading = ref(false)
const loadError = ref('')

const selectedBrand = ref('')
const selectedYear = ref('')
const selectedProcess = ref('')
const onlyWithMachines = ref(false)
const keyword = ref('')
const groupMode = ref('timeline')
const sortOrder = ref('desc')
const activeChipSlug = ref(typeof route.query.focus === 'string' ? route.query.focus : '')
const hoveredNodeId = ref(null)
const failedImages = ref(new Set())

let loadSeq = 0

function normalizeChipCategory(raw) {
  const val = typeof raw === 'string' ? raw.trim() : ''
  return CHIP_CATEGORIES.some((c) => c.value === val) ? val : 'mobile-socs'
}

// 规范化发布时间字符串（支持 YYYY-MM / YYYY-MM-DD / YYYY），缺失或无效返回空串以便始终排在末尾。
function normalizeReleaseKey(chip) {
  const raw = String(chip?.released || chip?.year || '').trim()
  const match = raw.match(/^(\d{4})(?:-(\d{1,2}))?(?:-(\d{1,2}))?/)
  if (!match) return ''
  const year = match[1]
  const month = (match[2] || '00').padStart(2, '0')
  const day = (match[3] || '00').padStart(2, '0')
  return `${year}-${month}-${day}`
}

// 同月发布的芯片按定位后缀做稳定次级排序，确保 Extreme / Ultra / Pro Max / Pro 等旗舰型号排在标准版前面。
function getChipTierWeight(name) {
  const text = String(name || '')
  let score = 0
  if (/\bextreme\b/i.test(text)) score += 50
  if (/\bpro\s+max\b/i.test(text)) score += 45
  else if (/\bmax\b/i.test(text)) score += 40
  if (/\bultra\b/i.test(text) && !/\bcore\s+ultra\b/i.test(text)) score += 42
  if (/\bti\s+super\b/i.test(text)) score += 35
  else if (/\bx3d\b/i.test(text)) score += 35
  else if (/\bpro\b/i.test(text)) score += 30
  else if (/\bxtx\b/i.test(text)) score += 30
  else if (/\bsuper\b/i.test(text)) score += 25
  else if (/\bhx\b/i.test(text)) score += 25
  else if (/\bti\b/i.test(text) || /\bxt\b/i.test(text)) score += 20
  if (/\belite\b/i.test(text)) score += 25
  if (/\bplus\b|\+(?:\s|$)/i.test(text)) score += 15
  if (/\d+(?:s|e|m)\b/i.test(text)) score -= 5
  return score
}

// 按发布时间主序排列芯片；缺失发布时间的记录固定置底，同月芯片再按旗舰定位、关联整机数与 ID 稳定排序。
function compareChipsByRelease(a, b, order = 'desc') {
  const keyA = normalizeReleaseKey(a)
  const keyB = normalizeReleaseKey(b)
  if (!keyA && !keyB) return (b.id || 0) - (a.id || 0)
  if (!keyA) return 1
  if (!keyB) return -1
  if (keyA !== keyB) {
    return order === 'asc' ? keyA.localeCompare(keyB) : keyB.localeCompare(keyA)
  }
  const tierDiff = getChipTierWeight(b.name) - getChipTierWeight(a.name)
  if (tierDiff !== 0) return tierDiff
  const linkedDiff = (b.linkedDeviceCount || 0) - (a.linkedDeviceCount || 0)
  if (linkedDiff !== 0) return linkedDiff
  return (b.id || 0) - (a.id || 0)
}

const allChips = computed(() => {
  if (!graph.value?.lanes) return []
  return graph.value.lanes.flatMap((lane) => lane.chips || [])
})

const filteredLanes = computed(() => {
  if (!graph.value?.lanes) return []
  const kw = keyword.value.trim().toLowerCase()
  const out = []
  for (const lane of graph.value.lanes) {
    if (selectedBrand.value && lane.brand !== selectedBrand.value) continue
    const chips = (lane.chips || []).filter((chip) => {
      if (selectedYear.value && chip.year !== selectedYear.value) return false
      if (selectedProcess.value && chip.processNode !== selectedProcess.value) return false
      if (onlyWithMachines.value && !(chip.linkedDeviceCount > 0)) return false
      if (kw) {
        const hay = `${chip.name} ${chip.brand} ${chip.processNode} ${chip.architecture || ''} ${chip.coreSummary || ''}`.toLowerCase()
        if (!hay.includes(kw)) return false
      }
      return true
    })
    if (chips.length) {
      const sortedChips = [...chips].sort((a, b) => compareChipsByRelease(a, b, sortOrder.value))
      out.push({
        ...lane,
        chips: sortedChips,
        visibleCount: sortedChips.length,
        linkedDeviceCount: sortedChips.reduce((sum, item) => sum + (item.linkedDeviceCount || 0), 0)
      })
    }
  }
  return out
})

// 统一生成展示分组：默认按发布年份时间线聚合（跨厂商严格按发布时间排布），也支持切回按厂商泳道查看。
const displayGroups = computed(() => {
  if (groupMode.value === 'brand') {
    return filteredLanes.value.map((lane) => ({
      key: `brand-${lane.brand}`,
      title: lane.brand,
      chips: lane.chips,
      visibleCount: lane.visibleCount,
      linkedDeviceCount: lane.linkedDeviceCount
    }))
  }

  const allFiltered = filteredLanes.value
    .flatMap((lane) => lane.chips)
    .sort((a, b) => compareChipsByRelease(a, b, sortOrder.value))

  const byYear = new Map()
  for (const chip of allFiltered) {
    const yearKey = chip.year && /^\d{4}$/.test(String(chip.year))
      ? String(chip.year)
      : (normalizeReleaseKey(chip).slice(0, 4) || 'unknown')
    if (!byYear.has(yearKey)) byYear.set(yearKey, [])
    byYear.get(yearKey).push(chip)
  }

  return Array.from(byYear.entries()).map(([yearKey, chips]) => ({
    key: `year-${yearKey}`,
    title: yearKey === 'unknown' ? '未知年份' : `${yearKey} 年`,
    chips,
    visibleCount: chips.length,
    linkedDeviceCount: chips.reduce((sum, item) => sum + (item.linkedDeviceCount || 0), 0)
  }))
})

const visibleChipCount = computed(() => displayGroups.value.reduce((sum, group) => sum + group.chips.length, 0))

const activeChip = computed(() => {
  if (activeChipSlug.value) {
    const exact = allChips.value.find((c) => c.slug === activeChipSlug.value)
    if (exact) return exact
  }
  for (const group of displayGroups.value) {
    if (group.chips.length) return group.chips[0]
  }
  return allChips.value[0] || null
})

// 面向紧凑 SVG 关系图节点精简品牌/系列前缀，确保核心型号（如 RTX 5090 D v2 / RX 9060 XT / 天玑 9600M）完整可见。
function compactDiagramLabel(rawName, brand = '') {
  let text = String(rawName || '').trim()
  if (!text) return ''
  text = text
    .replace(/^NVIDIA\s+GeForce\s+/i, '')
    .replace(/^AMD\s+Radeon\s+/i, '')
    .replace(/^AMD\s+Ryzen\s+/i, 'Ryzen ')
    .replace(/^Intel\s+/i, '')
    .replace(/^高通\s+/, '')
    .replace(/^联发科\s+/, '')
    .replace(/^华为\s+/, '')
    .replace(/^三星\s+/, '')
    .replace(/^小米\s+/, '')
  if (brand && text.toLowerCase().startsWith(brand.toLowerCase() + ' ')) {
    text = text.slice(brand.length + 1).trim()
  }
  return text || String(rawName || '').trim()
}

// 按中英文视觉字符宽度安全截断并追加省略号，避免在汉字/数字中间无提示生硬截断。
function truncateVisual(text, maxUnits) {
  let units = 0
  let out = ''
  for (const ch of String(text || '')) {
    const w = ch.charCodeAt(0) > 127 ? 1.85 : 1.0
    if (units + w > maxUnits) {
      return out.trimEnd() + '…'
    }
    out += ch
    units += w
  }
  return out
}

// 将较长的核心芯片型号拆分为最多 2 行渲染在黑色主节点内，完整保留型号后缀。
function splitHubLines(text) {
  const clean = String(text || '').trim()
  if (!clean) return ['']
  const first = truncateVisual(clean, 15.5)
  if (!first.endsWith('…')) return [clean]
  const line1Raw = first.slice(0, -1).trimEnd()
  const rest = clean.slice(line1Raw.length).trim()
  if (!rest) return [line1Raw]
  return [line1Raw, truncateVisual(rest, 15.5)]
}

const hubLabelLines = computed(() => {
  const chip = activeChip.value
  if (!chip) return ['']
  return splitHubLines(compactDiagramLabel(chip.name, chip.brand))
})

// 右侧关系图谱画布数据：有搭载整机时展示「芯片 → 整机」，桌面独立芯片无整机时平滑切换为「芯片 → 同代竞品芯片」。
const relationDiagram = computed(() => {
  const chip = activeChip.value
  if (!chip) return null
  const linked = chip.linkedDevices || []
  if (linked.length > 0) {
    const items = linked.slice(0, 5).map((dev) => ({
      id: `dev-${dev.id}`,
      fullLabel: dev.name,
      label: truncateVisual(dev.name, 22),
      meta: formatPrice(dev.price, dev.priceValue),
      to: `/device/${encodeURIComponent(dev.slug)}`,
      isDevice: true
    }))
    return { mode: 'devices', modeLabel: '驱动整机连线', total: chip.linkedDeviceCount, items }
  }
  const peers = (chip.peerChips || []).slice(0, 4).map((peer) => ({
    id: `peer-${peer.id}`,
    fullLabel: peer.name,
    label: truncateVisual(compactDiagramLabel(peer.name, peer.brand), 22),
    meta: [peer.processNode, peer.maxFreqText].filter(Boolean).join(' · '),
    slug: peer.slug,
    isDevice: false
  }))
  return { mode: 'peers', modeLabel: '同代竞品连线', total: peers.length, items: peers }
})

// 计算右侧关系图谱 SVG 的三次贝塞尔连线坐标，保证 1~5 个目标节点都能均匀居中排布。
const diagramNodes = computed(() => {
  const diag = relationDiagram.value
  if (!diag || !diag.items.length) return []
  const count = diag.items.length
  const viewH = 220
  const topPad = 26
  const usable = viewH - topPad * 2
  return diag.items.map((item, idx) => {
    const y = count === 1 ? viewH / 2 : topPad + (usable / (count - 1)) * idx
    return {
      ...item,
      y,
      path: `M 150 110 C 186 110, 186 ${y}, 216 ${y}`
    }
  })
})

// 从关联整机中按主流品类挑选最多 4 台同品类设备，保证跳转 /compare 时满足同品类约束。
const comparableLinkedGroup = computed(() => {
  const list = activeChip.value?.linkedDevices || []
  if (list.length < 2) return null
  const grouped = new Map()
  for (const dev of list) {
    if (!grouped.has(dev.category)) grouped.set(dev.category, [])
    grouped.get(dev.category).push(dev)
  }
  let bestCat = ''
  let bestList = []
  for (const [cat, items] of grouped.entries()) {
    if (items.length > bestList.length) {
      bestCat = cat
      bestList = items
    }
  }
  if (bestList.length < 2) return null
  return {
    category: bestCat,
    categoryLabel: CATEGORY_MAP[bestCat] || bestCat,
    devices: bestList.slice(0, 4)
  }
})

const specEntries = computed(() => {
  const specs = activeChip.value?.specs || {}
  return Object.entries(specs)
    .filter(([, val]) => val != null && String(val).trim() !== '')
    .slice(0, 6)
})

function onImageError(id) {
  const next = new Set(failedImages.value)
  next.add(id)
  failedImages.value = next
}

function resetFilters() {
  selectedBrand.value = ''
  selectedYear.value = ''
  selectedProcess.value = ''
  onlyWithMachines.value = false
  keyword.value = ''
}

function switchView(view) {
  const normalized = normalizeViewMode(view)
  if (normalized === activeView.value) return
  activeView.value = normalized
  const query = {}
  if (normalized === 'spectrum') {
    query.category = activeCategory.value
    if (activeChipSlug.value) query.focus = activeChipSlug.value
  } else {
    query.view = normalized
    if (normalized === 'efficiency' && efficiencyFocusModel.value) {
      query.model = efficiencyFocusModel.value
    }
  }
  router.replace({ path: '/chip-map', query })
}

function openEfficiencyForChip(payload) {
  const modelName = typeof payload === 'string' ? payload : (payload?.modelName || '')
  efficiencyFocusModel.value = modelName
  activeView.value = 'efficiency'
  const query = { view: 'efficiency' }
  if (modelName) query.model = modelName
  router.replace({ path: '/chip-map', query })
}

function switchCategory(cat) {
  if (cat === activeCategory.value) return
  activeCategory.value = cat
  activeChipSlug.value = ''
  resetFilters()
  router.replace({ path: '/chip-map', query: { category: cat } })
}

function selectChip(chip) {
  if (!chip) return
  activeChipSlug.value = chip.slug
  router.replace({
    path: '/chip-map',
    query: { category: activeCategory.value, focus: chip.slug }
  })
}

function compareLinkedMachines() {
  const group = comparableLinkedGroup.value
  if (!group) {
    ElMessage.warning('当前芯片下同品类搭载机型不足 2 款')
    return
  }
  const ids = group.devices.map((d) => d.id).join(',')
  router.push({ path: '/compare', query: { ids } })
}

function compareWithPeers() {
  const chip = activeChip.value
  if (!chip || !(chip.peerChips?.length)) return
  const ids = [chip.id, ...chip.peerChips.slice(0, 3).map((p) => p.id)].join(',')
  router.push({ path: '/compare', query: { ids } })
}

function upgradeCheckChip() {
  if (!activeChip.value?.slug) return
  router.push({ path: '/compare', query: { mode: 'upgrade', to: activeChip.value.slug } })
}

function isModernProcess(nm) {
  return typeof nm === 'number' && nm > 0 && nm <= 3.5
}

async function loadGraph() {
  const seq = ++loadSeq
  loading.value = true
  loadError.value = ''
  try {
    const data = await getChipGraph(activeCategory.value)
    if (seq !== loadSeq) return
    graph.value = data
    const focusParam = typeof route.query.focus === 'string' ? route.query.focus : ''
    if (focusParam && allChips.value.some((c) => c.slug === focusParam)) {
      activeChipSlug.value = focusParam
    } else if (!activeChipSlug.value || !allChips.value.some((c) => c.slug === activeChipSlug.value)) {
      activeChipSlug.value = displayGroups.value[0]?.chips[0]?.slug || allChips.value[0]?.slug || ''
    }
  } catch (err) {
    if (seq !== loadSeq) return
    graph.value = null
    loadError.value = err?.message || '芯片图谱加载失败，请稍后重试'
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

watch(
  () => route.query.view,
  (val) => {
    const normalized = normalizeViewMode(val)
    if (normalized !== activeView.value) {
      activeView.value = normalized
    }
  }
)

watch(
  () => route.query.model,
  (val) => {
    if (typeof val === 'string' && val !== efficiencyFocusModel.value) {
      efficiencyFocusModel.value = val
    }
  }
)

watch(
  () => route.query.category,
  (val) => {
    const normalized = normalizeChipCategory(val)
    if (normalized !== activeCategory.value) {
      activeCategory.value = normalized
      resetFilters()
    }
  }
)

watch(
  () => route.query.focus,
  (val) => {
    if (typeof val === 'string' && val && val !== activeChipSlug.value) {
      activeChipSlug.value = val
    }
  }
)

watch(activeCategory, loadGraph)

onMounted(loadGraph)
</script>

<template>
  <div class="chipmap-shell page-enter" :class="{ 'is-dark': theme === 'dark' }">
    <div class="chipmap-container">
      <header class="chipmap-head" data-enter>
        <div class="head-left">
          <h1>芯片图谱</h1>
          <div class="view-tabs" role="tablist" aria-label="切换芯片图谱视图">
            <button
              v-for="tab in VIEW_TABS"
              :key="tab.value"
              type="button"
              role="tab"
              class="view-tab"
              :class="{ 'is-active': activeView === tab.value }"
              :aria-selected="activeView === tab.value"
              @click="switchView(tab.value)"
            >
              {{ tab.label }}
            </button>
          </div>
          <div v-if="activeView === 'spectrum'" class="category-tabs" role="tablist" aria-label="选择芯片品类">
            <button
              v-for="tab in CHIP_CATEGORIES"
              :key="tab.value"
              type="button"
              role="tab"
              class="cat-tab"
              :class="{ 'is-active': activeCategory === tab.value }"
              :aria-selected="activeCategory === tab.value"
              @click="switchCategory(tab.value)"
            >
              {{ tab.label }}
            </button>
          </div>
        </div>

        <div v-if="activeView === 'spectrum' && graph" class="head-stats">
          <span class="stat-pill">收录 {{ graph.totalChips }} 款芯片</span>
          <span v-if="graph.totalLinkedDevices > 0" class="stat-pill is-accent">
            映射 {{ graph.totalLinkedDevices }} 台次整机
          </span>
        </div>
      </header>

      <Suspense v-if="activeView === 'ranking'">
        <ChipRankingBoard
          :dark-mode="theme === 'dark'"
          @open-efficiency="openEfficiencyForChip"
        />
        <template #fallback>
          <div class="chipmap-skeleton" aria-hidden="true"></div>
        </template>
      </Suspense>

      <Suspense v-else-if="activeView === 'efficiency'">
        <EfficiencyWorkbench
          :dark-mode="theme === 'dark'"
          :initial-focus-model="efficiencyFocusModel"
        />
        <template #fallback>
          <div class="chipmap-skeleton" aria-hidden="true"></div>
        </template>
      </Suspense>

      <template v-else>
      <section class="filter-bar" aria-label="筛选芯片谱系" data-enter>
        <div class="filter-row">
          <div class="brand-pills" role="group" aria-label="按厂商筛选">
            <button
              type="button"
              class="filter-pill"
              :class="{ 'is-active': selectedBrand === '' }"
              @click="selectedBrand = ''"
            >
              全部厂商
            </button>
            <button
              v-for="brand in (graph?.availableBrands || [])"
              :key="brand"
              type="button"
              class="filter-pill"
              :class="{ 'is-active': selectedBrand === brand }"
              @click="selectedBrand = brand"
            >
              {{ brand }}
            </button>
          </div>
        </div>

        <div class="filter-controls">
          <label class="select-wrap">
            <span>排列</span>
            <select v-model="groupMode" aria-label="选择芯片排列方式">
              <option value="timeline">按发布时间</option>
              <option value="brand">按厂商分组</option>
            </select>
          </label>

          <label class="select-wrap">
            <span>顺序</span>
            <select v-model="sortOrder" aria-label="选择发布时间顺序">
              <option value="desc">最新优先</option>
              <option value="asc">最早优先</option>
            </select>
          </label>

          <label class="select-wrap">
            <span>年份</span>
            <select v-model="selectedYear" aria-label="按年份筛选">
              <option value="">全部</option>
              <option v-for="year in (graph?.availableYears || [])" :key="year" :value="year">{{ year }}</option>
            </select>
          </label>

          <label class="select-wrap">
            <span>制程</span>
            <select v-model="selectedProcess" aria-label="按制程筛选">
              <option value="">全部</option>
              <option v-for="node in (graph?.availableProcessNodes || [])" :key="node" :value="node">{{ node }}</option>
            </select>
          </label>

          <label v-if="graph?.totalLinkedDevices > 0" class="toggle-wrap">
            <input v-model="onlyWithMachines" type="checkbox">
            <span>仅看已关联整机</span>
          </label>

          <div class="search-box">
            <el-icon class="search-icon" aria-hidden="true"><Search /></el-icon>
            <input
              v-model="keyword"
              type="search"
              placeholder="搜索型号 / 制程 / 架构"
              aria-label="搜索芯片"
            >
          </div>

          <span class="result-count">当前匹配 {{ visibleChipCount }} 款</span>
        </div>
      </section>

      <div v-if="loading" class="chipmap-skeleton" aria-hidden="true"></div>
      <div v-else-if="loadError" class="chipmap-error">
        <p>{{ loadError }}</p>
        <button type="button" class="action-btn-secondary" @click="loadGraph">重新加载</button>
      </div>

      <div v-else class="chipmap-workspace">
        <section
          class="lanes-column"
          :aria-label="groupMode === 'timeline' ? '按发布时间排列的芯片谱系' : '厂商与世代芯片泳道'"
        >
          <div v-if="!displayGroups.length" class="empty-lanes">
            <p>当前筛选条件下暂无匹配芯片</p>
            <button type="button" class="action-btn-secondary" @click="resetFilters">重置筛选</button>
          </div>

          <article
            v-for="group in displayGroups"
            :key="group.key"
            class="brand-lane"
          >
            <div class="lane-head">
              <h2 class="lane-title">{{ group.title }}</h2>
              <div class="lane-counts">
                <span>{{ group.visibleCount }} 款芯片</span>
                <span v-if="group.linkedDeviceCount > 0">关联 {{ group.linkedDeviceCount }} 台次</span>
              </div>
            </div>

            <div class="chip-grid">
              <button
                v-for="chip in group.chips"
                :key="chip.id"
                type="button"
                class="chip-node"
                :class="{ 'is-selected': activeChip?.id === chip.id }"
                @click="selectChip(chip)"
              >
                <div class="node-top">
                  <div class="node-badges">
                    <span v-if="groupMode === 'timeline'" class="brand-badge">{{ chip.brand }}</span>
                    <span class="process-badge" :class="{ 'is-leading': isModernProcess(chip.processNm) }">
                      {{ chip.processNode }}
                    </span>
                  </div>
                  <span class="node-year">{{ chip.released || chip.year }}</span>
                </div>

                <div class="node-name" :title="chip.name">{{ chip.name }}</div>

                <div class="node-spec-line">
                  <span v-if="chip.maxFreqText">{{ chip.maxFreqText }}</span>
                  <span v-if="chip.coreSummary" class="node-core">{{ chip.coreSummary }}</span>
                </div>

                <div class="node-foot">
                  <span v-if="chip.linkedDeviceCount > 0" class="linked-badge">
                    搭载 {{ chip.linkedDeviceCount }} 台
                  </span>
                  <span v-else class="linked-badge is-standalone">独立芯片档案</span>
                  <span v-if="chip.priceRangeText" class="node-price-range">{{ chip.priceRangeText }}</span>
                </div>
              </button>
            </div>
          </article>
        </section>

        <aside v-if="activeChip" class="detail-aside" aria-label="芯片与整机关系面板">
          <div class="aside-card">
            <div class="aside-head">
              <div class="aside-title-group">
                <span class="aside-brand-pill">{{ activeChip.brand }}</span>
                <h2 class="aside-title">{{ activeChip.name }}</h2>
              </div>
              <div class="aside-head-actions">
                <button
                  v-if="activeCategory === 'mobile-socs' || activeCategory === 'gpus'"
                  type="button"
                  class="aside-efficiency-btn"
                  @click="openEfficiencyForChip(activeChip.name)"
                >
                  能效曲线
                </button>
                <router-link class="aside-detail-link" :to="`/device/${encodeURIComponent(activeChip.slug)}`">
                  <span>详情</span>
                  <el-icon aria-hidden="true"><ArrowRight /></el-icon>
                </router-link>
              </div>
            </div>

            <div class="aside-meta-strip">
              <span>{{ activeChip.processNode }}</span>
              <span v-if="activeChip.maxFreqText">{{ activeChip.maxFreqText }}</span>
              <span v-if="activeChip.released">{{ activeChip.released }}</span>
            </div>

            <div v-if="relationDiagram && diagramNodes.length" class="relation-graph-box">
              <div class="graph-box-head">
                <span class="graph-box-label">{{ relationDiagram.modeLabel }}</span>
                <span class="graph-box-count">
                  {{ relationDiagram.mode === 'devices' ? `共 ${relationDiagram.total} 台` : `${relationDiagram.total} 款竞品` }}
                </span>
              </div>

              <div class="svg-stage">
                <svg class="relation-svg" viewBox="0 0 460 220" role="img" :aria-label="`${activeChip.name} 关联关系图`">
                  <g class="svg-paths">
                    <path
                      v-for="node in diagramNodes"
                      :key="`${node.id}-path`"
                      :d="node.path"
                      class="relation-curve"
                      :class="{ 'is-hot': hoveredNodeId === node.id }"
                    />
                  </g>

                  <g class="hub-node" transform="translate(8, 72)">
                    <title>{{ activeChip.name }}</title>
                    <rect width="142" height="76" rx="12" class="hub-rect" />
                    <text x="12" y="22" class="hub-tag">{{ activeChip.brand }} · {{ activeChip.processNode }}</text>
                    <text x="12" y="44" class="hub-name">
                      <tspan x="12" dy="0">{{ hubLabelLines[0] }}</tspan>
                      <tspan v-if="hubLabelLines[1]" x="12" dy="16">{{ hubLabelLines[1] }}</tspan>
                    </text>
                  </g>

                  <g
                    v-for="node in diagramNodes"
                    :key="node.id"
                    class="target-node"
                    :class="{ 'is-hot': hoveredNodeId === node.id }"
                    :transform="`translate(216, ${node.y - 16})`"
                    @mouseenter="hoveredNodeId = node.id"
                    @mouseleave="hoveredNodeId = null"
                    @click="node.isDevice ? router.push(node.to) : selectChip(allChips.find((c) => c.slug === node.slug))"
                  >
                    <title>{{ node.fullLabel }}</title>
                    <rect width="236" height="32" rx="8" class="target-rect" />
                    <circle cx="0" cy="16" r="3.5" class="target-dot" />
                    <text x="12" y="20" class="target-name">{{ node.label }}</text>
                  </g>
                </svg>
              </div>
            </div>

            <dl v-if="specEntries.length" class="aside-specs">
              <div v-for="[k, v] in specEntries" :key="k" class="aside-spec-row">
                <dt>{{ k }}</dt>
                <dd>{{ v }}</dd>
              </div>
            </dl>

            <div class="aside-actions">
              <button
                v-if="comparableLinkedGroup"
                type="button"
                class="action-btn-primary"
                @click="compareLinkedMachines"
              >
                <el-icon aria-hidden="true"><Switch /></el-icon>
                <span>一键对比同芯{{ comparableLinkedGroup.categoryLabel }}（{{ comparableLinkedGroup.devices.length }}）</span>
              </button>
              <button
                v-if="activeChip.peerChips?.length"
                type="button"
                class="action-btn-secondary"
                @click="compareWithPeers"
              >
                <el-icon aria-hidden="true"><Cpu /></el-icon>
                <span>横评同代竞品芯片</span>
              </button>
              <button
                type="button"
                class="action-btn-secondary"
                @click="upgradeCheckChip"
              >
                <span>测芯片跨代升级</span>
                <el-icon aria-hidden="true"><ArrowRight /></el-icon>
              </button>
            </div>

            <div v-if="activeChip.linkedDevices?.length" class="linked-section">
              <div class="linked-head">
                <h3 class="sub-block-title">搭载整机（{{ activeChip.linkedDeviceCount }}）</h3>
                <span v-if="activeChip.priceRangeText" class="price-band-pill">{{ activeChip.priceRangeText }}</span>
              </div>
              <ul class="linked-list">
                <li v-for="dev in activeChip.linkedDevices" :key="dev.id">
                  <router-link class="linked-item" :to="`/device/${encodeURIComponent(dev.slug)}`">
                    <span class="linked-thumb" aria-hidden="true">
                      <img
                        v-if="dev.image && !failedImages.has(dev.id)"
                        :src="normalizeAssetUrl(dev.image)"
                        alt=""
                        loading="lazy"
                        @error="onImageError(dev.id)"
                      >
                      <el-icon v-else><Picture /></el-icon>
                    </span>
                    <span class="linked-info">
                      <span class="linked-name">{{ dev.name }}</span>
                      <span class="linked-meta">
                        <span>{{ CATEGORY_MAP[dev.category] || dev.category }}</span>
                        <span>{{ formatPrice(dev.price, dev.priceValue) }}</span>
                      </span>
                    </span>
                  </router-link>
                </li>
              </ul>
            </div>

            <div v-if="activeChip.peerChips?.length" class="peers-section">
              <h3 class="sub-block-title">同代竞品芯片</h3>
              <ul class="peer-list">
                <li v-for="peer in activeChip.peerChips" :key="peer.id">
                  <button
                    type="button"
                    class="peer-item"
                    @click="selectChip(allChips.find((c) => c.slug === peer.slug))"
                  >
                    <span class="peer-main">
                      <span class="peer-name">{{ peer.name }}</span>
                      <span class="peer-meta">{{ [peer.processNode, peer.maxFreqText, peer.released].filter(Boolean).join(' · ') }}</span>
                    </span>
                    <el-icon aria-hidden="true"><Check v-if="peer.slug === activeChip.slug" /><ArrowRight v-else /></el-icon>
                  </button>
                </li>
              </ul>
            </div>
          </div>
        </aside>
      </div>
      </template>
    </div>
  </div>
</template>

<style scoped>
/* 芯片图谱三个视图（谱系 / 天梯 / 能效）统一沿用首页与顶栏的蓝灰配色令牌，子组件通过继承拿到同一套变量。 */
.chipmap-shell {
  --font-mono: "JetBrains Mono Variable", "Cascadia Mono", ui-monospace, SFMono-Regular, Menlo, monospace;
  --bg-page: #f2f3f5;
  --bg-surface: #ffffff;
  --bg-surface-muted: #e8eaee;
  --bg-elevated: #ffffff;
  --bg-image-stage: #ffffff;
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
  /* 站点没有统一警示色，沿用质量标签组件的琥珀色，保证文字与标签同色 */
  --color-warn: #b45309;
  --radius-sm: 4px;
  --radius-md: 8px;
  --radius-lg: 12px;
  --shadow-sm: 0 2px 10px rgb(15 17 21 / 5%);
  /* 页内 Element Plus 控件跟随蓝色主色，避免出现全站默认红色 */
  --el-color-primary: var(--color-primary);
  --el-color-primary-light-3: #3b82f6;
  --el-color-primary-light-5: #60a5fa;
  --el-color-primary-light-7: #93c5fd;
  --el-color-primary-light-8: #bfdbfe;
  --el-color-primary-light-9: var(--color-primary-soft);
  --el-color-primary-dark-2: var(--color-primary-hover);
  --el-bg-color: var(--bg-surface);
  --el-bg-color-overlay: var(--bg-surface);
  --el-fill-color-blank: var(--bg-surface);
  --el-fill-color-light: var(--bg-surface-muted);
  --el-text-color-primary: var(--text-primary);
  --el-text-color-regular: var(--text-primary);
  --el-text-color-secondary: var(--text-secondary);
  --el-text-color-placeholder: var(--text-muted);
  --el-border-color: var(--border-color);
  --el-border-color-light: var(--border-subtle);
  --el-border-color-lighter: var(--border-subtle);
  --el-border-color-extra-light: var(--border-subtle);

  min-block-size: calc(100dvh - var(--header-height));
  padding: 1.75rem clamp(1rem, 3vw, 2rem) 4rem;
  background: var(--bg-page);
  color: var(--text-primary);
  color-scheme: light;
}

.chipmap-shell.is-dark {
  --bg-page: #0a0b0e;
  --bg-surface: #12141a;
  --bg-surface-muted: #1a1d26;
  --bg-elevated: #161922;
  /* 暗色下保留冷银展台，配合 multiply 让白底实拍图自然融合 */
  --bg-image-stage: #dde2eb;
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
  --color-warn: #fcd34d;
  --shadow-sm: 0 2px 12px rgb(0 0 0 / 34%);
  --el-color-primary-light-3: #60a5fa;
  --el-color-primary-light-5: #3b82f6;
  --el-color-primary-light-7: #1d4ed8;
  --el-color-primary-light-8: #1e3a8a;
  color-scheme: dark;
}

.chipmap-container {
  inline-size: min(100%, 82rem);
  margin-inline: auto;
  display: flex;
  flex-direction: column;
  gap: 1.125rem;
}

.chipmap-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
}

.head-left {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 1rem;
}

.chipmap-head h1 {
  margin: 0;
  color: var(--text-primary);
  font-size: clamp(1.875rem, 3vw, 2.4rem);
  font-weight: 300;
  letter-spacing: 0;
  line-height: 1.15;
}

.view-tabs {
  display: inline-flex;
  align-items: center;
  padding: 0.22rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  background: var(--bg-surface);
}

.view-tab {
  height: 2.05rem;
  padding-inline: 1rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.85rem;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 150ms ease, color 150ms ease;
}

.view-tab.is-active {
  background: var(--color-primary);
  color: var(--color-on-primary);
}

.aside-head-actions {
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
  flex-shrink: 0;
}

.aside-efficiency-btn {
  height: 1.9rem;
  padding-inline: 0.68rem;
  border: 1px solid color-mix(in srgb, var(--color-primary) 36%, var(--border-subtle));
  border-radius: 999px;
  background: color-mix(in srgb, var(--color-primary) 10%, transparent);
  color: var(--color-primary);
  font: inherit;
  font-size: 0.76rem;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
  transition: background-color 140ms ease, color 140ms ease;
}

.aside-efficiency-btn:hover {
  background: var(--color-primary);
  color: var(--color-on-primary);
}

.category-tabs {
  display: inline-flex;
  align-items: center;
  padding: 0.2rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  background: var(--bg-surface-muted);
}

.cat-tab {
  height: 2rem;
  padding-inline: 0.9375rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.8125rem;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 150ms ease, color 150ms ease;
}

.cat-tab.is-active {
  background: var(--color-primary);
  color: var(--color-on-primary);
}

.head-stats {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.stat-pill {
  padding: 0.25rem 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  background: var(--bg-surface-muted);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  color: var(--text-secondary);
}

.stat-pill.is-accent {
  border-color: color-mix(in srgb, var(--color-success) 35%, var(--border-subtle));
  color: var(--color-success);
}

.filter-bar {
  display: flex;
  flex-direction: column;
  gap: 0.625rem;
  padding: 0.875rem 1rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.875rem;
  background: var(--bg-surface-muted);
}

.brand-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 0.375rem;
}

.filter-pill {
  height: 1.8125rem;
  padding-inline: 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  background: var(--bg-surface);
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.8125rem;
  cursor: pointer;
}

.filter-pill.is-active {
  border-color: var(--color-primary);
  background: var(--color-primary);
  color: var(--color-on-primary);
}

.filter-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.625rem 0.875rem;
}

.select-wrap {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  font-size: 0.8125rem;
  color: var(--text-secondary);
}

.select-wrap select {
  height: 2rem;
  padding-inline: 0.625rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.5rem;
  background: var(--bg-surface);
  color: var(--text-primary);
  font: inherit;
  font-size: 0.8125rem;
}

.toggle-wrap {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  font-size: 0.8125rem;
  color: var(--text-secondary);
  cursor: pointer;
}

.search-box {
  flex: 1 1 13rem;
  min-inline-size: 11rem;
  max-inline-size: 20rem;
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  height: 2rem;
  padding-inline: 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  background: var(--bg-surface);
}

.search-icon {
  color: var(--text-muted);
  font-size: 0.875rem;
}

.search-box input {
  flex: 1;
  min-inline-size: 0;
  border: 0;
  background: transparent;
  color: var(--text-primary);
  font: inherit;
  font-size: 0.8125rem;
  outline: none;
}

.result-count {
  margin-inline-start: auto;
  font-family: var(--font-mono);
  font-size: 0.75rem;
  color: var(--text-muted);
}

.chipmap-workspace {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 25.5rem;
  align-items: start;
  gap: 1.25rem;
}

.lanes-column {
  min-inline-size: 0;
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.brand-lane {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  padding: 1rem 1.125rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.875rem;
  background: var(--bg-surface);
}

.lane-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.75rem;
  padding-block-end: 0.5rem;
  border-block-end: 1px solid var(--border-subtle);
}

.lane-title {
  margin: 0;
  font-size: 1rem;
  font-weight: 600;
  color: var(--text-primary);
  letter-spacing: 0;
}

.lane-counts {
  display: flex;
  gap: 0.625rem;
  font-family: var(--font-mono);
  font-size: 0.75rem;
  color: var(--text-muted);
}

.chip-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(13.5rem, 1fr));
  gap: 0.625rem;
}

.chip-node {
  display: flex;
  flex-direction: column;
  gap: 0.45rem;
  padding: 0.75rem 0.875rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.75rem;
  background: var(--bg-surface-muted);
  text-align: left;
  font: inherit;
  cursor: pointer;
  transition: border-color 140ms ease, background-color 140ms ease, transform 140ms ease;
}

.chip-node:hover {
  border-color: var(--border-color);
  transform: translateY(-1px);
}

.chip-node.is-selected {
  border-color: var(--color-primary);
  background: color-mix(in srgb, var(--color-primary) 5%, var(--bg-surface));
  box-shadow: 0 0 0 1px color-mix(in srgb, var(--color-primary) 35%, transparent);
}

.node-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.node-badges {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 0.35rem;
  min-inline-size: 0;
}

.brand-badge {
  padding: 0.1rem 0.45rem;
  border-radius: 0.35rem;
  background: var(--bg-surface-muted);
  border: 1px solid var(--border-subtle);
  font-size: 0.7rem;
  font-weight: 600;
  color: var(--text-primary);
}

.process-badge {
  padding: 0.1rem 0.45rem;
  border-radius: 0.35rem;
  background: var(--bg-surface);
  border: 1px solid var(--border-subtle);
  font-family: var(--font-mono);
  font-size: 0.7rem;
  font-weight: 600;
  color: var(--text-secondary);
}

.process-badge.is-leading {
  border-color: color-mix(in srgb, var(--color-success) 45%, var(--border-subtle));
  color: var(--color-success);
}

.node-year {
  font-family: var(--font-mono);
  font-size: 0.7rem;
  color: var(--text-muted);
}

.node-name {
  font-size: 0.875rem;
  font-weight: 600;
  line-height: 1.38;
  color: var(--text-primary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}

.node-spec-line {
  display: flex;
  align-items: center;
  gap: 0.45rem;
  min-block-size: 1.125rem;
  font-family: var(--font-mono);
  font-size: 0.75rem;
  color: var(--text-secondary);
}

.node-core {
  min-inline-size: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--text-muted);
}

.node-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.375rem;
  padding-top: 0.35rem;
  border-top: 1px dashed var(--border-subtle);
  font-size: 0.75rem;
}

.linked-badge {
  font-weight: 600;
  color: var(--color-success);
}

.linked-badge.is-standalone {
  font-weight: 400;
  color: var(--text-muted);
}

.node-price-range {
  font-family: var(--font-mono);
  font-size: 0.7rem;
  color: var(--text-secondary);
}

.detail-aside {
  position: sticky;
  top: calc(var(--header-height) + 1rem);
}

.aside-card {
  display: flex;
  flex-direction: column;
  gap: 0.875rem;
  padding: 1.125rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.875rem;
  background: var(--bg-surface);
  max-block-size: calc(100dvh - var(--header-height) - 2rem);
  overflow-y: auto;
}

.aside-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 0.625rem;
}

.aside-title-group {
  min-inline-size: 0;
  display: flex;
  flex-direction: column;
  gap: 0.3rem;
}

.aside-brand-pill {
  align-self: flex-start;
  padding: 0.1rem 0.5rem;
  border-radius: 999px;
  background: var(--bg-surface-muted);
  color: var(--text-secondary);
  font-size: 0.72rem;
  font-weight: 600;
}

.aside-title {
  margin: 0;
  font-size: 1.125rem;
  font-weight: 700;
  color: var(--text-primary);
  letter-spacing: 0;
  line-height: 1.3;
}

.aside-detail-link {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 0.2rem;
  font-size: 0.8125rem;
  color: var(--color-primary);
  text-decoration: none;
  font-weight: 500;
}

.aside-detail-link:hover {
  text-decoration: underline;
}

.aside-meta-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  font-family: var(--font-mono);
  font-size: 0.75rem;
  color: var(--text-secondary);
}

.aside-meta-strip span {
  padding: 0.15rem 0.55rem;
  border-radius: 0.4rem;
  background: var(--bg-surface-muted);
}

.relation-graph-box {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  padding: 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.75rem;
  background: var(--bg-surface-muted);
}

.graph-box-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 0.75rem;
}

.graph-box-label {
  font-weight: 600;
  color: var(--text-primary);
}

.graph-box-count {
  font-family: var(--font-mono);
  color: var(--text-muted);
}

.svg-stage {
  inline-size: 100%;
}

.relation-svg {
  display: block;
  inline-size: 100%;
  block-size: auto;
}

.relation-curve {
  fill: none;
  stroke: var(--border-color);
  stroke-width: 1.5;
  transition: stroke 140ms ease, stroke-width 140ms ease;
}

.relation-curve.is-hot {
  stroke: var(--color-primary);
  stroke-width: 2.25;
}

.hub-rect {
  fill: var(--color-primary);
}

.hub-tag {
  fill: var(--color-on-primary);
  opacity: 0.78;
  font-size: 10px;
  font-family: var(--font-mono);
}

.hub-name {
  fill: var(--color-on-primary);
  font-size: 11px;
  font-weight: 600;
}

.target-node {
  cursor: pointer;
}

.target-rect {
  fill: var(--bg-surface);
  stroke: var(--border-subtle);
  stroke-width: 1;
  transition: stroke 140ms ease;
}

.target-node.is-hot .target-rect {
  stroke: var(--color-primary);
}

.target-dot {
  fill: var(--color-primary);
}

.target-name {
  fill: var(--text-primary);
  font-size: 11px;
  font-weight: 500;
}

.aside-specs {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 0.375rem;
}

.aside-spec-row {
  display: grid;
  grid-template-columns: 5.5rem minmax(0, 1fr);
  gap: 0.5rem;
  font-size: 0.8125rem;
  line-height: 1.5;
}

.aside-spec-row dt {
  color: var(--text-muted);
}

.aside-spec-row dd {
  margin: 0;
  color: var(--text-primary);
  word-break: break-word;
}

.aside-actions {
  display: flex;
  flex-direction: column;
  gap: 0.45rem;
}

.action-btn-primary,
.action-btn-secondary {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.375rem;
  min-block-size: 2.25rem;
  padding-inline: 0.9375rem;
  border-radius: 999px;
  font: inherit;
  font-size: 0.8125rem;
  font-weight: 500;
  cursor: pointer;
}

.action-btn-primary {
  border: 1px solid var(--color-primary);
  background: var(--color-primary);
  color: var(--color-on-primary);
}

.action-btn-primary:hover {
  opacity: 0.88;
}

.action-btn-secondary {
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  color: var(--text-primary);
}

.action-btn-secondary:hover {
  border-color: var(--border-color);
  background: var(--bg-surface-muted);
}

.linked-section,
.peers-section {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  padding-top: 0.625rem;
  border-top: 1px solid var(--border-subtle);
}

.linked-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.sub-block-title {
  margin: 0;
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--text-primary);
  letter-spacing: 0;
}

.price-band-pill {
  font-family: var(--font-mono);
  font-size: 0.72rem;
  color: var(--color-success);
  font-weight: 600;
}

.linked-list,
.peer-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
  gap: 0.375rem;
}

.linked-item {
  display: flex;
  align-items: center;
  gap: 0.625rem;
  padding: 0.45rem 0.55rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.625rem;
  background: var(--bg-surface-muted);
  text-decoration: none;
  transition: border-color 140ms ease;
}

.linked-item:hover {
  border-color: var(--border-color);
}

.linked-thumb {
  flex: none;
  inline-size: 2.5rem;
  block-size: 2.5rem;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 0.45rem;
  background: var(--bg-image-stage);
  color: var(--text-secondary);
}

.linked-thumb img {
  max-inline-size: 86%;
  max-block-size: 86%;
  object-fit: contain;
  mix-blend-mode: multiply;
}

.linked-info {
  min-inline-size: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 0.15rem;
}

.linked-name {
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.linked-meta {
  display: flex;
  justify-content: space-between;
  gap: 0.5rem;
  font-family: var(--font-mono);
  font-size: 0.72rem;
  color: var(--text-muted);
}

.peer-item {
  inline-size: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  padding: 0.5rem 0.6875rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.625rem;
  background: var(--bg-surface-muted);
  color: var(--text-primary);
  text-align: left;
  font: inherit;
  cursor: pointer;
}

.peer-item:hover {
  border-color: var(--border-color);
}

.peer-main {
  min-inline-size: 0;
  display: flex;
  flex-direction: column;
  gap: 0.15rem;
}

.peer-name {
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.peer-meta {
  font-family: var(--font-mono);
  font-size: 0.72rem;
  color: var(--text-muted);
}

.chipmap-skeleton {
  block-size: 28rem;
  border-radius: 0.875rem;
  background: var(--bg-surface-muted);
}

.chipmap-error,
.empty-lanes {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 0.75rem;
  padding: 2.5rem 1.5rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.875rem;
  background: var(--bg-surface-muted);
  color: var(--text-secondary);
}

@media (max-width: 1040px) {
  .chipmap-workspace {
    grid-template-columns: minmax(0, 1fr);
  }
  .detail-aside {
    position: static;
  }
  .aside-card {
    max-block-size: none;
  }
}
</style>
