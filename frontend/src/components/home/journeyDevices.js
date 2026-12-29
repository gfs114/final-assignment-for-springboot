import { MathUtils, Quaternion, Vector3 } from 'three'
import { ease } from './journeyTimeline.js'

const axis = new Quaternion().setFromAxisAngle(new Vector3(1, 0, 0), Math.PI / 2)
const inverse = axis.clone().invert()

// 抵消 Blender 展示转台的旋转，保留镜组、铰链和屏幕的局部轨道。
function align(actor, name, amount = 1) {
  const rig = actor.model.getObjectByName(name)
  const undo = axis.clone().multiply(rig.quaternion.clone().invert()).multiply(inverse)
  actor.mount.quaternion.multiply(new Quaternion().slerp(undo, amount))
}

// 两条长边以同一角度经过画面，留出足够的屏外距离覆盖超宽屏的两个角。
const roll = -9
export const slope = Math.tan(MathUtils.degToRad(roll))
export function rail(mix, aspect) {
  const margin = .055 + Math.abs(slope) * aspect * .5
  return (1 + 2 * margin) * mix - margin
}

export function revealFold(fold, t, focus) {
  const s = (a, b) => ease(t, a, b)
  const reveal = s(-.65, 3.9), unfold = s(3, 10.1)
  const open = MathUtils.clamp((t - 3.42) / 6.28, 0, 1)
  const enter = s(9.4, 15.15)
  // 铰链已有起停缓动，匀速取样可避免两次缓动叠加导致中段突然甩开。
  fold.pose(111 - 54 * open, 10.1, 0, 0, 0,
    -19 + 10 * reveal + 9 * unfold, 46 - 25 * reveal + 159 * s(2.8, 9.8),
    -17 + 10 * reveal + 7 * unfold)
  const body = fold.point('CameraHalf').lerp(fold.point('CoverHalf'), .5)
  focus.copy(fold.point('XMAGE', -.012 + .022 * reveal, .003)).lerp(body, reveal)
  focus.lerp(fold.point('ProductMotion', .03352, -.00259, -.02089), s(9.3, 13.4))
  return {
    zoom: 2.65 ** (1 - reveal) * (1 + .12 * Math.sin(Math.PI * unfold)) * 6.4 ** enter,
    center: .42 * unfold + .58 * enter,
    orbit: -.26 * Math.sin(Math.PI * unfold), rise: .14 * (1 - reveal) + .1 * Math.sin(Math.PI * unfold)
  }
}

export function followPhone(mi, t, focus) {
  const s = (a, b) => ease(t, a, b)
  const reveal = 1 - s(14.8, 19.9), split = s(18.9, 25.35)
  const lens = s(23.85, 29.05), face = (1 - reveal) * (1 - lens)
  const arc = Math.sin(Math.PI * split)
  mi.pose(76 * split, 7.75, 0, 0, 0, -8 * arc, face * (-9 + 33 * arc), face * (-6 + 10 * split))
  // 先追随离开机身的保护壳，再沿背屏移到主摄的同心环。
  focus.x = .51 * s(21.15, 24.8)
  focus.lerp(mi.point('PixelMode'), reveal)
  focus.lerp(mi.point('Leica', -.02163, .00454, -.0094), lens)
  return {
    zoom: 6.1 ** reveal * (1 - .105 * arc) * 12.25 ** s(24.25, 30.12),
    center: 1 - face * (1 - .48 * s(21.35, 25.2)),
    orbit: -.24 * arc + .22 * Math.sin(Math.PI * lens), rise: .14 * arc - .09 * Math.sin(Math.PI * lens)
  }
}

export function orbitTablet(pad, t, focus, showDesktop = false) {
  const s = (a, b) => ease(t, a, b)
  const ring = 1 - s(30.06, 34.95), spread = s(30.6, 35.82)
  const orbit = spread - s(36.46, showDesktop ? 38.7 : 39.85)
  const retreat = s(36.12, showDesktop ? 38.6 : 39.68)
  const flip = showDesktop ? s(38.25, 40.15) : s(39.1, 42.43)
  const edge = s(showDesktop ? 42.45 : 41.8, 43.8)
  const front = showDesktop ? flip * (1 - edge) : 0
  // 先让镜组归位，再翻到正面。侧对镜头时同步抬高机位。
  const frame = 39 + 61 * spread + 52 * s(36.28, showDesktop ? 38.25 : 39.1) + 52 * flip
  pad.pose(frame, 5.35, 0, 0, 0, 9 * orbit - 32 * edge,
    -180 + 57 * orbit - 180 * flip, 4 * orbit + roll * s(38.3, 43.8) * (1 - front))
  align(pad, 'TabletMotion')
  focus.copy(pad.point('StarRing', 0, .003 + .029 * orbit, .015 * orbit)).lerp(pad.point('TabletMotion'), retreat)
  focus.lerp(pad.point('TabletMotion', .039 * (s(42.1, 47.9) - .5), -.0004, .0974), edge)
  return {
    zoom: (1 + 1.64 * (1 - retreat)) * 3.02 ** ring * 4.48 ** edge * (1 + .36 * front),
    center: 1 - (.49 * retreat + .42 * orbit) * (1 - edge) * (1 - front),
    orbit: -.19 * orbit + .26 * Math.sin(Math.PI * flip), rise: .17 * Math.sin(Math.PI * flip)
  }
}

export function keyboardEntry(keys, t, focus, lift, seat, draw) {
  const arrival = 1 - ease(t, 46.2, 50.24)
  const unfold = MathUtils.clamp((t - 46.6) / 5.24, 0, 1)
  keys.pose(6 + 87 * unfold + 27 * (lift - seat), 3.76, 0, 0, 0, 27 * arrival, 0, roll * arrival)
  if (arrival > 0) align(keys, 'ProductMotion', arrival)
  focus.copy(keys.point('Companion_iPad')).multiplyScalar(.56 + .42 * draw)
  focus.lerp(keys.point('ProductMotion', .045 * (ease(t, 42.1, 47.9) - .5), .005, -.109), arrival)
  return { zoom: (4.44 - .36 * ease(t, 45.3, 47.3)) ** arrival, center: arrival, orbit: -.19 * Math.sin(Math.PI * ease(t, 46.6, 51.84)) }
}
