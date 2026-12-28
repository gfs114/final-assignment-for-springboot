import { ease } from './journeyTimeline.js'
import { lineup } from './journeyFinale.js'

export const PARTING_START = 100
export const PARTING_END = 116

// 将真实设备品类映射到第 8 幕环绕走廊的 3D 真机模型，悬停品类卡时触发对应真机前探与轻转呼应。
const CATEGORY_ACTORS = {
  phones: ['fold', 'mi'],
  tablets: ['pad', 'keys'],
  headphones: ['sony', 'air', 'clip', 'buds']
}

/**
 * 第 8 幕（u ∈ [100, 116]）全家福环绕散阵编排：
 * 在 u = 100 处与 V7 的 lineup() 完全连续；随着 u 推进，相机适度拉远并将 9 台设备
 * 收敛环抱于居中「按品类探索」玻璃卡片的四周视口安全区内，确保零裁切、零贴边碎屑。
 */
export function partLineup(actors, u, focus, portrait, aspect, hoverWeights = {}) {
  const base = lineup(actors, 100, focus, portrait, aspect)
  const p = ease(u, 100.3, 113.2)
  if (p <= 0.0001) return base

  const pSoft = p * p * (3 - 2 * p)
  const wingX = portrait ? 0.55 : 0.92
  const wingY = portrait ? 0.52 : 0.28
  const sinkZ = portrait ? 0.35 : 0.25

  const weightOf = (key) => {
    for (const [cat, list] of Object.entries(CATEGORY_ACTORS)) {
      if (list.includes(key)) return hoverWeights[cat] || 0
    }
    return 0
  }
  const anyHover = Math.max(
    hoverWeights.phones || 0,
    hoverWeights.tablets || 0,
    hoverWeights.headphones || 0
  )

  const nudge = (actor, key, dx, dy, dz, yawDelta, scaleFactor) => {
    const w = weightOf(key)
    const dim = anyHover > 0.01 ? (1 - 0.1 * anyHover * (1 - w)) : 1
    const boost = 1 + 0.17 * w
    actor.mount.position.x += dx * pSoft + (dx >= 0 ? -0.22 : 0.22) * w * pSoft
    actor.mount.position.y += dy * pSoft + 0.1 * w * pSoft
    actor.mount.position.z += dz * pSoft + 0.45 * w * pSoft
    actor.mount.rotation.y += (yawDelta * pSoft) + (dx >= 0 ? -0.24 : 0.24) * w
    actor.mount.scale.multiplyScalar((1 - (1 - scaleFactor) * pSoft) * boost * dim)
  }

  // 左翼双手机（Pura X Max + 小米 17 Pro Max）：推入左侧 6%~21% 空白走廊，避开居中卡片左缘
  nudge(actors.fold, 'fold', portrait ? -0.82 : -1.52, portrait ? 0.65 : 0.62, -sinkZ * 0.6, 0.28, 0.78)
  nudge(actors.mi, 'mi', portrait ? -0.95 : -1.88, portrait ? 0.02 : -0.04, -sinkZ * 0.4, 0.3, 0.78)

  // 右翼平板与头戴耳机（MatePad + Sony XM6）：对称推入右侧 79%~93% 空白走廊，避开卡片右缘与点轨
  nudge(actors.pad, 'pad', portrait ? 0.72 : 1.05, portrait ? 0.68 : 0.66, -sinkZ * 0.6, -0.24, 0.78)
  nudge(actors.sony, 'sony', portrait ? 0.68 : 1.38, portrait ? 0.04 : 0.06, -sinkZ * 0.4, -0.3, 0.78)

  // 底部三款耳机（FreeClip 2 / AirPods Pro 3 / FreeBuds Pro 5）：下沉至卡片下方 74%~90% 宽敞留白带
  nudge(actors.clip, 'clip', portrait ? -0.68 : -1.12, portrait ? -1.05 : -1.02, -sinkZ * 0.35, 0.22, 0.8)
  nudge(actors.buds, 'buds', portrait ? 0.68 : 1.12, portrait ? -1.05 : -1.02, -sinkZ * 0.35, -0.22, 0.8)

  // 顶部妙控键盘：保持在固定顶栏下方与居中卡片上方之间
  const kW = weightOf('keys')
  actors.keys.mount.position.y += (portrait ? 0.96 : 0.92) * pSoft - 0.1 * kW * pSoft
  actors.keys.mount.position.z += (-sinkZ * 0.95 + 0.32 * kW) * pSoft
  actors.keys.mount.scale.multiplyScalar((1 - 0.22 * pSoft) * (1 + 0.14 * kW))

  // 底部居中 AirPods Pro 3：与左右两款耳机形成优雅的底部弧形托举
  const aW = weightOf('air')
  actors.air.mount.position.y -= (portrait ? 1.08 : 1.04) * pSoft - 0.14 * aW * pSoft
  actors.air.mount.position.z += (-sinkZ * 0.55 + 0.36 * aW) * pSoft
  actors.air.mount.scale.multiplyScalar((1 - 0.16 * pSoft) * (1 + 0.15 * aW))

  // 相机拉远 34%，把所有环绕真机完整收进 16:9 与 16:10 视口安全区内
  return {
    zoom: base.zoom * (1 - 0.34 * pSoft),
    center: base.center,
    orbit: base.orbit,
    rise: base.rise - 0.02 * pSoft
  }
}
