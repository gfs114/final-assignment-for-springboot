// 按列排版完整的对比数据与换机体检报告，不截取浏览器视口，也不依赖页面当前滚动位置。
const FONT = '"HarmonyOS Sans SC", "PingFang SC", "Microsoft YaHei", sans-serif'
const GUTTER = 36
const INSET = 16
const MAX_SIDE = 8192
const MAX_PIXELS = 12 * 1024 * 1024

function loadImage(url) {
  if (!url) return Promise.resolve(null)
  return new Promise((resolve) => {
    const image = new Image()
    const timer = setTimeout(() => finish(null), 6000)
    function finish(result) {
      clearTimeout(timer)
      image.onload = image.onerror = null
      if (!result) image.removeAttribute('src')
      resolve(result)
    }

    // 跨域源必须允许匿名读取。超时或未允许跨域的图片不绘入画布。
    image.crossOrigin = 'anonymous'
    image.onload = () => finish(image.naturalWidth && image.naturalHeight ? image : null)
    image.onerror = () => finish(null)
    image.src = url
  })
}

function wrapText(ctx, text, width) {
  const lines = []
  for (const paragraph of String(text || '').split(/\r?\n/)) {
    let line = ''
    for (const char of paragraph) {
      if (line && ctx.measureText(line + char).width > width) {
        lines.push(line)
        line = ''
      }
      if (line || char !== ' ') line += char
    }
    lines.push(line)
  }
  return lines
}

function font(size, weight) {
  return weight + ' ' + size + 'px ' + FONT
}

function measureBlock(ctx, text, size, weight, maxWidth) {
  const face = font(size, weight)
  ctx.font = face
  const lines = wrapText(ctx, text, maxWidth)
  const leading = Math.ceil(size * 1.48)
  return { face, lines, leading, height: lines.length * leading }
}

function writeBlock(ctx, block, x, y, color) {
  ctx.fillStyle = color
  ctx.font = block.face
  block.lines.forEach((text, i) => ctx.fillText(text, x, y + i * block.leading))
}

// 先按逻辑像素测量每列及可选的 AI 场景裁决区，再取整行最高值，保证长图内容无裁切。
function layout(ctx, products, rows, verdict) {
  const column = products.length === 2 ? 348 : 314
  const width = column * products.length + GUTTER * 2
  const textWidth = column - INSET * 2
  const fullTextWidth = width - GUTTER * 2 - INSET * 2
  const block = (text, size, weight, maxWidth = textWidth) => measureBlock(ctx, text, size, weight, maxWidth)

  const names = products.map((p) => block(p.name, 23, 600))
  const prices = products.map((p) => block(p.price, 20, 600))
  const releases = products.map((p) => block(p.released || '', 16, 400))
  const tallest = (items) => Math.max(...items.map((item) => item.height))
  const nameY = 346
  const priceY = nameY + tallest(names) + 10
  const dateY = priceY + tallest(prices) + 4
  const tableY = dateY + tallest(releases) + 22
  let y = tableY
  const sections = rows.map((row) => {
    const label = block(row.label, 19, 600, fullTextWidth)
    const top = y
    const cells = row.cells.map((cell) => {
      const items = []
      if (cell.offers?.length) {
        for (const offer of cell.offers) {
          items.push(
            block(offer.label, 17, 400, textWidth - (cell.best ? 30 : 0)),
            block(offer.price, 19, 600, textWidth - (cell.best ? 30 : 0))
          )
        }
      } else {
        const displayValue = cell.best && cell.bestLabel ? `${cell.value}（${cell.bestLabel}）` : cell.value
        items.push(block(displayValue, 19, cell.best ? 600 : 400, textWidth - (cell.best ? 30 : 0)))
      }
      const height = items.reduce((sum, item) => sum + item.height, 0)
        + Math.max(0, items.length / 2 - 1) * 12
      return { items, height, best: cell.best }
    })
    const contentY = top + 18 + label.height + 8
    y = contentY + tallest(cells) + 22
    return { top, contentY, cells, label, diff: row.diff }
  })

  if (!rows.length) {
    y += 92
  }

  let verdictLayout = null
  if (verdict && (verdict.headline || verdict.sections?.length)) {
    const cardTop = y + 20
    const innerWidth = width - GUTTER * 2 - 48
    const header = block(`场景裁决 · ${verdict.scenarioLabel || '综合对比'}`, 22, 700, innerWidth)
    const headline = verdict.headline ? block(verdict.headline, 18, 600, innerWidth) : null
    const detailSections = (verdict.sections || []).map((sec) => ({
      title: block(sec.title, 17, 600, innerWidth),
      body: block(sec.body, 16, 400, innerWidth)
    }))
    let vy = cardTop + 24 + header.height + 12
    if (headline) vy += headline.height + 14
    for (const sec of detailSections) {
      vy += sec.title.height + 4 + sec.body.height + 12
    }
    const cardHeight = vy - cardTop + 16
    verdictLayout = { top: cardTop, height: cardHeight, header, headline, detailSections }
    y = cardTop + cardHeight + 12
  }

  const height = y + GUTTER
  return { width, height, column, names, prices, releases, nameY, priceY, dateY, tableY, sections, verdictLayout }
}

