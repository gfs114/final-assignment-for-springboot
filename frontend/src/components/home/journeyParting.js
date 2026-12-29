import { ease } from './journeyTimeline.js'
import { lineup } from './journeyFinale.js'

export const PARTING_START = 100
export const PARTING_SETTLE = 114.8
export const PARTING_EXIT_START = 115.5
export const PARTING_END = 118.5

// 将真实设备品类映射到第 8 幕环绕走廊的 3D 真机模型，悬停品类卡时触发对应真机前探与轻转呼应。
const CATEGORY_ACTORS = {
  phones: ['fold', 'mi'],
  tablets: ['pad', 'keys'],
  headphones: ['sony', 'air', 'clip', 'buds'],
  laptops: ['keys', 'pad'],
  'mobile-socs': ['fold', 'mi', 'pad']
}

/**
 * 第 8 幕（u ∈ [100, 122]）全家福环绕散阵与退场交接编排：
 * - [100, 113.2]：与 V7 的 lineup() 连续衔接，9 台设备退让环抱居中「按品类探索」面板；
 * - [113.2, 116]：稳态停留区，支持全部 7 个品类悬停触发专属真机前探或全场聚能呼应；
 * - [116, 122]：退场交接区，外围真机轻飘后撤、镜头柔退，无缝接棒下方「热门榜单」。
 */
