<script setup>
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowRight } from '@element-plus/icons-vue'
import { getDeviceLabProfile } from '../../api/benchmark.js'
import { parseQualityFlags } from '../../utils/benchmark/benchmarkColors.js'
import BenchmarkCurveChart from './BenchmarkCurveChart.vue'
import BenchmarkQualityTag from './BenchmarkQualityTag.vue'

const props = defineProps({
  deviceId: { type: [Number, String], required: true },
  deviceName: { type: String, default: '' },
  deviceCategory: { type: String, default: '' },
  darkMode: Boolean
})

const router = useRouter()
const profile = ref(null)
const loading = ref(false)
const activeTab = ref('')
const activeCurveIndex = ref(0)

let reqSeq = 0

const gameRows = computed(() => (profile.value?.gameMetrics || []).filter((g) => !['touch-latency', 'audio-latency'].includes(g.sceneSlug)))
const latencyRows = computed(() => (profile.value?.gameMetrics || []).filter((g) => ['touch-latency', 'audio-latency'].includes(g.sceneSlug)))
const batteryLockRow = computed(() => (profile.value?.batteryLab || []).find((b) => b.tableType === 'lock_capacity') || null)
const chargePowerRow = computed(() => (profile.value?.batteryLab || []).find((b) => b.tableType === 'charge_avg_50') || null)
const cameraRows = computed(() => profile.value?.cameraLab || [])
const benchmarks = computed(() => (profile.value?.benchmarks || []).filter((b) => b.score != null))

const CHART_LABELS = {
  'chip-overall': '芯片综合性能',
  'chip-cpu': '芯片 CPU 性能',
  'chip-gpu': '芯片 GPU 性能',
  'chip-cpu-efficiency': '芯片 CPU 能效',
  'geekbench-6': 'Geekbench 6',
  'geekbench-5': 'Geekbench 5',
  'gfxbench-5': 'GFXBench 5',
  '3dmark-wle': '3DMark WLE',
  'battery-life-5-0': '手机续航排行 5.0',
  'charge-curves': '手机充电曲线',
  'mobile-soc-spec26': 'SPEC 2026 单核能效',
  'mobile-soc-efficiency-gb7': 'CPU 多核能效',
  'mobile-soc-efficiency-snl': 'GPU 能效曲线',
  'laptop-gpu-efficiency': '笔记本显卡能效'
}

const METRIC_LABELS = {
  score: '得分',
  single: '单核',
  multi: '多核',
  '1080p': '1080P 离屏',
  '1440p': '1440P 离屏',
  peak: '峰值',
  minutes: '续航时长'
}

function chartTitle(slug) {
  return CHART_LABELS[slug] || slug || '基准实测'
}

function metricTitle(metric) {
  return METRIC_LABELS[metric] || metric || '实测值'
}

const chargingCurves = computed(() => (profile.value?.curves || []).filter((c) => c.series?.chart === 'charge-curves'))
const efficiencyCurves = computed(() => (profile.value?.curves || []).filter((c) => c.series?.chart !== 'charge-curves'))
const isPhoneLike = computed(() => ['phones', 'tablets'].includes(props.deviceCategory))

const tabs = computed(() => {
  const list = []
  if (gameRows.value.length || latencyRows.value.length) {
    list.push({ id: 'game', label: '游戏与操控' })
  }
  if (batteryLockRow.value || chargePowerRow.value || chargingCurves.value.length) {
    list.push({ id: 'battery', label: '续航与快充' })
  }
  if (cameraRows.value.length) {
    list.push({ id: 'camera', label: '影像实验室' })
  }
  if (benchmarks.value.length || efficiencyCurves.value.length) {
    list.push({ id: 'chip', label: isPhoneLike.value ? '芯片基准参考' : '性能与能效' })
  }
  return list
})

const hasAnyData = computed(() => tabs.value.length > 0)

const activeEfficiencyCurve = computed(() => efficiencyCurves.value[activeCurveIndex.value] || efficiencyCurves.value[0] || null)

async function loadProfile(id) {
  const numericId = Number(id)
  if (!Number.isFinite(numericId) || numericId <= 0) {
    profile.value = null
    return
  }
  const seq = ++reqSeq
  loading.value = true
  try {
    const data = await getDeviceLabProfile(numericId)
    if (seq !== reqSeq) return
    profile.value = data || null
    activeCurveIndex.value = 0
    activeTab.value = tabs.value[0]?.id || ''
  } catch {
    if (seq === reqSeq) profile.value = null
  } finally {
    if (seq === reqSeq) loading.value = false
  }
}

