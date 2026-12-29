<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowRight, Check, Plus, Search } from '@element-plus/icons-vue'
import { getBenchmarkRankings, getDeviceLabProfile } from '../../api/benchmark.js'
import { parseQualityFlags, resolveSeriesColor } from '../../utils/benchmark/benchmarkColors.js'
import BenchmarkQualityTag from '../benchmark/BenchmarkQualityTag.vue'
import BenchmarkCurveChart from '../benchmark/BenchmarkCurveChart.vue'

const emit = defineEmits(['open-efficiency'])

const props = defineProps({
  darkMode: Boolean
})

const router = useRouter()

const RANKING_CHARTS = [
  { slug: 'chip-overall', label: '综合性能', metrics: [{ id: 'score', label: '综合分' }] },
  { slug: 'chip-cpu', label: 'CPU 性能', metrics: [{ id: 'score', label: 'CPU 分' }] },
  { slug: 'chip-gpu', label: 'GPU 性能', metrics: [{ id: 'score', label: 'GPU 分' }] },
  { slug: 'chip-cpu-efficiency', label: 'CPU 能效', metrics: [{ id: 'score', label: '3–5W 能效' }] },
  {
    slug: 'geekbench-6',
    label: 'Geekbench 6',
    metrics: [
      { id: 'single', label: '单核' },
      { id: 'multi', label: '多核' }
    ]
  },
  {
    slug: 'geekbench-5',
    label: 'Geekbench 5',
    metrics: [
      { id: 'single', label: '单核' },
      { id: 'multi', label: '多核' }
    ]
  },
  {
    slug: 'gfxbench-5',
    label: 'GFXBench 5',
    metrics: [
      { id: '1080p', label: '1080P' },
      { id: '1440p', label: '1440P' }
    ]
  },
  { slug: '3dmark-wle', label: '3DMark WLE', metrics: [{ id: 'peak', label: '峰值' }] }
]

const activeChartSlug = ref('chip-overall')
const activeMetric = ref('score')
const rows = ref([])
const loading = ref(false)
const loadError = ref('')
const selectedBrand = ref('')
const keyword = ref('')
const viewMode = ref('all') // all | picked
const baselineSeriesId = ref(null)
const pickedSeriesIds = ref(new Set())
const activeRow = ref(null)
const detailProfile = ref(null)
const detailLoading = ref(false)
const listRef = ref(null)

let reqSeq = 0
let detailSeq = 0
let gsapLib = null
let flipPlugin = null

const currentChartConfig = computed(() => (
  RANKING_CHARTS.find((c) => c.slug === activeChartSlug.value) || RANKING_CHARTS[0]
))

const brands = computed(() => {
  const set = new Set()
  for (const r of rows.value) {
    if (r.brandGroup) set.add(r.brandGroup)
  }
  return [...set]
})

const baselineRow = computed(() => (
  rows.value.find((r) => r.seriesId === baselineSeriesId.value && !r.blocked && Number(r.score) > 0) || null
))

const filteredRows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return rows.value.filter((r) => {
    if (viewMode.value === 'picked' && !pickedSeriesIds.value.has(r.seriesId)) return false
    if (selectedBrand.value && r.brandGroup !== selectedBrand.value) return false
    if (kw) {
      const hay = `${r.modelName} ${r.brandGroup} ${r.deviceName || ''}`.toLowerCase()
      if (!hay.includes(kw)) return false
    }
    return true
  })
})

const maxScore = computed(() => {
  const vals = filteredRows.value.map((r) => Number(r.score) || 0)
  return Math.max(...vals, 1)
})

const previewCurves = computed(() => {
  const list = detailProfile.value?.curves || []
  const eff = list.filter((c) => ['mobile-soc-efficiency-gb7', 'mobile-soc-spec26', 'mobile-soc-efficiency-snl'].includes(c.series?.chart))
  return eff.slice(0, 2)
})

const previewChartMeta = computed(() => {
  const first = previewCurves.value[0]
  if (!first) return { xLabel: '主板功耗 (W)', yLabel: '性能得分', xUnit: 'W', yUnit: '分', range: null }
  return {
    xLabel: `功耗 (${first.series?.xUnit || 'W'})`,
    yLabel: `得分 (${first.series?.yUnit || '分'})`,
    xUnit: first.series?.xUnit || 'W',
    yUnit: first.series?.yUnit || '分',
    range: first.recommendedRange || null
  }
})

