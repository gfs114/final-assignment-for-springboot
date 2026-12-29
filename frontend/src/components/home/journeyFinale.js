import { ease } from './journeyTimeline.js'

export const pullbackStart = 88.65

// 头戴耳机是后撤时的固定参照物。把终点移到它左侧，三层设备沿不同半径进入画面。
export function lineup({ sony, fold, mi, pad, keys, pen, air, clip, buds }, t, focus, portrait, aspect) {
  const s = (a, b) => ease(t, a, b)
  const travel = s(pullbackStart, 99.8)
  const pull = s(pullbackStart, 98.95)
  const arc = Math.sin(Math.PI * travel)
  const left = 1 - s(88.8, 96.82)
  const right = 1 - s(89.34, 97.52)
  const center = 1 - s(89, 97.93)
  // 窄长屏利用竖向留白拉开前后排，方屏则给下方标题让出位置。
  const spread = portrait ? .87 + .39 * (1 - ease(aspect, .44, .85)) : 1
  const cx = portrait ? -1.21 : -2.12
  const settle = s(89, 99.92)
  focus.set(cx * travel, .1 * arc, -.31 * arc)
  sony.mount.position.set(0, (portrait ? .04 : .15) * settle, -.12 * settle)
  sony.mount.scale.setScalar(6.15 - (portrait ? 1.69 : .91) * settle)
  sony.mount.rotateY(.85 * settle)
  sony.mount.rotateZ(-.21 * settle)

  // 后排的折叠屏和大平板向中心偏转，拉开折叠屏与前排小米手机的视线轮廓间距，避免视觉重叠。
  fold.pose(54, portrait ? 6.25 : 6.84, cx - (portrait ? .84 : 2.66) - 2.17 * left,
    (portrait ? 1.22 * spread : .72) + (portrait ? 3.6 : .88) * left ** 2, -1.56 - .46 * left, 4, 13 + 34 * left, 9 - 12 * left)
  pad.pose(201, portrait ? 3.74 : 4.08, cx + (portrait ? .66 : 1.01) - .5 * right,
    (portrait ? 1.16 * spread : .55) + (portrait ? 4.3 : 1.8) * right ** 2, -1.48, -6, -14 - 22 * right, -8 + 22 * right)

  keys.pose(92, portrait ? 3.76 : 4.58, cx - (portrait ? .05 : .27) - 2.9 * center,
    (portrait ? -.26 : -.11) + (portrait ? 3.95 : 1.04) * center ** 2, portrait ? -.82 : -.53, -4 * center, -14 - 26 * center)
  pen.mixer.setTime(0)
  mi.pose(0, portrait ? 6.13 : 6.92, cx - (portrait ? 1.12 : 1.38) - 2.5 * right,
    (portrait ? -.06 : .10) - 1.22 * right ** 2, .31, 6, 10 + 26 * right, -8 - 15 * right)

  // 前排掠过画幅下沿后依次减速，夹耳从特写回到原始出盒姿态。
  const blue = 1 - s(90.15, 98.12)
  const white = 1 - s(89.8, 97.36)
  const black = 1 - s(89.7, 97.64)
  const drop = portrait ? 5.1 : 1.68
  clip.lift()
  clip.pose(88, portrait ? 7.4 : 8.3, cx - (portrait ? .96 : 1.26) - 1.84 * blue,
    (portrait ? -1.06 * spread : -.69) - drop * blue ** 2, .84 + .36 * blue, 14, 17 + 28 * blue, -5 + 16 * blue)
  air.pose(88, portrait ? 6.8 : 7.45, cx - .04 + .38 * white,
    (portrait ? -1.28 * spread : -.78) - drop * white ** 2, 1.09 + .22 * white, 9, -10 - 19 * white, 2 - 11 * white)
  buds.pose(87, portrait ? 7 : 7.44, cx + (portrait ? .97 : 1.37) + 1.35 * black,
    (portrait ? -1.09 * spread : -.69) - drop * black ** 2, .69 + .37 * black, 12, -19 - 24 * black, 6 - 19 * black)

  const retreat = portrait ? .72 + .48 * ease(aspect, .52, .95) : .90
  return { zoom: 1 / (1 + retreat * pull), center: travel, orbit: .21 * arc, rise: .13 * arc }
}
