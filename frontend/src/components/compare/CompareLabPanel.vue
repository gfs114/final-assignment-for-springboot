<script setup>
import { computed, ref, watch } from 'vue'
import { CircleCheck } from '@element-plus/icons-vue'
import { getDeviceLabBatch } from '../../api/benchmark.js'
import { parseQualityFlags } from '../../utils/benchmark/benchmarkColors.js'
import BenchmarkCurveChart from '../benchmark/BenchmarkCurveChart.vue'
import BenchmarkQualityTag from '../benchmark/BenchmarkQualityTag.vue'

const props = defineProps({
  devices: { type: Array, default: () => [] },
  darkMode: Boolean
})

const profiles = ref([])
const loading = ref(false)
const activeCurveChart = ref('')

let reqSeq = 0

const profileMap = computed(() => {
  const map = new Map()
  for (const p of profiles.value) {
    map.set(Number(p.deviceId), p)
  }
  return map
})

const curveCharts = computed(() => {
  const grouped = new Map()
  for (const d of props.devices) {
    const p = profileMap.value.get(Number(d.id))
    if (!p?.curves?.length) continue
    for (const c of p.curves) {
      const slug = c.series?.chart
      const sid = c.series?.id
      if (!slug || !sid) continue
      if (!grouped.has(slug)) grouped.set(slug, [])
      const bucket = grouped.get(slug)
      // 同芯手机共享同一条芯片参考曲线（相同 series.id）时自动合并为一条并标注共用的机型名，避免 ECharts 序列 ID 重复与曲线完全重叠。
      const sameSeries = bucket.find((x) => x.series?.id === sid)
      if (sameSeries) {
        if (!sameSeries._sharedDevices.includes(d.name)) {
          sameSeries._sharedDevices.push(d.name)
        }
        continue
      }
      // 同设备同图表只保留首条主力曲线（避免把多核/大中小核全部叠加变乱）
      if (!bucket.some((x) => Number(x._deviceId) === Number(d.id))) {
        bucket.push({
          ...c,
          _deviceId: d.id,
          _sharedDevices: [d.name],
          _baseModelName: c.modelName || d.name,
          modelName: d.name
        })
      }
    }
  }
  const labels = {
    'charge-curves': '实测充电能量曲线',
    'mobile-soc-spec26': 'CPU 单核能效 (芯片参考)',
    'mobile-soc-efficiency-gb7': 'CPU 多核能效 (芯片参考)',
    'mobile-soc-efficiency-snl': 'GPU 能效曲线 (芯片参考)',
    'laptop-gpu-efficiency': '显卡能效曲线'
  }
  return [...grouped.entries()]
    .filter(([, list]) => list.length > 0)
    .map(([slug, list]) => ({
      slug,
      label: labels[slug] || slug,
      curves: list.map((item) => ({
        ...item,
        modelName: item._sharedDevices.length > 1
          ? `${item._baseModelName}（${item._sharedDevices.length} 台同芯）`
          : item.modelName
      }))
    }))
})

const currentCurveGroup = computed(() => (
  curveCharts.value.find((g) => g.slug === activeCurveChart.value) || curveCharts.value[0] || null
))

function bestIndexes(entries, higherBetter = true) {
  const valid = entries
    .map((e, idx) => ({ idx, val: Number(e.numeric), excluded: Boolean(e.excluded) }))
    .filter((x) => !x.excluded && Number.isFinite(x.val))
  if (valid.length < 2) return new Set()
  const target = higherBetter
    ? Math.max(...valid.map((v) => v.val))
    : Math.min(...valid.map((v) => v.val))
  const winners = valid.filter((v) => Math.abs(v.val - target) < 1e-6)
  if (winners.length === valid.length) return new Set()
  return new Set(winners.map((w) => w.idx))
}

