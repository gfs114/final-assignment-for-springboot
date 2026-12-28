/**
 * 跨品牌详细规格归并与对齐工具
 * 将不同厂商差异较大的 detailSpecs 条目（如 Apple/华为/小米/OPPO/三星等）规范化为统一的分组与行标签，
 * 并在单机使用“尺寸与重量”组合字段、另一台拆分为“长/宽/厚/重”时自动合成对齐行，便于并排比对。
 */

const SECTION_ORDER = [
  '外形与外观',
  '屏幕显示',
  '硬件性能',
  '影像系统',
  '电池与充电',
  '网络与连接',
  '功能与防护',
  '包装与附件'
]

/** 按原始分组标题归类到标准分组。 */
function normalizeSectionTitle(rawSection, normalizedLabel) {
  const label = normalizedLabel || ''
  if (/外观|配色|尺寸|重量|长度|宽度|厚度|材质|机身/.test(label)) return '外形与外观'
  if (/屏幕|显示|分辨率|刷新率|亮度|采样率|色域|对比度|屏占比|像素密度/.test(label)) return '屏幕显示'
  if (/处理器|芯片|CPU|GPU|系统|内存|存储|RAM|ROM|散热|马达|扬声器|性能/.test(label)) return '硬件性能'
  if (/摄像|镜头|拍照|视频拍摄|像素|光圈|变焦|防抖|闪光灯|对焦|影像/.test(label)) return '影像系统'
  if (/电池|续航|充电|MagSafe|快充|电源/.test(label)) return '电池与充电'
  if (/网络|SIM|eSIM|WLAN|Wi-Fi|蓝牙|定位|导航|接口|端口|通信|OTG|卫星/.test(label)) return '网络与连接'
  if (/包装|清单|附件|配件/.test(label)) return '包装与附件'

  const sec = String(rawSection || '').trim()
  if (/外形|基本/.test(sec)) return '外形与外观'
  if (/屏幕|显示/.test(sec)) return '屏幕显示'
  if (/硬件|性能/.test(sec)) return '硬件性能'
  if (/摄像|影像/.test(sec)) return '影像系统'
  if (/电池|续航|充电/.test(sec)) return '电池与充电'
  if (/网络|连接|通信/.test(sec)) return '网络与连接'
  if (/附件|包装/.test(sec)) return '包装与附件'
  return '功能与防护'
}

/** 清理标签尾部脚注数字与多余空白，并映射各厂商高频同义项到标准字段名。 */
function normalizeDetailLabel(rawLabel) {
  const cleaned = String(rawLabel || '')
    .trim()
    .replace(/\s+\d+$/, '')
    .replace(/\s+/g, ' ')
  if (!cleaned) return ''

  const rules = [
    [/^(外观|机身颜色|配色|颜色)$/, '外观配色'],
    [/^(尺寸和重量|尺寸与重量|机身尺寸与重量)$/, '尺寸与重量'],
    [/^(长度|高|机身长度)$/, '机身长度'],
    [/^(宽度|宽|机身宽度)$/, '机身宽度'],
    [/^(厚度|厚|机身厚度)$/, '机身厚度'],
    [/^(重量|机身重量|机重)$/, '机身重量'],
    [/^(芯片|处理器|CPU型号|移动平台|芯片平台)$/, '处理器与芯片'],
    [/^(操作系统|系统)$/, '操作系统'],
    [/^(运行内存|RAM容量)$/, '运行内存'],
    [/^(机身存储|ROM容量|存储|容量)$/, '机身存储'],
    [/^(显示屏|屏幕规格)$/, '屏幕规格'],
    [/^(屏幕尺寸|尺寸)$/, '屏幕尺寸'],
    [/^(分辨率|屏幕分辨率)$/, '屏幕分辨率'],
    [/^(亮度|屏幕亮度)$/, '屏幕亮度'],
    [/^(后置摄像头|后置)$/, '后置摄像头'],
    [/^(前置摄像头|原深感摄像头|前置)$/, '前置摄像头'],
    [/^(视频拍摄|后置视频拍摄)$/, '视频拍摄'],
    [/^(电池|电源和电池|电池容量)$/, '电池与续航'],
    [/^(充电|快速充电|充电和外设扩展)$/, '充电规格'],
    [/^(SIM ?卡|SIM ?卡类型)$/, 'SIM 卡'],
    [/^(蜂窝网络和无线连接|数据连接|网络类型|WLAN ?功能)$/, '网络与无线连接'],
    [/^(定位|定位功能|卫星定位)$/, '定位导航'],
    [/^(防溅、抗水、防尘|防尘抗水|防尘防水|防水防尘)$/, '防尘防水'],
    [/^(面容 ?ID|面部识别)$/, '面部识别'],
    [/^(指纹|指纹识别)$/, '指纹识别'],
    [/^(包装内容|包装清单)$/, '包装清单']
  ]
  for (const [pattern, target] of rules) {
    if (pattern.test(cleaned)) return target
  }
  return cleaned
}

