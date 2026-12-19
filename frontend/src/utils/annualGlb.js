import { AnimationMixer, Box3, Group, LoopOnce, MathUtils, Raycaster, Vector3 } from 'three'
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js'
import { createMateXtDisplay } from './mateXtDisplay.js'
import { createFoldDisplay } from './foldDisplay.js'
import { bindFoldCreases } from './foldCrease.js'
import { createPhoneDisplay } from './phoneDisplay.js'
import { clockFont, loadHarmonyFont } from './harmonyFonts.js'

// 横向大折叠的左页和竖向小折叠的上盖可拖动，另一半保留给整机旋转。
async function createPairControls(scene, phone) {
  const panel = scene.getObjectByName('FoldingPanel')
  const hinge = scene.getObjectByName('Hinge')
  if (!panel || !hinge) return null
  const axis = phone.form.axis
  const vertical = axis === 'y'
  const rotationAxis = vertical ? 'x' : 'y'
  const span = new Box3().setFromObject(scene).getSize(new Vector3())[axis]
  const ray = new Raycaster()
  const { updateDisplay, setOrientation } = await createFoldDisplay(scene, phone)
  const updateCrease = bindFoldCreases(scene, axis, hinge)
  updateDisplay(0)
  return {
    setOrientation,
    updateClock(now) {
      return updateDisplay(Math.abs(MathUtils.radToDeg(panel.rotation[rotationAxis])), now)
    },
    pick(pointer, camera) {
      ray.setFromCamera(pointer, camera)
      const [hit] = ray.intersectObject(scene)
      for (let part = hit?.object; part; part = part.parent) {
        if (part === panel || part === hinge) return 'inner'
      }
      return null
    },
    pose(degrees) {
      updateCrease(degrees)
      updateDisplay(degrees)
      const angle = MathUtils.degToRad(degrees) * (vertical ? -1 : 1)
      panel.rotation[rotationAxis] = angle
      hinge.rotation[rotationAxis] = angle / 2
      // 随闭合程度将剩余半屏移到中心，不改变镜头焦距。
      panel.parent.position[axis] = span * (1 - Math.cos(angle)) / 8
    }
  }
}

// 以中板为基准识别铰链，翻到内屏后仍然操作按下时选中的实体机翼。
async function createWingControls(scene) {
  const inner = scene.getObjectByName('InnerJoint')
  const outer = scene.getObjectByName('OuterJoint')
  if (!inner || !outer) return null
  const spines = inner.parent.children.filter(node => node.name.startsWith('Spine'))
    .sort((a, b) => a.position.x - b.position.x)
  const bridge = spines[1]?.children.find(node => node.name.startsWith('Telescopic'))
  if (spines.length !== 2 || !bridge) return null
  await loadHarmonyFont(clockFont)
  const updateDisplay = createMateXtDisplay(scene)
  const updateCrease = bindFoldCreases(scene, 'x', spines[0], spines[1])
  let desktop = false
  function updateClock(now) {
    return updateDisplay?.(-MathUtils.radToDeg(inner.rotation.y), MathUtils.radToDeg(outer.rotation.y), now, desktop)
  }
  updateClock()
  const ray = new Raycaster()
  return {
    updateClock,
    setDesktop: updateDisplay && (enabled => {
      desktop = enabled
      updateClock()
    }),
    pick(pointer, camera) {
      ray.setFromCamera(pointer, camera)
      const [hit] = ray.intersectObject(scene)
      for (let part = hit?.object; part; part = part.parent) {
        if (part === inner || part === spines[0]) return 'inner'
        if (part === outer || part === spines[1]) return 'outer'
      }
      return null
    },
    pose(innerAngle, outerAngle) {
      updateCrease(innerAngle, outerAngle)
      updateDisplay?.(innerAngle, outerAngle, undefined, desktop)
      inner.rotation.y = -innerAngle * Math.PI / 180
      outer.rotation.y = outerAngle * Math.PI / 180
      // 护盖沿两面板的角平分线回转，外轴还需收回 2.53 mm 的伸缩行程。
      spines[0].rotation.y = inner.rotation.y / 2
      spines[1].rotation.y = outer.rotation.y / 2
      // 外翼越过直角后再回收护盖，避免半折时穿过柔性屏。
      bridge.position.z = -0.00253 * MathUtils.smoothstep(outerAngle, 90, 180)
    }
  }
}