// 聚合多设备共有的实测行（游戏、延迟、电池锁容、快充均功、影像 MTF50/读出、核心基准）
const labRows = computed(() => {
  const rows = []
  const devs = props.devices
  if (devs.length < 2) return rows

  // 1. 游戏场景（按 sceneSlug 去重汇总）
  const gameScenes = new Map()
  for (const d of devs) {
    const p = profileMap.value.get(Number(d.id))
    for (const g of p?.gameMetrics || []) {
      if (g.sceneSlug === 'media-vs-retail-game') continue
      if (!gameScenes.has(g.sceneSlug)) gameScenes.set(g.sceneSlug, g.sceneName)
    }
  }
  for (const [slug, sceneName] of gameScenes.entries()) {
    const isLatency = slug === 'touch-latency' || slug === 'audio-latency'
    const cells = devs.map((d) => {
      const g = (profileMap.value.get(Number(d.id))?.gameMetrics || []).find((x) => x.sceneSlug === slug)
      if (!g) return { text: '暂无', numeric: NaN, excluded: true, flags: [] }
      if (isLatency) {
        return {
          text: `${g.metricPrimary} ms${g.metricSecondary != null ? ` (${slug === 'touch-latency' ? `底噪 ${g.metricSecondary}ms` : `σ ${g.metricSecondary}ms`})` : ''}`,
          numeric: Number(g.metricPrimary),
          excluded: false,
          flags: []
        }
      }
      return {
        text: `${g.avgFps} fps / ${g.powerW}W${g.maxTempC != null ? ` / ${g.maxTempC}℃` : ''}`,
        sub: g.low1Fps != null ? `1% Low ${g.low1Fps} fps` : '',
        numeric: Number(g.avgFps),
        excluded: Boolean(g.disputed),
        flags: g.disputed ? ['DISPUTED_FPS'] : []
      }
    })
    const best = bestIndexes(cells, !isLatency)
    rows.push({
      id: `game-${slug}`,
      group: isLatency ? '操控延迟' : '游戏实测',
      label: sceneName,
      cells: cells.map((c, idx) => ({ ...c, best: best.has(idx) }))
    })
  }

  // 2. 国标 0.2C 锁容与前 50% 充电均功
  const lockCells = devs.map((d) => {
    const b = (profileMap.value.get(Number(d.id))?.batteryLab || []).find((x) => x.tableType === 'lock_capacity')
    if (!b) return { text: '暂无', numeric: NaN, excluded: true, flags: [] }
    return {
      text: `${b.measuredMah} / ${b.ratedMah || b.advertisedMah} mAh`,
      sub: `锁容 ${b.lockPct}% · 达成 ${b.reachPct}%`,
      numeric: Number(b.lockPct),
      excluded: false,
      flags: []
    }
  })
  if (lockCells.some((c) => !c.excluded)) {
    const best = bestIndexes(lockCells, false)
    rows.push({
      id: 'bat-lock',
      group: '电池与快充',
      label: '国标 0.2C 实测锁容',
      cells: lockCells.map((c, idx) => ({ ...c, best: best.has(idx) }))
    })
  }

  const chargeCells = devs.map((d) => {
    const b = (profileMap.value.get(Number(d.id))?.batteryLab || []).find((x) => x.tableType === 'charge_avg_50')
    if (!b) return { text: '暂无', numeric: NaN, excluded: true, flags: [] }
    return {
      text: `${b.avgPower50W} W`,
      sub: b.advertisedWatt ? `标称 ${b.advertisedWatt}` : '',
      numeric: Number(b.avgPower50W),
      excluded: false,
      flags: []
    }
  })
  if (chargeCells.some((c) => !c.excluded)) {
    const best = bestIndexes(chargeCells, true)
    rows.push({
      id: 'bat-charge',
      group: '电池与快充',
      label: '前 50% 充电均功',
      cells: chargeCells.map((c, idx) => ({ ...c, best: best.has(idx) }))
    })
  }

  // 3. 影像实验室（主摄 / 1号长焦：RAW MTF50 + 读出速度；rawSharpened 严禁标优）
  for (const role of [
    { key: 'main', title: '主摄 RAW 解析力' },
    { key: 'tele1', title: '长焦 RAW 解析力' }
  ]) {
    const mtfCells = devs.map((d) => {
      const cam = (profileMap.value.get(Number(d.id))?.cameraLab || []).find((x) => x.lensRole === role.key)
      if (!cam || cam.rawMtf50 == null) return { text: '暂无', numeric: NaN, excluded: true, flags: [] }
      return {
        text: `${cam.rawMtf50} LP/PH`,
        sub: cam.readoutMs != null ? `读出 ${cam.readoutMs}ms` : '',
        numeric: Number(cam.rawMtf50),
        excluded: Boolean(cam.rawSharpened),
        flags: cam.rawSharpened ? ['RAW_SHARPENED'] : []
      }
    })
    if (mtfCells.some((c) => c.text !== '暂无')) {
      const best = bestIndexes(mtfCells, true)
      rows.push({
        id: `cam-${role.key}`,
        group: '影像实验室',
        label: role.title,
        cells: mtfCells.map((c, idx) => ({ ...c, best: best.has(idx) }))
      })
    }
  }

  // 4. 基准榜单（GB6 单多核、3DMark WLE、续航排行）
  const chartLabels = {
    'chip-overall': '芯片综合',
    'chip-cpu': '芯片 CPU',
    'chip-gpu': '芯片 GPU',
    'chip-cpu-efficiency': '芯片 CPU 能效',
    'geekbench-6': 'Geekbench 6',
    'geekbench-5': 'Geekbench 5',
    'gfxbench-5': 'GFXBench 5',
    '3dmark-wle': '3DMark WLE',
    'battery-life-5-0': '续航排行 5.0'
  }
  const metricLabels = {
    score: '得分',
    single: '单核',
    multi: '多核',
    '1080p': '1080P',
    '1440p': '1440P',
    peak: '峰值',
    minutes: '续航时长'
  }
  const bmKeys = new Map()
  for (const d of devs) {
    const p = profileMap.value.get(Number(d.id))
    for (const b of p?.benchmarks || []) {
      if (b.score == null || !b.chart) continue
      const k = `${b.chart}:${b.metric || ''}`
      if (!bmKeys.has(k)) {
        bmKeys.set(k, { title: `${chartLabels[b.chart] || b.chart} · ${metricLabels[b.metric] || b.metric || '得分'}` })
      }
    }
  }
  for (const [k, meta] of [...bmKeys.entries()].slice(0, 6)) {
    const [chart, metric] = k.split(':')
    const cells = devs.map((d) => {
      const b = (profileMap.value.get(Number(d.id))?.benchmarks || []).find(
        (x) => x.score != null && x.chart === chart && String(x.metric || '') === metric
      )
      if (!b) return { text: '暂无', numeric: NaN, excluded: true, flags: [] }
      const flags = parseQualityFlags(b.flags)
      if (b.reference) flags.unshift('CHIP_REFERENCE')
      return {
        text: `${b.score}${b.unit ? ` ${b.unit}` : ''}`,
        sub: b.rankNo ? `榜 #${b.rankNo}` : '',
        numeric: Number(b.score),
        excluded: Boolean(b.blocked),
        flags
      }
    })
    if (cells.some((c) => c.text !== '暂无')) {
      const best = bestIndexes(cells, true)
      rows.push({
        id: `bm-${k}`,
        group: '基准实测',
        label: meta.title,
        cells: cells.map((c, idx) => ({ ...c, best: best.has(idx) }))
      })
    }
  }

  return rows
})