function paint(ctx, page, images, dark, emptyMessage) {
  const { width, height, column, sections, verdictLayout } = page
  const paper = dark ? '#000' : '#fff'
  const surface = dark ? '#181818' : '#f4f4f4'
  const ink = dark ? '#f5f5f7' : '#1d1d1f'
  const muted = dark ? '#a1a1a6' : '#6e6e73'
  const blue = dark ? '#3dd68c' : '#16794a'
  const accent = dark ? '#e5162f' : '#c8102e'
  const line = dark ? '#2c2c2c' : '#d8d9d9'
  const left = (i) => GUTTER + column * i + INSET
  const rule = (y, color = line, thickness = 1) => {
    ctx.fillStyle = color
    ctx.fillRect(GUTTER, y, width - 2 * GUTTER, thickness)
  }

  ctx.fillStyle = paper
  ctx.fillRect(0, 0, width, height)
  ctx.textBaseline = 'top'
  ctx.fillStyle = ink
  ctx.font = font(36, 700)
  ctx.fillText('参数对比', GUTTER, 35)
  ctx.fillStyle = muted
  ctx.font = font(18, 500)
  ctx.textAlign = 'right'
  ctx.fillText(images.length + ' 款设备  ·  ' + sections.filter((r) => r.diff).length + ' 项不同', width - GUTTER, 47)
  ctx.textAlign = 'left'

  images.forEach((image, i) => {
    const x = left(i)
    const w = column - INSET * 2
    ctx.fillStyle = dark ? '#e4e4e8' : '#f5f5f7'
    ctx.beginPath()
    ctx.roundRect(x, 100, w, 224, 22)
    ctx.fill()
    if (image) {
      const scale = Math.min((w - 32) / image.naturalWidth, 188 / image.naturalHeight)
      const dw = image.naturalWidth * scale
      const dh = image.naturalHeight * scale
      ctx.save()
      ctx.globalCompositeOperation = 'multiply'
      ctx.drawImage(image, x + (w - dw) / 2, 212 - dh / 2, dw, dh)
      ctx.restore()
    } else {
      ctx.fillStyle = '#56565b'
      ctx.font = font(18, 500)
      ctx.textAlign = 'center'
      ctx.fillText('暂无图片', x + w / 2, 202)
      ctx.textAlign = 'left'
    }
    writeBlock(ctx, page.names[i], x, page.nameY, ink)
    writeBlock(ctx, page.prices[i], x, page.priceY, ink)
    writeBlock(ctx, page.releases[i], x, page.dateY, muted)
  })

  for (const section of sections) {
    const { top, contentY, label, cells, diff } = section
    rule(top)
    writeBlock(ctx, label, left(0), top + 18, diff ? ink : muted)
    if (diff) {
      ctx.fillStyle = accent
      ctx.fillRect(GUTTER, top + 18, 4, 21)
    }
    cells.forEach((cell, i) => {
      const x = left(i)
      let y = contentY
      if (cell.best) {
        ctx.fillStyle = blue
        ctx.beginPath()
        ctx.arc(x + 10, y + 11, 10, 0, 2 * Math.PI)
        ctx.fill()
        ctx.strokeStyle = paper
        ctx.lineWidth = 2
        ctx.beginPath()
        ctx.moveTo(x + 5, y + 11)
        ctx.lineTo(x + 9, y + 15)
        ctx.lineTo(x + 15, y + 7)
        ctx.stroke()
      }
      cell.items.forEach((item, index) => {
        if (index && index % 2 === 0) y += 12
        const color = cell.best ? blue : cell.items.length > 1 && index % 2 === 0 ? muted : ink
        writeBlock(ctx, item, x + (cell.best ? 30 : 0), y, color)
        y += item.height
      })
    })
  }
  rule(page.tableY, ink, 2)
  if (!sections.length) {
    ctx.font = font(20, 500)
    ctx.fillStyle = muted
    ctx.fillText(emptyMessage, left(0), page.tableY + 32)
  }

  if (verdictLayout) {
    ctx.fillStyle = surface
    ctx.beginPath()
    ctx.roundRect(GUTTER, verdictLayout.top, width - GUTTER * 2, verdictLayout.height, 18)
    ctx.fill()
    ctx.strokeStyle = line
    ctx.lineWidth = 1
    ctx.stroke()

    let vy = verdictLayout.top + 24
    const vx = GUTTER + 24
    writeBlock(ctx, verdictLayout.header, vx, vy, accent)
    vy += verdictLayout.header.height + 12
    if (verdictLayout.headline) {
      writeBlock(ctx, verdictLayout.headline, vx, vy, ink)
      vy += verdictLayout.headline.height + 14
    }
    for (const sec of verdictLayout.detailSections) {
      writeBlock(ctx, sec.title, vx, vy, blue)
      vy += sec.title.height + 4
      writeBlock(ctx, sec.body, vx, vy, muted)
      vy += sec.body.height + 12
    }
  }

  rule(height - GUTTER)
}

