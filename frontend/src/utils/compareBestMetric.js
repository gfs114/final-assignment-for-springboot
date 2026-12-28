/**
 * 多机参数对比最优项智能判定工具
 * 支持复合规格精准提取与物理单位自动换算（g↔kg、mm↔cm、MB↔GB↔TB、MHz↔GHz 等），
 * 仅在全部对比机型均提取到同一量纲且存在真实差异时返回胜出集合与语义标签，避免误判。
 */

const SKIP_LABEL_PATTERN = /型号|特色|类型|架构|连接|说明|描述|基带|材质|颜色|配色|外观|系统|包装|清单|接口|端口|定位|认证|感应器|网络|SIM|音频|视频|防抖|对焦|闪光灯|工艺|散热|马达|扬声器|处理器|芯片|显卡/i

function parseNumber(raw) {
  const num = Number(String(raw || '').replace(/,/g, ''))
  return Number.isFinite(num) ? num : null
}

/** 提取全部匹配项的最大/最小值。 */
function collectMatches(text, regex, converter, mode = 'max') {
  const values = []
  let match
  while ((match = regex.exec(text)) !== null) {
    const val = converter(match)
    if (val != null && Number.isFinite(val)) values.push(val)
  }
  if (!values.length) return null
  return mode === 'min' ? Math.min(...values) : Math.max(...values)
}

/** 按维度尝试提取同一量纲数值，返回 { value, unitKey } 或 null。 */
function extractWeightGrams(text) {
  const val = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*(kg|千克|公斤|g|克)(?![a-zA-Z])/gi,
    (m) => {
      const n = parseNumber(m[1])
      if (n == null) return null
      const u = m[2].toLowerCase()
      const grams = (u === 'kg' || u === '千克' || u === '公斤') ? n * 1000 : n
      return grams >= 2 && grams <= 15000 ? grams : null
    },
    'min'
  )
  return val != null ? { value: val, unitKey: 'g' } : null
}

function extractThicknessMm(text) {
  const val = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*(mm|毫米|cm|厘米)(?![a-zA-Z])/gi,
    (m) => {
      const n = parseNumber(m[1])
      if (n == null) return null
      const u = m[2].toLowerCase()
      const mm = (u === 'cm' || u === '厘米') ? n * 10 : n
      return mm >= 1 && mm <= 80 ? mm : null
    },
    'min'
  )
  return val != null ? { value: val, unitKey: 'mm' } : null
}

function extractBattery(text) {
  const mah = collectMatches(
    text,
    /(\d+(?:,\d{3})*(?:\.\d+)?)\s*mah/gi,
    (m) => {
      const n = parseNumber(m[1])
      return n != null && n >= 20 && n <= 100000 ? n : null
    },
    'max'
  )
  if (mah != null) return { value: mah, unitKey: 'mah', tag: '电量更大' }

  const wh = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*wh/gi,
    (m) => {
      const n = parseNumber(m[1])
      return n != null && n >= 1 && n <= 500 ? n : null
    },
    'max'
  )
  if (wh != null) return { value: wh, unitKey: 'wh', tag: '电量更大' }

  const hours = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*(?:小时|h)(?![a-zA-Z])/gi,
    (m) => {
      const n = parseNumber(m[1])
      return n != null && n >= 1 && n <= 500 ? n : null
    },
    'max'
  )
  if (hours != null) return { value: hours, unitKey: 'h', tag: '续航更长' }
  return null
}

function extractWattage(text) {
  const val = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*(?:w|瓦)(?![a-zA-Z])/gi,
    (m) => {
      const n = parseNumber(m[1])
      return n != null && n >= 1 && n <= 1500 ? n : null
    },
    'max'
  )
  return val != null ? { value: val, unitKey: 'w' } : null
}

