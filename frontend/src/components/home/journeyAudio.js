import { Euler, Group, Quaternion } from 'three'
import { ease } from './journeyTimeline.js'

// 保留 GLB 的出盒轨道，在左耳外加一层仅用于出盒后展示的变换。
export function clipPivot(model) {
  const ear = model.getObjectByName('Earbud_L')
  const pivot = new Group()
  ear.parent.add(pivot)
  pivot.add(ear)
  const upright = new Quaternion().setFromEuler(
    new Euler(0, Math.atan2(3.04, 13.15), Math.PI / 2, 'ZYX')
  )
  return (lift = 0, turn = 0) => {
    pivot.quaternion.identity()
    pivot.position.set(-.024 * lift, .036 * lift, .029 * lift)
    if (turn === 0) return
    // 旋转中心跟随耳机，抵消其局部原点相对充电盒的偏置。
    const inverse = ear.quaternion.clone().invert()
    const tilt = new Quaternion().setFromEuler(new Euler(1.12 * turn, 0, 0))
    pivot.quaternion.slerp(tilt.multiply(upright).multiply(inverse), turn)
    pivot.position.add(ear.position).sub(ear.position.clone().applyQuaternion(pivot.quaternion))
  }
}

export function audioPass({ air, buds, clip }, t, focus, aspect) {
  const s = (a, b) => ease(t, a, b)
  const incoming = 1 - s(66.93, 69.65)
  const first = s(70.46, 74.07), second = s(74.26, 77.82)
  const rise = s(67.62, 71.42), open = s(71.42, 74.85), release = s(74.85, 77.68)
  const lift = s(77.68, 79.52), turn = s(78.16, 80.22)
  const macro = s(78.26, 80.6)

  // 三个展位逐层后退。第一段从白色盒盖上方越过，第二段从深色盒身下方绕向夹耳。
  const span = Math.max(1.49, Math.min(2.33, aspect * 1.03))
  const extra = Math.max(0, aspect - 1.78) * 1.7
  const over = Math.sin(Math.PI * first), under = Math.sin(Math.PI * second)
  const lead = .33 * over, trail = .33 * under
  const push = s(70.5, 73.48), pull = s(74.2, 77.35)
  air.pose(90 * rise, 16.6, lead - (1.75 + extra) * first ** 4,
    -.21 * rise - .33 * first, .86 * push,
    16 * (1 - incoming) - 8 * rise + 6 * over, 23 * (1 - incoming) - 41 * rise - 28 * push, -8 * (1 - incoming) + 13 * rise + 9 * over)
  buds.pose(90 * open, 15.8, span + 1.5 * (1 - first) ** 3 - lead + trail - (2.18 + extra) * second ** 4,
    .12 + .27 * (1 - first) + .39 * second, -1.16 + .83 * pull,
    15 - 11 * open - 7 * under, -43 + 61 * open + 26 * pull, 14 - 17 * open - 8 * under)
  clip.pose(90 * release, 16, span * 2 + 1.56 * (1 - second) ** 3 - trail,
    -.31 - .12 * (1 - second), -2.32,
    13 * (1 - lift), (30 - 49 * release) * (1 - lift), (9 - 16 * release) * (1 - lift))
  clip.lift(lift, turn)

  focus.set(span * (first + second), .28 * first - .45 * second + .046 * (over - under),
    -1.16 * (first + second))
  focus.lerp(air.point('Case', 0, 0, .0108), incoming)
  // 桥顶坐标来自 Blender 夹桥中心线 t=0 处，光轴落在其正下方。
  focus.lerp(clip.point('Earbud_L', -.00005, -.00558, .00304), s(77.48, 79.18))
  const fly = over + under
  return {
    zoom: (1 - .106 * fly) * 3.22 ** incoming * 22.6 ** macro,
    center: incoming + .88 * fly + s(77.6, 79.85),
    orbit: .09 * over - .24 * under, rise: .16 * over - .135 * under
  }
}

// 两个实物的弧顶分别在夹桥中心线和头梁的 114 mm 高点。
// 沿弧顶移动取景，匹配轮廓时只调整摄影机，不缩放或拉伸单独的零件。
export function matchArch(t, aspect, sweep) {
  const lock = ease(t, 79.24, 80.48) - ease(t, 81.72, 83.98)
  const shift = .34 * (sweep - .5) * lock
  const x = Math.min(.82, Math.abs(sweep - .5) * aspect * .83)
  return { lock, shift, bend: x * x * (.057 + .065 * x * x) }
}

export function headphones(sony, t, focus) {
  const settle = ease(t, 81.69, 86.06)
  const track = Math.sin(Math.PI * settle)
  // 先沿包边退到左侧铰接处，再向右绕至双耳罩。原片的折叠和旋转分别带有缓动。
  const open = Math.max(0, Math.min(1, (t - 83.5) / 5.5))
  const frame = 114 - 87 * open - 27 * ease(t, 89, 93.6)
  sony.pose(frame, 6.15, 0, 0, 0, 3 * track, -16 + 25 * open, -7 * track + 3 * open)
  const rig = sony.model.getObjectByName('ProductMotion')
  const front = new Quaternion().setFromEuler(new Euler(Math.PI / 2, 0, 0))
  const aligned = front.clone().multiply(rig.quaternion.clone().invert()).multiply(front.invert())
  sony.mount.quaternion.slerp(aligned, 1 - settle)
  focus.copy(sony.point('Headband', 0, 0, -.114))
  focus.lerp(sony.point('Fold_L'), .23 * track).multiplyScalar(1 - settle)
  return {
    zoom: 10.82 ** (1 - settle), center: 1 - settle,
    orbit: -.26 * track, rise: .17 * track
  }
}