async function ensureGsap() {
  if (gsapLib) return
  try {
    const mod = await import('gsap')
    gsapLib = mod.default || mod.gsap
    const flipMod = await import('gsap/Flip')
    flipPlugin = flipMod.Flip
    if (gsapLib && flipPlugin) gsapLib.registerPlugin(flipPlugin)
  } catch {
    // 降级为纯 CSS 展示
  }
}

async function fetchRankings() {
  const seq = ++reqSeq
  loading.value = true
  loadError.value = ''
  let flipState = null
  if (flipPlugin && listRef.value && !window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) {
    const items = listRef.value.querySelectorAll('[data-rank-item]')
    if (items.length && items.length <= 80) flipState = flipPlugin.getState(items)
  }

  try {
    const data = await getBenchmarkRankings(activeChartSlug.value, activeMetric.value)
    if (seq !== reqSeq) return
    rows.value = Array.isArray(data) ? data : []
    if (baselineSeriesId.value && !rows.value.some((r) => r.seriesId === baselineSeriesId.value)) {
      baselineSeriesId.value = null
    }
    if (!activeRow.value || !rows.value.some((r) => r.seriesId === activeRow.value.seriesId)) {
      selectRow(rows.value[0] || null)
    }
    await nextTick()
    if (flipState && flipPlugin && listRef.value) {
      flipPlugin.from(flipState, { duration: 0.36, ease: 'power2.out', absolute: false, simple: true })
    } else if (gsapLib && listRef.value && !window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) {
      const bars = listRef.value.querySelectorAll('.rank-bar-fill')
      if (bars.length) {
        gsapLib.fromTo(
          bars,
          { scaleX: 0.15 },
          { scaleX: 1, duration: 0.36, stagger: 0.012, ease: 'power2.out', clearProps: 'transform' }
        )
      }
    }
  } catch {
    if (seq !== reqSeq) return
    loadError.value = '性能天梯加载失败，请稍后重试'
    rows.value = []
  } finally {
    if (seq === reqSeq) loading.value = false
  }
}

function switchChart(slug) {
  if (activeChartSlug.value === slug) return
  activeChartSlug.value = slug
  const cfg = RANKING_CHARTS.find((c) => c.slug === slug)
  activeMetric.value = cfg?.metrics?.[0]?.id || 'score'
  selectedBrand.value = ''
  baselineSeriesId.value = null
}

function toggleBaseline(row) {
  if (row.blocked) return
  baselineSeriesId.value = baselineSeriesId.value === row.seriesId ? null : row.seriesId
}

function togglePick(row) {
  const next = new Set(pickedSeriesIds.value)
  if (next.has(row.seriesId)) next.delete(row.seriesId)
  else next.add(row.seriesId)
  pickedSeriesIds.value = next
}

async function selectRow(row) {
  activeRow.value = row
  detailProfile.value = null
  if (!row?.deviceId) return
  const seq = ++detailSeq
  detailLoading.value = true
  try {
    const profile = await getDeviceLabProfile(row.deviceId)
    if (seq !== detailSeq) return
    detailProfile.value = profile
  } catch {
    if (seq === detailSeq) detailProfile.value = null
  } finally {
    if (seq === detailSeq) detailLoading.value = false
  }
}

function diffPercent(row) {
  if (!baselineRow.value || row.blocked || row.seriesId === baselineRow.value.seriesId) return null
  const base = Number(baselineRow.value.score)
  const cur = Number(row.score)
  if (!base || !Number.isFinite(cur)) return null
  return ((cur - base) / base) * 100
}

function barWidth(row) {
  const score = Number(row.score) || 0
  return `${Math.max(4, Math.min(100, (score / maxScore.value) * 100)).toFixed(1)}%`
}

function openEfficiencyForRow(row) {
  emit('open-efficiency', {
    modelName: row?.modelName || '',
    deviceId: row?.deviceId || null
  })
}

function openPickedInCompare() {
  const ids = rows.value
    .filter((r) => pickedSeriesIds.value.has(r.seriesId) && r.deviceId)
    .map((r) => r.deviceId)
  const unique = [...new Set(ids)].slice(0, 4)
  if (unique.length >= 2) {
    router.push({ path: '/compare', query: { ids: unique.join(',') } })
  }
}