async function renderCanvasToBlob(width, height, drawFn) {
  const canvas = document.createElement('canvas')
  const ctx = canvas.getContext('2d')
  if (!ctx) throw new Error('无法创建画布')
  // 高分屏同时限制长边和总像素；若浏览器分配失败则降低分辨率重试。
  const scale = Math.min(2, MAX_SIDE / Math.max(width, height),
    Math.sqrt(MAX_PIXELS / (width * height)))
  try {
    for (const ratio of [scale, scale / 2]) {
      canvas.width = Math.floor(width * ratio)
      canvas.height = Math.floor(height * ratio)
      ctx.setTransform(ratio, 0, 0, ratio, 0, 0)
      drawFn(ctx)
      const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/png'))
      if (blob) return blob
    }
    throw new Error('无法生成 PNG')
  } finally {
    canvas.width = canvas.height = 0
  }
}

async function renderImage({ products, rows, dark, emptyMessage, verdict }) {
  const images = await Promise.all(products.map((product) => loadImage(product.image)))
  const measureCanvas = document.createElement('canvas')
  const measureCtx = measureCanvas.getContext('2d')
  if (!measureCtx) throw new Error('无法创建画布')
  const page = layout(measureCtx, products, rows, verdict)
  return renderCanvasToBlob(page.width, page.height, (ctx) => {
    paint(ctx, page, images, dark, emptyMessage)
  })
}

export async function downloadComparison(snapshot) {
  const blob = await renderImage(snapshot)
  triggerDownload(blob, '参数对比-' + snapshot.products.length + '款设备.png')
}

/**
 * 导出「换机体检报告」高清长图：包含旧机→新机卡片、综合换机分、硬件跃升指标、芯片跨代对比及 AI 诊断摘要。
 */
