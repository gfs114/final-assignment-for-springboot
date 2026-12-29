<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { FullScreen, QuestionFilled, RefreshRight, Search } from '@element-plus/icons-vue'
import {
  analyzeBenchmarkCurves,
  getBenchmarkCharts,
  getBenchmarkCurvesBatch,
  getBenchmarkSeries
} from '../../api/benchmark.js'
import {
  parseQualityFlags,
  previewReadY,
  previewSolveX,
  resolveSeriesColor
} from '../../utils/benchmark/benchmarkColors.js'
import BenchmarkCurveChart from '../benchmark/BenchmarkCurveChart.vue'
import BenchmarkQualityTag from '../benchmark/BenchmarkQualityTag.vue'

const props = defineProps({
  darkMode: Boolean,
  initialFocusModel: { type: String, default: '' }
})

const EFFICIENCY_CHARTS = [
  { slug: 'mobile-soc-spec26', label: 'CPU 单核', suites: ['INT', 'FP'], coreGroups: ['super', 'large', 'medium', 'small'] },
  { slug: 'mobile-soc-efficiency-gb7', label: 'CPU 多核', suites: ['GB6', 'GB7'], coreGroups: [] },
  { slug: 'mobile-soc-efficiency-snl', label: 'GPU 能效', suites: [], coreGroups: [] },
  { slug: 'laptop-gpu-efficiency', label: '笔记本显卡', suites: [], coreGroups: [] }
]

const CORE_LABELS = {
  super: '超大核',
  large: '大核',
  medium: '中核',
  small: '小核'
}

const chartsMeta = ref({})
const activeChartSlug = ref('mobile-soc-spec26')
const activeSuite = ref('INT')
const activeCoreGroup = ref('super')
const seriesOptions = ref([])
const selectedIds = ref([])
const loadedCurves = ref([])
const loading = ref(false)
const loadError = ref('')

const searchQuery = ref('')
const showEndLabels = ref(true)
const showGrid = ref(true)
const highlightRange = ref(true)
const panelCollapsed = ref(false)
const isFullscreen = ref(false)
const highlightedId = ref(null)

// 同功耗 / 同性能参考线状态：拖动实时走前端预览，松手走后端 BenchmarkCurve 统一校验。
const analysisMode = ref('free') // free | power | score
const referenceValue = ref(null)
const serverAnalysis = ref(null)
const analyzing = ref(false)
const zoomWindow = ref(null)

// 精简 4 步交互读图引导（直接驱动当前真实曲线，不硬编码死机型文案）
const guideOpen = ref(false)
const guideStep = ref(0)

let loadSeq = 0
let analyzeSeq = 0

const currentChartDef = computed(() => (
  EFFICIENCY_CHARTS.find((c) => c.slug === activeChartSlug.value) || EFFICIENCY_CHARTS[0]
))

const currentChartMeta = computed(() => chartsMeta.value[activeChartSlug.value] || null)