watch([activeChartSlug, activeMetric], fetchRankings)

onMounted(async () => {
  await ensureGsap()
  fetchRankings()
})

onBeforeUnmount(() => {
  reqSeq++
  detailSeq++
})
</script>

<template>
  <div class="chip-ranking-board" :class="{ 'is-dark': darkMode }">
    <div class="ranking-toolbar">
      <div class="chart-tabs" role="tablist" aria-label="选择性能榜单">
        <button
          v-for="item in RANKING_CHARTS"
          :key="item.slug"
          type="button"
          role="tab"
          class="chart-tab-btn"
          :class="{ active: activeChartSlug === item.slug }"
          :aria-selected="activeChartSlug === item.slug"
          @click="switchChart(item.slug)"
        >
          {{ item.label }}
        </button>
      </div>

      <div class="ranking-filters">
        <div v-if="currentChartConfig.metrics.length > 1" class="metric-seg" role="tablist" aria-label="切换测试指标">
          <button
            v-for="m in currentChartConfig.metrics"
            :key="m.id"
            type="button"
            class="seg-btn"
            :class="{ active: activeMetric === m.id }"
            @click="activeMetric = m.id"
          >
            {{ m.label }}
          </button>
        </div>

        <select v-model="selectedBrand" class="filter-select" aria-label="按厂商筛选">
          <option value="">全部厂商</option>
          <option v-for="b in brands" :key="b" :value="b">{{ b }}</option>
        </select>

        <div class="search-box">
          <el-icon aria-hidden="true"><Search /></el-icon>
          <input v-model="keyword" type="search" placeholder="搜索芯片型号" maxlength="40">
        </div>

        <div class="mode-seg">
          <button type="button" class="seg-btn" :class="{ active: viewMode === 'all' }" @click="viewMode = 'all'">
            全部 ({{ rows.length }})
          </button>
          <button
            type="button"
            class="seg-btn"
            :class="{ active: viewMode === 'picked' }"
            :disabled="pickedSeriesIds.size === 0"
            @click="viewMode = 'picked'"
          >
            自选 ({{ pickedSeriesIds.size }})
          </button>
        </div>

        <button
          v-if="pickedSeriesIds.size >= 2"
          type="button"
          class="compare-picked-btn"
          @click="openPickedInCompare"
        >
          对比自选芯片
          <el-icon aria-hidden="true"><ArrowRight /></el-icon>
        </button>
      </div>
    </div>

    <div class="ranking-layout">
      <div class="ranking-list-panel">
        <div v-if="baselineRow" class="baseline-banner">
          <span>当前基准：<strong>{{ baselineRow.modelName }}</strong>（{{ baselineRow.displayValue }}）</span>
          <button type="button" class="clear-baseline-btn" @click="baselineSeriesId = null">取消基准</button>
        </div>

        <div v-if="loading" class="ranking-state">正在加载性能天梯...</div>
        <div v-else-if="loadError" class="ranking-state is-error">{{ loadError }}</div>
        <div v-else-if="!filteredRows.length" class="ranking-state">暂无匹配的芯片成绩</div>

        <ol v-else ref="listRef" class="ranking-list">
          <li
            v-for="(row, idx) in filteredRows"
            :key="`${row.seriesId}-${row.metric}`"
            data-rank-item
            class="ranking-row"
            :class="{
              'is-active': activeRow?.seriesId === row.seriesId,
              'is-baseline': baselineSeriesId === row.seriesId,
              'is-blocked': row.blocked
            }"
            @click="selectRow(row)"
          >
            <div class="row-top">
              <div class="row-ident">
                <span class="rank-no">{{ String(row.rankNo || idx + 1).padStart(2, '0') }}</span>
                <span class="brand-badge">{{ row.brandGroup }}</span>
                <strong class="model-name">{{ row.modelName }}</strong>
                <BenchmarkQualityTag
                  v-for="flag in parseQualityFlags(row.flags)"
                  :key="flag"
                  :flag="flag"
                  compact
                />
              </div>

              <div class="row-score-group">
                <span
                  v-if="baselineSeriesId === row.seriesId"
                  class="diff-pill is-base"
                >
                  基准
                </span>
                <span
                  v-else-if="diffPercent(row) !== null"
                  class="diff-pill"
                  :class="diffPercent(row) >= 0 ? 'is-pos' : 'is-neg'"
                >
                  {{ diffPercent(row) >= 0 ? '+' : '' }}{{ diffPercent(row).toFixed(1) }}%
                </span>
                <span class="score-val">{{ row.displayValue || row.score }}</span>
              </div>
            </div>

            <div class="row-bar-track">
              <div
                class="rank-bar-fill"
                :style="{
                  width: barWidth(row),
                  backgroundColor: resolveSeriesColor(row.brandGroup, row.modelName, idx)
                }"
              ></div>
            </div>

            <div class="row-actions" @click.stop>
              <button
                type="button"
                class="row-mini-btn"
                :class="{ active: baselineSeriesId === row.seriesId }"
                :disabled="row.blocked"
                :title="row.blocked ? '该成绩存在质量待复核标记，禁止设为对比基准' : '设为对比基准'"
                @click="toggleBaseline(row)"
              >
                {{ baselineSeriesId === row.seriesId ? '已设基准' : '设为基准' }}
              </button>
              <button
                type="button"
                class="row-mini-btn"
                :class="{ active: pickedSeriesIds.has(row.seriesId) }"
                @click="togglePick(row)"
              >
                <el-icon aria-hidden="true">
                  <Check v-if="pickedSeriesIds.has(row.seriesId)" />
                  <Plus v-else />
                </el-icon>
                <span>{{ pickedSeriesIds.has(row.seriesId) ? '已自选' : '自选' }}</span>
              </button>
              <button type="button" class="row-mini-btn" @click="openEfficiencyForRow(row)">
                能效曲线
              </button>
              <router-link v-if="row.deviceSlug" class="row-mini-link" :to="`/device/${encodeURIComponent(row.deviceSlug)}`">
                芯片档案
                <el-icon aria-hidden="true"><ArrowRight /></el-icon>
              </router-link>
            </div>
          </li>
        </ol>
      </div>

      <aside class="ranking-detail-card" aria-label="芯片实测档案预览">
        <template v-if="activeRow">
          <header class="detail-head">
            <span class="brand-badge">{{ activeRow.brandGroup }}</span>
            <h3>{{ activeRow.modelName }}</h3>
          </header>

          <div class="detail-kpi-grid">
            <div class="detail-kpi">
              <span class="kpi-label">当前榜单排名</span>
              <strong class="kpi-num">#{{ activeRow.rankNo || '--' }}</strong>
            </div>
            <div class="detail-kpi">
              <span class="kpi-label">{{ activeRow.metricName || '实测得分' }}</span>
              <strong class="kpi-num">{{ activeRow.displayValue || activeRow.score }}</strong>
            </div>
          </div>

          <div v-if="parseQualityFlags(activeRow.flags).length" class="detail-flags">
            <BenchmarkQualityTag v-for="flag in parseQualityFlags(activeRow.flags)" :key="flag" :flag="flag" />
          </div>

          <div class="detail-preview-block">
            <div class="preview-block-head">
              <h4>能效曲线预览</h4>
              <button type="button" class="preview-more-btn" @click="openEfficiencyForRow(activeRow)">
                完整能效分析
                <el-icon aria-hidden="true"><ArrowRight /></el-icon>
              </button>
            </div>
            <div v-if="detailLoading" class="preview-empty">正在读取曲线...</div>
            <BenchmarkCurveChart
              v-else-if="previewCurves.length"
              :curves="previewCurves"
              :x-label="previewChartMeta.xLabel"
              :y-label="previewChartMeta.yLabel"
              :x-unit="previewChartMeta.xUnit"
              :y-unit="previewChartMeta.yUnit"
              :recommended-range="previewChartMeta.range"
              :dark-mode="darkMode"
              :enable-zoom="false"
              :show-end-labels="false"
              compact
              height="185px"
            />
            <div v-else class="preview-empty">该条目暂无关联能效曲线</div>
          </div>

          <div class="detail-foot-links">
            <router-link
              v-if="activeRow.deviceSlug"
              class="detail-primary-link"
              :to="`/device/${encodeURIComponent(activeRow.deviceSlug)}`"
            >
              <span>查看完整芯片参数</span>
              <el-icon aria-hidden="true"><ArrowRight /></el-icon>
            </router-link>
          </div>
        </template>
        <div v-else class="preview-empty">点击左侧榜单条目查看实测档案</div>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.chip-ranking-board {
  display: grid;
  gap: 1rem;
}