function goEfficiencyWorkbench() {
  const focus = activeEfficiencyCurve.value?.modelName || props.deviceName
  router.push({ path: '/chip-map', query: { view: 'efficiency', model: focus } })
}

function goLabShootout() {
  router.push('/lab-2026')
}

watch(() => props.deviceId, (id) => loadProfile(id), { immediate: true })
watch(tabs, (nextTabs) => {
  if (nextTabs.length && !nextTabs.some((t) => t.id === activeTab.value)) {
    activeTab.value = nextTabs[0].id
  }
})
</script>

<template>
  <section
    v-if="!loading && hasAnyData"
    class="device-lab-panel"
    :class="{ 'is-dark': darkMode }"
    aria-labelledby="detail-lab-heading"
  >
    <div class="lab-head">
      <div class="lab-head-left">
        <h2 id="detail-lab-heading">实验室实测</h2>
        <div class="lab-tabs" role="tablist" aria-label="实验室实测维度">
          <button
            v-for="tab in tabs"
            :key="tab.id"
            type="button"
            role="tab"
            class="lab-tab"
            :class="{ 'is-active': activeTab === tab.id }"
            :aria-selected="activeTab === tab.id"
            @click="activeTab = tab.id"
          >
            {{ tab.label }}
          </button>
        </div>
      </div>

      <button type="button" class="lab-link-btn" @click="goLabShootout">
        <span>2026 实测实验室</span>
        <el-icon aria-hidden="true"><ArrowRight /></el-icon>
      </button>
    </div>

    <!-- 游戏与操控 -->
    <div v-if="activeTab === 'game'" class="lab-panel-body">
      <div v-if="gameRows.length" class="lab-metric-grid">
        <article v-for="row in gameRows" :key="row.id" class="lab-card">
          <div class="lab-card-head">
            <span class="lab-card-title">{{ row.sceneName }}</span>
            <BenchmarkQualityTag v-if="row.disputed" flag="DISPUTED_FPS" compact />
            <span v-else-if="row.resolution" class="lab-mono-pill">{{ row.resolution }}</span>
          </div>
          <div class="lab-kpi-row">
            <div v-if="row.avgFps != null" class="lab-kpi">
              <span class="kpi-label">平均帧率</span>
              <strong class="kpi-val">{{ row.avgFps }} <small>fps</small></strong>
            </div>
            <div v-if="row.low1Fps != null" class="lab-kpi">
              <span class="kpi-label">1% Low</span>
              <strong class="kpi-val">{{ row.low1Fps }} <small>fps</small></strong>
            </div>
            <div v-if="row.powerW != null" class="lab-kpi">
              <span class="kpi-label">整机功耗</span>
              <strong class="kpi-val">{{ row.powerW }} <small>W</small></strong>
            </div>
            <div v-if="row.maxTempC != null" class="lab-kpi">
              <span class="kpi-label">最高温度</span>
              <strong class="kpi-val">{{ row.maxTempC }} <small>℃</small></strong>
            </div>
          </div>
          <p v-if="row.disputeReason || row.note" class="lab-footnote" :class="{ 'is-warn': row.disputed }">
            {{ row.disputeReason || row.note }}
          </p>
        </article>
      </div>

      <div v-if="latencyRows.length" class="lab-latency-strip">
        <article v-for="row in latencyRows" :key="row.id" class="lab-card">
          <div class="lab-card-head">
            <span class="lab-card-title">{{ row.sceneSlug === 'touch-latency' ? '触控响应延迟' : '音频输出延迟' }}</span>
            <span v-if="row.sampleRateHz" class="lab-mono-pill">{{ row.sampleRateHz }} Hz</span>
          </div>
          <div class="lab-kpi-row">
            <div class="lab-kpi">
              <span class="kpi-label">{{ row.sceneSlug === 'touch-latency' ? '和平精英 120fps' : '平均音频延迟' }}</span>
              <strong class="kpi-val">{{ row.metricPrimary }} <small>ms</small></strong>
            </div>
            <div v-if="row.metricSecondary != null" class="lab-kpi">
              <span class="kpi-label">{{ row.sceneSlug === 'touch-latency' ? '空白 APP 底噪' : '波动标准差 σ' }}</span>
              <strong class="kpi-val">{{ row.metricSecondary }} <small>ms</small></strong>
            </div>
          </div>
          <p v-if="row.note" class="lab-footnote">{{ String(row.note).replace(/\s*\/\/\s*/g, ' · ') }}</p>
        </article>
      </div>
    </div>

    <!-- 续航与快充 -->
    <div v-else-if="activeTab === 'battery'" class="lab-panel-body">
      <div class="lab-battery-grid">
        <article v-if="batteryLockRow" class="lab-card">
          <div class="lab-card-head">
            <span class="lab-card-title">GB/T 18287 0.2C 实测放电</span>
            <span
              class="lab-lock-badge"
              :class="{
                'is-good': Number(batteryLockRow.lockPct) < 5,
                'is-warn': Number(batteryLockRow.lockPct) >= 5 && Number(batteryLockRow.lockPct) < 10,
                'is-danger': Number(batteryLockRow.lockPct) >= 10
              }"
            >
              锁容 {{ batteryLockRow.lockPct }}%
            </span>
          </div>
          <div class="lab-kpi-row">
            <div class="lab-kpi">
              <span class="kpi-label">标称 / 额定容量</span>
              <strong class="kpi-val">{{ batteryLockRow.advertisedMah }} <small>/ {{ batteryLockRow.ratedMah || '--' }} mAh</small></strong>
            </div>
            <div class="lab-kpi">
              <span class="kpi-label">国标 0.2C 实测</span>
              <strong class="kpi-val">{{ batteryLockRow.measuredMah }} <small>mAh</small></strong>
            </div>
            <div class="lab-kpi">
              <span class="kpi-label">额定达成率</span>
              <strong class="kpi-val">{{ batteryLockRow.reachPct }}<small>%</small></strong>
            </div>
          </div>
          <div class="capacity-bar" role="presentation">
            <div
              class="capacity-fill"
              :style="{ width: `${Math.min(100, Number(batteryLockRow.reachPct) || 0)}%` }"
            />
          </div>
          <p v-if="batteryLockRow.verdict" class="lab-footnote">{{ batteryLockRow.verdict }}</p>
        </article>

        <article v-if="chargePowerRow" class="lab-card">
          <div class="lab-card-head">
            <span class="lab-card-title">前 50% 电量平均功率</span>
            <span v-if="chargePowerRow.advertisedWatt" class="lab-mono-pill">标称 {{ chargePowerRow.advertisedWatt }}</span>
          </div>
          <div class="lab-kpi-row">
            <div class="lab-kpi">
              <span class="kpi-label">实测均功</span>
              <strong class="kpi-val">{{ chargePowerRow.avgPower50W }} <small>W</small></strong>
            </div>
          </div>
          <p v-if="chargePowerRow.verdict" class="lab-footnote">{{ chargePowerRow.verdict }}</p>
        </article>
      </div>

      <div v-if="chargingCurves.length" class="lab-curve-card">
        <div class="lab-card-head">
          <span class="lab-card-title">实测充电能量曲线</span>
          <span class="lab-mono-pill">{{ chargingCurves[0].points?.length || 0 }} 个采样点</span>
        </div>
        <BenchmarkCurveChart
          :curves="chargingCurves"
          x-label="充电时间 (min)"
          y-label="电源端输入能量 (Wh)"
          x-unit="min"
          y-unit="Wh"
          :dark-mode="darkMode"
          :show-end-labels="false"
          height="280px"
        />
      </div>
    </div>

    <!-- 影像实验室 -->
    <div v-else-if="activeTab === 'camera'" class="lab-panel-body">
      <div class="lab-camera-grid">
        <article v-for="lens in cameraRows" :key="lens.id" class="lab-card">
          <div class="lab-card-head">
            <span class="lab-card-title">{{ lens.focalLabel || lens.lensRole }}</span>
            <BenchmarkQualityTag v-if="lens.rawSharpened" flag="RAW_SHARPENED" compact />
            <span v-else-if="lens.liveResolution" class="lab-mono-pill">Live {{ lens.liveResolution }}</span>
          </div>
          <div class="lab-kpi-row">
            <div v-if="lens.rawMtf50 != null" class="lab-kpi">
              <span class="kpi-label">RAW MTF50</span>
              <strong class="kpi-val">{{ lens.rawMtf50 }} <small>LP/PH</small></strong>
            </div>
            <div v-if="lens.readoutMs != null" class="lab-kpi">
              <span class="kpi-label">CMOS 读出</span>
              <strong class="kpi-val">{{ lens.readoutMs }} <small>ms</small></strong>
            </div>
          </div>
          <p v-if="lens.sensorInfo" class="lab-sensor-line">{{ lens.sensorInfo }}</p>
          <p v-if="lens.rawSharpened" class="lab-footnote is-warn">
            专业模式 RAW 含不可关闭机内锐化过冲，仅保留原始读数，不参与客观解析力排位
          </p>
          <p v-else-if="lens.note" class="lab-footnote">{{ lens.note }}</p>
        </article>
      </div>
    </div>

    <!-- 芯片基准与能效 -->
    <div v-else-if="activeTab === 'chip'" class="lab-panel-body">
      <div v-if="benchmarks.length" class="lab-bench-grid">
        <article v-for="(bm, idx) in benchmarks" :key="`${bm.chart}-${bm.metric}-${idx}`" class="lab-card is-compact">
          <div class="lab-card-head">
            <span class="lab-card-title">{{ chartTitle(bm.chart) }}</span>
            <div class="lab-tag-row">
              <BenchmarkQualityTag v-if="bm.reference" flag="CHIP_REFERENCE" compact />
              <BenchmarkQualityTag
                v-for="fl in parseQualityFlags(bm.flags)"
                :key="fl"
                :flag="fl"
                compact
              />
            </div>
          </div>
          <div class="lab-kpi-row">
            <div class="lab-kpi">
              <span class="kpi-label">{{ metricTitle(bm.metric) }}</span>
              <strong class="kpi-val">{{ bm.score }} <small v-if="bm.unit">{{ bm.unit }}</small></strong>
            </div>
            <div v-if="bm.rankNo" class="lab-kpi">
              <span class="kpi-label">同榜名次</span>
              <strong class="kpi-val">#{{ bm.rankNo }}</strong>
            </div>
          </div>
        </article>
      </div>

      <div v-if="efficiencyCurves.length" class="lab-curve-card">
        <div class="lab-card-head">
          <div class="lab-curve-tabs">
            <button
              v-for="(c, idx) in efficiencyCurves"
              :key="c.series?.id || idx"
              type="button"
              class="curve-chip-btn"
              :class="{ 'is-active': idx === activeCurveIndex }"
              @click="activeCurveIndex = idx"
            >
              {{ chartTitle(c.series?.chart) }}{{ c.series?.coreName ? ` · ${c.series.coreName}` : '' }}
            </button>
          </div>
          <button type="button" class="lab-link-btn" @click="goEfficiencyWorkbench">
            <span>在能效工作台深度对比</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </button>
        </div>

        <BenchmarkCurveChart
          v-if="activeEfficiencyCurve"
          :curves="[activeEfficiencyCurve]"
          :x-label="`功耗 (${activeEfficiencyCurve.series?.xUnit || 'W'})`"
          :y-label="`得分 (${activeEfficiencyCurve.series?.yUnit || '分'})`"
          :x-unit="activeEfficiencyCurve.series?.xUnit || 'W'"
          :y-unit="activeEfficiencyCurve.series?.yUnit || '分'"
          :recommended-range="activeEfficiencyCurve.recommendedRange"
          :dark-mode="darkMode"
          :show-end-labels="false"
          height="280px"
        />
      </div>
    </div>
  </section>