const filteredOptions = computed(() => {
  const kw = searchQuery.value.trim().toLowerCase()
  return seriesOptions.value.filter((opt) => {
    if (currentChartDef.value.suites.length && activeSuite.value && opt.suite && opt.suite !== activeSuite.value) {
      return false
    }
    if (currentChartDef.value.coreGroups.length && activeCoreGroup.value && opt.coreGroup && opt.coreGroup !== activeCoreGroup.value) {
      return false
    }
    if (kw) {
      const hay = `${opt.modelName} ${opt.brandGroup} ${opt.coreName || ''}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

const curveBounds = computed(() => {
  let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity
  for (const c of loadedCurves.value) {
    for (const p of c.points || []) {
      const x = Number(p.x), y = Number(p.y)
      if (x < minX) minX = x
      if (x > maxX) maxX = x
      if (y < minY) minY = y
      if (y > maxY) maxY = y
    }
  }
  if (!Number.isFinite(minX)) return { minX: 0, maxX: 10, minY: 0, maxY: 10 }
  return { minX, maxX, minY, maxY }
})

const recommendedRange = computed(() => (
  loadedCurves.value.find((c) => c.recommendedRange)?.recommendedRange || null
))

const xUnit = computed(() => currentChartMeta.value?.xUnit || loadedCurves.value[0]?.series?.xUnit || 'W')
const yUnit = computed(() => currentChartMeta.value?.yUnit || loadedCurves.value[0]?.series?.yUnit || '分')
const xLabel = computed(() => currentChartMeta.value?.xLabel || `主板功耗 (${xUnit.value})`)
const yLabel = computed(() => currentChartMeta.value?.yLabel || `性能得分 (${yUnit.value})`)

const decoratedCurves = computed(() => loadedCurves.value.map((c, idx) => ({
  ...c,
  color: resolveSeriesColor(c.brandGroup, c.modelName, idx)
})))

// 实时读数列表：优先采用松手后的后端精确校验结果，拖动过程中使用对齐口径的前端预览。
const inspectorReadings = computed(() => {
  if (analysisMode.value === 'free' || !Number.isFinite(referenceValue.value)) return []
  const val = Number(referenceValue.value)
  const serverMap = new Map()
  if (
    serverAnalysis.value
    && serverAnalysis.value.mode === analysisMode.value
    && Math.abs(Number(serverAnalysis.value.targetValue) - val) < 0.005
  ) {
    for (const item of serverAnalysis.value.items || []) {
      serverMap.set(item.seriesId, item)
    }
  }

  return decoratedCurves.value.map((c) => {
    const srv = serverMap.get(c.series.id)
    if (srv) {
      return {
        seriesId: c.series.id,
        modelName: c.modelName,
        coreName: c.series.coreName,
        color: c.color,
        method: c.series.method,
        blocked: c.series.blocked,
        readings: srv.readings || [],
        multiSolution: srv.multiSolution,
        note: srv.note || '',
        verified: true
      }
    }
    const isScatter = c.series.method === 'scatter_svg'
    if (analysisMode.value === 'power') {
      const hit = previewReadY(c.points, c.series.method, val, xUnit.value)
      return {
        seriesId: c.series.id,
        modelName: c.modelName,
        coreName: c.series.coreName,
        color: c.color,
        method: c.series.method,
        blocked: c.series.blocked,
        readings: hit ? [hit] : [],
        multiSolution: false,
        note: hit ? '' : (isScatter ? '离散实测点，该功耗无实测记录' : '超出该曲线覆盖范围'),
        verified: false
      }
    }
    const hits = previewSolveX(c.points, c.series.method, val)
    return {
      seriesId: c.series.id,
      modelName: c.modelName,
      coreName: c.series.coreName,
      color: c.color,
      method: c.series.method,
      blocked: c.series.blocked,
      readings: hits,
      multiSolution: hits.length > 1,
      note: !hits.length
        ? (isScatter ? '离散实测点，无匹配该分值的实测点' : '曲线未覆盖该性能区间')
        : (hits.length > 1 ? '存在性能回落，对应多个功耗解' : ''),
      verified: false
    }
  })
})

const GUIDE_STEPS = computed(() => {
  const first = decoratedCurves.value[0]?.modelName || '旗舰芯片'
  const second = decoratedCurves.value[1]?.modelName || '对比芯片'
  const rangeText = recommendedRange.value
    ? `${recommendedRange.value.low}–${recommendedRange.value.high}${xUnit.value}`
    : '常用中低功耗区间'
  return [
    {
      title: '越靠左上，能效越强',
      body: `横轴为 ${xLabel.value}，纵轴为 ${yLabel.value}。在同一功耗下曲线越高代表性能越强；同一性能下越靠左代表越省电。当前已为你高亮 ${rangeText}。`
    },
    {
      title: '同功耗对比（垂直参考线）',
      body: `点击或左右拖动蓝色垂直参考线，右侧面板即时对比 ${first} 与 ${second} 在同一功耗下的性能得分，松手后由后端按统一口径校验。`
    },
    {
      title: '同性能对比（水平参考线）',
      body: '切到同性能模式后上下拖动红色水平线，直观比较达到同一分数谁功耗更低；若显卡或芯片高功耗段出现回落，系统会完整标出全部功耗解。'
    },
    {
      title: '严守离散点与覆盖边界',
      body: '带「离散实测点」标记的芯片（如仅测得 2 点的 A20 Pro）只画圆点不连线，未覆盖区间不外推造数，确保每一项读数都忠于实测。'
    }
  ]
})

function pickDefaultIds(options = []) {
  const pool = options.filter((opt) => {
    if (currentChartDef.value.suites.length && activeSuite.value && opt.suite && opt.suite !== activeSuite.value) {
      return false
    }
    if (currentChartDef.value.coreGroups.length && activeCoreGroup.value && opt.coreGroup && opt.coreGroup !== activeCoreGroup.value) {
      return false
    }
    return true
  })
  const picked = []
  if (props.initialFocusModel) {
    const focusKey = props.initialFocusModel.toLowerCase()
    const match = pool.find((o) => o.modelName.toLowerCase().includes(focusKey))
    if (match) picked.push(match.seriesId)
  }
  const preferred = pool.filter((o) => {
    try {
      return JSON.parse(o.metadata || '{}').defaultVisible === true
    } catch {
      return false
    }
  })
  const candidates = preferred.length ? preferred : pool
  for (const item of candidates) {
    if (!picked.includes(item.seriesId)) picked.push(item.seriesId)
    if (picked.length >= 4) break
  }
  // 单核视图尽量带入一颗离散点机型（如 A20 Pro），方便用户直观感受散点与曲线混排。
  const scatter = pool.find((o) => o.curveMethod === 'scatter_svg' && !picked.includes(o.seriesId))
  if (scatter && picked.length < 5) picked.push(scatter.seriesId)
  return picked
}

async function fetchSeriesAndCurves() {
  const seq = ++loadSeq
  loading.value = true
  loadError.value = ''
  serverAnalysis.value = null
  zoomWindow.value = null
  try {
    const options = await getBenchmarkSeries(activeChartSlug.value)
    if (seq !== loadSeq) return
    seriesOptions.value = Array.isArray(options) ? options : []
    const nextIds = pickDefaultIds(seriesOptions.value)
    selectedIds.value = nextIds
    await fetchCurvesByIds(nextIds, seq)
  } catch {
    if (seq === loadSeq) {
      loadError.value = '能效曲线数据加载失败，请稍后重试'
      loadedCurves.value = []
    }
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

async function fetchCurvesByIds(ids, seqOverride = null) {
  const seq = seqOverride ?? ++loadSeq
  if (!ids.length) {
    loadedCurves.value = []
    return
  }
  loading.value = true
  try {
    const data = await getBenchmarkCurvesBatch(ids)
    if (seq !== loadSeq) return
    loadedCurves.value = Array.isArray(data) ? data : []
    if (analysisMode.value !== 'free') {
      initReferenceValue(analysisMode.value)
    }
  } catch {
    if (seq === loadSeq) loadError.value = '曲线点位拉取失败'
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

function switchChart(slug) {
  if (activeChartSlug.value === slug) return
  activeChartSlug.value = slug
  const cfg = EFFICIENCY_CHARTS.find((c) => c.slug === slug)
  activeSuite.value = cfg?.suites?.[0] || ''
  activeCoreGroup.value = cfg?.coreGroups?.[0] || ''
  analysisMode.value = 'free'
  referenceValue.value = null
  highlightedId.value = null
  fetchSeriesAndCurves()
}

function switchSuite(suite) {
  if (activeSuite.value === suite) return
  activeSuite.value = suite
  const nextIds = pickDefaultIds(seriesOptions.value)
  selectedIds.value = nextIds
  fetchCurvesByIds(nextIds)
}

function switchCoreGroup(group) {
  if (activeCoreGroup.value === group) return
  activeCoreGroup.value = group
  const nextIds = pickDefaultIds(seriesOptions.value)
  selectedIds.value = nextIds
  fetchCurvesByIds(nextIds)
}

function toggleSeries(seriesId) {
  const exists = selectedIds.value.includes(seriesId)
  const next = exists
    ? selectedIds.value.filter((id) => id !== seriesId)
    : [...selectedIds.value.slice(0, 11), seriesId]
  selectedIds.value = next
  fetchCurvesByIds(next)
}

function initReferenceValue(mode) {
  const b = curveBounds.value
  if (mode === 'power') {
    const mid = recommendedRange.value
      ? (Number(recommendedRange.value.low) + Number(recommendedRange.value.high)) / 2
      : (b.minX + b.maxX) / 2
    referenceValue.value = Math.round(mid * 100) / 100
  } else if (mode === 'score') {
    referenceValue.value = Math.round(((b.minY + b.maxY) / 2) * 100) / 100
  } else {
    referenceValue.value = null
  }
  if (mode !== 'free' && Number.isFinite(referenceValue.value)) {
    commitReference(referenceValue.value)
  }
}

function setAnalysisMode(mode) {
  analysisMode.value = mode
  serverAnalysis.value = null
  if (mode === 'free') {
    referenceValue.value = null
    return
  }
  initReferenceValue(mode)
}

function onReferenceChange(val) {
  referenceValue.value = val
}

async function commitReference(val) {
  if (analysisMode.value === 'free' || !selectedIds.value.length || !Number.isFinite(val)) return
  const seq = ++analyzeSeq
  analyzing.value = true
  try {
    const res = await analyzeBenchmarkCurves(selectedIds.value, analysisMode.value, val)
    if (seq === analyzeSeq) serverAnalysis.value = res
  } catch {
    // 保留前端实时预览结果
  } finally {
    if (seq === analyzeSeq) analyzing.value = false
  }
}

function applyZoomPreset(preset) {
  const b = curveBounds.value
  if (preset === 'full') {
    zoomWindow.value = null
    return
  }
  if (preset === 'focus' && recommendedRange.value) {
    const pad = (Number(recommendedRange.value.high) - Number(recommendedRange.value.low)) * 0.25
    zoomWindow.value = {
      xMin: Math.max(0, Number(recommendedRange.value.low) - pad),
      xMax: Number(recommendedRange.value.high) + pad
    }
    return
  }
  if (preset === 'peak') {
    const span = b.maxX - b.minX
    zoomWindow.value = { xMin: Math.max(0, b.maxX - span * 0.45), xMax: b.maxX * 1.05 }
  }
}

function applyGuideStep(stepIdx) {
  guideStep.value = stepIdx
  if (stepIdx === 0) {
    highlightRange.value = true
    setAnalysisMode('free')
  } else if (stepIdx === 1) {
    setAnalysisMode('power')
  } else if (stepIdx === 2) {
    setAnalysisMode('score')
  } else {
    setAnalysisMode('free')
    zoomWindow.value = null
  }
}

function openGuide() {
  guideOpen.value = !guideOpen.value
  if (guideOpen.value) applyGuideStep(0)
}

function onKeydown(ev) {
  if (ev.key === 'Escape' && isFullscreen.value) {
    isFullscreen.value = false
  }
}

watch(() => props.initialFocusModel, (val) => {
  if (val && seriesOptions.value.length) {
    const nextIds = pickDefaultIds(seriesOptions.value)
    selectedIds.value = nextIds
    fetchCurvesByIds(nextIds)
  }
})

onMounted(async () => {
  window.addEventListener('keydown', onKeydown)
  try {
    const list = await getBenchmarkCharts()
    const map = {}
    for (const c of list || []) map[c.slug] = c
    chartsMeta.value = map
  } catch {
    // 元数据缺失时使用默认单位
  }
  await fetchSeriesAndCurves()
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
})
</script>

<template>
  <div class="efficiency-workbench" :class="{ 'is-dark': darkMode, 'is-fullscreen': isFullscreen }">
    <div class="ew-toolbar">
      <div class="ew-chart-tabs" role="tablist" aria-label="切换能效图表类型">
        <button
          v-for="item in EFFICIENCY_CHARTS"
          :key="item.slug"
          type="button"
          role="tab"
          class="ew-tab-btn"
          :class="{ active: activeChartSlug === item.slug }"
          :aria-selected="activeChartSlug === item.slug"
          @click="switchChart(item.slug)"
        >
          {{ item.label }}
        </button>
      </div>

      <div class="ew-sub-controls">
        <div v-if="currentChartDef.suites.length" class="ew-seg">
          <button
            v-for="s in currentChartDef.suites"
            :key="s"
            type="button"
            class="ew-seg-btn"
            :class="{ active: activeSuite === s }"
            @click="switchSuite(s)"
          >
            {{ s }}
          </button>
        </div>

        <div v-if="currentChartDef.coreGroups.length" class="ew-seg">
          <button
            v-for="g in currentChartDef.coreGroups"
            :key="g"
            type="button"
            class="ew-seg-btn"
            :class="{ active: activeCoreGroup === g }"
            @click="switchCoreGroup(g)"
          >
            {{ CORE_LABELS[g] || g }}
          </button>
        </div>

        <label class="ew-toggle"><input v-model="showEndLabels" type="checkbox"><span>显示名称</span></label>
        <label class="ew-toggle"><input v-model="showGrid" type="checkbox"><span>显示网格</span></label>

        <button type="button" class="ew-action-btn" :class="{ active: guideOpen }" @click="openGuide">
          <el-icon aria-hidden="true"><QuestionFilled /></el-icon>
          <span>读图指南</span>
        </button>

        <button type="button" class="ew-action-btn" @click="panelCollapsed = !panelCollapsed">
          {{ panelCollapsed ? '展开面板' : '收起面板' }}
        </button>

        <button type="button" class="ew-action-btn" @click="isFullscreen = !isFullscreen">
          <el-icon aria-hidden="true"><FullScreen /></el-icon>
          <span>{{ isFullscreen ? '退出全屏' : '全屏' }}</span>
        </button>
      </div>
    </div>

    <div v-if="guideOpen" class="ew-guide-bar">
      <div class="guide-step-copy">
        <span class="guide-step-badge">0{{ guideStep + 1 }} / 0{{ GUIDE_STEPS.length }}</span>
        <strong>{{ GUIDE_STEPS[guideStep].title }}</strong>
        <p>{{ GUIDE_STEPS[guideStep].body }}</p>
      </div>
      <div class="guide-step-actions">
        <button type="button" class="ew-action-btn" :disabled="guideStep === 0" @click="applyGuideStep(guideStep - 1)">上一步</button>
        <button
          v-if="guideStep < GUIDE_STEPS.length - 1"
          type="button"
          class="ew-primary-btn"
          @click="applyGuideStep(guideStep + 1)"
        >
          下一步
        </button>
        <button v-else type="button" class="ew-primary-btn" @click="guideOpen = false">完成</button>
      </div>
    </div>

    <div class="ew-main" :class="{ 'is-collapsed': panelCollapsed }">
      <div class="ew-stage-card">
        <div v-if="loading && !loadedCurves.length" class="ew-empty">正在加载能效曲线...</div>
        <div v-else-if="loadError" class="ew-empty is-error">{{ loadError }}</div>
        <div v-else-if="!decoratedCurves.length" class="ew-empty">请在右侧勾选至少一条芯片曲线开始对比</div>
        <BenchmarkCurveChart
          v-else
          :curves="decoratedCurves"
          :x-label="xLabel"
          :y-label="yLabel"
          :x-unit="xUnit"
          :y-unit="yUnit"
          :recommended-range="recommendedRange"
          :highlight-range="highlightRange"
          :analysis-mode="analysisMode"
          :reference-value="referenceValue"
          :highlighted-id="highlightedId"
          :show-end-labels="showEndLabels"
          :show-grid="showGrid"
          :zoom-window="zoomWindow"
          :dark-mode="darkMode"
          :height="isFullscreen ? 'calc(100vh - 220px)' : '470px'"
          @reference-change="onReferenceChange"
          @reference-commit="commitReference"
          @select-series="highlightedId = highlightedId === $event ? null : $event"
        />

        <div class="ew-bottom-bar">
          <div class="ew-mode-group">
            <button type="button" class="ew-mode-btn" :class="{ active: analysisMode === 'free' }" @click="setAnalysisMode('free')">
              自由查看
            </button>
            <button type="button" class="ew-mode-btn" :class="{ active: analysisMode === 'power' }" @click="setAnalysisMode('power')">
              同功耗对比
            </button>
            <button type="button" class="ew-mode-btn" :class="{ active: analysisMode === 'score' }" @click="setAnalysisMode('score')">
              同性能对比
            </button>
          </div>

          <div v-if="analysisMode !== 'free' && Number.isFinite(referenceValue)" class="ew-ref-slider">
            <span>{{ analysisMode === 'power' ? '目标功耗' : '目标性能' }}</span>
            <input
              type="range"
              :min="analysisMode === 'power' ? curveBounds.minX : curveBounds.minY"
              :max="analysisMode === 'power' ? curveBounds.maxX : curveBounds.maxY"
              :step="analysisMode === 'power' ? 0.05 : 0.1"
              :value="referenceValue"
              @input="onReferenceChange(Number($event.target.value))"
              @change="commitReference(Number($event.target.value))"
            >
            <strong class="ref-num">
              {{ Number(referenceValue).toFixed(2) }} {{ analysisMode === 'power' ? xUnit : yUnit }}
            </strong>
          </div>

          <div class="ew-zoom-group">
            <button type="button" class="ew-mini-btn" @click="applyZoomPreset('full')">完整视图</button>
            <button v-if="recommendedRange" type="button" class="ew-mini-btn" @click="applyZoomPreset('focus')">重点功耗</button>
            <button type="button" class="ew-mini-btn" @click="applyZoomPreset('peak')">峰值区域</button>
            <button type="button" class="ew-mini-btn" @click="zoomWindow = null; highlightedId = null">
              <el-icon aria-hidden="true"><RefreshRight /></el-icon>
              <span>重置</span>
            </button>
          </div>
        </div>
      </div>

      <aside v-if="!panelCollapsed" class="ew-side-panel">
        <section v-if="analysisMode !== 'free' && inspectorReadings.length" class="ew-inspector">
          <div class="side-section-head">
            <h4>{{ analysisMode === 'power' ? '同功耗实时读数' : '同性能功耗反查' }}</h4>
            <span class="side-count">{{ analyzing ? '校验中...' : '后端口径' }}</span>
          </div>
          <ul class="reading-list">
            <li
              v-for="item in inspectorReadings"
              :key="item.seriesId"
              class="reading-item"
              @mouseenter="highlightedId = item.seriesId"
              @mouseleave="highlightedId = null"
            >
              <div class="reading-top">
                <span class="color-dot" :style="{ backgroundColor: item.color }"></span>
                <strong class="reading-name">{{ item.modelName }}</strong>
                <BenchmarkQualityTag v-if="item.method === 'scatter_svg'" flag="SCATTER_SVG" compact />
              </div>
              <div v-if="item.readings.length" class="reading-vals">
                <span v-for="(rd, idx) in item.readings" :key="idx" class="reading-badge">
                  {{ Number(rd.value).toFixed(2) }} {{ analysisMode === 'power' ? yUnit : xUnit }}
                  <em>{{ rd.interpolated ? '估算' : '实测' }}</em>
                </span>
              </div>
              <div v-if="item.note" class="reading-note" :class="{ 'is-multi': item.multiSolution }">{{ item.note }}</div>
            </li>
          </ul>
        </section>

        <section class="ew-selector">
          <div class="side-section-head">
            <h4>对比曲线</h4>
            <span class="side-count">{{ selectedIds.length }} / 12</span>
          </div>

          <div class="side-search">
            <el-icon aria-hidden="true"><Search /></el-icon>
            <input v-model="searchQuery" type="search" placeholder="筛选芯片或核心" maxlength="40">
          </div>

          <ul class="option-list">
            <li v-for="(opt, idx) in filteredOptions" :key="opt.seriesId">
              <button
                type="button"
                class="option-btn"
                :class="{ active: selectedIds.includes(opt.seriesId) }"
                @mouseenter="selectedIds.includes(opt.seriesId) && (highlightedId = opt.seriesId)"
                @mouseleave="highlightedId = null"
                @click="toggleSeries(opt.seriesId)"
              >
                <span
                  class="color-dot"
                  :style="{ backgroundColor: resolveSeriesColor(opt.brandGroup, opt.modelName, idx) }"
                ></span>
                <span class="opt-info">
                  <strong>{{ opt.modelName }}</strong>
                  <small v-if="opt.coreName">{{ opt.coreName }}</small>
                </span>
                <BenchmarkQualityTag
                  v-if="opt.curveMethod === 'scatter_svg'"
                  flag="SCATTER_SVG"
                  compact
                />
                <BenchmarkQualityTag
                  v-else-if="opt.blocked"
                  :flag="parseQualityFlags(opt.flags)[0] || 'VARIANT_ONLY'"
                  compact
                />
              </button>
            </li>
          </ul>
        </section>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.efficiency-workbench {
  display: grid;
  gap: 0.9rem;
}

.efficiency-workbench.is-fullscreen {
  position: fixed;
  inset: 0;
  z-index: 2100;
  padding: 1rem 1.25rem;
  background: var(--bg-page);
  overflow-y: auto;
  align-content: start;
}

.ew-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  padding: 0.9rem 1.1rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
}

.ew-chart-tabs,
.ew-sub-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.ew-tab-btn {
  min-block-size: 2rem;
  padding-inline: 0.9rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  background: var(--bg-surface);
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.82rem;
  font-weight: 600;
  cursor: pointer;
}

.ew-tab-btn.active {
  border-color: var(--color-primary);
  background: var(--color-primary);
  color: var(--color-on-primary);
}

.ew-seg {
  display: inline-flex;
  padding: 0.16rem;
  border-radius: 0.5rem;
  background: var(--bg-surface-muted);
  gap: 0.18rem;
}

.ew-seg-btn {
  min-block-size: 1.7rem;
  padding-inline: 0.6rem;
  border: 0;
  border-radius: 0.36rem;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.75rem;
  font-weight: 600;
  cursor: pointer;
}

.ew-seg-btn.active {
  background: var(--bg-surface);
  color: var(--color-primary);
  box-shadow: var(--shadow-sm);
}

.ew-toggle {
  display: inline-flex;
  align-items: center;
  gap: 0.32rem;
  font-size: 0.78rem;
  color: var(--text-secondary);
  cursor: pointer;
}

.ew-action-btn,
.ew-primary-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  min-block-size: 1.9rem;
  padding-inline: 0.72rem;
  border-radius: 999px;
  font: inherit;
  font-size: 0.78rem;
  font-weight: 600;
  cursor: pointer;
}

.ew-action-btn {
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  color: var(--text-primary);
}

.ew-action-btn.active,
.ew-action-btn:hover:not(:disabled) {
  border-color: var(--color-primary);
  color: var(--color-primary);
}

.ew-action-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.ew-primary-btn {
  border: 1px solid var(--color-primary);
  background: var(--color-primary);
  color: var(--color-on-primary);
}

.ew-guide-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem 1.25rem;
  padding: 0.85rem 1.1rem;
  border: 1px solid color-mix(in srgb, var(--color-primary) 34%, var(--border-subtle));
  border-radius: var(--radius-lg);
  background: color-mix(in srgb, var(--color-primary-soft) 65%, var(--bg-surface));
}

.guide-step-copy {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem 0.75rem;
  max-inline-size: 56rem;
}

.guide-step-badge {
  padding: 0.14rem 0.5rem;
  border-radius: 999px;
  background: var(--color-primary);
  color: var(--color-on-primary);
  font-family: var(--font-mono);
  font-size: 0.72rem;
  font-weight: 700;
}

.guide-step-copy p {
  margin: 0;
  font-size: 0.82rem;
  color: var(--text-secondary);
  line-height: 1.45;
}

.guide-step-actions {
  display: flex;
  gap: 0.45rem;
}

.ew-main {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 19.5rem;
  gap: 1rem;
  align-items: start;
}

.ew-main.is-collapsed {
  grid-template-columns: minmax(0, 1fr);
}

.ew-stage-card {
  display: grid;
  gap: 0.75rem;
  padding: 1rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  min-inline-size: 0;
}

.ew-empty {
  min-block-size: 26rem;
  display: grid;
  place-items: center;
  color: var(--text-secondary);
  font-size: 0.9rem;
}

.ew-empty.is-error {
  color: var(--color-danger);
}

.ew-bottom-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.65rem;
  padding-top: 0.7rem;
  border-top: 1px solid var(--border-subtle);
}

.ew-mode-group,
.ew-zoom-group {
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem;
}

.ew-mode-btn,
.ew-mini-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  height: 1.9rem;
  padding-inline: 0.7rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  background: var(--bg-surface);
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.76rem;
  font-weight: 600;
  cursor: pointer;
}

.ew-mode-btn.active {
  border-color: var(--color-primary);
  background: var(--color-primary-soft);
  color: var(--color-primary);
}

.ew-ref-slider {
  display: inline-flex;
  align-items: center;
  gap: 0.55rem;
  font-size: 0.78rem;
  color: var(--text-secondary);
}

.ew-ref-slider input[type='range'] {
  inline-size: 9rem;
  accent-color: var(--color-primary);
}

.ref-num {
  font-family: var(--font-mono);
  color: var(--color-primary);
  min-inline-size: 4.5rem;
}

.ew-side-panel {
  display: grid;
  gap: 0.9rem;
}

.ew-inspector,
.ew-selector {
  display: grid;
  gap: 0.65rem;
  padding: 0.95rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
}

.side-section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.side-section-head h4 {
  margin: 0;
  font-size: 0.9rem;
  font-weight: 700;
  letter-spacing: 0;
}

.side-count {
  font-family: var(--font-mono);
  font-size: 0.74rem;
  color: var(--text-secondary);
}

.reading-list,
.option-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 0.45rem;
}

.option-list {
  max-block-size: 27rem;
  overflow-y: auto;
  padding-inline-end: 0.2rem;
}

.reading-item {
  display: grid;
  gap: 0.3rem;
  padding: 0.55rem 0.65rem;
  border-radius: 0.55rem;
  background: var(--bg-surface-muted);
}

.reading-top {
  display: flex;
  align-items: center;
  gap: 0.4rem;
}

.reading-name {
  font-size: 0.8rem;
  font-weight: 700;
}

.reading-vals {
  display: flex;
  flex-wrap: wrap;
  gap: 0.35rem;
}

.reading-badge {
  display: inline-flex;
  align-items: center;
  gap: 0.28rem;
  padding: 0.14rem 0.48rem;
  border-radius: 0.38rem;
  background: var(--bg-surface);
  font-family: var(--font-mono);
  font-size: 0.78rem;
  font-weight: 700;
}

.reading-badge em {
  font-style: normal;
  font-size: 0.66rem;
  font-weight: 600;
  opacity: 0.65;
}

.reading-note {
  font-size: 0.72rem;
  color: var(--text-secondary);
}

.reading-note.is-multi {
  color: var(--color-warn);
  font-weight: 600;
}

.side-search {
  display: flex;
  align-items: center;
  gap: 0.4rem;
  height: 2rem;
  padding-inline: 0.65rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.5rem;
  background: var(--bg-surface);
  color: var(--text-secondary);
}

.side-search input {
  flex: 1;
  min-inline-size: 0;
  border: 0;
  outline: none;
  background: transparent;
  color: var(--text-primary);
  font: inherit;
  font-size: 0.78rem;
}

.option-btn {
  inline-size: 100%;
  display: flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.5rem 0.6rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.55rem;
  background: var(--bg-surface);
  color: var(--text-primary);
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition: border-color 140ms ease, background-color 140ms ease;
}

.option-btn.active {
  border-color: var(--color-primary);
  background: var(--color-primary-soft);
}

.color-dot {
  inline-size: 0.55rem;
  block-size: 0.55rem;
  border-radius: 999px;
  flex: none;
}

.opt-info {
  flex: 1;
  min-inline-size: 0;
  display: grid;
  gap: 0.1rem;
}

.opt-info strong {
  font-size: 0.78rem;
  font-weight: 700;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.opt-info small {
  font-size: 0.68rem;
  color: var(--text-secondary);
}

@media (max-width: 64rem) {
  .ew-main {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