// 展开动画与日常扫视使用不同关节，切换朝向时不覆盖折臂的动画轨道。
function createGimbal(head, tilt) {
  let move = null
  let rest = 0
  let center = 0
  let centerPitch = 0
  const rotation = new Vector3()
  const pod = tilt.getObjectByName('CameraPod')
  const shell = tilt.getObjectByName('Pod')
  const shellY = shell.position.y
  const viewer = new Vector3()
  const lens = new Vector3()
  const up = new Vector3(0, 1, 0)
  const sweepAxis = new Vector3()
  function aim(pitch, yaw) {
    rotation.set(pitch, yaw, 0)
    // 翻起后底座的局部竖轴朝下，肘轴把镜头座的局部竖轴转到了水平方向。
    head.rotation.y = -yaw
    tilt.rotation.y = pitch
  }
  function viewerFromBase(camera) {
    head.parent.worldToLocal(camera.getWorldPosition(viewer)).sub(head.position)
    return viewer
  }
  function setViewCenter(camera, self) {
    // 在翻起的底座坐标系里，镜头正前方是 -Z。先补偿镜头与转轴的横向偏移，再求俯仰角。
    viewerFromBase(camera)
    head.worldToLocal(pod.getWorldPosition(lens))
    const radius = Math.hypot(viewer.x, viewer.z)
    const yaw = Math.atan2(viewer.x, -viewer.z) - Math.asin(MathUtils.clamp(lens.x / radius, -1, 1))
    viewer.applyAxisAngle(up, yaw).sub(lens)
    const pitch = Math.atan2(viewer.y, -viewer.z)
    // “外侧”与观看方向相反，不依赖当前看见的是屏幕还是背板。
    center = self ? yaw : yaw + Math.PI
    centerPitch = self ? pitch : -pitch
  }
  return {
    // 传感器偏转叠加在翻转动画上，不能改写动画的起点或终点。
    applyOrientation(offset, self) {
      const sign = self ? 1 : -1
      head.rotation.y = -(rotation.y + offset.y)
      tilt.rotation.y = rotation.x + sign * offset.x
      shell.rotation.z = sign * offset.z
      // 镜头外壳半长与半宽相差 1.96 mm，转为竖向后仍需贴住侧面的转轴。
      shell.position.y = shellY + 0.00196 * Math.sin(offset.z) ** 2
    },
    facesViewer(camera) {
      // 机身自转时以扫视中心判断方向，避免随机摆头反复改变按钮文字。
      sweepAxis.set(0, Math.sin(centerPitch), -Math.cos(centerPitch)).applyAxisAngle(up, -center)
      return sweepAxis.dot(viewerFromBase(camera)) >= 0
    },
    trackViewer(camera) {
      move = null
      rest = 0
      setViewCenter(camera, true)
      aim(centerPitch, center)
    },
    // 切换前后朝向时沿短弧转动，随机扫视以新朝向为中心。
    face(camera, self) {
      setViewCenter(camera, self)
      const offset = MathUtils.euclideanModulo(rotation.y - center + Math.PI, 2 * Math.PI) - Math.PI
      move = {
        fromYaw: center + offset, fromPitch: rotation.x,
        yaw: center, pitch: centerPitch, elapsed: 0, duration: 0.84, turning: true
      }
      rest = 0
    },
    get turning() {
      return Boolean(move?.turning)
    },
    lookAround(delta, reducedMotion) {
      if (rest > 0) {
        rest -= delta
        return
      }
      if (!move) {
        // 每次选定一个注视点，转角越大耗时越长，避免每帧随机导致镜头抖动。
        const offset = rotation.y - center
        const direction = offset > 0 ? -1 : 1
        const yaw = center + (Math.abs(offset) < 0.25
          ? MathUtils.randFloat(0.42, 1) * (Math.random() < 0.5 ? -1 : 1)
          : MathUtils.randFloat(-0.08, 1) * direction)
        move = {
          fromYaw: rotation.y, fromPitch: rotation.x,
          yaw, pitch: centerPitch + MathUtils.randFloat(-0.28, 0.23),
          elapsed: 0, duration: 0.42 + Math.abs(yaw - rotation.y) * 0.49
        }
      }
      move.elapsed += reducedMotion && move.turning ? move.duration : delta
      const t = MathUtils.smootherstep(move.elapsed, 0, move.duration)
      aim(
        MathUtils.lerp(move.fromPitch, move.pitch, t),
        MathUtils.lerp(move.fromYaw, move.yaw, t)
      )
      if (move.elapsed >= move.duration) {
        rest = move.turning ? 1.6 : MathUtils.randFloat(0.45, 1.65)
        move = null
      }
    },
    park(delta, instant) {
      move = null
      rest = 0
      center = 0
      centerPitch = 0
      const decay = instant ? 0 : Math.exp(-14 * delta)
      aim(rotation.x * decay, Math.atan2(Math.sin(rotation.y), Math.cos(rotation.y)) * decay)
      if (Math.max(Math.abs(rotation.x), Math.abs(rotation.y)) > 0.002) return false
      aim(0, 0)
      return true
    }
  }
}

