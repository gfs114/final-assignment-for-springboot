// 固定厂商色系：同一芯片/设备在天梯、单核、多核、GPU 与充电曲线中保持一致色彩识别。
const BRAND_PALETTES = {
  apple: ['#0ea5e9', '#38bdf8', '#0284c7', '#7dd3fc'],
  高通: ['#e11d48', '#fb7185', '#be123c', '#fda4af'],
  qualcomm: ['#e11d48', '#fb7185', '#be123c', '#fda4af'],
  联发科: ['#f59e0b', '#fbbf24', '#d97706', '#fcd34d'],
  mediatek: ['#f59e0b', '#fbbf24', '#d97706', '#fcd34d'],
  华为: ['#ef4444', '#f87171', '#b91c1c', '#fca5a5'],
  huawei: ['#ef4444', '#f87171', '#b91c1c', '#fca5a5'],
  小米: ['#f97316', '#fb923c', '#ea580c', '#fdba74'],
  xiaomi: ['#f97316', '#fb923c', '#ea580c', '#fdba74'],
  三星: ['#2563eb', '#60a5fa', '#1d4ed8', '#93c5fd'],
  samsung: ['#2563eb', '#60a5fa', '#1d4ed8', '#93c5fd'],
  nvidia: ['#16a34a', '#4ade80', '#15803d', '#86efac'],
  amd: ['#dc2626', '#f87171', '#991b1b', '#fca5a5'],
  oppo: ['#10b981', '#34d399', '#059669', '#6ee7b7'],
  vivo: ['#3b82f6', '#60a5fa', '#1d4ed8', '#93c5fd'],
  荣耀: ['#06b6d4', '#22d3ee', '#0891b2', '#67e8f9'],
  honor: ['#06b6d4', '#22d3ee', '#0891b2', '#67e8f9'],
  google: ['#8b5cf6', '#a78bfa', '#6d28d9', '#c4b5fd']
}

const FALLBACK_COLORS = [
  '#2563eb', '#e11d48', '#10b981', '#f59e0b', '#8b5cf6',
  '#06b6d4', '#ec4899', '#84cc16', '#f97316', '#14b8a6'
]

function stableHash(text) {
  let h = 2166136261
  const str = String(text || '')
  for (let i = 0; i < str.length; i++) {
    h ^= str.charCodeAt(i)
    h = Math.imul(h, 16777619)
  }
  return Math.abs(h)
}

export function resolveSeriesColor(brandGroup, modelName, index = 0) {
  const key = String(brandGroup || '').trim().toLowerCase()
  const seed = modelName ? stableHash(`${key}:${modelName}`) : stableHash(String(index))
  for (const [brand, shades] of Object.entries(BRAND_PALETTES)) {
    if (key.includes(brand)) {
      return shades[seed % shades.length]
    }
  }
  return FALLBACK_COLORS[seed % FALLBACK_COLORS.length]
}

export function resolveLineDash(coreGroup, index = 0) {
  if (coreGroup === 'medium') return [6, 4]
  if (coreGroup === 'small') return [2, 3]
  if (index >= 4 && index % 2 === 1) return [5, 3]
  return 'solid'
}

/**
 * 前端实时拖拽预览求值（严格对齐后端 BenchmarkCurve.read 规则）：
 * scatter_svg 严禁插值；line_svg / fitted_svg 仅在真实数据覆盖范围内线性估算，绝不外推。
 */
export function previewReadY(points = [], method = '', targetX = 0, xUnit = 'W') {
  if (!Array.isArray(points) || !points.length || !Number.isFinite(targetX) || targetX < 0) {
    return null
  }
  const canInterp = method === 'fitted_svg' || method === 'line_svg'
  let left = null
  for (const pt of points) {
    const px = Number(pt.x)
    const py = Number(pt.y)
    const tol = xUnit === 'W' ? 0.005 : 0.01
    if (Math.abs(px - targetX) <= tol) {
      return { value: py, interpolated: false }
    }
    if (px > targetX) {
      if (!left || !canInterp) return null
      const ratio = (targetX - left.x) / (px - left.x)
      return { value: left.y + (py - left.y) * ratio, interpolated: true }
    }
    left = { x: px, y: py }
  }
  return null
}

/**
 * 前端实时水平参考线反向求值（严格对齐后端 BenchmarkCurve.solveX 规则）：
 * 完整保留存在性能回落时的多个功耗交点；scatter_svg 禁止插值。
 */
export function previewSolveX(points = [], method = '', targetY = 0) {
  if (!Array.isArray(points) || !points.length || !Number.isFinite(targetY) || targetY < 0) {
    return []
  }
  const canInterp = method === 'fitted_svg' || method === 'line_svg'
  const hits = []
  const pushHit = (val, interpolated) => {
    if (!hits.some((h) => Math.abs(h.value - val) <= 0.004)) {
      hits.push({ value: val, interpolated })
    }
  }
  let left = null
  for (const pt of points) {
    const px = Number(pt.x)
    const py = Number(pt.y)
    if (Math.abs(py - targetY) <= 0.01) {
      pushHit(px, false)
    } else if (canInterp && left) {
      if ((left.y < targetY && py > targetY) || (left.y > targetY && py < targetY)) {
        const ratio = (targetY - left.y) / (py - left.y)
        pushHit(left.x + (px - left.x) * ratio, true)
      }
    }
    left = { x: px, y: py }
  }
  return hits
}

export const QUALITY_FLAG_META = {
  SCATTER_SVG: { label: '离散实测点', tone: 'info', tip: '样本点有限，仅展示实测点位，禁止连线和插值' },
  FITTED_SVG: { label: '拟合曲线', tone: 'muted', tip: '基于拟合线采样，仅可在覆盖区间内估算' },
  LINE_SVG: { label: '折线实测', tone: 'muted', tip: '原始折线采样，仅可在覆盖区间内估算' },
  VARIANT_ONLY: { label: '具体子版本', tone: 'warn', tip: '特定内存/GPU 子版本成绩，不作为通用型号自动对比' },
  WEIGHT_MISMATCH: { label: '权重复核差异', tone: 'danger', tip: '原站综合分与 CPU 70% + GPU 30% 存在偏差，已禁自动差值' },
  WEIGHT_UNVERIFIED: { label: '综合分未复核', tone: 'warn', tip: '缺少对应 CPU/GPU 分项核对，仅展示原值' },
  INVALID_CURVE: { label: '曲线待复核', tone: 'danger', tip: '原始点存在异常，禁止参与自动对比' },
  SCORE_DIP: { label: '存在回落', tone: 'info', tip: '高功耗段存在性能波动或回落，同性能可能对应多解' },
  MISSING_1440P: { label: '缺 1440P', tone: 'muted', tip: '仅收录 1080P 实测成绩，缺项不补零' },
  RAW_SHARPENED: { label: 'RAW 强制锐化', tone: 'danger', tip: '专业模式 RAW 存在不可关闭的机内锐化过冲，不参与客观解析力排位' },
  DISPUTED_FPS: { label: '帧率争议 ?', tone: 'danger', tip: '实测发现合成器解耦或三重缓冲异常，保留原值但不参与稳帧自动评优' },
  CHIP_REFERENCE: { label: '芯片参考', tone: 'info', tip: '关联搭载处理器的芯片实测数据，不代表本整机独立实测' }
}

export function parseQualityFlags(rawFlags = '') {
  if (!rawFlags) return []
  return String(rawFlags)
    .split(',')
    .map((s) => s.trim().toUpperCase())
    .filter(Boolean)
}
