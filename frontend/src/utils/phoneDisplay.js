import { CanvasTexture, SRGBColorSpace } from 'three'
import { createIphoneGrid } from './iphoneDuoDisplay.js'
import { dateLabel } from './foldHome.js'
import { text } from './foldIcons.js'
import { drawPhoneHome } from './phoneHome.js'
import { wallpaper } from './phoneWallpaper.js'

const styles = {
  'apple-iphone-18-pro-max': 'ios',
  'huawei-mate-90-rs-ultimate-design': 'harmony',
  'samsung-galaxy-s26-ultra': 'one',
  'honor-robot-phone': 'robot',
  'oppo-find-x9-ultra': 'oppo',
  'vivo-x300-ultra': 'x300',
  'xiaomi-18-pro-max': 'mi',
  'vivo-x500-pro-max': 'x500',
  'oneplus-16': 'oneplus',
  'iqoo-16': 'iqoo',
  'redmagic-12-pro-plus': 'redmagic',
  'honor-win2': 'win',
  'google-pixel-11-pro': 'pixel',
  'redmi-k100-pro-max': 'redmi',
  'sony-xperia-1-viii': 'sony'
}

function screen(material, width, height) {
  const canvas = document.createElement('canvas')
  canvas.width = width * 2
  canvas.height = height * 2
  const texture = new CanvasTexture(canvas)
  texture.flipY = false
  texture.colorSpace = SRGBColorSpace
  texture.anisotropy = 4
  material.emissiveMap.dispose()
  material.emissiveMap = texture
  material.toneMapped = false
  const c = canvas.getContext('2d')
  c.scale(2, 2)
  return { c, texture }
}

export async function createPhoneDisplay(scene, phone) {
  const style = styles[phone.slug]
  if (!style) return null
  let front
  let rear
  scene.traverse(({ material }) => {
    // Blender 首批模型保留了各自的材质名，小米背屏有独立的 UV。
    if (!material?.emissiveMap) return
    if (['Wallpaper', 'ruby', 'orbit'].includes(material.name)) front = material
    if (material.name === 'Rear') rear = material
  })
  if (!front) return null
  const grid = style === 'ios' ? await createIphoneGrid() : null
  // Find X9 Ultra 的铜色弧光壁纸随模型内嵌，换成动态屏幕前保留原图。
  const background = style === 'oppo' ? front.emissiveMap.image : wallpaper(style)
  const { c, texture } = screen(front, 384, 816)
  const back = rear && screen(rear, 140, 168)
  let previous = ''
  function updateClock(now) {
    const time = [now.getHours(), now.getMinutes()].map(n => String(n).padStart(2, '0')).join(':')
    const key = now.toDateString() + time
    if (key === previous) return false
    previous = key
    c.save()
    c.drawImage(background, 0, 0, 384, 816)
    drawPhoneHome(c, style, now, time, grid)
    c.restore()
    texture.needsUpdate = true
    if (back) {
      back.c.drawImage(background, 0, 460, 768, 550, 0, 0, 140, 168)
      text(back.c, time, 66, 72, 38, '#fff', 650)
      text(back.c, dateLabel(now), 66, 108, 13)
      back.texture.needsUpdate = true
    }
    return true
  }
  updateClock(new Date())
  return updateClock
}
