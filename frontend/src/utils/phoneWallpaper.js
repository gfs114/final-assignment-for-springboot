import { box, gradient, path } from './foldIcons.js'

// 以产品页的主色和轮廓重绘背景。渐变、光晕和颗粒仅在载入模型时生成一次。
function pool(c, x, y, w, h, colors, tilt = 0) {
  c.save()
  c.translate(x, y)
  c.rotate(tilt)
  c.scale(w, h)
  const g = c.createRadialGradient(0, 0, 0, 0, 0, 1)
  colors.forEach((color, i) => g.addColorStop(i / (colors.length - 1), color))
  c.fillStyle = g
  c.fillRect(-1, -1, 2, 2)
  c.restore()
}

function light(c, line, color, size) {
  c.save()
  c.shadowColor = color
  c.shadowBlur = size * 4
  path(c, line, color, size)
  path(c, line, '#fff9', size / 4)
  c.restore()
}

function burgundy(c) {
  box(c, 0, 0, 384, 816, 0, gradient(c, 0, 816, '#552d37', '#1c0b12'))
  for (let i = 0; i < 5; i++) {
    c.save()
    c.translate(i % 2 ? 384 : 0, 10 + i * 170)
    if (i % 2) c.scale(-1, 1)
    pool(c, 220, 140, 280, 108, ['#f69aab', '#9e5b69', '#370d1d00'])
    const curve = 'M410 -78C402 149 334 138 196 138C73 138 16 143 -23 240'
    path(c, curve + 'L-23 360H410Z', gradient(c, 102, 130, '#210e18', '#46222b00'))
    path(c, curve, gradient(c, 60, 140, '#ffd6d900', '#ffd6d9'), 1.4)
    pool(c, 205, 135, 103, 21, ['#ffd6da99', '#ff93b000'])
    c.restore()
  }
}

function crimson(c) {
  for (const side of [-1, 1]) {
    c.save()
    c.translate(192, 0)
    c.scale(side, 1)
    pool(c, 146, 391, 92, 412, ['#fb6142', '#a80512', '#39011600'], -0.34)
    for (let i = 0; i < 4; i++) {
      c.translate(18, 0)
      const ribbon = 'M-72 873Q109 547 68 384Q48 218 243 124'
      path(c, ribbon + 'L268 884Z', gradient(c, 130, 510, '#2e0106', '#dc1d2b88'))
      path(c, ribbon, gradient(c, 185, 490, '#ff796300', '#ffb994'), 1.3)
    }
    c.restore()
  }
}

function violet(c) {
  box(c, 0, 0, 384, 816, 0, gradient(c, 0, 816, '#b5a3ff', '#8c87eb'))
  pool(c, 190, 410, 340, 480, ['#ffdbe4', '#c1a1fd', '#b5a3ff00'])
  for (let i = 0; i < 2; i++) {
    c.save()
    if (i) {
      c.translate(384, 816)
      c.rotate(Math.PI)
    }
    const edge = 'M31 619C-27 398 356 223 272 121C242 82 135 66 50 155'
    path(c, edge + 'Q348 -86 366 158C368 333 87 484 31 619', gradient(c, 40, 440, '#4833a9', '#a672de00'))
    path(c, edge, '#6050c355', 1.2)
    c.restore()
  }
}

function orbit(c) {
  pool(c, 290, 643, 328, 480, ['#8e98b5', '#242734', '#040609'])
  pool(c, 296, 300, 430, 328, ['#010204', '#050609', '#090b0f', '#52576600'])
  pool(c, 110, 591, 225, 22, ['#fff', '#e1ecff70', '#a5c9ff00'], 0.31)
  for (let n = 0; n < 1150; n++) {
    const t = n * 13.21
    c.fillStyle = n % 7 ? '#ffffff40' : '#fff'
    c.fillRect(193 + 190 * Math.sin(t), 330 + 305 * Math.sin(n * 2.423), 0.85, 0.85)
  }
}

function win(c) {
  pool(c, 120, 382, 245, 374, ['#123ce7', '#0a1e5c', '#00061200'], 0.65)
  pool(c, 270, 480, 175, 367, ['#cb0b32', '#3e011d', '#0a001100'], 0.72)
  path(c, 'M-20 561L420 114V231L-20 660Z', '#060212')
  light(c, 'M285 -20V207Q285 236 259 259L-13 532', '#398aff', 8)
  light(c, 'M62 836V590Q57 547 86 515L410 191', '#ff1748', 9)
  light(c, 'M-20 656L326 310Q358 276 341 264', '#ff3663', 3)
}

function amber(c) {
  pool(c, 2, 50, 390, 460, ['#ffd5bc', '#ad6a46', '#3b1606', '#170d0a'])
  pool(c, 366, 597, 338, 438, ['#21130d', '#94684e', '#efba90', '#50240c', '#170b0200'], 0.48)
  light(c, 'M-20 399C142 304 263 299 334 -20', '#fb821c', 4)
  light(c, 'M225 840C-53 575 143 219 408 239', '#ffa248', 4)
}

