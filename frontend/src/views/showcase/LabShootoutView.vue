<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight, Search } from '@element-plus/icons-vue'
import { theme } from '../../utils/core/theme.js'
import {
  getBenchmarkCurvesBatch,
  getBenchmarkSeries,
  getShootoutOverview
} from '../../api/benchmark.js'
import BenchmarkScatterChart from '../../components/benchmark/BenchmarkScatterChart.vue'
import BenchmarkCurveChart from '../../components/benchmark/BenchmarkCurveChart.vue'
import BenchmarkQualityTag from '../../components/benchmark/BenchmarkQualityTag.vue'
import '../../assets/technical-theme.css'

const MAIN_TABS = [
  { id: 'game', label: '游戏性能与延迟' },
  { id: 'battery', label: '续航锁容与快充' },
  { id: 'camera', label: '影像实验室' },
  { id: 'retail', label: '媒体机与零售机' }
]

const GAME_SCENES = [
  { slug: 'endfield-1036p', label: '终末地 1036P', mode: 'game-quadrant' },
  { slug: 'wuthering-864p', label: '鸣潮 3.1', mode: 'game-quadrant' },
  { slug: 'hsr-981p', label: '星穹铁道 981P', mode: 'game-quadrant' },
  { slug: 'touch-latency', label: '触控延迟', mode: 'touch-dumbbell' },
  { slug: 'audio-latency', label: '音频延迟', mode: 'audio-scatter' }
]

const BATTERY_MODES = [
  { id: 'lock_capacity', label: '国标 0.2C 锁容' },
  { id: 'charge_avg_50', label: '前 50% 充电均功' },
  { id: 'charge_curves', label: '实测充电曲线叠加' }
]

const CAMERA_ROLES = [
  { id: 'main', label: '主摄' },
  { id: 'tele1', label: '中长焦' },
  { id: 'tele2', label: '超长焦' },
  { id: 'ultrawide', label: '超广角' }
]

const route = useRoute()
const router = useRouter()

function normalizeTab(raw) {
  return MAIN_TABS.some((t) => t.id === raw) ? raw : 'game'
}

const activeTab = ref(normalizeTab(route.query.tab))
const activeGameScene = ref('endfield-1036p')
const activeBatteryMode = ref('lock_capacity')
const activeCameraRole = ref('main')
const activeCameraMetric = ref('camera-mtf50') // camera-mtf50 | camera-readout
const keyword = ref('')

const loading = ref(true)
const loadError = ref('')
const overview = ref({ gameMetrics: [], batteryLab: [], cameraLab: [] })

// 充电曲线实时叠加状态
const chargeSeriesOptions = ref([])
const selectedChargeIds = ref([])
const loadedChargeCurves = ref([])
const chargeLoading = ref(false)
const chargeSearch = ref('')

async function loadOverview() {
  loading.value = true
  loadError.value = ''
  try {
    const data = await getShootoutOverview()
    overview.value = {
      gameMetrics: data?.gameMetrics || [],
      batteryLab: data?.batteryLab || [],
      cameraLab: data?.cameraLab || []
    }
  } catch {
    loadError.value = '实验室实测数据加载失败，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function ensureChargeSeries() {
  if (chargeSeriesOptions.value.length || chargeLoading.value) return
  chargeLoading.value = true
  try {
    const list = await getBenchmarkSeries('charge-curves')
    chargeSeriesOptions.value = Array.isArray(list) ? list : []
    const defaults = chargeSeriesOptions.value.slice(0, 4).map((s) => s.seriesId)
    selectedChargeIds.value = defaults
    if (defaults.length) {
      loadedChargeCurves.value = await getBenchmarkCurvesBatch(defaults)
    }
  } catch {
    chargeSeriesOptions.value = []
  } finally {
    chargeLoading.value = false
  }
}

async function toggleChargeSeries(seriesId) {
  const cur = [...selectedChargeIds.value]
  const idx = cur.indexOf(seriesId)
  if (idx >= 0) {
    if (cur.length <= 1) return
    cur.splice(idx, 1)
  } else {
    if (cur.length >= 6) cur.shift()
    cur.push(seriesId)
  }
  selectedChargeIds.value = cur
  chargeLoading.value = true
  try {
    loadedChargeCurves.value = await getBenchmarkCurvesBatch(cur)
  } catch {
    // 保留上次成功曲线，避免闪烁清空
  } finally {
    chargeLoading.value = false
  }
}

const currentGameDef = computed(() => (
  GAME_SCENES.find((s) => s.slug === activeGameScene.value) || GAME_SCENES[0]
))

const currentGameRows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return overview.value.gameMetrics.filter((g) => {
    if (g.sceneSlug !== activeGameScene.value) return false
    if (kw && !`${g.modelName} ${g.chipName || ''}`.toLowerCase().includes(kw)) return false
    return true
  })
})