// WIN2 的扇叶单独旋转。红魔灯带和一加的背板铭文只改变发光强度。
function createBackEffect(scene) {
  const rotor = scene.getObjectByName('TurboRotor')
  const starlight = scene.getObjectByName('Starlight')
  let light
  scene.traverse(({ material }) => {
    if (['PulseRing', 'LiquidLoop', 'StarLight'].includes(material?.name)) light = material
  })
  if (!light && !rotor) return null
  const intensity = light?.emissiveIntensity
  let time = 0
  return delta => {
    if (starlight && !starlight.visible) return false
    time += delta
    if (rotor) rotor.rotation.z = -time * 4.2
    if (light) light.emissiveIntensity = intensity * (1 + 0.45 * Math.sin(time * 2))
    return true
  }
}

// Pixel 的闪光灯和 HiLight 共用一个窗口。只在演示时点亮内嵌的彩色贴图。
function createHiLight(scene) {
  let lamp
  scene.traverse(part => {
    if (part.material?.name === 'HiLight') lamp = part
  })
  if (!lamp) return null
  const { material } = lamp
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

export async function loadAnnualGlb(phone) {
  const url = `${import.meta.env.BASE_URL}models/annual/${phone.slug}.glb`
  const { scene, animations } = await new GLTFLoader().loadAsync(url)
  // 屏幕和镜片由各配色共用，备用外壳在 Blender 中缩小收纳于机身内部。
  const shells = phone.model.finishes?.map(({ node }) => scene.getObjectByName(node))
  const setFinish = shells?.every(Boolean) ? index => {
    shells.forEach((shell, i) => {
      shell.visible = i === index
      shell.scale.setScalar(1)
    })
  } : null
  setFinish?.(0)
  const root = new Group()
  const holder = new Group()
  root.add(holder)
  holder.add(scene)
  const mixer = new AnimationMixer(scene)
  const wings = phone.model.motion === 'fold'
    ? await (phone.form.panels === 2 ? createPairControls(scene, phone) : createWingControls(scene))
    : null
  const head = phone.model.motion === 'gimbal' && scene.getObjectByName('Pan')
  const tilt = head && scene.getObjectByName('Tilt')
  const gimbal = tilt ? createGimbal(head, tilt) : null
  const duration = Math.max(0, ...animations.map(clip => clip.duration))
  // 可手动拉折的机型直接控制关节，其余机型同步播放 Blender 导出的动画。
  const actions = wings ? [] : animations.map(clip => {
    const action = mixer.clipAction(clip)
    action.setLoop(LoopOnce, 1)
    action.clampWhenFinished = true
    action.paused = true
    return action.play()
  })
  const box = new Box3()
  const size = new Vector3()
  const center = new Vector3()
  box.setFromObject(scene).getSize(size)
  scene.scale.multiplyScalar(6.35 / Math.max(size.x, size.y))
  root.userData = {
    motion: phone.model.motion,
    setFinish,
    updateBackEffect: createBackEffect(scene),
    updateHiLight: createHiLight(scene),
    updateClock: wings ? wings.updateClock : await createPhoneDisplay(scene, phone),
    wings,
    gimbal,
    duration,
    setFold(progress) {
      for (const action of actions) action.time = Math.min(action.getClip().duration, duration * progress)
      mixer.update(0)
    },
    recenter() {
      // 在模型自身坐标系取景，避免用户旋转手机时改变缩放比例。
      const rotation = root.quaternion.clone()
      root.quaternion.identity()
      holder.position.set(0, 0, 0)
      root.updateMatrixWorld(true)
      box.setFromObject(scene, true)
      holder.position.copy(box.getCenter(center)).negate()
      root.quaternion.copy(rotation)
      return box.getSize(size)
    },
    release() {
      mixer.stopAllAction()
      mixer.uncacheRoot(scene)
    }
  }
  return root
}