function origin(c, model) {
  if (model === 'x300') {
    box(c, 0, 0, 384, 816, 0, gradient(c, 0, 816, '#172511', '#859969'))
    pool(c, 192, 290, 330, 330, ['#0a1106', '#13260d', '#699431', '#d7ff9d', '#a0cf6400'])
    pool(c, 191, 430, 249, 119, ['#020b04', '#1f310f', '#9fa940', '#eaff7500'])
    pool(c, 194, 442, 159, 43, ['#141902', '#0c0e00', '#7c9d25', '#e4ff8c', '#edff6f00'])
    return
  }
  const iqoo = model === 'iqoo'
  box(c, 0, 0, 384, 816, 0, gradient(c, 0, 816, '#638bc1', '#0a2856'))
  if (iqoo) {
    pool(c, 226, 345, 294, 405, ['#e5f6ff', '#82caff', '#1f61bf', '#254c9a00'], -0.8)
    pool(c, 243, 376, 214, 330, ['#d7f3ff', '#78bcff55', '#356bd85e', '#004fa7dd', '#afdfff00'], 0.78)
    path(c, 'M-80 704L460 164L455 199L-60 719Z', '#c5eaff50')
  } else {
    pool(c, 150, 220, 328, 308, ['#134296', '#548bc5', '#c2fbfc', '#66afcb00'], 0.4)
    pool(c, 37, 434, 315, 123, ['#f5ffdd', '#a6f6ed00'], 0.25)
    path(c, 'M-16 348Q268 375 443 706V880H-16Z', gradient(c, 331, 393, '#061b38', '#387fba'))
    light(c, 'M-16 348Q268 375 443 706', '#94efff', 3)
    pool(c, 87, 562, 237, 94, ['#73e2fa', '#5085de00'], 0.41)
  }
}

function hyper(c, red) {
  if (red) {
    for (const y of [85, 334, 583]) {
      const d = 'M98 ' + y + 'h163q77 0 77 62t-77 62H130q-33 0 -33 29t33 29h138'
      light(c, d, '#a72741', 36)
      path(c, d, '#2d000b', 29)
    }
    return
  }
  c.save()
  c.translate(192, 410)
  c.rotate(0.65)
  for (let i = -1; i <= 1; i++) {
    const x = 124 * i
    c.save()
    c.translate(x, i * 125)
    box(c, -104, -292, 208, 584, 104, gradient(c, -285, 568, '#b2c8ff', '#1636be'))
    box(c, -101, -289, 202, 578, 101, gradient(c, -290, 580, '#031650', '#5366fc'))
    pool(c, 0, 10, 109, 252, ['#a1baff', '#3b58ec', '#0d289d00'])
    c.restore()
  }
  c.restore()
}

function racing(c) {
  pool(c, 192, 387, 260, 342, ['#ee193e', '#660922', '#10031100'])
  for (const side of [-1, 1]) {
    c.save()
    c.translate(192, 400)
    c.scale(side, 1)
    for (let i = 1; i < 32; i++) {
      c.rotate(0.24)
      box(c, 0, 120 + (i * 81) % 158, i % 5 ? 1 : 3, 54, 0, '#fc274652')
    }
    c.restore()
    c.save()
    c.translate(192, 393)
    c.scale(side, 1)
    path(c, 'M8 -158L55 -199L55 -57L97 -34L8 13Z M8 24L54 3V132L8 192Z M73 -130L136 -74L99 84L72 104L87 -18L119 -42L72 -69Z', gradient(c, -174, 357, '#ff3657', '#65011a'))
    light(c, 'M4 15L99 -36L56 -61V-196', '#ff234e', 2)
    c.restore()
  }
}

function canyon(c) {
  box(c, 0, 0, 384, 816, 0, gradient(c, 0, 816, '#efa68a', '#742e23'))
  const colors = ['#f8d5aa', '#ce724b', '#fbb28a', '#a24a38', '#6c2920']
  colors.forEach((color, i) => {
    c.save()
    c.translate(0, 100 * i)
    path(c, 'M-20 304Q-13 89 143 231T416 4V840H-20Z', gradient(c, 144, 280, color, '#512325'))
    c.restore()
  })
}

function xperia(c) {
  box(c, 0, 0, 384, 816, 0, gradient(c, 0, 816, '#08090b', '#313237'))
  path(c, 'M0 335L384 46V511L0 730Z', gradient(c, 105, 401, '#393939', '#101113'))
  path(c, 'M0 816L384 70V816Z', gradient(c, 86, 623, '#111113', '#37373a'))
  path(c, 'M-10 825L384 335V825Z', '#09090c99')
}

export function wallpaper(style) {
  const canvas = document.createElement('canvas')
  canvas.width = 768
  canvas.height = 1632
  const c = canvas.getContext('2d')
  c.scale(2, 2)
  box(c, 0, 0, 384, 816, 0, '#060610')
  switch (style) {
    case 'ios': burgundy(c); break
    case 'harmony': crimson(c); break
    case 'one': violet(c); break
    case 'robot': orbit(c); break
    case 'win': win(c); break
    case 'oppo': amber(c); break
    case 'x300':
    case 'x500':
    case 'iqoo': origin(c, style); break
    case 'mi':
    case 'redmi': hyper(c, style === 'redmi'); break
    case 'oneplus':
      box(c, 0, 0, 384, 816, 0, gradient(c, 0, 816, '#061321', '#226492'))
      pool(c, 374, 502, 338, 392, ['#ba2d0a', '#f35410', '#ff9623', '#ffd494', '#fb4a0900'], 0.72)
      path(c, 'M-18 588C147 497 89 187 288 302S461 502 436 812L-18 841Z', gradient(c, 272, 465, '#ffcea1', '#e64c12'))
      pool(c, 292, 411, 162, 115, ['#fd6811', '#ffbd6300'], 0.77)
      path(c, 'M56 819Q205 594 94 424Q353 611 392 861Z', gradient(c, 418, 385, '#fff0c5', '#ef792f'))
      break
    case 'redmagic': racing(c); break
    case 'pixel': canyon(c); break
    case 'sony': xperia(c); break
  }
  if (style !== 'one') {
    box(c, 0, 0, 384, 292, 0, gradient(c, 0, 292, '#0b071f68', '#00000000'))
    box(c, 0, 462, 384, 354, 0, gradient(c, 462, 354, '#00000000', '#03041385'))
  }
  return canvas
}