const mediaVsRetailRows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return overview.value.gameMetrics.filter((g) => {
    if (g.sceneSlug !== 'media-vs-retail-game') return false
    if (kw && !`${g.modelName} ${g.chipName || ''}`.toLowerCase().includes(kw)) return false
    return true
  })
})

const lockCapacityRows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return overview.value.batteryLab.filter((b) => {
    if (b.tableType !== 'lock_capacity') return false
    if (kw && !`${b.modelName} ${b.brandGroup || ''}`.toLowerCase().includes(kw)) return false
    return true
  })
})

const chargePowerRows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return overview.value.batteryLab.filter((b) => {
    if (b.tableType !== 'charge_avg_50') return false
    if (kw && !`${b.modelName} ${b.advertisedWatt || ''}`.toLowerCase().includes(kw)) return false
    return true
  })
})

const filteredChargeOptions = computed(() => {
  const kw = chargeSearch.value.trim().toLowerCase()
  const list = kw
    ? chargeSeriesOptions.value.filter((s) => `${s.modelName} ${s.brandGroup || ''}`.toLowerCase().includes(kw))
    : chargeSeriesOptions.value
  return list.slice(0, 36)
})

const cameraReferenceLines = computed(() => (
  overview.value.cameraLab.filter((c) => c.subjectType === 'camera')
))

const currentCameraRows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return overview.value.cameraLab.filter((c) => {
    if (c.subjectType !== 'phone') return false
    if (c.lensRole !== activeCameraRole.value) return false
    if (kw && !`${c.modelName} ${c.brand || ''} ${c.sensorInfo || ''}`.toLowerCase().includes(kw)) return false
    return true
  })
})

function switchMainTab(id) {
  activeTab.value = id
  keyword.value = ''
  router.replace({ path: '/lab-2026', query: id === 'game' ? {} : { tab: id } })
}

function goDevice(slug) {
  if (!slug) return
  router.push(`/device/${encodeURIComponent(slug)}`)
}

function onSelectChartItem(item) {
  if (item?.deviceSlug) goDevice(item.deviceSlug)
}

function formatDelta(retailVal, mediaVal, unit = '') {
  const r = Number(retailVal)
  const m = Number(mediaVal)
  if (!Number.isFinite(r) || !Number.isFinite(m)) return '--'
  const d = r - m
  const sign = d > 0 ? '+' : ''
  return `${sign}${d.toFixed(1)}${unit}`
}

watch(activeBatteryMode, (mode) => {
  if (mode === 'charge_curves') ensureChargeSeries()
})

watch(() => route.query.tab, (val) => {
  const next = normalizeTab(val)
  if (next !== activeTab.value) activeTab.value = next
})

onMounted(() => {
  loadOverview()
  if (activeTab.value === 'battery' && activeBatteryMode.value === 'charge_curves') {
    ensureChargeSeries()
  }
})
</script>