const hasAnyLabData = computed(() => curveCharts.value.length > 0 || labRows.value.length > 0)

async function loadBatch() {
  const ids = props.devices.map((d) => Number(d.id)).filter((id) => Number.isFinite(id) && id > 0)
  if (ids.length < 2) {
    profiles.value = []
    return
  }
  const seq = ++reqSeq
  loading.value = true
  try {
    const data = await getDeviceLabBatch(ids)
    if (seq !== reqSeq) return
    profiles.value = Array.isArray(data) ? data : []
    activeCurveChart.value = curveCharts.value[0]?.slug || ''
  } catch {
    if (seq === reqSeq) profiles.value = []
  } finally {
    if (seq === reqSeq) loading.value = false
  }
}

watch(
  () => props.devices.map((d) => d.id).join(','),
  () => loadBatch(),
  { immediate: true }
)
</script>

<template>
  <section
    v-if="!loading && hasAnyLabData"
    class="compare-lab-panel"
    :class="{ 'is-dark': darkMode }"
    aria-labelledby="compare-lab-heading"
  >
    <div class="compare-lab-head">
      <h2 id="compare-lab-heading">实验室实测对比</h2>
      <div v-if="curveCharts.length > 1" class="curve-tab-strip" role="tablist" aria-label="切换实测曲线维度">
        <button
          v-for="group in curveCharts"
          :key="group.slug"
          type="button"
          role="tab"
          class="curve-tab-btn"
          :class="{ 'is-active': currentCurveGroup?.slug === group.slug }"
          :aria-selected="currentCurveGroup?.slug === group.slug"
          @click="activeCurveChart = group.slug"
        >
          {{ group.label }}
        </button>
      </div>
    </div>

    <div v-if="currentCurveGroup" class="compare-curve-box">
      <BenchmarkCurveChart
        :curves="currentCurveGroup.curves"
        :x-label="currentCurveGroup.slug === 'charge-curves' ? '充电时间 (min)' : `功耗 (${currentCurveGroup.curves[0]?.series?.xUnit || 'W'})`"
        :y-label="currentCurveGroup.slug === 'charge-curves' ? '电源端输入能量 (Wh)' : `得分 (${currentCurveGroup.curves[0]?.series?.yUnit || '分'})`"
        :x-unit="currentCurveGroup.curves[0]?.series?.xUnit || (currentCurveGroup.slug === 'charge-curves' ? 'min' : 'W')"
        :y-unit="currentCurveGroup.curves[0]?.series?.yUnit || (currentCurveGroup.slug === 'charge-curves' ? 'Wh' : '分')"
        :recommended-range="currentCurveGroup.curves[0]?.recommendedRange"
        :dark-mode="darkMode"
        height="310px"
      />
    </div>

    <div v-if="labRows.length" class="compare-lab-table-wrap">
      <table class="compare-lab-table">
        <thead>
          <tr>
            <th scope="col">实测项目</th>
            <th v-for="d in devices" :key="d.id" scope="col">{{ d.name }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in labRows" :key="row.id">
            <th scope="row" class="lab-row-head">
              <span class="lab-row-group">{{ row.group }}</span>
              <span class="lab-row-title">{{ row.label }}</span>
            </th>
            <td v-for="(cell, idx) in row.cells" :key="idx" :class="{ 'is-best': cell.best }">
              <div class="lab-cell">
                <span v-if="cell.best" class="best-pill">
                  <el-icon aria-hidden="true"><CircleCheck /></el-icon>
                  <span>领先</span>
                </span>
                <span class="lab-cell-main" :class="{ 'is-muted': cell.text === '暂无' }">{{ cell.text }}</span>
                <span v-if="cell.sub" class="lab-cell-sub">{{ cell.sub }}</span>
                <div v-if="cell.flags?.length" class="lab-cell-flags">
                  <BenchmarkQualityTag v-for="fl in cell.flags" :key="fl" :flag="fl" compact />
                </div>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>

<style scoped>
.compare-lab-panel {
  margin-top: 1.5rem;
  display: flex;
  flex-direction: column;
  gap: 1rem;
}

.compare-lab-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
}