.ranking-toolbar {
  display: grid;
  gap: 0.75rem;
  padding: 1rem 1.15rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
}

.chart-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 0.45rem;
}

.chart-tab-btn {
  min-block-size: 2rem;
  padding-inline: 0.85rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  background: var(--bg-surface);
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.8125rem;
  font-weight: 600;
  cursor: pointer;
  transition: border-color 150ms ease, background-color 150ms ease, color 150ms ease;
}

.chart-tab-btn.active {
  border-color: var(--color-primary);
  background: var(--color-primary);
  color: var(--color-on-primary);
}

.ranking-filters {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.6rem;
}

.metric-seg,
.mode-seg {
  display: inline-flex;
  padding: 0.18rem;
  border-radius: 0.55rem;
  background: var(--bg-surface-muted);
  gap: 0.2rem;
}

.seg-btn {
  min-block-size: 1.75rem;
  padding-inline: 0.65rem;
  border: 0;
  border-radius: 0.4rem;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.76rem;
  font-weight: 600;
  cursor: pointer;
}

.seg-btn.active {
  background: var(--bg-surface);
  color: var(--color-primary);
  box-shadow: var(--shadow-sm);
}

.seg-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.filter-select {
  height: 2rem;
  padding-inline: 0.65rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.5rem;
  background: var(--bg-surface);
  color: var(--text-primary);
  font: inherit;
  font-size: 0.8rem;
}

