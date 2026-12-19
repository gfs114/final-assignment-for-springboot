import { CanvasTexture, MathUtils, SRGBColorSpace } from 'three'
import { createDuoScreen } from './iphoneDuoDisplay.js'

// 两块内屏共用完整壁纸的左右或上下区域，外屏有独立的尺寸和朝向。
function createScreen(material, phone) {
  const cover = material.name === 'Exterior'
  const vertical = phone.form.axis === 'y'
  const darkText = phone.slug === 'samsung-galaxy-z-fold-wide'
  const background = material.emissiveMap.image
  const { width, height } = background
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  const ctx = canvas.getContext('2d')
  const texture = new CanvasTexture(canvas)
  texture.flipY = false
  texture.colorSpace = SRGBColorSpace
  texture.anisotropy = 4
  material.emissiveMap.dispose()
  material.emissiveMap = texture
  material.toneMapped = false
  if (phone.slug === 'apple-iphone-duo') return createDuoScreen(material, ctx, background, cover)

  const size = Math.round(Math.min(width * 0.24, height * 0.16))
  ctx.textAlign = 'center'
  ctx.textBaseline = 'middle'
  ctx.font = `500 ${size}px "Segoe UI", sans-serif`
  ctx.fillStyle = darkText ? '#292239' : '#fff9f7'
  let previousTime = ''
  let previousLayout = -1
  return function paint(time, angle) {
    // 合盖时上盖会倒转，外屏在经过侧面时换向。内屏时钟提前移到固定半边。
    const layout = cover ? Number(vertical && angle < 90) : MathUtils.smootherstep(angle, 12, 76)
    if (previousTime === time && layout === previousLayout) return false
    previousTime = time
    previousLayout = layout
    ctx.save()
    if (cover && layout) {
      ctx.translate(width, height)
      ctx.rotate(Math.PI)
    }
    ctx.drawImage(background, 0, 0)
    const shift = cover ? 0 : layout
    const x = vertical ? 0.5 : 0.5 + 0.25 * shift
    const y = cover && layout ? 0.7 : 0.22 + (vertical ? 0.49 * shift : 0)
    ctx.translate(width * x, height * y)
    if (!vertical) {
      const scale = 1 - 0.39 * shift
      ctx.scale(scale, scale)
    }
    ctx.shadowColor = darkText ? '#ffffff55' : '#140b2999'
    ctx.shadowBlur = size * 0.12
    ctx.fillText(time, 0, 0)
    ctx.restore()
    texture.needsUpdate = true
    return true
  }
}

export async function createFoldDisplay(scene, phone) {
  const materials = new Set()
  scene.traverse(part => {
    const material = part.material
    if (material?.emissiveMap && ['Interior', 'Exterior'].includes(material.name)) materials.add(material)
  })
  const screens = await Promise.all(Array.from(materials, material => createScreen(material, phone)))
  return function updateDisplay(angle, now = new Date()) {
    const time = [now.getHours(), now.getMinutes()].map(n => String(n).padStart(2, '0')).join(':')
    let changed = false
    for (const paint of screens) {
      if (paint(time, angle, now)) changed = true
    }
    return changed
  }
}