export async function downloadUpgradeReport({ report, aiSections = [], dark = false }) {
  if (!report?.fromDevice || !report?.toDevice) {
    throw new Error('体检数据未就绪')
  }
  const [fromImg, toImg] = await Promise.all([
    loadImage(report.fromDevice.image),
    loadImage(report.toDevice.image)
  ])

  const width = 820
  const innerWidth = width - GUTTER * 2
  const cardPad = 24
  const textWidth = innerWidth - cardPad * 2
  const measureCanvas = document.createElement('canvas')
  const mctx = measureCanvas.getContext('2d')
  if (!mctx) throw new Error('无法创建画布')

  const verdictSummaryBlock = measureBlock(mctx, report.verdictSummary || '', 18, 500, textWidth)
  const priceBlock = measureBlock(mctx, report.priceSummary || '', 16, 400, textWidth)
  const chipBlock = report.chipComparison?.available
    ? measureBlock(mctx, report.chipComparison.summary || '', 17, 500, textWidth)
    : null
  const metricRows = (report.metrics || []).map((m) => ({
    label: m.label,
    flow: `${m.fromDisplay}  →  ${m.toDisplay}`,
    delta: m.deltaText,
    impact: m.impact
  }))
  const painBlocks = (report.painPointFindings || []).map((p) => ({
    title: `${p.label} · ${p.statusLabel}`,
    status: p.status,
    detail: measureBlock(mctx, p.detail || '', 16, 400, textWidth)
  }))
  const aiBlocks = (aiSections || []).map((sec) => ({
    title: measureBlock(mctx, sec.title, 18, 600, textWidth),
    body: measureBlock(mctx, sec.body, 16, 400, textWidth)
  }))

  // 逐段计算逻辑高度
  let y = 104 // 头部标题区
  const devicesCardY = y
  const devicesCardH = 236
  y = devicesCardY + devicesCardH + 20

  const verdictCardY = y
  const verdictCardH = 88 + verdictSummaryBlock.height + 10 + priceBlock.height + 24
  y = verdictCardY + verdictCardH + 20

  const metricsCardY = y
  const metricsCardH = metricRows.length ? 64 + metricRows.length * 48 + 16 : 0
  if (metricsCardH) y = metricsCardY + metricsCardH + 20

  const chipCardY = y
  const chipCardH = chipBlock ? 64 + chipBlock.height + 24 : 0
  if (chipCardH) y = chipCardY + chipCardH + 20

  const painCardY = y
  let painCardH = 0
  if (painBlocks.length) {
    painCardH = 60 + painBlocks.reduce((sum, p) => sum + 28 + p.detail.height + 14, 0) + 12
    y = painCardY + painCardH + 20
  }

  const aiCardY = y
  let aiCardH = 0
  if (aiBlocks.length) {
    aiCardH = 60 + aiBlocks.reduce((sum, b) => sum + b.title.height + 4 + b.body.height + 14, 0) + 12
    y = aiCardY + aiCardH + 20
  }

  const totalHeight = y + GUTTER

  const blob = await renderCanvasToBlob(width, totalHeight, (ctx) => {
    const paper = dark ? '#000000' : '#ffffff'
    const surface = dark ? '#181818' : '#f4f4f4'
    const ink = dark ? '#f5f5f7' : '#040404'
    const muted = dark ? '#c2c2c2' : '#595a5a'
    const line = dark ? '#2c2c2c' : '#d8d9d9'
    const ok = dark ? '#3dd68c' : '#16794a'
    const warn = dark ? '#f5b942' : '#a15c07'
    const red = dark ? '#e5162f' : '#c8102e'

    const drawCard = (top, h) => {
      ctx.fillStyle = surface
      ctx.beginPath()
      ctx.roundRect(GUTTER, top, innerWidth, h, 18)
      ctx.fill()
      ctx.strokeStyle = line
      ctx.lineWidth = 1
      ctx.stroke()
    }

    ctx.fillStyle = paper
    ctx.fillRect(0, 0, width, totalHeight)
    ctx.textBaseline = 'top'

    ctx.fillStyle = ink
    ctx.font = font(34, 700)
    ctx.fillText('换机体检报告', GUTTER, 34)
    ctx.fillStyle = muted
    ctx.font = font(17, 500)
    ctx.textAlign = 'right'
    ctx.fillText(report.releaseGapLabel || '', width - GUTTER, 46)
    ctx.textAlign = 'left'

    // 1. 旧机 → 新机对比卡
    drawCard(devicesCardY, devicesCardH)
    const halfW = (innerWidth - 72) / 2
    const slots = [
      { tag: '当前旧机', dev: report.fromDevice, img: fromImg, x: GUTTER + 20 },
      { tag: '意向新机', dev: report.toDevice, img: toImg, x: GUTTER + 52 + halfW }
    ]
    slots.forEach((slot) => {
      ctx.fillStyle = muted
      ctx.font = font(14, 600)
      ctx.fillText(slot.tag, slot.x, devicesCardY + 18)
      ctx.fillStyle = dark ? '#e4e4e8' : '#ffffff'
      ctx.beginPath()
      ctx.roundRect(slot.x, devicesCardY + 42, halfW, 122, 14)
      ctx.fill()
      if (slot.img) {
        const sc = Math.min((halfW - 24) / slot.img.naturalWidth, 102 / slot.img.naturalHeight)
        const dw = slot.img.naturalWidth * sc
        const dh = slot.img.naturalHeight * sc
        ctx.save()
        ctx.globalCompositeOperation = 'multiply'
        ctx.drawImage(slot.img, slot.x + (halfW - dw) / 2, devicesCardY + 103 - dh / 2, dw, dh)
        ctx.restore()
      }
      ctx.fillStyle = ink
      ctx.font = font(18, 600)
      ctx.fillText(slot.dev.name.slice(0, 22), slot.x, devicesCardY + 174)
      ctx.fillStyle = muted
      ctx.font = font(14, 400)
      ctx.fillText(`${slot.dev.released || ''}  ${slot.dev.price || ''}`, slot.x, devicesCardY + 202)
    })
    ctx.fillStyle = red
    ctx.font = font(26, 700)
    ctx.textAlign = 'center'
    ctx.fillText('→', width / 2, devicesCardY + 92)
    ctx.textAlign = 'left'

    // 2. 综合换机分级与评分
    drawCard(verdictCardY, verdictCardH)
    const tierColor = report.verdictLevel === 'RECOMMEND_NOW' ? ok
      : report.verdictLevel === 'WAIT_DISCOUNT' ? warn : muted
    ctx.fillStyle = tierColor
    ctx.font = font(34, 700)
    ctx.fillText(`${report.upgradeScore} 分`, GUTTER + cardPad, verdictCardY + 22)
    ctx.font = font(22, 700)
    ctx.fillText(report.verdictLabel || '', GUTTER + cardPad + 116, verdictCardY + 32)
    writeBlock(ctx, verdictSummaryBlock, GUTTER + cardPad, verdictCardY + 78, ink)
    writeBlock(ctx, priceBlock, GUTTER + cardPad, verdictCardY + 88 + verdictSummaryBlock.height, muted)

    // 3. 硬件跃升量化指标
    if (metricsCardH) {
      drawCard(metricsCardY, metricsCardH)
      ctx.fillStyle = ink
      ctx.font = font(20, 700)
      ctx.fillText('核心指标跨代变化', GUTTER + cardPad, metricsCardY + 20)
      let my = metricsCardY + 62
      for (const row of metricRows) {
        ctx.fillStyle = line
        ctx.fillRect(GUTTER + cardPad, my - 8, textWidth, 1)
        ctx.fillStyle = muted
        ctx.font = font(16, 600)
        ctx.fillText(row.label, GUTTER + cardPad, my + 4)
        ctx.fillStyle = ink
        ctx.font = font(16, 500)
        ctx.fillText(row.flow, GUTTER + cardPad + 148, my + 4)
        ctx.fillStyle = row.impact === 'positive' ? ok : row.impact === 'negative' ? red : muted
        ctx.font = font(16, 600)
        ctx.textAlign = 'right'
        ctx.fillText(row.delta, width - GUTTER - cardPad, my + 4)
        ctx.textAlign = 'left'
        my += 48
      }
    }

    // 4. 芯片跨代联动
    if (chipCardH) {
      drawCard(chipCardY, chipCardH)
      ctx.fillStyle = ink
      ctx.font = font(20, 700)
      ctx.fillText('核心芯片跨代对比', GUTTER + cardPad, chipCardY + 20)
      writeBlock(ctx, chipBlock, GUTTER + cardPad, chipCardY + 58, muted)
    }

    // 5. 痛点诊断
    if (painCardH) {
      drawCard(painCardY, painCardH)
      ctx.fillStyle = ink
      ctx.font = font(20, 700)
      ctx.fillText('痛点改善诊断', GUTTER + cardPad, painCardY + 20)
      let py = painCardY + 58
      for (const p of painBlocks) {
        ctx.fillStyle = p.status === 'improved' ? ok : p.status === 'regressed' ? red : warn
        ctx.font = font(16, 600)
        ctx.fillText(p.title, GUTTER + cardPad, py)
        writeBlock(ctx, p.detail, GUTTER + cardPad, py + 24, muted)
        py += 28 + p.detail.height + 14
      }
    }

    // 6. AI 换机诊断
    if (aiCardH) {
      drawCard(aiCardY, aiCardH)
      ctx.fillStyle = red
      ctx.font = font(20, 700)
      ctx.fillText('AI 换机诊断', GUTTER + cardPad, aiCardY + 20)
      let ay = aiCardY + 58
      for (const b of aiBlocks) {
        writeBlock(ctx, b.title, GUTTER + cardPad, ay, ink)
        writeBlock(ctx, b.body, GUTTER + cardPad, ay + b.title.height + 4, muted)
        ay += b.title.height + 4 + b.body.height + 14
      }
    }
  })

  triggerDownload(blob, `换机体检-${report.fromDevice.name}-to-${report.toDevice.name}.png`)
}

function triggerDownload(blob, filename) {
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = filename
  document.body.appendChild(link)
  try {
    link.click()
  } finally {
    link.remove()
    setTimeout(() => URL.revokeObjectURL(link.href), 30000)
  }
}
