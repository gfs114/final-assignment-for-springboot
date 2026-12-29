<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { echarts } from '../../utils/benchmark/echartsSetup.js'
import { resolveLineDash, resolveSeriesColor } from '../../utils/benchmark/benchmarkColors.js'

const emit = defineEmits(['reference-change', 'reference-commit', 'select-series'])

const props = defineProps({
  curves: { type: Array, default: () => [] },
  xLabel: { type: String, default: '主板功耗 (W)' },
  yLabel: { type: String, default: '性能得分' },
  xUnit: { type: String, default: 'W' },
  yUnit: { type: String, default: '分' },
  recommendedRange: { type: Object, default: null },
  highlightRange: { type: Boolean, default: true },
  analysisMode: { type: String, default: 'free' }, // free | power | score
  referenceValue: { type: Number, default: null },
  highlightedId: { type: Number, default: null },
  showEndLabels: { type: Boolean, default: true },
  showGrid: { type: Boolean, default: true },
  enableZoom: { type: Boolean, default: true },
  compact: Boolean,
  darkMode: Boolean,
  height: { type: String, default: '420px' },
  zoomWindow: { type: Object, default: null } // { xMin, xMax }
})

const chartEl = ref(null)
let chart = null
let resizeObserver = null
let dragging = false
let lastDragVal = null

const bounds = computed(() => {
  let minX = Infinity
  let maxX = -Infinity
  let minY = Infinity
  let maxY = -Infinity
  for (const item of props.curves || []) {
    for (const pt of item.points || []) {
      const x = Number(pt.x)
      const y = Number(pt.y)
      if (!Number.isFinite(x) || !Number.isFinite(y)) continue
      if (x < minX) minX = x
      if (x > maxX) maxX = x
      if (y < minY) minY = y
      if (y > maxY) maxY = y
    }
  }
  if (!Number.isFinite(minX)) {
    return { minX: 0, maxX: 10, minY: 0, maxY: 10 }
  }
  return {
    minX: Math.max(0, minX),
    maxX: Math.max(maxX, minX + 0.5),
    minY: Math.max(0, minY),
    maxY: Math.max(maxY, minY + 1)
  }
})

function curveLabel(item) {
  const core = item.series?.coreName
  return core ? `${item.modelName} · ${core}` : item.modelName
}

