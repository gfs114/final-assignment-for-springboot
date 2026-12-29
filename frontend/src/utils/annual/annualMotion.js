import gsap from 'gsap'

// 时间轴只描述相对默认机位的偏移，播放进度由 Three.js 的渲染帧推进。
// 每段最后都回到模型的原始角度和焦距，再交给常规自转。
export function createAwardMotion(phone) {
  const pose = {
    yaw: 0, pitch: 0, roll: 0, focus: 0, lift: 0, keyX: 4.5,
    inner: 0, outer: 0
  }
  const timeline = gsap.timeline({ paused: true, defaults: { ease: 'power2.inOut' } })
  const style = phone.model.motion || phone.showcase

  if (style === 'fold') {
    const triple = phone.form.panels === 3
    const vertical = phone.form.axis === 'y'
    pose.inner = 180
    pose.yaw = vertical ? 0.36 : -0.32
    pose.pitch = vertical ? -0.24 : 0.08
    // 三折屏必须先打开外翼，再打开内翼，避免两个面板同时穿过中板。
    if (triple) {
      pose.outer = 180
      timeline.to(pose, { outer: 0, duration: 1.1 }, 0.45)
    }
    timeline.to(pose, {
      inner: 0, duration: phone.model.openDuration ?? (triple ? 1.55 : 1.45), ease: 'sine.inOut'
    }, triple ? 1.75 : 0.5)
    timeline.to(pose, { yaw: 0, pitch: 0, duration: timeline.duration(), ease: 'sine.inOut' }, 0)
  } else if (style === 'camera' || style === 'ai') {
    pose.focus = 1
    pose.yaw = -phone.model.yaw * 1.9
    timeline.to(pose, { yaw: 0, duration: 2.35, ease: 'sine.inOut' })
      .to(pose, { focus: 0, duration: 1.55 }, 0.8)
  } else if (style === 'gaming' || style === 'cinema') {
    // 横握时游戏机先展示背板，影音机先展示屏幕，再翻回背面。
    const cinema = style === 'cinema'
    pose.roll = cinema ? Math.PI / 2 : -1.18
    pose.yaw = cinema ? Math.PI - phone.model.yaw : 0.48
    pose.keyX = -7
    timeline.to(pose, { roll: 0, yaw: 0, duration: cinema ? 2.15 : 1.45 }, 0.4)
      .to(pose, { keyX: 4.5, duration: 1.65 }, 0.1)
  } else if (style === 'battery') {
    pose.lift = -0.13
    pose.yaw = -0.68
    timeline.to(pose, { lift: 0, yaw: 0, duration: 1.65, ease: 'power2.out' })
  } else if (style === 'speed') {
    pose.yaw = -2.65
    pose.roll = -0.32
    timeline.to(pose, { yaw: 0, roll: 0, duration: 1.2, ease: 'power3.out' }, 0.15)
  } else if (style === 'design') {
    pose.yaw = -0.7
    pose.keyX = -8
    timeline.to(pose, { yaw: 0.86, keyX: 6, duration: 1.7, ease: 'sine.inOut' })
      .to(pose, { yaw: 0, keyX: 4.5, duration: 1.2 })
  } else if (style === 'flagship') {
    pose.pitch = -0.32
    pose.yaw = -1.12
    timeline.to(pose, { yaw: 0, pitch: 0, duration: 1.65, ease: 'power2.out' })
  }
  return { pose, timeline }
}