.compare-lab-head h2 {
  margin: 0;
  font-size: 1.25rem;
  font-weight: 600;
  letter-spacing: 0;
  color: var(--tech-ink, #0f172a);
}

.curve-tab-strip {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 0.25rem;
  padding: 0.2rem;
  border-radius: 999px;
  border: 1px solid var(--tech-rule, rgba(15, 23, 42, 0.1));
  background: var(--tech-tile, #f8fafc);
}

.curve-tab-btn {
  height: 1.85rem;
  padding-inline: 0.8rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--tech-ink-2, #475569);
  font: inherit;
  font-size: 0.78rem;
  font-weight: 600;
  cursor: pointer;
}

.curve-tab-btn.is-active {
  background: var(--accent-blue, #2563eb);
  color: #fff;
}

.compare-curve-box,
.compare-lab-table-wrap {
  border-radius: 14px;
  border: 1px solid var(--tech-rule, rgba(15, 23, 42, 0.1));
  background: var(--tech-surface, #fff);
  overflow: hidden;
}

.compare-curve-box {
  padding: 0.9rem 1rem;
}

.compare-lab-table-wrap {
  overflow-x: auto;
}

.compare-lab-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 0.85rem;
}

.compare-lab-table th,
.compare-lab-table td {
  padding: 0.75rem 0.9rem;
  border-bottom: 1px solid var(--tech-rule, rgba(15, 23, 42, 0.08));
  text-align: left;
  vertical-align: top;
}

.compare-lab-table thead th {
  font-weight: 600;
  color: var(--tech-ink, #0f172a);
  background: var(--tech-tile, rgba(15, 23, 42, 0.025));
}

.lab-row-head {
  min-width: 10.5rem;
  display: flex;
  flex-direction: column;
  gap: 0.15rem;
}

.lab-row-group {
  font-size: 0.7rem;
  font-weight: 600;
  color: var(--tech-ink-3, #64748b);
}

.lab-row-title {
  font-size: 0.85rem;
  font-weight: 600;
  color: var(--tech-ink, #0f172a);
}

.lab-cell {
  display: flex;
  flex-direction: column;
  gap: 0.25rem;
}

.lab-cell-main {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-variant-numeric: tabular-nums;
  font-weight: 600;
  color: var(--tech-ink, #0f172a);
}

.lab-cell-main.is-muted {
  color: var(--tech-ink-3, #94a3b8);
  font-weight: 400;
}

.lab-cell-sub {
  font-size: 0.75rem;
  color: var(--tech-ink-2, #64748b);
}

.lab-cell-flags {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem;
}

td.is-best {
  background: rgba(16, 185, 129, 0.06);
}

.best-pill {
  display: inline-flex;
  align-items: center;
  gap: 0.22rem;
  width: fit-content;
  font-size: 0.7rem;
  font-weight: 700;
  color: #059669;
}

.compare-lab-panel.is-dark td.is-best {
  background: rgba(16, 185, 129, 0.12);
}

.compare-lab-panel.is-dark .best-pill {
  color: #34d399;
}
</style>
