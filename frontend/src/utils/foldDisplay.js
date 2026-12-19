import { CanvasTexture, SRGBColorSpace } from 'three'
import { createDuoScreen } from './iphoneDuoDisplay.js'
import { desktops } from './foldHome.js'
import { bindHandoff } from './foldHandoff.js'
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
  const fold = bindHandoff(material, cover, vertical)
  let previous = ''
  function paint(time, angle, now) {
    const moved = fold.value !== angle
    fold.value = angle
    // 翻盖机越过侧面时翻正外屏，镜头避让区随之换边。
    const reversed = cover && vertical && angle < 90
    const key = now.toDateString() + time + reversed
    if (key === previous) return moved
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
  if (phone.slug === 'xiaomi-18-fold') return createXiaomiFold(scene, prepared)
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