export function partLineup(actors, u, focus, portrait, aspect, hoverWeights = {}) {
  const base = lineup(actors, 100, focus, portrait, aspect)
  const p = ease(u, 100.3, 113.2)
  if (p <= 0.0001) return base

  const pSoft = p * p * (3 - 2 * p)
  const exit = ease(u, PARTING_EXIT_START, PARTING_END)
  const exitSoft = exit * exit * (3 - 2 * exit)
  const hoverDamp = 1 - exitSoft
  const sinkZ = portrait ? 0.28 : 0.25
  // 4:3 / 3:2 窄横屏（如 1024×768）按连续宽高比加大翼展与上下拉距，保证两侧真机完整露出在居中卡片之外。
  const compact = portrait ? 0 : 1 - ease(aspect, 1.22, 1.62)
  const scaleTrim = 1 - 0.06 * compact

  // 电脑处理器 / 显卡无独立单机模型时，驱动全场 9 台设备协同微聚与镜位前推，避免悬停无反馈。
  const stagePulse = Math.max(hoverWeights.cpus || 0, hoverWeights.gpus || 0) * hoverDamp

  const weightOf = (key) => {
    let best = 0
    for (const [cat, list] of Object.entries(CATEGORY_ACTORS)) {
      if (list.includes(key)) {
        const val = (hoverWeights[cat] || 0) * hoverDamp
        if (val > best) best = val
      }
    }
    return best
  }

  const anySpecificHover = Math.max(
    hoverWeights.phones || 0,
    hoverWeights.tablets || 0,
    hoverWeights.headphones || 0,
    hoverWeights.laptops || 0,
    hoverWeights['mobile-socs'] || 0
  ) * hoverDamp

  const hoverPullX = portrait ? 0.08 : (0.19 - 0.06 * compact)
  const nudge = (actor, key, dx, dy, dz, yawDelta, scaleFactor) => {
    const w = weightOf(key)
    const dim = anySpecificHover > 0.01 ? (1 - 0.11 * anySpecificHover * (1 - w)) : 1
    const boost = (1 + 0.16 * w) * (1 + 0.055 * stagePulse) * (1 - 0.12 * exitSoft)
    const spread = 1 + 0.15 * exitSoft - 0.06 * stagePulse
    actor.mount.position.x += dx * pSoft * spread + (dx >= 0 ? -hoverPullX : hoverPullX) * w * pSoft
    actor.mount.position.y += dy * pSoft + 0.09 * w * pSoft + 0.28 * exitSoft
    actor.mount.position.z += dz * pSoft + (0.48 * w + 0.22 * stagePulse) * pSoft - 0.48 * exitSoft
    actor.mount.rotation.y += (yawDelta * pSoft) + (dx >= 0 ? -0.24 : 0.24) * (w + 0.32 * stagePulse)
    actor.mount.rotation.x += 0.08 * stagePulse - 0.07 * exitSoft
    actor.mount.scale.multiplyScalar((1 - (1 - scaleFactor * scaleTrim) * pSoft) * boost * dim)
  }

  if (portrait) {
    // 竖屏改为「上半屏 3D 陈列阵 + 下半屏紧凑探索卡」上下分区，9 台设备收束在上方留白带，杜绝与卡片重叠。
    nudge(actors.fold, 'fold', -0.34, -0.08, -sinkZ * 0.4, 0.14, 0.84)
    nudge(actors.mi, 'mi', -0.26, 0.08, -sinkZ * 0.25, 0.16, 0.85)
    nudge(actors.pad, 'pad', 0.34, -0.1, -sinkZ * 0.4, -0.14, 0.84)
    nudge(actors.sony, 'sony', 0.26, 0.06, -sinkZ * 0.25, -0.16, 0.85)
    nudge(actors.clip, 'clip', -0.22, 0.28, -sinkZ * 0.2, 0.12, 0.86)
    nudge(actors.buds, 'buds', 0.22, 0.28, -sinkZ * 0.2, -0.12, 0.86)

    const kW = weightOf('keys')
    const kDim = anySpecificHover > 0.01 ? (1 - 0.08 * anySpecificHover * (1 - kW)) : 1
    actors.keys.mount.position.x += 0.04 * pSoft
    actors.keys.mount.position.y += 0.46 * pSoft - 0.06 * kW * pSoft + 0.26 * exitSoft
    actors.keys.mount.position.z += (-sinkZ * 0.5 + 0.28 * kW + 0.18 * stagePulse) * pSoft - 0.4 * exitSoft
    actors.keys.mount.rotation.x += 0.1 * (hoverWeights.laptops || 0) * hoverDamp + 0.05 * stagePulse
    actors.keys.mount.scale.multiplyScalar((1 - 0.16 * pSoft) * (1 + 0.12 * kW) * (1 + 0.05 * stagePulse) * (1 - 0.12 * exitSoft) * kDim)

    const aW = weightOf('air')
    const aDim = anySpecificHover > 0.01 ? (1 - 0.08 * anySpecificHover * (1 - aW)) : 1
    actors.air.mount.position.y += 0.36 * pSoft + 0.08 * aW * pSoft + 0.18 * exitSoft
    actors.air.mount.position.z += (-sinkZ * 0.25 + 0.3 * aW + 0.16 * stagePulse) * pSoft - 0.38 * exitSoft
    actors.air.mount.scale.multiplyScalar((1 - 0.14 * pSoft) * (1 + 0.12 * aW) * (1 + 0.05 * stagePulse) * (1 - 0.12 * exitSoft) * aDim)

    return {
      zoom: base.zoom * (1 - 0.10 * pSoft) * (1 + 0.04 * stagePulse) * (1 - 0.1 * exitSoft),
      center: base.center,
      orbit: base.orbit,
      rise: base.rise - 0.015 * pSoft + 0.025 * exitSoft
    }
  }

  // 左翼双手机（Pura X Max + 小米 17 Pro Max）：推入左侧空白走廊，随屏宽比连续补偿，避开卡片左缘
  nudge(actors.fold, 'fold', -1.42 - 0.28 * compact, 0.68 + 0.42 * compact, -sinkZ * 0.6, 0.28, 0.78)
  nudge(actors.mi, 'mi', -2.18 - 0.38 * compact, -0.18 - 0.04 * compact, -sinkZ * 0.4, 0.3, 0.78)

  // 右翼平板与头戴耳机（MatePad + Sony XM6）：对称推入右侧空白走廊，兼顾卡片右缘与章节圆点轨
  nudge(actors.pad, 'pad', 2.05 + 0.36 * compact, 1.02 + 0.46 * compact, -sinkZ * 0.6, -0.24, 0.78)
  nudge(actors.sony, 'sony', 1.56 + 0.28 * compact, -0.14, -sinkZ * 0.4, -0.3, 0.78)

  // 底部三款耳机（FreeClip 2 / AirPods Pro 3 / FreeBuds Pro 5）：下沉至卡片下方留白弧带
  nudge(actors.clip, 'clip', -1.16 - 0.18 * compact, -1.06 - 0.42 * compact, -sinkZ * 0.35, 0.22, 0.8)
  nudge(actors.buds, 'buds', 1.12 + 0.18 * compact, -1.06 - 0.42 * compact, -sinkZ * 0.35, -0.22, 0.8)

  // 顶部妙控键盘：水平回正至卡片正上方留白区，控制在顶栏下缘与探索卡上缘之间，杜绝顶栏穿插
  const kW = weightOf('keys')
  const kDim = anySpecificHover > 0.01 ? (1 - 0.08 * anySpecificHover * (1 - kW)) : 1
  actors.keys.mount.position.x += 0.27 * pSoft
  actors.keys.mount.position.y += (1.22 + 0.36 * compact) * pSoft - 0.08 * kW * pSoft + 0.34 * exitSoft
  actors.keys.mount.position.z += (-sinkZ * 0.95 + 0.34 * kW + 0.2 * stagePulse) * pSoft - 0.46 * exitSoft
  actors.keys.mount.rotation.x += 0.12 * (hoverWeights.laptops || 0) * hoverDamp + 0.06 * stagePulse
  actors.keys.mount.scale.multiplyScalar((1 - (0.22 + 0.04 * compact) * pSoft) * (1 + 0.14 * kW) * (1 + 0.05 * stagePulse) * (1 - 0.12 * exitSoft) * kDim)

  // 底部居中 AirPods Pro 3：与左右两款耳机形成底部弧形托举
  const aW = weightOf('air')
  const aDim = anySpecificHover > 0.01 ? (1 - 0.08 * anySpecificHover * (1 - aW)) : 1
  actors.air.mount.position.y -= (1.02 + 0.42 * compact) * pSoft - 0.14 * aW * pSoft - 0.22 * exitSoft
  actors.air.mount.position.z += (-sinkZ * 0.55 + 0.38 * aW + 0.18 * stagePulse) * pSoft - 0.45 * exitSoft
  actors.air.mount.scale.multiplyScalar((1 - (0.16 + 0.04 * compact) * pSoft) * (1 + 0.15 * aW) * (1 + 0.05 * stagePulse) * (1 - 0.12 * exitSoft) * aDim)

  // 相机拉远收进视口安全区，窄横屏再适度后撤 4% 确保翼展真机完整入画
  return {
    zoom: base.zoom * (1 - (0.34 + 0.04 * compact) * pSoft) * (1 + 0.045 * stagePulse) * (1 - 0.11 * exitSoft),
    center: base.center,
    orbit: base.orbit,
    rise: base.rise - 0.02 * pSoft + 0.03 * exitSoft
  }
}