function extractRefreshRateHz(text) {
  const val = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*hz(?![a-zA-Z])/gi,
    (m) => {
      const n = parseNumber(m[1])
      // 仅匹配屏幕刷新率合理区间，排除高频 PWM 调光（如 2160Hz/3840Hz）
      return n != null && n >= 30 && n <= 360 ? n : null
    },
    'max'
  )
  return val != null ? { value: val, unitKey: 'hz' } : null
}

function extractBrightnessNits(text) {
  const val = collectMatches(
    text,
    /(\d+(?:,\d{3})*(?:\.\d+)?)\s*(?:nits?|尼特)/gi,
    (m) => {
      const n = parseNumber(m[1])
      return n != null && n >= 100 && n <= 20000 ? n : null
    },
    'max'
  )
  return val != null ? { value: val, unitKey: 'nit' } : null
}

function extractCapacityGb(text) {
  const val = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*(tb|gb|mb)(?![a-zA-Z])/gi,
    (m) => {
      const n = parseNumber(m[1])
      if (n == null) return null
      const u = m[2].toLowerCase()
      if (u === 'tb') return n * 1024
      if (u === 'gb') return n
      return n / 1024
    },
    'max'
  )
  return val != null ? { value: val, unitKey: 'gb' } : null
}

function extractFrequencyMhz(text) {
  const val = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*(ghz|mhz)/gi,
    (m) => {
      const n = parseNumber(m[1])
      if (n == null) return null
      return m[2].toLowerCase() === 'ghz' ? n * 1000 : n
    },
    'max'
  )
  return val != null ? { value: val, unitKey: 'mhz' } : null
}

function extractCores(text) {
  const val = collectMatches(
    text,
    /(\d+)\s*(?:核|核心|流处理器)/g,
    (m) => parseNumber(m[1]),
    'max'
  )
  return val != null ? { value: val, unitKey: 'core' } : null
}

function extractProcessNm(text) {
  const val = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*nm(?![a-zA-Z])/gi,
    (m) => {
      const n = parseNumber(m[1])
      return n != null && n >= 1 && n <= 100 ? n : null
    },
    'min'
  )
  return val != null ? { value: val, unitKey: 'nm' } : null
}

function extractMegapixels(text) {
  const val = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*(亿像素|万像素|mp)/gi,
    (m) => {
      const n = parseNumber(m[1])
      if (n == null) return null
      const u = m[2].toLowerCase()
      if (u === '亿像素') return n * 10000
      if (u === 'mp') return n * 100
      return n
    },
    'max'
  )
  return val != null ? { value: val, unitKey: 'mp' } : null
}

function extractTops(text) {
  const val = collectMatches(
    text,
    /(\d+(?:\.\d+)?)\s*tops/gi,
    (m) => parseNumber(m[1]),
    'max'
  )
  return val != null ? { value: val, unitKey: 'tops' } : null
}

function finalizeEvaluation(entries, direction, fallbackTag) {
  if (entries.some((e) => !e.extracted)) return null
  const unitKeys = new Set(entries.map((e) => e.extracted.unitKey))
  if (unitKeys.size !== 1) return null
  const nums = entries.map((e) => e.extracted.value)
  const maxVal = Math.max(...nums)
  const minVal = Math.min(...nums)
  if (maxVal === minVal) return null
  const target = direction === 'lower' ? minVal : maxVal
  const winners = new Set(entries.filter((e) => e.extracted.value === target).map((e) => e.id))
  if (!winners.size || winners.size === entries.length) return null
  const tag = entries.find((e) => winners.has(e.id))?.extracted?.tag || fallbackTag
  return { winners, tag }
}

/**
 * 根据规格行标签与多台设备的取值文本，智能判定胜出设备集合及语义徽章文案。
 * @param {string} label 规格名称（如「电池容量」「重量/电池」「内存/存储」「屏幕」「机身重量」等）
 * @param {Array<{ id: number, value: string }>} rows 各设备该行取值
 * @returns {{ winners: Set<number>, tag: string } | null}
 */
