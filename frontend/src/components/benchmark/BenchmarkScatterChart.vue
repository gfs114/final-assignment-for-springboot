<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { echarts } from '../../utils/benchmark/echartsSetup.js'

const emit = defineEmits(['select-item'])

const props = defineProps({
  // game-quadrant | touch-dumbbell | audio-scatter | battery-lock | charge-power | camera-mtf50 | camera-readout
  mode: { type: String, required: true },
  items: { type: Array, default: () => [] },
  referenceLines: { type: Array, default: () => [] },
  darkMode: Boolean,
  height: { type: String, default: '420px' }
})

const chartEl = ref(null)
let chart = null
let resizeObserver = null

function tempColor(temp) {
  const t = Number(temp)
  if (!Number.isFinite(t)) return '#3b82f6'
  if (t >= 49) return '#e11d48'
  if (t >= 46) return '#f59e0b'
  if (t >= 43) return '#2563eb'
  return '#10b981'
}

function lockColor(pct) {
  const v = Number(pct)
  if (!Number.isFinite(v)) return '#64748b'
  if (v >= 10) return '#e11d48'
  if (v >= 5) return '#f59e0b'
  return '#10b981'
}

function readoutColor(ms) {
  const v = Number(ms)
  if (!Number.isFinite(v)) return '#64748b'
  if (v <= 16.7) return '#10b981'
  if (v <= 24) return '#2563eb'
  if (v <= 33.3) return '#f59e0b'
  return '#e11d48'
}

function shortName(name = '') {
  return String(name)
    .replace(/^Apple\s+/i, '')
    .replace(/^Samsung\s+/i, '三星 ')
    .replace(/\s*\(零售机\)/g, '·零售')
    .replace(/\s*\(媒体机\)/g, '·媒体')
}

function buildThemeTokens() {
  const isDark = props.darkMode
  return {
    textColor: isDark ? '#cbd5e1' : '#334155',
    mutedColor: isDark ? '#94a3b8' : '#64748b',
    axisColor: isDark ? 'rgba(226, 232, 240, 0.22)' : 'rgba(15, 23, 42, 0.18)',
    splitColor: isDark ? 'rgba(226, 232, 240, 0.08)' : 'rgba(15, 23, 42, 0.07)',
    tooltipBg: isDark ? 'rgba(15, 23, 42, 0.94)' : 'rgba(255, 255, 255, 0.97)',
    tooltipBorder: isDark ? 'rgba(148, 163, 184, 0.25)' : 'rgba(15, 23, 42, 0.12)'
  }
}