.search-box {
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  height: 2rem;
  padding-inline: 0.65rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.5rem;
  background: var(--bg-surface);
  color: var(--text-secondary);
}

.search-box input {
  border: 0;
  outline: none;
  background: transparent;
  color: var(--text-primary);
  font: inherit;
  font-size: 0.8rem;
  inline-size: 10.5rem;
}

.compare-picked-btn {
  margin-inline-start: auto;
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  height: 2rem;
  padding-inline: 0.85rem;
  border: 0;
  border-radius: 999px;
  background: var(--color-primary);
  color: var(--color-on-primary);
  font: inherit;
  font-size: 0.78rem;
  font-weight: 600;
  cursor: pointer;
}

.ranking-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 21.5rem;
  gap: 1rem;
  align-items: start;
}

.ranking-list-panel {
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  padding: 0.9rem;
}

.baseline-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  margin-block-end: 0.75rem;
  padding: 0.55rem 0.8rem;
  border-radius: 0.55rem;
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-size: 0.8rem;
}

.clear-baseline-btn {
  border: 1px solid var(--color-primary);
  border-radius: 999px;
  background: transparent;
  color: var(--color-primary);
  padding: 0.16rem 0.6rem;
  font: inherit;
  font-size: 0.74rem;
  font-weight: 600;
  cursor: pointer;
}

.ranking-state {
  padding: 2.5rem 1rem;
  text-align: center;
  color: var(--text-secondary);
  font-size: 0.875rem;
}

.ranking-state.is-error {
  color: var(--color-danger);
}

.ranking-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 0.5rem;
  max-block-size: 46rem;
  overflow-y: auto;
  padding-inline-end: 0.25rem;
}

.ranking-row {
  display: grid;
  gap: 0.45rem;
  padding: 0.72rem 0.85rem;
  border: 1px solid var(--border-subtle);
  border-radius: 0.7rem;
  background: color-mix(in srgb, var(--bg-surface-muted) 18%, var(--bg-surface));
  cursor: pointer;
  transition: border-color 150ms ease, background-color 150ms ease;
}

.ranking-row:hover,
.ranking-row.is-active {
  border-color: var(--color-primary);
}

.ranking-row.is-baseline {
  background: color-mix(in srgb, var(--color-primary-soft) 55%, var(--bg-surface));
}

.row-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.45rem;
}

.row-ident {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.45rem;
  min-inline-size: 0;
}

.rank-no {
  font-family: var(--font-mono);
  font-size: 0.82rem;
  font-weight: 700;
  color: var(--color-primary);
  min-inline-size: 1.5rem;
}