export function evaluateBestForSpecRow(label, rows) {
  if (!label || !Array.isArray(rows) || rows.length < 2) return null
  if (SKIP_LABEL_PATTERN.test(label)) return null
  if (rows.some((r) => !r.value || String(r.value).trim() === '暂无')) return null

  const run = (extractor, direction, tag) => {
    const mapped = rows.map((r) => ({ id: r.id, extracted: extractor(String(r.value)) }))
    return finalizeEvaluation(mapped, direction, tag)
  }

  // 1) 重量优先于复合“重量/电池”中的电池比较（例如 639g vs 1.82kg，双方都有明确重量）
  if (/重量|机重|净重|尺寸与重量/.test(label)) {
    const weightRes = run(extractWeightGrams, 'lower', '更轻')
    if (weightRes) return weightRes
  }

  // 2) 厚度
  if (/厚度|机厚/.test(label)) {
    const thickRes = run(extractThicknessMm, 'lower', '更薄')
    if (thickRes) return thickRes
  }

  // 3) 电池 / 续航（先比电量，若电量一致再比充电功率）
  if (/电池|电量|续航/.test(label)) {
    // 同一型号的容量随存储版本变化时，直接取最大值会让低配版也被标为最优。
    if (rows.some(({ value }) => /其他版本/.test(value) && (String(value).match(/mAh/gi) || []).length > 1)) {
      return null
    }
    const batRes = run(extractBattery, 'higher', '电量更大')
    if (batRes) return batRes
    const chargeFallback = run(extractWattage, 'higher', '充电更快')
    if (chargeFallback) return chargeFallback
  }

  // 4) 充电功率
  if (/充电|快充/.test(label)) {
    const chargeRes = run(extractWattage, 'higher', '充电更快')
    if (chargeRes) return chargeRes
  }

  // 5) 屏幕刷新率 / 亮度
  if (/刷新率/.test(label)) {
    const hzRes = run(extractRefreshRateHz, 'higher', '高刷更优')
    if (hzRes) return hzRes
  }
  if (/亮度/.test(label)) {
    const nitRes = run(extractBrightnessNits, 'higher', '更亮')
    if (nitRes) return nitRes
  }
  if (/屏幕|显示/.test(label)) {
    const hzRes = run(extractRefreshRateHz, 'higher', '高刷更优')
    if (hzRes) return hzRes
    const nitRes = run(extractBrightnessNits, 'higher', '更亮')
    if (nitRes) return nitRes
  }

  // 6) 内存 / 存储 / 显存 / 缓存（GB ↔ TB 自动换算）
  if (/内存|存储|显存|缓存|RAM|ROM/i.test(label)) {
    const tag = /存储|ROM/i.test(label) ? '存储上限更大' : '容量更大'
    const capRes = run(extractCapacityGb, 'higher', tag)
    if (capRes) return capRes
  }

  // 7) 频率 / 核心 / 制程 / 功耗 / 像素 / 算力
  if (/频率|主频/.test(label)) {
    const freqRes = run(extractFrequencyMhz, 'higher', '频率更高')
    if (freqRes) return freqRes
  }
  if (/核心|流处理器/.test(label)) {
    const coreRes = run(extractCores, 'higher', '核心更多')
    if (coreRes) return coreRes
  }
  if (/制程/.test(label)) {
    const nmRes = run(extractProcessNm, 'lower', '制程更先进')
    if (nmRes) return nmRes
  }
  if (/功耗|耗电|TDP/i.test(label)) {
    const tdpRes = run(extractWattage, 'lower', '功耗更低')
    if (tdpRes) return tdpRes
  }
  if (/像素|主摄/.test(label)) {
    const mpRes = run(extractMegapixels, 'higher', '像素更高')
    if (mpRes) return mpRes
  }
  if (/算力/.test(label)) {
    const topsRes = run(extractTops, 'higher', '算力更高')
    if (topsRes) return topsRes
  }

  return null
}
