import { CanvasTexture, SRGBColorSpace } from 'three'
import { createDuoScreen } from './iphoneDuoDisplay.js'
import { desktops } from './foldHome.js'
import { createXiaomiFold } from './xiaomiFoldDisplay.js'

// 两块内屏共用完整壁纸的左右或上下区域，外屏有独立的尺寸和朝向。
function prepareScreen(material) {
  const cover = material.name === 'Exterior'
  const background = material.emissiveMap.image
  const canvas = document.createElement('canvas')
  const ctx = canvas.getContext('2d')
  const texture = new CanvasTexture(canvas)
  texture.flipY = false
  texture.colorSpace = SRGBColorSpace
  texture.anisotropy = 4
  material.emissiveMap.dispose()
  material.emissiveMap = texture
  material.toneMapped = false
  return { material, ctx, background, cover, texture }
}

function createScreen({ material, ctx, background, cover, texture }, phone) {
  const vertical = phone.form.axis === 'y'
  const canvas = ctx.canvas
  if (phone.slug === 'apple-iphone-duo') return createDuoScreen(material, ctx, background, cover)

  const desktop = desktops[phone.slug]
  const widthUI = desktop.width * (cover || vertical ? 1 : 2)
  const heightUI = desktop.height * (cover || !vertical ? 1 : 2)
  canvas.width = widthUI * 2
  canvas.height = heightUI * 2
  ctx.scale(2, 2)
  const brightness = material.emissiveIntensity
  let previous = ''
  function paint(time, angle, now) {
    // Fold Wide 和 razr 的整块内屏保持清晰，接近合盖时直接切屏。
    // 展平的 razr 仍可翻到背面查看外屏，镜头避让区随之换边。
    const closed = angle >= 165
    const reversed = cover && vertical && angle <= 15
    const lit = cover ? closed || reversed : !closed
    const intensity = lit ? brightness : 0
    const switched = material.emissiveIntensity !== intensity
    material.emissiveIntensity = intensity
    if (!lit) return switched
    const key = now.toDateString() + time + reversed
    if (key === previous) return switched
    previous = key
    ctx.save()
    if (reversed) {
      ctx.translate(widthUI, heightUI)
      ctx.rotate(Math.PI)
    }
    ctx.drawImage(background, 0, 0, widthUI, heightUI)
    desktop.draw(ctx, now, time, cover, reversed)
    ctx.restore()
    texture.needsUpdate = true
    return true
  }
  return { paint }
}

export async function createFoldDisplay(scene, phone) {
  const materials = new Set()
  scene.traverse(part => {
    const material = part.material
    if (material?.emissiveMap && ['Interior', 'Exterior'].includes(material.name)) materials.add(material)
  })
  const prepared = Array.from(materials, prepareScreen)
  if (phone.slug === 'xiaomi-18-fold') return createXiaomiFold(prepared)
  const screens = await Promise.all(prepared.map(screen => createScreen(screen, phone)))
  function updateDisplay(angle, now = new Date()) {
    const time = [now.getHours(), now.getMinutes()].map(n => String(n).padStart(2, '0')).join(':')
    let changed = false
    for (const { paint } of screens) {
      if (paint(time, angle, now)) changed = true
    }
    return changed
  }
  return { updateDisplay, setOrientation: screens.find(screen => screen.setOrientation)?.setOrientation }
}