/** 规范化单条参数值：合并连续空白，并对过长分号列表按语义分行以便阅读。 */
function formatDetailValue(rawValue) {
  const text = String(rawValue ?? '')
    .trim()
    .replace(/\r\n/g, '\n')
    .replace(/^\s*#{1,6}\s*/gm, '')
    .replace(/\*\*/g, '')
  if (!text) return ''
  // 当单条值较长且由中文分号串联多项时，转为柔和分行展示，避免大段挤成一坨
  if (text.length > 48 && text.includes('；')) {
    return text.split('；').map((part) => part.trim()).filter(Boolean).join('\n')
  }
  return text
}

/**
 * 聚合多台对比设备的 detailSpecs，返回按标准分组排列且“共有字段优先”的对齐行结构。
 * @param {Array} devices 参与对比的设备数组（可能部分或全部不含 detailSpecs）
 * @returns {{ hasAnyDetail: boolean, groups: Array<{ title: string, rows: Array<{ id: string, label: string, values: Map<number, string> }> }> }}
 */
export function buildAlignedDetailGroups(devices) {
  if (!Array.isArray(devices) || !devices.length) {
    return { hasAnyDetail: false, groups: [] }
  }

  let hasAnyDetail = false
  // 按设备先构建 Map<canonicalLabel, { section, parts[] }>
  const perDeviceMaps = devices.map((device) => {
    const map = new Map()
    const sections = device?.detailSpecs?.sections
    if (!Array.isArray(sections) || !sections.length) return map

    for (const section of sections) {
      if (!Array.isArray(section?.items)) continue
      for (const item of section.items) {
        const label = normalizeDetailLabel(item?.label)
        const value = formatDetailValue(item?.value)
        if (!label || !value) continue
        hasAnyDetail = true
        const sectionTitle = normalizeSectionTitle(section.title, label)
        const existing = map.get(label)
        if (!existing) {
          map.set(label, { section: sectionTitle, parts: [value] })
        } else if (!existing.parts.includes(value)) {
          existing.parts.push(value)
        }
      }
    }
    return map
  })

  if (!hasAnyDetail) {
    return { hasAnyDetail: false, groups: [] }
  }

  // 若某些设备使用合并的「尺寸与重量」，而另一些设备拆成「长/宽/厚/重」，为后者自动合成「尺寸与重量」以实现跨品牌同行对齐
  const anyCombinedDim = perDeviceMaps.some((m) => m.has('尺寸与重量'))
  if (anyCombinedDim) {
    for (const map of perDeviceMaps) {
      if (map.has('尺寸与重量')) continue
      const l = map.get('机身长度')?.parts?.[0]
      const w = map.get('机身宽度')?.parts?.[0]
      const t = map.get('机身厚度')?.parts?.[0]
      const wt = map.get('机身重量')?.parts?.[0]
      const dimParts = [l, w, t].filter(Boolean)
      const combined = [dimParts.length ? dimParts.join(' × ') : '', wt].filter(Boolean).join(' · ')
      if (combined) {
        map.set('尺寸与重量', { section: '外形与外观', parts: [combined] })
      }
    }
  }

  // 汇总全部规范化标签及其所在分组与首次出现序号
  const bucketMap = new Map()
  let orderSeq = 0
  perDeviceMaps.forEach((devMap, devIdx) => {
    const deviceId = devices[devIdx].id
    for (const [label, entry] of devMap.entries()) {
      let row = bucketMap.get(label)
      if (!row) {
        row = {
          id: `detail:${label}`,
          label,
          section: entry.section,
          order: orderSeq++,
          values: new Map()
        }
        bucketMap.set(label, row)
      }
      row.values.set(deviceId, entry.parts.join('\n'))
    }
  })

  // 按标准分组组织，并在每组内让“至少 2 台设备共有的对比项”优先排在前面
  const bySection = new Map()
  for (const row of bucketMap.values()) {
    let list = bySection.get(row.section)
    if (!list) {
      list = []
      bySection.set(row.section, list)
    }
    list.push(row)
  }

  const groups = []
  for (const sectionTitle of SECTION_ORDER) {
    const rows = bySection.get(sectionTitle)
    if (!rows?.length) continue
    rows.sort((a, b) => {
      const aShared = a.values.size >= 2 ? 0 : 1
      const bShared = b.values.size >= 2 ? 0 : 1
      if (aShared !== bShared) return aShared - bShared
      if (b.values.size !== a.values.size) return b.values.size - a.values.size
      return a.order - b.order
    })
    groups.push({ title: sectionTitle, rows })
  }

  return { hasAnyDetail: true, groups }
}