.brand-badge {
  padding: 0.12rem 0.45rem;
  border-radius: 0.35rem;
  background: var(--bg-surface-muted);
  color: var(--text-secondary);
  font-size: 0.72rem;
  font-weight: 600;
}

.model-name {
  font-size: 0.88rem;
  font-weight: 700;
  color: var(--text-primary);
}

.row-score-group {
  display: flex;
  align-items: center;
  gap: 0.45rem;
}

.diff-pill {
  padding: 0.1rem 0.45rem;
  border-radius: 999px;
  font-family: var(--font-mono);
  font-size: 0.72rem;
  font-weight: 700;
}

/* 涨跌与基准三种状态色统一走站点语义令牌，不再使用组件自带的固定色值 */
.diff-pill.is-pos {
  color: var(--color-success);
  background: color-mix(in srgb, var(--color-success) 14%, transparent);
}

.diff-pill.is-neg {
  color: var(--color-danger);
  background: color-mix(in srgb, var(--color-danger) 12%, transparent);
}

.diff-pill.is-base {
  color: var(--color-primary);
  background: var(--color-primary-soft);
}

.score-val {
  font-family: var(--font-mono);
  font-size: 0.88rem;
  font-weight: 700;
  color: var(--text-primary);
  font-variant-numeric: tabular-nums;
}

.row-bar-track {
  block-size: 0.46rem;
  border-radius: 999px;
  background: var(--bg-surface-muted);
  overflow: hidden;
}

.rank-bar-fill {
  block-size: 100%;
  border-radius: 999px;
  transform-origin: left center;
  transition: width 280ms ease;
}

.row-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.4rem;
}

.row-mini-btn,
.row-mini-link {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  height: 1.65rem;
  padding-inline: 0.55rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  background: var(--bg-surface);
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.72rem;
  font-weight: 600;
  text-decoration: none;
  cursor: pointer;
}

.row-mini-btn:hover:not(:disabled),
.row-mini-link:hover,
.row-mini-btn.active {
  border-color: var(--color-primary);
  color: var(--color-primary);
}

.row-mini-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.ranking-detail-card {
  position: sticky;
  top: calc(var(--header-height) + 1rem);
  display: grid;
  gap: 0.9rem;
  padding: 1.15rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
}

.detail-head {
  display: grid;
  gap: 0.4rem;
  justify-items: start;
}

.detail-head h3 {
  margin: 0;
  font-size: 1.08rem;
  font-weight: 700;
  letter-spacing: 0;
}

.detail-kpi-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.6rem;
}

.detail-kpi {
  padding: 0.65rem 0.75rem;
  border-radius: 0.6rem;
  background: var(--bg-surface-muted);
  display: grid;
  gap: 0.2rem;
}

.kpi-label {
  font-size: 0.72rem;
  color: var(--text-secondary);
}

.kpi-num {
  font-family: var(--font-mono);
  font-size: 1.05rem;
  font-weight: 700;
}

.detail-flags {
  display: flex;
  flex-wrap: wrap;
  gap: 0.35rem;
}

.detail-preview-block {
  display: grid;
  gap: 0.5rem;
  padding-top: 0.65rem;
  border-top: 1px solid var(--border-subtle);
}

.preview-block-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.preview-block-head h4 {
  margin: 0;
  font-size: 0.88rem;
  font-weight: 700;
  letter-spacing: 0;
}

.preview-more-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.2rem;
  border: 0;
  background: transparent;
  color: var(--color-primary);
  font: inherit;
  font-size: 0.76rem;
  font-weight: 600;
  cursor: pointer;
}

.preview-empty {
  padding: 1.5rem 0.5rem;
  text-align: center;
  color: var(--text-secondary);
  font-size: 0.8rem;
}

.detail-primary-link {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.35rem;
  inline-size: 100%;
  min-block-size: 2.25rem;
  border-radius: 999px;
  background: var(--color-primary);
  color: var(--color-on-primary);
  font-size: 0.82rem;
  font-weight: 600;
  text-decoration: none;
}

@media (max-width: 64rem) {
  .ranking-layout {
    grid-template-columns: minmax(0, 1fr);
  }

  .ranking-detail-card {
    position: static;
  }
}
</style>