</template>

<style scoped>
.device-lab-panel {
  margin-top: 2.25rem;
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.lab-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
}

.lab-head-left {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.85rem;
}

.lab-head h2 {
  margin: 0;
  font-size: 1.35rem;
  font-weight: 600;
  letter-spacing: 0;
  color: var(--text-primary, #0f172a);
}

.lab-tabs {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 0.25rem;
  padding: 0.2rem;
  border-radius: 999px;
  background: var(--surface-muted, rgba(15, 23, 42, 0.05));
  border: 1px solid var(--border-subtle, rgba(15, 23, 42, 0.08));
}

.lab-tab {
  height: 1.9rem;
  padding-inline: 0.85rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--text-secondary, #475569);
  font: inherit;
  font-size: 0.8rem;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 140ms ease, color 140ms ease;
}

.lab-tab.is-active {
  background: var(--accent-blue, #2563eb);
  color: #fff;
}

.lab-link-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  border: 0;
  background: transparent;
  color: var(--accent-blue, #2563eb);
  font: inherit;
  font-size: 0.82rem;
  font-weight: 600;
  cursor: pointer;
  padding: 0.2rem 0.3rem;
}

.lab-panel-body {
  display: flex;
  flex-direction: column;
  gap: 0.9rem;
}

.lab-metric-grid,
.lab-latency-strip,
.lab-battery-grid,
.lab-camera-grid,
.lab-bench-grid {
  display: grid;
  gap: 0.8rem;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
}

.lab-card,
.lab-curve-card {
  padding: 1rem 1.1rem;
  border-radius: 14px;
  background: var(--surface-card, #fff);
  border: 1px solid var(--border-subtle, rgba(15, 23, 42, 0.09));
  display: flex;
  flex-direction: column;
  gap: 0.65rem;
}

.lab-card.is-compact {
  padding: 0.85rem 1rem;
}

.lab-card-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.lab-card-title {
  font-size: 0.9rem;
  font-weight: 600;
  color: var(--text-primary, #0f172a);
}

.lab-tag-row {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 0.3rem;
}

.lab-mono-pill {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-variant-numeric: tabular-nums;
  font-size: 0.72rem;
  padding: 0.14rem 0.5rem;
  border-radius: 999px;
  color: var(--text-secondary, #475569);
  background: var(--surface-muted, rgba(15, 23, 42, 0.05));
}

.lab-lock-badge {
  font-size: 0.74rem;
  font-weight: 700;
  padding: 0.15rem 0.55rem;
  border-radius: 999px;
  font-variant-numeric: tabular-nums;
}

.lab-lock-badge.is-good { color: #047857; background: rgba(16, 185, 129, 0.12); }
.lab-lock-badge.is-warn { color: #b45309; background: rgba(245, 158, 11, 0.14); }
.lab-lock-badge.is-danger { color: #be123c; background: rgba(225, 29, 72, 0.12); }

.lab-kpi-row {
  display: flex;
  flex-wrap: wrap;
  gap: 0.9rem 1.25rem;
}

.lab-kpi {
  display: flex;
  flex-direction: column;
  gap: 0.12rem;
}

.kpi-label {
  font-size: 0.73rem;
  color: var(--text-secondary, #64748b);
}

.kpi-val {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-variant-numeric: tabular-nums;
  font-size: 1.15rem;
  font-weight: 700;
  color: var(--text-primary, #0f172a);
}

.kpi-val small {
  font-size: 0.72rem;
  font-weight: 500;
  color: var(--text-secondary, #64748b);
}

.capacity-bar {
  height: 7px;
  border-radius: 999px;
  background: rgba(148, 163, 184, 0.22);
  overflow: hidden;
}

.capacity-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #2563eb, #10b981);
}

.lab-sensor-line {
  margin: 0;
  font-size: 0.8rem;
  color: var(--text-secondary, #475569);
}

.lab-footnote {
  margin: 0;
  font-size: 0.76rem;
  line-height: 1.45;
  color: var(--text-secondary, #64748b);
}

.lab-footnote.is-warn {
  color: #be123c;
}

.lab-curve-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem;
}

.curve-chip-btn {
  height: 1.85rem;
  padding-inline: 0.7rem;
  border-radius: 999px;
  border: 1px solid var(--border-subtle, rgba(15, 23, 42, 0.12));
  background: transparent;
  color: var(--text-secondary, #475569);
  font: inherit;
  font-size: 0.78rem;
  cursor: pointer;
}

.curve-chip-btn.is-active {
  border-color: var(--accent-blue, #2563eb);
  background: rgba(37, 99, 235, 0.1);
  color: var(--accent-blue, #2563eb);
  font-weight: 600;
}

.device-lab-panel.is-dark .lab-card,
.device-lab-panel.is-dark .lab-curve-card {
  background: rgba(15, 23, 42, 0.65);
  border-color: rgba(148, 163, 184, 0.16);
}

.device-lab-panel.is-dark .lab-head h2,
.device-lab-panel.is-dark .lab-card-title,
.device-lab-panel.is-dark .kpi-val {
  color: #f1f5f9;
}

.device-lab-panel.is-dark .lab-footnote.is-warn {
  color: #fda4af;
}
</style>
