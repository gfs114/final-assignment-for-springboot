// 年度 GLB 已包含镜组、背屏和外壳。这里只驱动模型中已有的活动部件。
const backLights = new Set(['PulseRing', 'LiquidLoop', 'StarLight'])

function createBackEffect(scene, light) {
  const rotor = scene.getObjectByName('TurboRotor')
  if (!rotor && !light) return null

  const starlight = scene.getObjectByName('Starlight')
  const intensity = light?.emissiveIntensity
  const startAngle = rotor?.rotation.z
  let time = 0
  return delta => {
    // 一加只有「明日星光」配色的背板带发光铭文。
    if (starlight && !starlight.visible) return false
    time += delta
    if (rotor) rotor.rotation.z = startAngle - time * 4.2
    if (light) light.emissiveIntensity = intensity * (1 + 0.45 * Math.sin(time * 2))
    return true
  }
}

function createHiLight(material) {
  if (!material) return null

  // Pixel 的闪光灯和通知灯共用窗口，退出演示时恢复闪光灯的底色。
  const unlit = material.color.clone()
  material.emissiveIntensity = 0
  material.toneMapped = false
  let time = 0
  return (enabled, delta) => {
    time = enabled ? time + delta : 0
    if (enabled) material.color.setScalar(0.004)
    else material.color.copy(unlit)
    material.emissiveIntensity = enabled ? 0.75 + 0.43 * Math.cos(time * 3) : 0
  }
}

export function applyAnnualModelDetails(scene) {
  let light, hiLight
  scene.traverse(({ material }) => {
    if (backLights.has(material?.name)) light = material
    if (material?.name === 'HiLight') hiLight = material
  })
  return {
    updateBackEffect: createBackEffect(scene, light),
    updateHiLight: createHiLight(hiLight)
  }
}