function buildOption() {
  const isDark = props.darkMode
  const axisColor = isDark ? 'rgba(226, 232, 240, 0.24)' : 'rgba(15, 23, 42, 0.2)'
  const splitColor = isDark ? 'rgba(226, 232, 240, 0.08)' : 'rgba(15, 23, 42, 0.07)'
  const textColor = isDark ? '#cbd5e1' : '#334155'
  const tooltipBg = isDark ? 'rgba(15, 23, 42, 0.94)' : 'rgba(255, 255, 255, 0.96)'
  const tooltipBorder = isDark ? 'rgba(148, 163, 184, 0.24)' : 'rgba(15, 23, 42, 0.12)'

  const seriesList = (props.curves || []).map((item, idx) => {
    const method = item.series?.method || 'line_svg'
    const isScatter = method === 'scatter_svg'
    const color = item.color || resolveSeriesColor(item.brandGroup, item.modelName, idx)
    const isDimmed = props.highlightedId != null && props.highlightedId !== item.series?.id
    const isFocused = props.highlightedId != null && props.highlightedId === item.series?.id
    const data = (item.points || []).map((pt) => [Number(pt.x), Number(pt.y)])
    const name = curveLabel(item)

    const base = {
      id: `bm-${item.series?.id ?? 's'}-${idx}`,
      name,
      type: isScatter ? 'scatter' : 'line',
      data,
      itemStyle: { color, opacity: isDimmed ? 0.24 : 1 },
      emphasis: { focus: 'series' },
      z: isFocused ? 6 : 3
    }

    if (isScatter) {
      // 离散实测点严禁连线和插值，强化散点圆环标识
      base.symbol = 'circle'
      base.symbolSize = props.compact ? 7 : (isFocused ? 12 : 10)
      base.itemStyle = {
        color,
        borderColor: isDark ? '#0f172a' : '#ffffff',
        borderWidth: 2,
        opacity: isDimmed ? 0.25 : 1
      }
      if (!props.compact && props.showEndLabels) {
        base.label = {
          show: true,
          position: 'top',
          formatter: (params) => (params.dataIndex === data.length - 1 ? item.modelName : ''),
          color,
          fontSize: 11,
          fontWeight: 600
        }
      }
    } else {
      // 已有拟合曲线与折线必须关闭 smooth 二次平滑，保持原始坐标精度
      base.smooth = false
      base.showSymbol = data.length <= 8
      base.symbolSize = 6
      base.lineStyle = {
        width: props.compact ? 2 : (isFocused ? 3.2 : 2.3),
        type: resolveLineDash(item.series?.coreGroup, idx),
        cap: 'round',
        join: 'round',
        opacity: isDimmed ? 0.22 : 1
      }
      if (!props.compact && props.showEndLabels) {
        base.endLabel = {
          show: true,
          formatter: () => item.modelName,
          color,
          fontSize: 11,
          fontWeight: 600,
          distance: 8,
          backgroundColor: isDark ? 'rgba(15, 23, 42, 0.86)' : 'rgba(255, 255, 255, 0.9)',
          padding: [2, 5],
          borderRadius: 4,
          opacity: isDimmed ? 0.25 : 1
        }
        base.labelLayout = { moveOverlap: 'shiftY' }
      }
    }

    // 推荐功耗段 markArea 与可拖拽参考线 markLine 挂载在首条序列上
    if (idx === 0) {
      if (props.highlightRange && props.recommendedRange) {
        base.markArea = {
          silent: true,
          itemStyle: {
            color: isDark ? 'rgba(59, 130, 246, 0.13)' : 'rgba(29, 78, 216, 0.08)',
            borderColor: isDark ? 'rgba(96, 165, 250, 0.28)' : 'rgba(29, 78, 216, 0.2)',
            borderWidth: 1,
            borderType: 'dashed'
          },
          label: {
            show: !props.compact,
            position: 'insideTop',
            color: isDark ? '#93c5fd' : '#1d4ed8',
            fontSize: 11,
            fontWeight: 600
          },
          data: [[
            {
              name: `重点区间 ${props.recommendedRange.low}–${props.recommendedRange.high}${props.xUnit}`,
              xAxis: Number(props.recommendedRange.low)
            },
            { xAxis: Number(props.recommendedRange.high) }
          ]]
        }
      }

      if (!props.compact && props.analysisMode !== 'free' && Number.isFinite(props.referenceValue)) {
        const isPower = props.analysisMode === 'power'
        const val = Number(props.referenceValue)
        base.markLine = {
          silent: true,
          symbol: ['none', 'none'],
          animation: false,
          lineStyle: {
            color: isPower ? '#2563eb' : '#e11d48',
            width: 1.8,
            type: 'dashed'
          },
          label: {
            show: true,
            position: 'insideEndTop',
            formatter: () => (isPower ? `${val.toFixed(2)} ${props.xUnit}` : `${val.toFixed(2)} ${props.yUnit}`),
            backgroundColor: isPower ? '#2563eb' : '#e11d48',
            color: '#ffffff',
            padding: [3, 7],
            borderRadius: 4,
            fontSize: 11,
            fontWeight: 600
          },
          data: [isPower ? { xAxis: val } : { yAxis: val }]
        }
      }
    }
    return base
  })

  const xMin = props.zoomWindow?.xMin ?? Math.max(0, Math.floor(bounds.value.minX * 0.9 * 10) / 10)
  const xMax = props.zoomWindow?.xMax ?? Math.ceil(bounds.value.maxX * 1.08 * 10) / 10

  return {
    animationDuration: 360,
    animationEasing: 'cubicOut',
    backgroundColor: 'transparent',
    grid: props.compact
      ? { left: 38, right: 14, top: 14, bottom: 26, containLabel: false }
      : {
          left: 56,
          right: props.showEndLabels ? 132 : 26,
          top: 26,
          bottom: 48,
          containLabel: false
        },
    tooltip: props.compact
      ? { show: false }
      : {
          trigger: 'item',
          confine: true,
          backgroundColor: tooltipBg,
          borderColor: tooltipBorder,
          borderWidth: 1,
          textStyle: { color: isDark ? '#f8fafc' : '#0f172a', fontSize: 12 },
          formatter: (params) => {
            const [x, y] = params.value || []
            const item = props.curves[params.seriesIndex]
            const tag = item?.series?.method === 'scatter_svg' ? '离散实测点' : '实测采样'
            return `<div style="font-weight:700;margin-bottom:4px;">${params.seriesName}</div>`
              + `<div style="font-family:var(--font-mono);">${props.xLabel}：<b>${Number(x).toFixed(2)} ${props.xUnit}</b></div>`
              + `<div style="font-family:var(--font-mono);">${props.yLabel}：<b>${Number(y).toFixed(2)} ${props.yUnit}</b></div>`
              + `<div style="opacity:.68;font-size:11px;margin-top:3px;">${tag}</div>`
          }
        },
    xAxis: {
      type: 'value',
      name: props.compact ? '' : props.xLabel,
      nameLocation: 'middle',
      nameGap: 24,
      nameTextStyle: { color: textColor, fontSize: 12, fontWeight: 600 },
      min: xMin,
      max: xMax,
      axisLine: { lineStyle: { color: axisColor } },
      axisTick: { lineStyle: { color: axisColor } },
      axisLabel: { color: textColor, fontSize: props.compact ? 10 : 11 },
      splitLine: { show: props.showGrid, lineStyle: { color: splitColor } }
    },
    yAxis: {
      type: 'value',
      name: props.compact ? '' : props.yLabel,
      nameTextStyle: { color: textColor, fontSize: 12, fontWeight: 600, align: 'left' },
      scale: true,
      axisLine: { show: true, lineStyle: { color: axisColor } },
      axisLabel: { color: textColor, fontSize: props.compact ? 10 : 11 },
      splitLine: { show: props.showGrid, lineStyle: { color: splitColor } }
    },
    dataZoom: !props.compact && props.enableZoom
      ? [{ type: 'inside', xAxisIndex: 0, filterMode: 'none' }]
      : [],
    series: seriesList
  }
}

