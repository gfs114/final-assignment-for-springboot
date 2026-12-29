import { Euler, MathUtils, Quaternion, Vector3 } from 'three'

function screenAngle() {
  return MathUtils.degToRad(window.screen.orientation?.angle ?? window.orientation ?? 0)
}

// 只在取景时订阅方向事件，第一帧作为当前握姿的零点。
export function createGimbalOrientation(onChange) {
  const initial = new Quaternion()
  const current = new Quaternion()
  const angles = new Euler()
  const correction = new Quaternion()
  const normal = new Vector3(0, 0, 1)
  let origin = screenAngle()
  let calibrated = false
  let hasHeading = false
  let pitch = 0
  let yaw = 0

  function reset() {
    calibrated = false
    origin = screenAngle()
    pitch = yaw = 0
    onChange(0, 0, 0)
  }

  function orient(event) {
    const { alpha, beta, gamma } = event
    if (!Number.isFinite(beta) || !Number.isFinite(gamma)) return
    const heading = Number.isFinite(alpha)
    // 设备角按 Z、X、Y 顺序组合。比较相对姿态，避免航向跨过 360° 时突然反转。
    angles.set(MathUtils.degToRad(beta), MathUtils.degToRad(gamma),
      heading ? MathUtils.degToRad(alpha) : 0, 'ZXY')
    current.setFromEuler(angles)
    if (!calibrated || heading !== hasHeading) {
      hasHeading = heading
      calibrated = true
      correction.setFromAxisAngle(normal, -screenAngle())
      initial.copy(current).multiply(correction).invert()
      correction.setFromAxisAngle(normal, -origin)
    }
    current.premultiply(initial).multiply(correction)
    angles.setFromQuaternion(current, 'YXZ')
    pitch = MathUtils.clamp(angles.x, -0.52, 0.52)
    yaw = angles.y
    onChange(pitch, yaw, angles.z)
  }

  function rotateScreen() {
    // 浏览器没有连续姿态数据时，仍可根据横竖屏变化旋转镜头。
    onChange(pitch, yaw, screenAngle() - origin)
  }

  function listen(sensorsAllowed) {
    if (sensorsAllowed) window.addEventListener('deviceorientation', orient)
    if (window.screen.orientation?.addEventListener) {
      window.screen.orientation.addEventListener('change', rotateScreen)
    } else {
      window.addEventListener('orientationchange', rotateScreen)
    }
  }

  function stop() {
    window.removeEventListener('deviceorientation', orient)
    window.screen.orientation?.removeEventListener?.('change', rotateScreen)
    window.removeEventListener('orientationchange', rotateScreen)
  }

  return { listen, reset, stop }
}