<template>
  <div class="technical-page lab-page page-enter" :class="{ 'is-dark': theme === 'dark' }">
    <div class="lab-container">
      <header class="lab-head" data-enter>
        <div class="lab-head-left">
          <h1>2026 手机实测实验室</h1>
          <div class="main-tabs" role="tablist" aria-label="实验室专题维度">
            <button
              v-for="tab in MAIN_TABS"
              :key="tab.id"
              type="button"
              role="tab"
              class="main-tab"
              :class="{ 'is-active': activeTab === tab.id }"
              :aria-selected="activeTab === tab.id"
              @click="switchMainTab(tab.id)"
            >
              {{ tab.label }}
            </button>
          </div>
        </div>

        <router-link class="lab-jump-link" to="/chip-map?view=efficiency">
          <span>芯片能效分析</span>
          <el-icon aria-hidden="true"><ArrowRight /></el-icon>
        </router-link>
      </header>

      <div v-if="loading" class="lab-skeleton" aria-hidden="true" />
      <div v-else-if="loadError" class="lab-error">
        <p>{{ loadError }}</p>
        <button type="button" class="tech-secondary" @click="loadOverview">重新加载</button>
      </div>

      <!-- Tab 1: 游戏性能与操控延迟 -->
      <section v-else-if="activeTab === 'game'" class="lab-section" aria-label="游戏性能与操控延迟">
        <div class="sub-toolbar">
          <div class="pill-group" role="tablist" aria-label="选择游戏或延迟场景">
            <button
              v-for="scene in GAME_SCENES"
              :key="scene.slug"
              type="button"
              role="tab"
              class="sub-pill"
              :class="{ 'is-active': activeGameScene === scene.slug }"
              :aria-selected="activeGameScene === scene.slug"
              @click="activeGameScene = scene.slug"
            >
              {{ scene.label }}
            </button>
          </div>

          <div class="search-wrap">
            <el-icon aria-hidden="true"><Search /></el-icon>
            <input v-model="keyword" type="search" placeholder="筛选机型或芯片" aria-label="筛选机型或芯片">
          </div>
        </div>

        <div class="chart-card">
          <div class="chart-card-head">
            <h2>{{ currentGameDef.label }}</h2>
            <div v-if="currentGameDef.mode === 'game-quadrant'" class="quadrant-legend" aria-label="温度与争议图例">
              <span><i style="background:#10b981" />&lt;43℃</span>
              <span><i style="background:#2563eb" />43–46℃</span>
              <span><i style="background:#f59e0b" />46–49℃</span>
              <span><i style="background:#e11d48" />≥49℃</span>
              <span class="is-disputed">◆ 帧率争议 (?)</span>
            </div>
            <span v-else class="mono-meta">共 {{ currentGameRows.length }} 款机型 · 点击数据点直达机型详情</span>
          </div>
          <BenchmarkScatterChart
            :mode="currentGameDef.mode"
            :items="currentGameRows"
            :dark-mode="theme === 'dark'"
            :height="currentGameDef.mode === 'touch-dumbbell' ? `${Math.max(420, currentGameRows.length * 24)}px` : '420px'"
            @select-item="onSelectChartItem"
          />
        </div>

        <div class="table-card">
          <table class="lab-table">
            <thead>
              <tr v-if="activeGameScene === 'touch-latency'">
                <th>机型</th>
                <th>处理器</th>
                <th>和平精英 120fps</th>
                <th>空白 APP 底噪</th>
                <th>采样率</th>
                <th>说明</th>
              </tr>
              <tr v-else-if="activeGameScene === 'audio-latency'">
                <th>机型</th>
                <th>处理器</th>
                <th>平均音频延迟</th>
                <th>波动标准差 σ</th>
                <th>说明</th>
              </tr>
              <tr v-else>
                <th>机型</th>
                <th>处理器</th>
                <th>分辨率</th>
                <th>平均帧率</th>
                <th>1% Low</th>
                <th>整机功耗</th>
                <th>最高温度</th>
                <th>实测备注</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in currentGameRows" :key="row.id">
                <td class="col-model">
                  <button
                    v-if="row.deviceSlug"
                    type="button"
                    class="model-link"
                    @click="goDevice(row.deviceSlug)"
                  >
                    {{ row.modelName }}
                  </button>
                  <span v-else>{{ row.modelName }}</span>
                  <BenchmarkQualityTag v-if="row.disputed" flag="DISPUTED_FPS" compact />
                </td>
                <td>{{ row.chipName || '--' }}</td>
                <template v-if="activeGameScene === 'touch-latency'">
                  <td class="col-num">{{ row.metricPrimary }} ms</td>
                  <td class="col-num">{{ row.metricSecondary != null ? `${row.metricSecondary} ms` : '--' }}</td>
                  <td class="col-num">{{ row.sampleRateHz ? `${row.sampleRateHz} Hz` : '--' }}</td>
                  <td class="col-note">{{ row.note || '--' }}</td>
                </template>
                <template v-else-if="activeGameScene === 'audio-latency'">
                  <td class="col-num">{{ row.metricPrimary }} ms</td>
                  <td class="col-num">{{ row.metricSecondary }} ms</td>
                  <td class="col-note">{{ row.note || '--' }}</td>
                </template>
                <template v-else>
                  <td class="col-num">{{ row.resolution || '--' }}</td>
                  <td class="col-num is-strong">{{ row.avgFps != null ? `${row.avgFps} fps` : '--' }}</td>
                  <td class="col-num">{{ row.low1Fps != null ? `${row.low1Fps} fps` : '--' }}</td>
                  <td class="col-num">{{ row.powerW != null ? `${row.powerW} W` : '--' }}</td>
                  <td class="col-num">{{ row.maxTempC != null ? `${row.maxTempC} ℃` : '--' }}</td>
                  <td class="col-note" :class="{ 'is-warn': row.disputed }">{{ row.disputeReason || row.note || '--' }}</td>
                </template>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <!-- Tab 2: 续航锁容与快充 -->
      <section v-else-if="activeTab === 'battery'" class="lab-section" aria-label="续航锁容与快充">
        <div class="sub-toolbar">
          <div class="pill-group" role="tablist" aria-label="选择电池与快充子模块">
            <button
              v-for="m in BATTERY_MODES"
              :key="m.id"
              type="button"
              role="tab"
              class="sub-pill"
              :class="{ 'is-active': activeBatteryMode === m.id }"
              :aria-selected="activeBatteryMode === m.id"
              @click="activeBatteryMode = m.id"
            >
              {{ m.label }}
            </button>
          </div>

          <div v-if="activeBatteryMode !== 'charge_curves'" class="search-wrap">
            <el-icon aria-hidden="true"><Search /></el-icon>
            <input v-model="keyword" type="search" placeholder="筛选机型或品牌" aria-label="筛选机型或品牌">
          </div>
        </div>

        <template v-if="activeBatteryMode === 'lock_capacity'">
          <div class="chart-card">
            <div class="chart-card-head">
              <h2>GB/T 18287 0.2C 实测锁容率</h2>
              <span class="mono-meta">{{ lockCapacityRows.length }} 款机型 · 绿色 &lt;5% / 琥珀 5–10% / 红色 ≥10%</span>
            </div>
            <BenchmarkScatterChart
              mode="battery-lock"
              :items="lockCapacityRows"
              :dark-mode="theme === 'dark'"
              :height="`${Math.max(420, lockCapacityRows.length * 23)}px`"
              @select-item="onSelectChartItem"
            />
          </div>

          <div class="table-card">
            <table class="lab-table">
              <thead>
                <tr>
                  <th>机型</th>
                  <th>阵营</th>
                  <th>标称典型值</th>
                  <th>额定容量</th>
                  <th>0.2C 实测</th>
                  <th>额定达成率</th>
                  <th>锁容比例</th>
                  <th>实验室点评</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="row in lockCapacityRows" :key="row.id">
                  <td class="col-model">
                    <button v-if="row.deviceSlug" type="button" class="model-link" @click="goDevice(row.deviceSlug)">
                      {{ row.modelName }}
                    </button>
                    <span v-else>{{ row.modelName }}</span>
                  </td>
                  <td>{{ row.brandGroup || '--' }}</td>
                  <td class="col-num">{{ row.advertisedMah }} mAh</td>
                  <td class="col-num">{{ row.ratedMah || '--' }} mAh</td>
                  <td class="col-num is-strong">{{ row.measuredMah }} mAh</td>
                  <td class="col-num">{{ row.reachPct }}%</td>
                  <td
                    class="col-num is-strong"
                    :class="{
                      'tone-danger': Number(row.lockPct) >= 10,
                      'tone-warn': Number(row.lockPct) >= 5 && Number(row.lockPct) < 10,
                      'tone-good': Number(row.lockPct) < 5
                    }"
                  >
                    {{ row.lockPct }}%
                  </td>
                  <td class="col-note">{{ row.verdict || '--' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </template>

        <template v-else-if="activeBatteryMode === 'charge_avg_50'">
          <div class="chart-card">
            <div class="chart-card-head">
              <h2>前 50% 能量平均充电功率</h2>
              <span class="mono-meta">展示前 26 名柱图，下表含完整 {{ chargePowerRows.length }} 款机型</span>
            </div>
            <BenchmarkScatterChart
              mode="charge-power"
              :items="chargePowerRows"
              :dark-mode="theme === 'dark'"
              height="620px"
              @select-item="onSelectChartItem"
            />
          </div>

          <div class="table-card">
            <table class="lab-table">
              <thead>
                <tr>
                  <th>排名</th>
                  <th>机型</th>
                  <th>电池 / 官方标称功率</th>
                  <th>前 50% 实测均功</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="(row, idx) in chargePowerRows" :key="row.id">
                  <td class="col-num">#{{ row.sortOrder || idx + 1 }}</td>
                  <td class="col-model">
                    <button v-if="row.deviceSlug" type="button" class="model-link" @click="goDevice(row.deviceSlug)">
                      {{ row.modelName }}
                    </button>
                    <span v-else>{{ row.modelName }}</span>
                  </td>
                  <td>{{ row.verdict || row.advertisedWatt || '--' }}</td>
                  <td class="col-num is-strong">{{ row.avgPower50W }} W</td>
                </tr>
              </tbody>
            </table>
          </div>
        </template>

        <template v-else>
          <div class="charge-curve-layout">
            <div class="chart-card">
              <div class="chart-card-head">
                <h2>实测充电能量曲线叠加</h2>
                <span class="mono-meta">已选 {{ selectedChargeIds.length }} / 6 台</span>
              </div>
              <BenchmarkCurveChart
                :curves="loadedChargeCurves"
                x-label="充电时间 (min)"
                y-label="电源端输入能量 (Wh)"
                x-unit="min"
                y-unit="Wh"
                :dark-mode="theme === 'dark'"
                :show-end-labels="false"
                height="420px"
              />
            </div>

            <aside class="charge-picker-card">
              <div class="search-wrap is-full">
                <el-icon aria-hidden="true"><Search /></el-icon>
                <input v-model="chargeSearch" type="search" placeholder="搜索充电曲线机型" aria-label="搜索充电曲线机型">
              </div>
              <ul class="charge-option-list">
                <li v-for="opt in filteredChargeOptions" :key="opt.seriesId">
                  <button
                    type="button"
                    class="charge-option-btn"
                    :class="{ 'is-picked': selectedChargeIds.includes(opt.seriesId) }"
                    @click="toggleChargeSeries(opt.seriesId)"
                  >
                    <span>{{ opt.modelName }}</span>
                    <small>{{ opt.brandGroup }}</small>
                  </button>
                </li>
              </ul>
            </aside>
          </div>
        </template>
      </section>

      <!-- Tab 3: 影像实验室 -->
      <section v-else-if="activeTab === 'camera'" class="lab-section" aria-label="影像实验室">
        <div class="sub-toolbar">
          <div class="pill-group" role="tablist" aria-label="选择镜头焦段">
            <button
              v-for="role in CAMERA_ROLES"
              :key="role.id"
              type="button"
              role="tab"
              class="sub-pill"
              :class="{ 'is-active': activeCameraRole === role.id }"
              :aria-selected="activeCameraRole === role.id"
              @click="activeCameraRole = role.id"
            >
              {{ role.label }}
            </button>
          </div>

          <div class="pill-group" role="tablist" aria-label="选择客观影像指标">
            <button
              type="button"
              role="tab"
              class="sub-pill"
              :class="{ 'is-active': activeCameraMetric === 'camera-mtf50' }"
              @click="activeCameraMetric = 'camera-mtf50'"
            >
              RAW MTF50 解析力
            </button>
            <button
              type="button"
              role="tab"
              class="sub-pill"
              :class="{ 'is-active': activeCameraMetric === 'camera-readout' }"
              @click="activeCameraMetric = 'camera-readout'"
            >
              CMOS 读出速度
            </button>
          </div>

          <div class="search-wrap">
            <el-icon aria-hidden="true"><Search /></el-icon>
            <input v-model="keyword" type="search" placeholder="筛选机型或传感器" aria-label="筛选机型或传感器">
          </div>
        </div>

        <div class="chart-card">
          <div class="chart-card-head">
            <h2>{{ activeCameraMetric === 'camera-mtf50' ? 'RAW 中心解析力 MTF50' : '传感器滚动快门读出时间' }}</h2>
            <span class="mono-meta">虚线标红（*）为专业模式 RAW 强制机内锐化，不参与客观解析力排位</span>
          </div>
          <BenchmarkScatterChart
            :mode="activeCameraMetric"
            :items="currentCameraRows"
            :reference-lines="activeCameraMetric === 'camera-mtf50' ? cameraReferenceLines : []"
            :dark-mode="theme === 'dark'"
            :height="`${Math.max(420, currentCameraRows.length * 24)}px`"
            @select-item="onSelectChartItem"
          />
        </div>

        <div class="table-card">
          <table class="lab-table">
            <thead>
              <tr>
                <th>机型</th>
                <th>焦段</th>
                <th>传感器与规格</th>
                <th>RAW MTF50</th>
                <th>读出时间</th>
                <th>Live Photo</th>
                <th>实验室备注</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="row in currentCameraRows" :key="row.id">
                <td class="col-model">
                  <button v-if="row.deviceSlug" type="button" class="model-link" @click="goDevice(row.deviceSlug)">
                    {{ row.modelName }}
                  </button>
                  <span v-else>{{ row.modelName }}</span>
                  <BenchmarkQualityTag v-if="row.rawSharpened" flag="RAW_SHARPENED" compact />
                </td>
                <td class="col-num">{{ row.focalLabel || '--' }}</td>
                <td>{{ row.sensorInfo || '--' }}</td>
                <td class="col-num is-strong">{{ row.rawMtf50 != null ? `${row.rawMtf50} LP/PH` : '--' }}</td>
                <td class="col-num">{{ row.readoutMs != null ? `${row.readoutMs} ms` : '--' }}</td>
                <td class="col-note">{{ row.liveResolution || '--' }}</td>
                <td class="col-note">{{ row.note || '--' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <!-- Tab 4: 媒体机 vs 零售机实名对照 -->
      <section v-else class="lab-section" aria-label="媒体机与零售机对照">
        <div class="sub-toolbar">
          <span class="mono-meta">崩坏：星穹铁道 30 分钟实测 · 共 {{ mediaVsRetailRows.length }} 款机型媒体机与自购零售机对照</span>
          <div class="search-wrap">
            <el-icon aria-hidden="true"><Search /></el-icon>
            <input v-model="keyword" type="search" placeholder="筛选机型或芯片" aria-label="筛选机型或芯片">
          </div>
        </div>

        <div class="retail-grid">
          <article v-for="row in mediaVsRetailRows" :key="row.id" class="retail-card">
            <div class="retail-card-head">
              <div>
                <button v-if="row.deviceSlug" type="button" class="model-link is-title" @click="goDevice(row.deviceSlug)">
                  {{ row.modelName }}
                </button>
                <strong v-else class="retail-title">{{ row.modelName }}</strong>
                <span class="retail-chip">{{ row.chipName }} · {{ row.resolution }}</span>
              </div>
              <BenchmarkQualityTag v-if="row.disputed" flag="DISPUTED_FPS" compact />
            </div>

            <div class="retail-compare-row">
              <div class="retail-box">
                <span class="box-label">媒体机</span>
                <strong class="box-val">{{ row.metricPrimary != null ? `${row.metricPrimary} fps` : '--' }}</strong>
                <span class="box-sub">{{ row.metricSecondary != null ? `${row.metricSecondary} W` : '--' }}</span>
              </div>
              <div class="retail-box is-retail">
                <span class="box-label">零售机</span>
                <strong class="box-val">{{ row.avgFps != null ? `${row.avgFps} fps` : '--' }}</strong>
                <span class="box-sub">
                  {{ row.powerW != null ? `${row.powerW} W` : '--' }}{{ row.maxTempC != null ? ` · ${row.maxTempC} ℃` : '' }}
                </span>
              </div>
              <div class="retail-box is-delta">
                <span class="box-label">帧率落差</span>
                <strong
                  class="box-val"
                  :class="{
                    'tone-danger': Number(row.avgFps) - Number(row.metricPrimary) <= -3,
                    'tone-good': Number(row.avgFps) - Number(row.metricPrimary) >= -0.8
                  }"
                >
                  {{ formatDelta(row.avgFps, row.metricPrimary, ' fps') }}
                </strong>
                <span class="box-sub">功耗 {{ formatDelta(row.powerW, row.metricSecondary, ' W') }}</span>
              </div>
            </div>

            <p v-if="row.note" class="retail-note">{{ row.note }}</p>
          </article>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.lab-page {
  min-block-size: calc(100dvh - var(--header-height));
  padding: 1.75rem clamp(1rem, 3vw, 2rem) 4rem;
}

.lab-container {
  inline-size: min(100%, 82rem);
  margin-inline: auto;
  display: flex;
  flex-direction: column;
  gap: 1.15rem;
}

.lab-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
}

.lab-head-left {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 1rem;
}

.lab-head h1 {
  margin: 0;
  font-size: clamp(1.75rem, 3vw, 2.3rem);
  font-weight: 300;
  letter-spacing: 0;
  line-height: 1.18;
  color: var(--tech-ink);
}

.main-tabs {
  display: inline-flex;
  flex-wrap: wrap;
  padding: 0.22rem;
  border-radius: 999px;
  border: 1px solid var(--tech-rule);
  background: var(--tech-surface);
}

.main-tab {
  height: 2.05rem;
  padding-inline: 0.95rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--tech-ink-2);
  font: inherit;
  font-size: 0.84rem;
  font-weight: 600;
  cursor: pointer;
}

.main-tab.is-active {
  background: var(--accent-blue, #2563eb);
  color: #fff;
}

.lab-jump-link {
  display: inline-flex;
  align-items: center;
  gap: 0.28rem;
  padding: 0.42rem 0.88rem;
  border-radius: 999px;
  border: 1px solid var(--tech-rule);
  background: var(--tech-surface);
  color: var(--accent-blue, #2563eb);
  text-decoration: none;
  font-size: 0.82rem;
  font-weight: 600;
}

.lab-section {
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.sub-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  padding: 0.75rem 0.95rem;
  border-radius: 0.875rem;
  border: 1px solid var(--tech-rule);
  background: var(--tech-tile);
}

.pill-group {
  display: flex;
  flex-wrap: wrap;
  gap: 0.35rem;
}

.sub-pill {
  height: 1.9rem;
  padding-inline: 0.82rem;
  border-radius: 999px;
  border: 1px solid var(--tech-rule);
  background: var(--tech-surface);
  color: var(--tech-ink-2);
  font: inherit;
  font-size: 0.8rem;
  font-weight: 500;
  cursor: pointer;
}

.sub-pill.is-active {
  border-color: var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.search-wrap {
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
  height: 2rem;
  padding-inline: 0.75rem;
  border-radius: 999px;
  border: 1px solid var(--tech-rule);
  background: var(--tech-surface);
  color: var(--tech-ink-2);
}

.search-wrap.is-full {
  width: 100%;
  box-sizing: border-box;
}

.search-wrap input {
  border: 0;
  outline: none;
  background: transparent;
  color: var(--tech-ink);
  font: inherit;
  font-size: 0.82rem;
  min-width: 10rem;
  width: 100%;
}

.chart-card,
.table-card,
.charge-picker-card,
.retail-card {
  border-radius: 1rem;
  border: 1px solid var(--tech-rule);
  background: var(--tech-surface);
}

.chart-card {
  padding: 1rem 1.15rem;
  display: flex;
  flex-direction: column;
  gap: 0.65rem;
}

.chart-card-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.6rem;
}

.chart-card-head h2 {
  margin: 0;
  font-size: 1.05rem;
  font-weight: 600;
  letter-spacing: 0;
  color: var(--tech-ink);
}

.mono-meta {
  font-size: 0.76rem;
  color: var(--tech-ink-2);
  font-variant-numeric: tabular-nums;
}

.quadrant-legend {
  display: inline-flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.65rem;
  font-size: 0.74rem;
  color: var(--tech-ink-2);
  font-variant-numeric: tabular-nums;
}

.quadrant-legend span {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
}

.quadrant-legend i {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
}

.quadrant-legend .is-disputed {
  color: #e11d48;
  font-weight: 600;
}

.table-card {
  overflow-x: auto;
}

.lab-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 0.83rem;
}

.lab-table th,
.lab-table td {
  padding: 0.68rem 0.85rem;
  border-bottom: 1px solid var(--tech-rule);
  text-align: left;
  vertical-align: middle;
}

.lab-table thead th {
  font-weight: 600;
  color: var(--tech-ink);
  background: var(--tech-tile);
  white-space: nowrap;
}

.col-model {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.35rem;
  min-width: 11rem;
  font-weight: 600;
  color: var(--tech-ink);
}

.model-link {
  border: 0;
  padding: 0;
  background: transparent;
  color: var(--accent-blue, #2563eb);
  font: inherit;
  font-weight: 600;
  cursor: pointer;
  text-align: left;
}

.model-link:hover {
  text-decoration: underline;
}

.model-link.is-title {
  font-size: 0.96rem;
}

.col-num {
  font-family: var(--tech-font-mono, ui-monospace, monospace);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.col-num.is-strong {
  font-weight: 700;
  color: var(--tech-ink);
}

.col-note {
  color: var(--tech-ink-2);
  max-width: 24rem;
  line-height: 1.4;
}

.col-note.is-warn {
  color: #be123c;
}

.tone-danger { color: #e11d48 !important; }
.tone-warn { color: #d97706 !important; }
.tone-good { color: #059669 !important; }

.charge-curve-layout {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 17.5rem;
  gap: 1rem;
  align-items: start;
}

.charge-picker-card {
  padding: 0.85rem;
  display: flex;
  flex-direction: column;
  gap: 0.65rem;
  max-height: 500px;
}

.charge-option-list {
  list-style: none;
  margin: 0;
  padding: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 0.32rem;
}

.charge-option-btn {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.4rem;
  padding: 0.48rem 0.65rem;
  border-radius: 0.6rem;
  border: 1px solid var(--tech-rule);
  background: transparent;
  color: var(--tech-ink);
  font: inherit;
  font-size: 0.78rem;
  cursor: pointer;
  text-align: left;
}

.charge-option-btn small {
  color: var(--tech-ink-3);
  font-size: 0.7rem;
}

.charge-option-btn.is-picked {
  border-color: var(--accent-blue, #2563eb);
  background: rgba(37, 99, 235, 0.1);
  font-weight: 600;
}

.retail-grid {
  display: grid;
  gap: 0.9rem;
  grid-template-columns: repeat(auto-fill, minmax(330px, 1fr));
}

.retail-card {
  padding: 1rem 1.1rem;
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

.retail-card-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 0.5rem;
}

.retail-title {
  display: block;
  font-size: 0.96rem;
  color: var(--tech-ink);
}

.retail-chip {
  display: block;
  margin-top: 0.18rem;
  font-size: 0.75rem;
  color: var(--tech-ink-2);
}

.retail-compare-row {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 0.55rem;
}

.retail-box {
  padding: 0.6rem 0.65rem;
  border-radius: 0.65rem;
  background: var(--tech-tile);
  display: flex;
  flex-direction: column;
  gap: 0.15rem;
}

.box-label {
  font-size: 0.7rem;
  color: var(--tech-ink-2);
}

.box-val {
  font-family: var(--tech-font-mono, ui-monospace, monospace);
  font-variant-numeric: tabular-nums;
  font-size: 0.95rem;
  font-weight: 700;
  color: var(--tech-ink);
}

.box-sub {
  font-size: 0.72rem;
  color: var(--tech-ink-2);
  font-variant-numeric: tabular-nums;
}

.retail-note {
  margin: 0;
  font-size: 0.77rem;
  line-height: 1.48;
  color: var(--tech-ink-2);
}

.lab-skeleton {
  height: 26rem;
  border-radius: 1rem;
  background: var(--tech-tile);
}

.lab-error {
  padding: 2.5rem 1rem;
  text-align: center;
  color: var(--tech-ink-2);
}

@media (max-width: 960px) {
  .charge-curve-layout {
    grid-template-columns: 1fr;
  }
}
</style>