function buildOption() {
  const t = buildThemeTokens()
  const baseTooltip = {
    backgroundColor: t.tooltipBg,
    borderColor: t.tooltipBorder,
    borderWidth: 1,
    textStyle: { color: t.textColor, fontSize: 12 }
  }

  if (props.mode === 'game-quadrant') {
    const valid = props.items.filter((i) => i.powerW != null && i.avgFps != null && Number(i.powerW) > 0 && Number(i.avgFps) > 0)
    const powers = valid.map((i) => Number(i.powerW))
    const fpsList = valid.map((i) => Number(i.avgFps))
    const avgP = powers.length ? powers.reduce((a, b) => a + b, 0) / powers.length : 5
    const avgF = fpsList.length ? fpsList.reduce((a, b) => a + b, 0) / fpsList.length : 55
    const minP = powers.length ? Math.min(...powers) : 0
    const maxP = powers.length ? Math.max(...powers) : 10
    const minF = fpsList.length ? Math.min(...fpsList) : 0
    const maxF = fpsList.length ? Math.max(...fpsList) : 60
    const spanP = Math.max(0.5, maxP - minP)
    const spanF = Math.max(2, maxF - minF)

    // 在归一化二维空间做贪心去重叠标注：优先保留争议机型与高帧/低功代表机型，避免密集区文字堆叠，悬停任意点仍可看完整信息。
    const ordered = [...valid].sort((a, b) => {
      if (Boolean(a.disputed) !== Boolean(b.disputed)) return a.disputed ? -1 : 1
      return Number(b.avgFps) - Number(a.avgFps) || Number(a.powerW) - Number(b.powerW)
    })
    const placedLabels = []
    const labeledIds = new Set()
    for (const item of ordered) {
      const nx = (Number(item.powerW) - minP) / spanP
      const ny = (Number(item.avgFps) - minF) / spanF
      const collides = placedLabels.some((p) => Math.abs(p.nx - nx) < 0.145 && Math.abs(p.ny - ny) < 0.11)
      if (!collides || item.disputed) {
        labeledIds.add(item.id)
        placedLabels.push({ nx, ny })
      }
    }

    const labelPillBg = props.darkMode ? 'rgba(15, 23, 42, 0.82)' : 'rgba(255, 255, 255, 0.86)'
    const normalPts = valid.filter((i) => !i.disputed).map((item) => ({
      value: [Number(item.powerW), Number(item.avgFps)],
      raw: item,
      name: item.modelName,
      label: {
        show: labeledIds.has(item.id),
        position: 'top',
        distance: 5,
        fontSize: 10.5,
        color: t.textColor,
        backgroundColor: labelPillBg,
        padding: [1, 4],
        borderRadius: 3,
        formatter: () => shortName(item.modelName)
      },
      itemStyle: {
        color: tempColor(item.maxTempC),
        borderColor: props.darkMode ? '#0f172a' : '#ffffff',
        borderWidth: 1.5
      }
    }))
    const disputedPts = valid.filter((i) => i.disputed).map((item) => ({
      value: [Number(item.powerW), Number(item.avgFps)],
      raw: item,
      name: item.modelName,
      itemStyle: {
        color: '#e11d48',
        borderColor: '#fef2f2',
        borderWidth: 2
      }
    }))

    return {
      animationDuration: 320,
      backgroundColor: 'transparent',
      grid: { left: 56, right: 32, top: 44, bottom: 52 },
      tooltip: {
        ...baseTooltip,
        trigger: 'item',
        formatter(p) {
          const r = p.data?.raw
          if (!r) return ''
          const lines = [
            `<div style="font-weight:700;margin-bottom:4px">${r.modelName}${r.disputed ? ' <span style="color:#e11d48">(帧率争议 ?)</span>' : ''}</div>`,
            `<div>平均帧率：<b>${r.avgFps} fps</b>${r.low1Fps != null ? ` · 1% Low：<b>${r.low1Fps} fps</b>` : ''}</div>`,
            `<div>整机功耗：<b>${r.powerW} W</b>${r.maxTempC != null ? ` · 最高温：<b>${r.maxTempC} ℃</b>` : ''}</div>`
          ]
          if (r.resolution) lines.push(`<div style="opacity:.8">渲染分辨率：${r.resolution}</div>`)
          if (r.disputeReason) lines.push(`<div style="color:#e11d48;margin-top:4px">${r.disputeReason}</div>`)
          return lines.join('')
        }
      },
      xAxis: {
        type: 'value',
        name: '整机功耗 (W) · 越左越省电',
        nameLocation: 'middle',
        nameGap: 30,
        scale: true,
        nameTextStyle: { color: t.mutedColor, fontSize: 12 },
        axisLabel: { color: t.textColor, formatter: '{value}W' },
        axisLine: { lineStyle: { color: t.axisColor } },
        splitLine: { lineStyle: { color: t.splitColor } }
      },
      yAxis: {
        type: 'value',
        name: '平均帧率 (fps)',
        nameGap: 16,
        scale: true,
        max: Math.ceil(maxF + Math.max(1.5, spanF * 0.12)),
        nameTextStyle: { color: t.mutedColor, fontSize: 12 },
        axisLabel: { color: t.textColor },
        axisLine: { lineStyle: { color: t.axisColor } },
        splitLine: { lineStyle: { color: t.splitColor } }
      },
      series: [
        {
          name: '常规实测',
          type: 'scatter',
          symbolSize: 12,
          data: normalPts,
          labelLayout: { hideOverlap: true },
          markLine: {
            silent: true,
            symbol: ['none', 'none'],
            lineStyle: { type: 'dashed', color: t.axisColor, width: 1 },
            label: { color: t.mutedColor, fontSize: 10.5, backgroundColor: labelPillBg, padding: [2, 5], borderRadius: 3 },
            data: [
              { xAxis: Number(avgP.toFixed(2)), label: { position: 'insideStartBottom', formatter: `均功 ${avgP.toFixed(2)}W` } },
              { yAxis: Number(avgF.toFixed(1)), label: { position: 'insideEndTop', formatter: `均帧 ${avgF.toFixed(1)}` } }
            ]
          }
        },
        {
          name: '帧率争议 (?)',
          type: 'scatter',
          symbol: 'diamond',
          symbolSize: 15,
          data: disputedPts,
          label: {
            show: true,
            position: 'top',
            distance: 6,
            fontSize: 10.5,
            fontWeight: 700,
            color: '#e11d48',
            backgroundColor: labelPillBg,
            padding: [1, 4],
            borderRadius: 3,
            formatter: (p) => `${shortName(p.data?.name)} ?`
          },
          labelLayout: { moveOverlap: 'shiftY' }
        }
      ]
    }
  }

  if (props.mode === 'touch-dumbbell') {
    const valid = [...props.items]
      .filter((i) => Number.isFinite(Number(i.metricPrimary)))
      .sort((a, b) => Number(b.metricPrimary) - Number(a.metricPrimary))
    const names = valid.map((i) => shortName(i.modelName))

    return {
      animationDuration: 320,
      backgroundColor: 'transparent',
      grid: { left: 146, right: 32, top: 26, bottom: 44 },
      tooltip: {
        ...baseTooltip,
        trigger: 'axis',
        axisPointer: { type: 'shadow' },
        formatter(params) {
          const idx = params[0]?.dataIndex
          const r = valid[idx]
          if (!r) return ''
          return [
            `<div style="font-weight:700;margin-bottom:4px">${r.modelName}</div>`,
            `<div>和平精英 120fps 触控延迟：<b>${r.metricPrimary} ms</b></div>`,
            r.metricSecondary != null ? `<div>空白 APP 触控底噪：<b>${r.metricSecondary} ms</b></div>` : '',
            r.sampleRateHz ? `<div style="opacity:.8">实测触控采样率：${r.sampleRateHz} Hz</div>` : ''
          ].filter(Boolean).join('')
        }
      },
      xAxis: {
        type: 'value',
        name: '点击到画面响应延迟 (ms · 越低越跟手)',
        nameLocation: 'middle',
        nameGap: 28,
        nameTextStyle: { color: t.mutedColor, fontSize: 12 },
        axisLabel: { color: t.textColor, formatter: '{value}ms' },
        axisLine: { lineStyle: { color: t.axisColor } },
        splitLine: { lineStyle: { color: t.splitColor } }
      },
      yAxis: {
        type: 'category',
        data: names,
        axisLabel: { color: t.textColor, fontSize: 11.5 },
        axisLine: { lineStyle: { color: t.axisColor } }
      },
      series: [
        {
          name: '延迟跨度',
          type: 'custom',
          silent: true,
          renderItem(params, api) {
            const y = api.coord([0, api.value(0)])[1]
            const x1 = api.coord([api.value(1), api.value(0)])[0]
            const x2 = api.coord([api.value(2), api.value(0)])[0]
            return {
              type: 'line',
              shape: { x1, y1: y, x2, y2: y },
              style: { stroke: props.darkMode ? 'rgba(148,163,184,0.45)' : 'rgba(100,116,139,0.4)', lineWidth: 2.5 }
            }
          },
          data: valid.map((r, idx) => [
            idx,
            Number(r.metricSecondary ?? r.metricPrimary),
            Number(r.metricPrimary)
          ])
        },
        {
          name: '空白 APP (ms)',
          type: 'scatter',
          symbolSize: 10,
          itemStyle: { color: '#10b981' },
          data: valid.map((r, idx) => (r.metricSecondary != null ? [Number(r.metricSecondary), idx] : null)).filter(Boolean)
        },
        {
          name: '和平精英 120fps (ms)',
          type: 'scatter',
          symbolSize: 11,
          itemStyle: { color: '#2563eb' },
          data: valid.map((r, idx) => ({ value: [Number(r.metricPrimary), idx], raw: r }))
        }
      ]
    }
  }

  if (props.mode === 'audio-scatter') {
    const valid = props.items.filter((i) => Number.isFinite(Number(i.metricPrimary)) && Number.isFinite(Number(i.metricSecondary)))
    return {
      animationDuration: 320,
      backgroundColor: 'transparent',
      grid: { left: 56, right: 28, top: 28, bottom: 48 },
      tooltip: {
        ...baseTooltip,
        trigger: 'item',
        formatter(p) {
          const r = p.data?.raw
          if (!r) return ''
          return [
            `<div style="font-weight:700;margin-bottom:4px">${r.modelName}</div>`,
            `<div>平均音画延迟：<b>${r.metricPrimary} ms</b></div>`,
            `<div>波动标准差 σ：<b>${r.metricSecondary} ms</b></div>`,
            r.note ? `<div style="opacity:.82;margin-top:4px">${r.note}</div>` : ''
          ].filter(Boolean).join('')
        }
      },
      xAxis: {
        type: 'value',
        name: '平均音频延迟 (ms · 越左越快)',
        nameLocation: 'middle',
        nameGap: 30,
        scale: true,
        nameTextStyle: { color: t.mutedColor, fontSize: 12 },
        axisLabel: { color: t.textColor, formatter: '{value}ms' },
        axisLine: { lineStyle: { color: t.axisColor } },
        splitLine: { lineStyle: { color: t.splitColor } }
      },
      yAxis: {
        type: 'value',
        name: '标准差 σ (ms · 越低越稳)',
        nameGap: 14,
        scale: true,
        nameTextStyle: { color: t.mutedColor, fontSize: 12 },
        axisLabel: { color: t.textColor },
        axisLine: { lineStyle: { color: t.axisColor } },
        splitLine: { lineStyle: { color: t.splitColor } }
      },
      series: [
        {
          name: '音频延迟与稳定性',
          type: 'scatter',
          symbolSize: 13,
          data: valid.map((r) => ({
            value: [Number(r.metricPrimary), Number(r.metricSecondary)],
            raw: r,
            name: r.modelName,
            itemStyle: {
              color: Number(r.metricPrimary) <= 22 ? '#10b981' : (Number(r.metricPrimary) >= 45 ? '#e11d48' : '#2563eb'),
              borderColor: props.darkMode ? '#0f172a' : '#fff',
              borderWidth: 1.5
            }
          })),
          label: {
            show: true,
            position: 'top',
            distance: 5,
            fontSize: 10.5,
            color: t.textColor,
            formatter: (p) => shortName(p.data?.name)
          },
          labelLayout: { hideOverlap: true }
        }
      ]
    }
  }

  if (props.mode === 'battery-lock') {
    const valid = [...props.items]
      .filter((i) => Number.isFinite(Number(i.lockPct)))
      .sort((a, b) => Number(a.lockPct) - Number(b.lockPct))
    return {
      animationDuration: 320,
      backgroundColor: 'transparent',
      grid: { left: 158, right: 56, top: 20, bottom: 42 },
      tooltip: {
        ...baseTooltip,
        trigger: 'axis',
        axisPointer: { type: 'shadow' },
        formatter(params) {
          const r = valid[params[0]?.dataIndex]
          if (!r) return ''
          return [
            `<div style="font-weight:700;margin-bottom:4px">${r.modelName}</div>`,
            `<div>标称典型值：<b>${r.advertisedMah} mAh</b> · 额定：${r.ratedMah || '--'} mAh</div>`,
            `<div>国标 0.2C 实测：<b>${r.measuredMah} mAh</b>（达成率 ${r.reachPct}%）</div>`,
            `<div>相对标称锁容：<b style="color:${lockColor(r.lockPct)}">${r.lockPct}%</b></div>`,
            r.verdict ? `<div style="opacity:.82;margin-top:4px">${r.verdict}</div>` : ''
          ].filter(Boolean).join('')
        }
      },
      xAxis: {
        type: 'value',
        name: '相对标称容量锁容比例 (%) · 越低越实在',
        nameLocation: 'middle',
        nameGap: 26,
        nameTextStyle: { color: t.mutedColor, fontSize: 12 },
        axisLabel: { color: t.textColor, formatter: '{value}%' },
        axisLine: { lineStyle: { color: t.axisColor } },
        splitLine: { lineStyle: { color: t.splitColor } }
      },
      yAxis: {
        type: 'category',
        data: valid.map((i) => shortName(i.modelName)),
        axisLabel: { color: t.textColor, fontSize: 11 },
        axisLine: { lineStyle: { color: t.axisColor } }
      },
      series: [
        {
          type: 'bar',
          barMaxWidth: 14,
          data: valid.map((r) => ({
            value: Number(r.lockPct),
            raw: r,
            itemStyle: { color: lockColor(r.lockPct), borderRadius: [0, 5, 5, 0] }
          })),
          label: {
            show: true,
            position: 'right',
            fontSize: 10.5,
            color: t.textColor,
            formatter: (p) => `${Number(p.value).toFixed(1)}%`
          }
        }
      ]
    }
  }

  if (props.mode === 'charge-power') {
    const valid = [...props.items]
      .filter((i) => Number.isFinite(Number(i.avgPower50W)))
      .slice(0, 26)
      .reverse()
    return {
      animationDuration: 320,
      backgroundColor: 'transparent',
      grid: { left: 162, right: 56, top: 20, bottom: 42 },
      tooltip: {
        ...baseTooltip,
        trigger: 'axis',
        axisPointer: { type: 'shadow' },
        formatter(params) {
          const r = valid[params[0]?.dataIndex]
          if (!r) return ''
          return [
            `<div style="font-weight:700;margin-bottom:4px">${r.modelName}</div>`,
            `<div>前 50% 电量平均功率：<b>${r.avgPower50W} W</b></div>`,
            r.advertisedWatt ? `<div>官方标称快充：${r.advertisedWatt}</div>` : ''
          ].filter(Boolean).join('')
        }
      },
      xAxis: {
        type: 'value',
        name: '前 50% 电量平均输入功率 (W)',
        nameLocation: 'middle',
        nameGap: 26,
        nameTextStyle: { color: t.mutedColor, fontSize: 12 },
        axisLabel: { color: t.textColor, formatter: '{value}W' },
        axisLine: { lineStyle: { color: t.axisColor } },
        splitLine: { lineStyle: { color: t.splitColor } }
      },
      yAxis: {
        type: 'category',
        data: valid.map((i) => shortName(i.modelName)),
        axisLabel: { color: t.textColor, fontSize: 11 },
        axisLine: { lineStyle: { color: t.axisColor } }
      },
      series: [
        {
          type: 'bar',
          barMaxWidth: 13,
          data: valid.map((r) => ({
            value: Number(r.avgPower50W),
            raw: r,
            itemStyle: {
              color: Number(r.avgPower50W) >= 75 ? '#10b981' : (Number(r.avgPower50W) >= 50 ? '#2563eb' : '#64748b'),
              borderRadius: [0, 5, 5, 0]
            }
          })),
          label: {
            show: true,
            position: 'right',
            fontSize: 10.5,
            color: t.textColor,
            formatter: (p) => `${Number(p.value).toFixed(1)}W`
          }
        }
      ]
    }
  }

  if (props.mode === 'camera-mtf50') {
    const valid = [...props.items]
      .filter((i) => i.rawMtf50 != null && Number(i.rawMtf50) > 0)
      .sort((a, b) => Number(a.rawMtf50) - Number(b.rawMtf50))

    const sortedRefs = [...(props.referenceLines || [])]
      .filter((r) => r.rawMtf50 != null && Number(r.rawMtf50) > 0)
      .sort((a, b) => Number(a.rawMtf50) - Number(b.rawMtf50))

    const refPillBg = props.darkMode ? 'rgba(15, 23, 42, 0.92)' : 'rgba(255, 251, 235, 0.96)'
    const refLines = sortedRefs.map((r, idx) => ({
      xAxis: Number(r.rawMtf50),
      label: {
        formatter: `${r.modelName.replace(/\s*\(.*?\)/g, '')}\n${r.rawMtf50}`,
        position: 'end',
        distance: idx % 2 === 0 ? 8 : 34,
        align: 'center',
        lineHeight: 13,
        fontSize: 10,
        fontWeight: 600,
        color: props.darkMode ? '#fcd34d' : '#b45309',
        backgroundColor: refPillBg,
        borderColor: props.darkMode ? 'rgba(251, 191, 36, 0.35)' : 'rgba(217, 119, 6, 0.32)',
        borderWidth: 1,
        borderRadius: 4,
        padding: [2, 5]
      },
      lineStyle: { type: 'dashed', color: '#d97706', width: 1.25 }
    }))

    return {
      animationDuration: 320,
      backgroundColor: 'transparent',
      grid: { left: 162, right: 68, top: 72, bottom: 44 },
      tooltip: {
        ...baseTooltip,
        trigger: 'axis',
        axisPointer: { type: 'shadow' },
        formatter(params) {
          const r = valid[params[0]?.dataIndex]
          if (!r) return ''
          return [
            `<div style="font-weight:700;margin-bottom:4px">${r.modelName} · ${r.focalLabel || r.lensRole}${r.rawSharpened ? ' <span style="color:#e11d48">(RAW 强制锐化 *)</span>' : ''}</div>`,
            `<div>RAW 中心解析力 MTF50：<b>${r.rawMtf50} LP/PH</b></div>`,
            r.sensorInfo ? `<div>传感器 / 光圈：${r.sensorInfo}</div>` : '',
            r.readoutMs != null ? `<div>传感器读出时间：<b>${r.readoutMs} ms</b></div>` : '',
            r.rawSharpened ? '<div style="color:#e11d48;margin-top:4px">注：专业模式 RAW 存在不可关闭机内锐化，不参与解析力排位</div>' : ''
          ].filter(Boolean).join('')
        }
      },
      xAxis: {
        type: 'value',
        name: 'RAW 中心解析力 MTF50 (LP/PH) · 虚线为专业相机参考',
        nameLocation: 'middle',
        nameGap: 26,
        nameTextStyle: { color: t.mutedColor, fontSize: 12 },
        axisLabel: { color: t.textColor },
        axisLine: { lineStyle: { color: t.axisColor } },
        splitLine: { lineStyle: { color: t.splitColor } }
      },
      yAxis: {
        type: 'category',
        data: valid.map((i) => `${shortName(i.modelName)}${i.rawSharpened ? ' *' : ''}`),
        axisLabel: { color: t.textColor, fontSize: 11 },
        axisLine: { lineStyle: { color: t.axisColor } }
      },
      series: [
        {
          type: 'bar',
          barMaxWidth: 14,
          data: valid.map((r) => ({
            value: Number(r.rawMtf50),
            raw: r,
            itemStyle: r.rawSharpened
              ? {
                  color: 'rgba(225, 29, 72, 0.28)',
                  borderColor: '#e11d48',
                  borderWidth: 1.5,
                  borderType: 'dashed',
                  borderRadius: [0, 5, 5, 0]
                }
              : {
                  color: '#2563eb',
                  borderRadius: [0, 5, 5, 0]
                }
          })),
          label: {
            show: true,
            position: 'right',
            fontSize: 10.5,
            color: t.textColor,
            formatter: (p) => `${p.value}${p.data?.raw?.rawSharpened ? ' *' : ''}`
          },
          markLine: refLines.length ? { silent: true, symbol: ['none', 'none'], data: refLines } : undefined
        }
      ]
    }
  }

  // camera-readout
  const valid = [...props.items]
    .filter((i) => i.readoutMs != null && Number(i.readoutMs) > 0)
    .sort((a, b) => Number(b.readoutMs) - Number(a.readoutMs))
  return {
    animationDuration: 320,
    backgroundColor: 'transparent',
    grid: { left: 162, right: 58, top: 24, bottom: 42 },
    tooltip: {
      ...baseTooltip,
      trigger: 'axis',
      axisPointer: { type: 'shadow' },
      formatter(params) {
        const r = valid[params[0]?.dataIndex]
        if (!r) return ''
        return [
          `<div style="font-weight:700;margin-bottom:4px">${r.modelName} · ${r.focalLabel || r.lensRole}</div>`,
          `<div>单帧读出时间：<b>${r.readoutMs} ms</b>（${Number(r.readoutMs) <= 16.7 ? '优于 60fps 阈值' : '高于 16.7ms 阈值'}）</div>`,
          r.sensorInfo ? `<div>传感器：${r.sensorInfo}</div>` : ''
        ].filter(Boolean).join('')
      }
    },
    xAxis: {
      type: 'value',
      name: 'CMOS 果冻读出时间 (ms · 越低越无果冻畸变)',
      nameLocation: 'middle',
      nameGap: 26,
      nameTextStyle: { color: t.mutedColor, fontSize: 12 },
      axisLabel: { color: t.textColor, formatter: '{value}ms' },
      axisLine: { lineStyle: { color: t.axisColor } },
      splitLine: { lineStyle: { color: t.splitColor } }
    },
    yAxis: {
      type: 'category',
      data: valid.map((i) => shortName(i.modelName)),
      axisLabel: { color: t.textColor, fontSize: 11 },
      axisLine: { lineStyle: { color: t.axisColor } }
    },
    series: [
      {
        type: 'bar',
        barMaxWidth: 14,
        data: valid.map((r) => ({
          value: Number(r.readoutMs),
          raw: r,
          itemStyle: { color: readoutColor(r.readoutMs), borderRadius: [0, 5, 5, 0] }
        })),
        label: {
          show: true,
          position: 'right',
          fontSize: 10.5,
          color: t.textColor,
          formatter: (p) => `${p.value}ms`
        },
        markLine: {
          silent: true,
          symbol: ['none', 'none'],
          data: [
            {
              xAxis: 16.7,
              lineStyle: { type: 'dashed', color: '#10b981', width: 1.5 },
              label: { formatter: '60fps 阈值 16.7ms', position: 'insideEndTop', color: '#10b981', fontSize: 10.5 }
            }
          ]
        }
      }
    ]
  }
}

function renderChart() {
  if (!chartEl.value) return
  if (!chart) {
    chart = echarts.init(chartEl.value, undefined, { renderer: 'canvas' })
    chart.on('click', (params) => {
      if (params?.data?.raw) emit('select-item', params.data.raw)
    })
  }
  chart.setOption(buildOption(), { notMerge: true })
}

watch(
  () => [props.mode, props.items, props.referenceLines, props.darkMode],
  () => renderChart(),
  { deep: true }
)

onMounted(() => {
  renderChart()
  if (typeof ResizeObserver !== 'undefined' && chartEl.value) {
    resizeObserver = new ResizeObserver(() => chart?.resize())
    resizeObserver.observe(chartEl.value)
  }
})

onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  resizeObserver = null
  chart?.dispose()
  chart = null
})
</script>

<template>
  <div class="bm-scatter-wrap">
    <div ref="chartEl" class="bm-scatter-canvas" :style="{ height }" />
  </div>
</template>

<style scoped>
.bm-scatter-wrap {
  width: 100%;
  min-width: 0;
}

.bm-scatter-canvas {
  width: 100%;
  min-height: 260px;
}
</style>