function updateDraggableGraphic() {
  if (!chart || props.compact || props.analysisMode === 'free' || !Number.isFinite(props.referenceValue)) {
    chart?.setOption({ graphic: [] }, { replaceMerge: ['graphic'] })
    return
  }
  const isPower = props.analysisMode === 'power'
  const val = Number(props.referenceValue)
  const b = bounds.value
  const pixel = chart.convertToPixel({ gridIndex: 0 }, isPower ? [val, b.maxY] : [b.minX, val])
  if (!Array.isArray(pixel) || !Number.isFinite(pixel[0]) || !Number.isFinite(pixel[1])) return

  const color = isPower ? '#2563eb' : '#e11d48'
  chart.setOption({
    graphic: [
      {
        id: 'ref-drag-handle',
        type: 'circle',
        x: pixel[0],
        y: isPower ? Math.max(22, pixel[1]) : pixel[1],
        shape: { r: 8 },
        style: {
          fill: color,
          stroke: '#ffffff',
          lineWidth: 2,
          shadowBlur: 8,
          shadowColor: 'rgba(0,0,0,0.28)'
        },
        cursor: isPower ? 'ew-resize' : 'ns-resize',
        draggable: isPower ? 'horizontal' : 'vertical',
        z: 100,
        ondrag(e) {
          dragging = true
          const coord = chart.convertFromPixel({ gridIndex: 0 }, [e.target.x, e.target.y])
          if (!Array.isArray(coord)) return
          const raw = isPower ? coord[0] : coord[1]
          const clamped = isPower
            ? Math.max(b.minX, Math.min(b.maxX, raw))
            : Math.max(b.minY, Math.min(b.maxY, raw))
          const rounded = Math.round(clamped * 100) / 100
          lastDragVal = rounded
          emit('reference-change', rounded)
        },
        ondragend() {
          dragging = false
          if (lastDragVal != null) {
            emit('reference-commit', lastDragVal)
          }
        }
      }
    ]
  }, { replaceMerge: ['graphic'] })
}

function renderChart() {
  if (!chart) return
  try {
    chart.setOption(buildOption(), { notMerge: true })
    if (!dragging) updateDraggableGraphic()
  } catch (err) {
    console.warn('[BenchmarkCurveChart] 图表渲染失败，已降级保护路由状态:', err)
  }
}

function bindClickHandlers() {
  if (!chart) return
  chart.on('click', (params) => {
    const item = props.curves[params.seriesIndex]
    if (item?.series?.id) emit('select-series', item.series.id)
  })
  // 在同功耗 / 同性能模式下，直接点击绘图区任意坐标也能快速定位参考线。
  chart.getZr().on('click', (ev) => {
    if (props.compact || props.analysisMode === 'free') return
    const point = [ev.offsetX, ev.offsetY]
    if (!chart.containPixel({ gridIndex: 0 }, point)) return
    const coord = chart.convertFromPixel({ gridIndex: 0 }, point)
    if (!Array.isArray(coord)) return
    const isPower = props.analysisMode === 'power'
    const b = bounds.value
    const raw = isPower ? coord[0] : coord[1]
    const clamped = isPower
      ? Math.max(b.minX, Math.min(b.maxX, raw))
      : Math.max(b.minY, Math.min(b.maxY, raw))
    const rounded = Math.round(clamped * 100) / 100
    emit('reference-change', rounded)
    emit('reference-commit', rounded)
  })
}

onMounted(() => {
  if (!chartEl.value) return
  chart = echarts.init(chartEl.value, undefined, { renderer: 'canvas' })
  bindClickHandlers()
  renderChart()
  if (typeof ResizeObserver !== 'undefined') {
    resizeObserver = new ResizeObserver(() => {
      chart?.resize()
      updateDraggableGraphic()
    })
    resizeObserver.observe(chartEl.value)
  }
})

watch(
  () => [
    props.curves,
    props.xLabel,
    props.yLabel,
    props.xUnit,
    props.yUnit,
    props.recommendedRange,
    props.highlightRange,
    props.analysisMode,
    props.referenceValue,
    props.highlightedId,
    props.showEndLabels,
    props.showGrid,
    props.darkMode,
    props.zoomWindow
  ],
  renderChart,
  { deep: true }
)

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  chart?.dispose()
  chart = null
})
</script>

<template>
  <div ref="chartEl" class="bm-curve-chart" :style="{ height }" aria-label="能效与实测曲线图表"></div>
</template>

<style scoped>
.bm-curve-chart {
  inline-size: 100%;
  min-inline-size: 0;
}
</style>
