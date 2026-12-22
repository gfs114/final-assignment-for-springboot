// 按列排版完整的对比数据，不截取浏览器视口，也不依赖页面当前的滚动位置。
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
  for (const paragraph of String(text).split(/\r?\n/)) {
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

// 先按逻辑像素测量每列，再取整行最高值。绘制时复用分行结果，保证多行报价不被裁掉。
function layout(ctx, products, rows) {
  const column = products.length === 2 ? 348 : 314
  const width = column * products.length + GUTTER * 2
  const textWidth = column - INSET * 2
  function block(text, size, weight, maxWidth = textWidth) {
    const face = font(size, weight)
    ctx.font = face
    const lines = wrapText(ctx, text, maxWidth)
    const leading = Math.ceil(size * 1.45)
    return { face, lines, leading, height: lines.length * leading }
  }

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
    const label = block(row.label, 19, 600, width - GUTTER * 2 - INSET * 2)
    const top = y
    const cells = row.cells.map((cell) => {
      const items = []
      if (cell.offers?.length) {
        for (const offer of cell.offers) {
          items.push(block(offer.label, 17, 400), block(offer.price, 19, 600))
        }
      } else {
        items.push(block(cell.value, 19, cell.best ? 600 : 400, textWidth - (cell.best ? 30 : 0)))
      }
      const height = items.reduce((sum, item) => sum + item.height, 0)
        + Math.max(0, items.length / 2 - 1) * 12
      return { items, height, best: cell.best }
    })
    const contentY = top + 18 + label.height + 8
    y = contentY + tallest(cells) + 22
    return { top, contentY, cells, label, diff: row.diff }
  })
  const height = y + (rows.length ? 0 : 92) + GUTTER
  return { width, height, column, names, prices, releases, nameY, priceY, dateY, tableY, sections }
}

function paint(ctx, page, images, dark, emptyMessage) {
  const { width, height, column, sections } = page
  const paper = dark ? '#000' : '#fff'
  const ink = dark ? '#f5f5f7' : '#1d1d1f'
  const muted = dark ? '#a1a1a6' : '#6e6e73'
  const blue = dark ? '#64b5ff' : '#0066cc'
  const line = dark ? '#424245' : '#d2d2d7'
  const left = (i) => GUTTER + column * i + INSET
  const rule = (y, color = line, thickness = 1) => {
    ctx.fillStyle = color
    ctx.fillRect(GUTTER, y, width - 2 * GUTTER, thickness)
  }
  function write(block, x, y, color) {
    ctx.fillStyle = color
    ctx.font = block.face
    block.lines.forEach((text, i) => ctx.fillText(text, x, y + i * block.leading))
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
    write(page.names[i], x, page.nameY, ink)
    write(page.prices[i], x, page.priceY, ink)
    write(page.releases[i], x, page.dateY, muted)
  })

  for (const section of sections) {
    const { top, contentY, label, cells, diff } = section
    rule(top)
    write(label, left(0), top + 18, diff ? blue : muted)
    if (diff) {
      ctx.fillStyle = blue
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
        write(item, x + (cell.best ? 30 : 0), y, color)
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
  rule(height - GUTTER)
}

async function renderImage({ products, rows, dark, emptyMessage }) {
  const images = await Promise.all(products.map((product) => loadImage(product.image)))
  const canvas = document.createElement('canvas')
  const ctx = canvas.getContext('2d')
  if (!ctx) throw new Error('无法创建画布')
  const page = layout(ctx, products, rows)
  // 高分屏同时限制长边和总像素。若浏览器分配失败，再用较低分辨率重试。
  const scale = Math.min(2, MAX_SIDE / Math.max(page.width, page.height),
    Math.sqrt(MAX_PIXELS / (page.width * page.height)))
  try {
    for (const ratio of [scale, scale / 2]) {
      canvas.width = Math.floor(page.width * ratio)
      canvas.height = Math.floor(page.height * ratio)
      ctx.scale(ratio, ratio)
      paint(ctx, page, images, dark, emptyMessage)
      const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/png'))
      if (blob) return blob
    }
    throw new Error('无法生成 PNG')
  } finally {
    canvas.width = canvas.height = 0
  }
}

export async function downloadComparison(snapshot) {
  const blob = await renderImage(snapshot)
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = '参数对比-' + snapshot.products.length + '款设备.png'
  document.body.appendChild(link)
  try {
    link.click()
  } finally {
    link.remove()
    setTimeout(() => URL.revokeObjectURL(link.href), 30000)
  }
}
