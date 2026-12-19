<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import * as THREE from 'three'
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js'
import { Camera, RefreshLeft } from '@element-plus/icons-vue'
import { useModelZoom } from './useModelZoom.js'
import GimbalCamera from './GimbalCamera.vue'
import { buildPhoneModel, disposePhoneModel } from '../../utils/phoneModel.js'
import { loadAnnualGlb } from '../../utils/annualGlb.js'
import { loadHarmonyFont } from '../../utils/harmonyFonts.js'
import { normalizeAssetUrl } from '../../utils/format.js'

const BASE_PITCH = 0.12
const START_YAW = -0.62
const AUTO_ORBIT_SPEED = 0.34
const ORBIT_RESUME_DELAY = 1400
const DRAG_SENSITIVITY = 0.0075
const KEY_STEP = 0.16
const MAX_PITCH = 0.9
const DAMPING = 9
const FOLD_DURATION = 0.85

const KEY_DELTAS = {
  ArrowLeft: [-KEY_STEP, 0],
  ArrowRight: [KEY_STEP, 0],
  ArrowUp: [0, KEY_STEP],
  ArrowDown: [0, -KEY_STEP]
}

const props = defineProps({
  phone: { type: Object, required: true },
  active: { type: Boolean, default: false },
  preview: { type: Boolean, default: false },
  autoOrbit: { type: Boolean, default: true }
})

const containerRef = ref(null)
const canvasRef = ref(null)
const { zoom, resetZoom, applyZoom, onWheel, touchStart, touchMove, touchEnd } = useModelZoom(canvasRef, () => {
  applyCamera()
  startLoop()
})
const initializing = ref(true)
const failed = ref(false)
const dragging = ref(false)
const foldable = ref(false)
const imported = ref(false)
const finishIndex = ref(0)
const hiLightOn = ref(false)
const finishes = computed(() => imported.value && model?.userData.setFinish ? props.phone.model.finishes : null)
const gimbal = ref(false)
const autoPan = ref(false)
const panAvailable = ref(false)
const cameraOpen = ref(false)
const cameraDialog = ref(null)
const cameraLaunch = ref(null)
const facingSelf = ref(true)
const folded = ref(false)
const imageFailed = ref(false)
const manualFold = ref(false)
const desktopVisible = ref(false)
const desktopLoading = ref(false)
const overWing = ref(false)
const angles = reactive({ inner: 0, outer: 0 })
const turnTarget = ref(0)
const canTurnScreen = computed(() => manualFold.value && !!model?.userData.wings?.setOrientation && angles.inner <= 6)
const portrait = computed(() => turnTarget.value >= 0.5)
const singleHinge = computed(() => props.phone.form?.panels === 2)
const verticalFold = computed(() => props.phone.form?.axis === 'y')
const wingLabels = computed(() => singleHinge.value
  ? { inner: verticalFold.value ? '上盖' : '折页' }
  : { inner: '内翼', outer: '外翼' })
const foldHint = computed(() => {
  if (singleHinge.value) {
    if (canTurnScreen.value) return portrait.value ? '上拖下半屏折叠' : '拖左页折叠'
    if (angles.inner > 90) return verticalFold.value ? '向上拖动外屏展开' : '拖动外屏展开'
    return verticalFold.value ? '拖上盖折叠，拖下半部旋转' : '拖折页开合，拖另一侧旋转'
  }
  if (angles.outer > 90) return '先打开外翼，再展开内翼'
  if (angles.outer === 90 && angles.inner < 180) return '合上内翼后，继续折外翼'
  return '拖两翼折叠，拖中间旋转'
})

const imageUrl = computed(() => normalizeAssetUrl(props.phone?.image))
const modelLabel = computed(() => `${props.phone.name} 的 3D 模型，${manualFold.value ? foldHint.value : '可拖动或用方向键旋转观察'}，滚轮或双指缩放`)
const hintText = computed(() => foldable.value ? '拖动旋转，可切换折叠形态' : '拖动 360° 旋转，观察机身细节')
const motionLabel = computed(() => {
  if (gimbal.value) return folded.value ? '收回云台' : '升起云台'
  return folded.value ? '展开' : '折叠'
})

let renderer = null
let scene = null
let camera = null
let model = null
let environmentTarget = null
let resizeObserver = null
let animationFrame = null
let lastFrame = 0
let disposed = false
let reducedMotion = false
let motionQuery = null
let orbitResumeAt = 0
let foldProgress = 0
let foldTarget = 0
let gimbalTurn = null
let pendingLensTurn = false
let trackingViewer = false
let wingMotion = null
let screenTurn = 0
let holdPose = false

const modelSize = new THREE.Vector3(3, 6.35, 0.4)
const cameraFocus = new THREE.Vector3()
const screenPoint = new THREE.Vector3()
const deviceOffset = new THREE.Vector3()
const deviceTarget = new THREE.Vector3()
const rotation = { x: BASE_PITCH, y: START_YAW }
const target = { x: BASE_PITCH, y: START_YAW }
const drag = { active: false, pointerId: null, lastX: 0, lastY: 0, wing: null, degreesPerPixel: 0, turning: false, foldVertically: false }

function applyRotation() {
  if (!model) return
  // 绕机身法线转屏，与查看背面的左右翻转、上下俯仰分开。
  model.rotation.set(rotation.x, rotation.y, -screenTurn * Math.PI / 2)
}

function renderFrame() {
  if (!renderer || !scene || !camera) return
  if (cameraOpen.value) model.userData.gimbal.applyOrientation(deviceOffset, facingSelf.value)
  renderer.render(scene, camera)
  if (panAvailable.value) positionCameraUI()
}

function positionCameraUI() {
  const button = cameraLaunch.value
  if (!button) return
  const front = model.getObjectByName('Front')
  if (!front) return
  // 将 Blender 模型的屏幕坐标投影到画布，取景界面随模型尺寸和视口同步缩放。
  if (cameraOpen.value) {
    const corner = screenPoint.set(-0.03433, 0.073615, 0.004828)
      .applyMatrix4(front.matrixWorld).project(camera)
    const style = cameraDialog.value.style
    style.setProperty('--screen-left', (1 + corner.x) * 50 + '%')
    style.setProperty('--screen-top', (1 - corner.y) * 50 + '%')
    style.setProperty('--screen-width', -corner.x * 100 + '%')
    return
  }
  const side = Math.cos(rotation.y)
  button.hidden = foldProgress !== 1 || Math.abs(side) < 0.42 || drag.active
  if (button.hidden) return
  screenPoint.set(0, side < 0 ? -0.042 : -0.012, side < 0 ? 0.00483 : -0.005)
    .applyMatrix4(front.matrixWorld).project(camera)
  button.style.left = (1 + screenPoint.x) * 50 + '%'
  button.style.top = (1 - screenPoint.y) * 50 + '%'
  // 以屏幕在视口中的实际投影宽度决定是否收起按钮文字。
  const center = screenPoint.x
  screenPoint.set(0.03433, -0.042, 0.00483).applyMatrix4(front.matrixWorld).project(camera)
  button.classList.toggle('compact', side < 0 && Math.abs(screenPoint.x - center) * renderer.domElement.clientWidth < 150)
}

function applyCamera() {
  if (!camera) return
  const fov = THREE.MathUtils.degToRad(camera.fov)
  // 转屏中途对角线最长，按旋转后的外接矩形留出机身四角。
  const sin = Math.sin(screenTurn * Math.PI / 2)
  const cos = Math.cos(screenTurn * Math.PI / 2)
  const height = modelSize.y * cos + modelSize.x * sin
  const width = modelSize.x * cos + modelSize.y * sin
  const fitHeight = (height + modelSize.z * 0.4) / (2 * Math.tan(fov / 2))
  const fitWidth = Math.max(width, modelSize.z) / (2 * Math.tan(fov / 2) * camera.aspect)
  // 拉折时中板不随包围盒移动，预留机翼朝镜头转动时的空间。
  const distance = Math.max(fitHeight, fitWidth) * 1.14 + (manualFold.value ? 0.95 : 0)
  camera.position.set(0, 0, distance)
  let focus = 0
  if (panAvailable.value && !reducedMotion && foldProgress > 0 && foldProgress < 1) {
    // 先看滑盖，再沿翻转轴上移至镜头。使用同一进度，反向收回时取景也能连续倒放。
    focus = THREE.MathUtils.smootherstep(Math.min(foldProgress, 1 - foldProgress), 0, 0.19)
    const lift = THREE.MathUtils.smootherstep(foldProgress, 0.37, 0.62)
    const chassis = model.getObjectByName('Chassis')
    cameraFocus.set(-0.004 * lift, 0.0474 + 0.024 * lift, 0.01)
    chassis.localToWorld(cameraFocus)
    // 特写以机身为参照，避免镜头伸出时模型的包围盒变大，画面跟着忽远忽近。
    const halfHeight = 0.046 / Math.min(1, camera.aspect)
    cameraFocus.z += halfHeight * chassis.matrixWorld.getMaxScaleOnAxis() / Math.tan(fov / 2)
    camera.position.lerp(cameraFocus, focus)
  }
  camera.near = Math.max(0.1, distance - 20)
  camera.far = distance + 30
  if (cameraOpen.value) {
    camera.zoom = 1.1
    camera.clearViewOffset()
  } else {
    applyZoom(camera, fitWidth / distance, fitHeight / distance, focus)
  }
}

function fitCamera() {
  if (!renderer || !camera) return
  const container = cameraOpen.value ? cameraDialog.value : containerRef.value
  if (!container) return
  const width = container.clientWidth
  const height = container.clientHeight
  if (!width || !height) return
  renderer.setSize(width, height, false)
  camera.aspect = width / height
  applyCamera()
  if (cameraOpen.value) {
    model.rotation.set(0, Math.PI, 0)
    if (animationFrame === null) {
      const head = model.userData.gimbal
      head.face(camera, facingSelf.value)
      head.lookAround(0, true)
    }
  }
  renderFrame()
}

function setupScene() {
  const canvas = canvasRef.value
  if (!canvas) throw new Error('缺少 3D 画布')
  renderer = new THREE.WebGLRenderer({
    canvas,
    alpha: true,
    antialias: true,
    powerPreference: 'high-performance'
  })
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2))
  renderer.outputColorSpace = THREE.SRGBColorSpace
  renderer.toneMapping = THREE.ACESFilmicToneMapping
  renderer.toneMappingExposure = 1.04
  renderer.setClearColor(0x000000, 0)

  scene = new THREE.Scene()
  camera = new THREE.PerspectiveCamera(props.phone.model?.fov ?? 30, 1, 0.1, 200)

  const pmrem = new THREE.PMREMGenerator(renderer)
  const room = new RoomEnvironment()
  environmentTarget = pmrem.fromScene(room, 0.04)
  scene.environment = environmentTarget.texture
  pmrem.dispose()
  room.dispose()

  const hemi = new THREE.HemisphereLight(0xffffff, 0x14151a, 1.05)
  scene.add(hemi)

  const key = new THREE.DirectionalLight(0xffffff, 2.1)
  key.position.set(4.5, 6, 8)
  scene.add(key)

  const rim = new THREE.DirectionalLight(
    new THREE.Color(props.phone.palette?.accent || '#ffffff'),
    2.3
  )
  rim.position.set(-6, 2.5, -4)
  scene.add(rim)

  const fill = new THREE.PointLight(0xffffff, 16, 30, 2)
  fill.position.set(-2.5, -2, 6)
  scene.add(fill)
}

async function setupModel() {
  if (props.phone.model) {
    try {
      const loaded = await loadAnnualGlb(props.phone)
      // 快速翻页可能先卸载组件，再收到模型，不能把过期结果挂回场景。
      if (disposed) {
        disposePhoneModel(loaded)
        return
      }
      model = loaded
      imported.value = true
      scene.environmentIntensity = 0.63
      renderer.toneMappingExposure = 0.88
      rotation.x = target.x = props.phone.model.pitch ?? BASE_PITCH
      rotation.y = target.y = props.phone.model.yaw
      orbitResumeAt = performance.now() + 2800
    } catch (error) {
      if (disposed) return
      console.warn('无法加载年度模型，使用原有模型', error)
    }
  }
  if (!model) model = buildPhoneModel(props.phone)
  foldable.value = Boolean(model.userData.foldable || model.userData.motion === 'fold')
  gimbal.value = model.userData.motion === 'gimbal'
  panAvailable.value = Boolean(model.userData.gimbal)
  autoPan.value = !reducedMotion
  manualFold.value = Boolean(model.userData.wings)
  modelSize.copy(model.userData.recenter())
  // 先按展平尺寸取景，展开时镜头不会随活动页突然缩放。
  if (manualFold.value && props.phone.model.startFolded) {
    angles.inner = 180
    folded.value = true
    applyWingPose()
  }
  scene.add(model)
  applyRotation()
}

function applyFold() {
  if (!model) return
  // 云台的启动、停顿、调平已经在 Blender 关键帧中编排，按原时间播放。
  const eased = gimbal.value ? foldProgress : foldProgress * foldProgress * (3 - 2 * foldProgress)
  model.userData.setFold(eased)
  modelSize.copy(model.userData.recenter())
  applyCamera()
}

function applyWingPose() {
  model.userData.wings.pose(angles.inner, angles.outer)
  // 合盖至内屏熄灭后恢复外屏朝向，下次展开直接显示横屏双页。
  if (angles.inner >= 48 && turnTarget.value) turnTarget.value = 0
  // 合盖时放大外屏，页边转向镜头前收回到展开取景。
  const coverZoom = props.phone.model.coverZoom ?? (verticalFold.value ? 1.48 : 1)
  if (coverZoom !== 1) model.scale.setScalar(THREE.MathUtils.lerp(
    1, coverZoom, THREE.MathUtils.smootherstep(angles.inner, 110, 180)
  ))
}

function adjustWing(wing, value) {
  wingMotion = null
  holdPose = true
  // 两翼可同时竖起，越过中板前必须让内翼先收平，展开时按相反顺序。
  const min = wing === 'inner' && angles.outer > 90 ? 180 : 0
  const max = wing === 'outer' && angles.inner < 180 ? 90 : 180
  angles[wing] = THREE.MathUtils.clamp(Math.round(value), min, max)
  folded.value = (singleHinge.value ? angles.inner : angles.outer) > 90
  applyWingPose()
  renderNow()
}

function onWingInput(wing, event) {
  adjustWing(wing, event.target.valueAsNumber)
  // 滑块到达联动限位时，即使角度未变化也要同步滑块位置。
  event.target.value = angles[wing]
}

function nextWing(delay = 0) {
  const end = folded.value ? 180 : 0
  if (angles.inner === end && (singleHinge.value || angles.outer === end)) return null
  const wing = folded.value
    ? (angles.inner < 180 ? 'inner' : 'outer')
    : (angles.outer > 0 ? 'outer' : 'inner')
  const start = angles[wing]
  // 三折屏先慢收内翼，留出时钟换行的时间，外翼接手后再加快。
  const speed = singleHinge.value ? 106 : wing === 'inner' ? 82 : 134
  const duration = !folded.value && props.phone.model.openDuration
    ? props.phone.model.openDuration * start / 180
    : Math.abs(end - start) / speed
  return { wing, start, end, elapsed: -delay, duration: Math.max(0.2, duration) }
}

function advanceWings(delta) {
  const motion = wingMotion
  if (reducedMotion) {
    angles.inner = motion.end
    if (!singleHinge.value) angles.outer = motion.end
    wingMotion = null
  } else {
    motion.elapsed += delta
    if (motion.elapsed < 0) return
    const t = THREE.MathUtils.smoothstep(motion.elapsed, 0, motion.duration)
    const degrees = THREE.MathUtils.lerp(motion.start, motion.end, t)
    angles[motion.wing] = singleHinge.value ? degrees : Math.round(degrees)
    // 内翼合拢后短暂停在双屏形态，反向展开时按相反顺序播放。
    if (t === 1) wingMotion = nextWing(0.48)
  }
  applyWingPose()
}

function renderNow() {
  if (props.active) {
    startLoop()
    return
  }
  rotation.x = target.x
  rotation.y = target.y
  applyRotation()
  renderFrame()
}

function turnScreen() {
  holdPose = true
  turnTarget.value = portrait.value ? 0 : 1
  startLoop()
}

function advanceScreenTurn(delta) {
  if (screenTurn === turnTarget.value) return
  const step = reducedMotion || drag.turning ? 1 : delta / 0.46
  screenTurn = THREE.MathUtils.clamp(turnTarget.value, screenTurn - step, screenTurn + step)
  model.userData.wings.setOrientation(screenTurn)
  applyCamera()
}

function advanceRotation(delta) {
  if (gimbalTurn) {
    gimbalTurn.elapsed += delta
    const t = reducedMotion ? 1 : THREE.MathUtils.smoothstep(gimbalTurn.elapsed, 0, gimbalTurn.duration)
    rotation.x = THREE.MathUtils.lerp(gimbalTurn.x, target.x, t)
    rotation.y = THREE.MathUtils.lerp(gimbalTurn.y, target.y, t)
    if (t === 1) gimbalTurn = null
    return
  }
  const ease = 1 - Math.exp(-DAMPING * delta)
  rotation.x += (target.x - rotation.x) * ease
  rotation.y += (target.y - rotation.y) * ease
}

function tick(now) {
  animationFrame = null
  if (disposed || !renderer) return
  const delta = Math.min(0.05, Math.max(0, (now - lastFrame) / 1000))
  lastFrame = now
  const head = model.userData.gimbal
  // 取景时只有云台跟随设备。小幅抖动不持续重绘，机身和取景框保持对齐。
  if (cameraOpen.value) {
    if (head.turning) head.lookAround(delta, reducedMotion)
    deviceOffset.lerp(deviceTarget, reducedMotion ? 1 : 1 - Math.exp(-16 * delta))
    const settling = deviceOffset.distanceToSquared(deviceTarget) > 0.000001
    if (!settling) deviceOffset.copy(deviceTarget)
    renderFrame()
    if (head.turning || settling) animationFrame = requestAnimationFrame(tick)
    return
  }
  const canOrbit = props.autoOrbit && !holdPose && !reducedMotion
  const orbiting = canOrbit && !drag.active && foldProgress === foldTarget && (props.preview || now >= orbitResumeAt)
  if (orbiting) {
    target.y += AUTO_ORBIT_SPEED * delta * (imported.value ? 0.65 : 1)
  }
  if (wingMotion) advanceWings(delta)
  advanceScreenTurn(delta)
  // 收回之前先让镜头归中，避免斜着穿进背板。升降期间不改变镜头朝向。
  const canRetract = !head || foldTarget === 1 || foldProgress < 1 || head.park(delta, reducedMotion)
  // 机身翻到背面后再推进云台时间轴，翻面期间保持整机取景。
  const changingFold = !gimbalTurn && canRetract && foldProgress !== foldTarget
  if (changingFold) {
    const step = reducedMotion ? 1 : delta / (model.userData.duration || FOLD_DURATION)
    foldProgress = foldTarget > foldProgress
      ? Math.min(foldTarget, foldProgress + step)
      : Math.max(foldTarget, foldProgress - step)
  }
  advanceRotation(delta)
  const remaining = Math.abs(target.x - rotation.x) + Math.abs(target.y - rotation.y)
  const moving = remaining > 0.0001
  if (!moving) Object.assign(rotation, target)
  applyRotation()
  if (changingFold) applyFold()
  const backEffect = !reducedMotion && Math.cos(rotation.y) > 0 && model.userData.updateBackEffect?.(delta)
  const pulsing = hiLightOn.value && !reducedMotion && Math.cos(rotation.y) > 0
  if (pulsing) model.userData.updateHiLight(true, delta)
  if (head && foldProgress === 1 && foldTarget === 1) {
    if (orbiting && !trackingViewer && !pendingLensTurn) facingSelf.value = head.facesViewer(camera)
    // 升起期间也能预选方向，等镜头就位后再按最终视点计算转角。
    if (pendingLensTurn) {
      pendingLensTurn = false
      head.face(camera, facingSelf.value)
    }
    if (trackingViewer) {
      // 按实际渲染的机身姿态跟随，松手后等剩余的旋转基本结束再恢复扫视。
      head.trackViewer(camera)
      if (!drag.active && remaining < 0.01) trackingViewer = false
    } else if (autoPan.value || head.turning) {
      head.lookAround(delta, reducedMotion)
    }
  }
  renderFrame()
  const needsPan = head && !trackingViewer && foldTarget === 1 && (autoPan.value || head.turning)
  if (props.active && (moving || wingMotion || screenTurn !== turnTarget.value || foldProgress !== foldTarget || canOrbit || needsPan || backEffect || pulsing)) {
    animationFrame = requestAnimationFrame(tick)
  }
}

function startLoop() {
  if (disposed || !renderer || !model || animationFrame !== null) return
  lastFrame = performance.now()
  animationFrame = requestAnimationFrame(tick)
}

function stopLoop() {
  if (animationFrame !== null) {
    cancelAnimationFrame(animationFrame)
    animationFrame = null
  }
}

function pickWing(event) {
  const rect = canvasRef.value.getBoundingClientRect()
  const pointer = new THREE.Vector2(
    (event.clientX - rect.left) / rect.width * 2 - 1,
    1 - (event.clientY - rect.top) / rect.height * 2
  )
  return model.userData.wings.pick(pointer, camera)
}

function onPointerDown(event) {
  if (props.preview || cameraOpen.value || event.button !== 0) return
  const canvas = canvasRef.value
  if (!canvas || !model) return
  // 双指接管拖动时仍需捕获两根手指，抬起或取消时由浏览器自动释放。
  if (event.isTrusted) canvas.setPointerCapture(event.pointerId)
  if (event.pointerType === 'touch') {
    if (touchStart(event)) endDrag()
    return
  }
  beginDrag(event)
}

function beginDrag(event) {
  if (drag.active) return
  const canvas = canvasRef.value
  if (gimbalTurn) {
    gimbalTurn = null
    Object.assign(target, rotation)
  }
  drag.turning = canTurnScreen.value && event.shiftKey
  if (drag.turning) {
    holdPose = true
    turnTarget.value = screenTurn
  } else if (manualFold.value) {
    drag.wing = pickWing(event)
    overWing.value = Boolean(drag.wing)
    if (drag.wing) {
      Object.assign(target, rotation)
      // 双折的活动页与三折的外翼同向，翻到背面后左右拖动方向相反。
      const direction = singleHinge.value || drag.wing === 'outer' ? -1 : 1
      const span = verticalFold.value
        ? modelSize.y * camera.projectionMatrix.elements[5] * canvas.clientHeight
        : modelSize.x * camera.projectionMatrix.elements[0] * canvas.clientWidth
      // 竖屏时左页转到了下方。一次拖动期间保持同一方向，即使途中已越过熄屏角度。
      drag.foldVertically = verticalFold.value || portrait.value
      const sign = verticalFold.value ? 1 : portrait.value ? -1 : direction * (Math.cos(rotation.y) < 0 ? -1 : 1)
      drag.degreesPerPixel = sign * 180 / Math.max(80, span * 0.57 / (2 * camera.position.z))
      adjustWing(drag.wing, angles[drag.wing])
      drag.angle = angles[drag.wing]
    }
  }
  drag.active = true
  dragging.value = true
  drag.pointerId = event.pointerId
  drag.lastX = event.clientX
  drag.lastY = event.clientY
  if (panAvailable.value && folded.value) {
    followManualRotation()
    startLoop()
  }
}

function onPointerMove(event) {
  if (event.pointerType === 'touch') touchMove(event, beginDrag)
  if (!drag.active && manualFold.value && event.pointerType === 'mouse') {
    overWing.value = Boolean(pickWing(event))
    return
  }
  if (!drag.active || event.pointerId !== drag.pointerId) return
  const dx = event.clientX - drag.lastX
  const dy = event.clientY - drag.lastY
  drag.lastX = event.clientX
  drag.lastY = event.clientY
  if (drag.turning) {
    turnTarget.value = THREE.MathUtils.clamp(turnTarget.value - dy / (canvasRef.value.clientHeight * 0.38), 0, 1)
    renderNow()
    return
  }
  if (drag.wing) {
    drag.angle += (drag.foldVertically ? dy : dx) * drag.degreesPerPixel
    adjustWing(drag.wing, drag.angle)
    if (Math.round(drag.angle) !== angles[drag.wing]) drag.angle = angles[drag.wing]
    return
  }
  target.y += dx * DRAG_SENSITIVITY
  target.x = THREE.MathUtils.clamp(target.x + dy * DRAG_SENSITIVITY, -MAX_PITCH, MAX_PITCH)
  followManualRotation()
  renderNow()
}

function onPointerEnd(event) {
  if (event.pointerType === 'touch') touchEnd(event)
  endDrag(event)
}

function endDrag(event) {
  if (!drag.active) return
  if (event && event.pointerId !== undefined && event.pointerId !== drag.pointerId) return
  drag.active = false
  if (drag.turning) {
    drag.turning = false
    turnTarget.value = portrait.value ? 1 : 0
    if (props.active) startLoop()
  }
  drag.wing = null
  dragging.value = false
  drag.pointerId = null
  orbitResumeAt = performance.now() + ORBIT_RESUME_DELAY
  if (trackingViewer && props.active) startLoop()
}

function onKeyDown(event) {
  const delta = KEY_DELTAS[event.key]
  if (!delta) return
  gimbalTurn = null
  event.preventDefault()
  event.stopPropagation()
  target.y += delta[0]
  target.x = THREE.MathUtils.clamp(target.x + delta[1], -MAX_PITCH, MAX_PITCH)
  followManualRotation()
  orbitResumeAt = performance.now() + ORBIT_RESUME_DELAY
  renderNow()
}

function selectFinish(index) {
  finishIndex.value = index
  model.userData.setFinish(index)
  orbitResumeAt = performance.now() + 2800
  renderNow()
}

function toggleHiLight() {
  hiLightOn.value = !hiLightOn.value
  model.userData.updateHiLight(hiLightOn.value, 0)
  if (hiLightOn.value && Math.cos(target.y) < 0) turnAround()
  else renderNow()
}

function turnAround() {
  gimbalTurn = null
  const side = Math.round(target.y / Math.PI)
  target.y = (side + 1) * Math.PI
  target.x = 0
  followManualRotation()
  orbitResumeAt = performance.now() + 4500
  if (reducedMotion) Object.assign(rotation, target)
  startLoop()
}

function showGimbalBay() {
  const yaw = props.phone.model.yaw
  target.y = yaw + Math.round((rotation.y - yaw) / (2 * Math.PI)) * 2 * Math.PI
  target.x = BASE_PITCH
  if (reducedMotion) Object.assign(rotation, target)
}

function followManualRotation() {
  if (!panAvailable.value || !folded.value) return
  pendingLensTurn = false
  trackingViewer = true
  facingSelf.value = true
  // 手动转到屏幕一侧时保留自拍视角。
  holdPose = Math.cos(target.y) < 0
}

function syncOrientation(pitch, yaw, roll) {
  if (!cameraOpen.value) return
  // 跨过 ±180° 时仍沿短弧跟随，连续转圈也不会反向绕回。
  const dy = Math.atan2(Math.sin(yaw - deviceTarget.y), Math.cos(yaw - deviceTarget.y))
  const dz = Math.atan2(Math.sin(roll - deviceTarget.z), Math.cos(roll - deviceTarget.z))
  if (Math.hypot(pitch - deviceTarget.x, dy, dz) < 0.004) return
  deviceTarget.set(pitch, deviceTarget.y + dy, deviceTarget.z + dz)
  startLoop()
}

function syncCameraSide(self) {
  if (!cameraOpen.value || facingSelf.value === self) return
  facingSelf.value = self
  model.userData.gimbal.face(camera, self)
  startLoop()
}

function switchGimbalSide() {
  trackingViewer = false
  facingSelf.value = !facingSelf.value
  pendingLensTurn = true
  holdPose = true
  if (foldProgress === 1) Object.assign(target, rotation)
  startLoop()
}

async function toggleDesktop() {
  if (!desktopVisible.value) {
    desktopLoading.value = true
    await loadHarmonyFont()
    desktopLoading.value = false
    if (disposed) return
  }
  desktopVisible.value = !desktopVisible.value
  model.userData.wings.setDesktop(desktopVisible.value)
  renderFrame()
}

function toggleFold() {
  orbitResumeAt = performance.now() + 4200
  if (manualFold.value) {
    folded.value = !folded.value
    const yaw = props.phone.model.yaw
    target.y = yaw + Math.round((rotation.y - yaw) / (2 * Math.PI)) * 2 * Math.PI
    target.x = 0.04
    if (reducedMotion) Object.assign(rotation, target)
    wingMotion = nextWing()
    orbitResumeAt = performance.now() + 5800
    startLoop()
    return
  }
  if (gimbal.value) {
    cameraOpen.value = false
    trackingViewer = false
    pendingLensTurn = false
    facingSelf.value = true
    holdPose = false
    // 升起期间也可预选朝向，中途取消时清掉尚未执行的转向。
    if (foldProgress < 1) model.userData.gimbal?.park(0, true)
    gimbalTurn = null
    if (foldProgress === 0 && folded.value) {
      // 翻面尚未结束就取消升起，停在当前角度。
      Object.assign(target, rotation)
    } else {
      showGimbalBay()
      const angle = Math.max(Math.abs(target.y - rotation.y), Math.abs(target.x - rotation.x))
      if (props.active && !reducedMotion && angle > 0.01 && (foldProgress === 0 || foldProgress === 1)) {
        gimbalTurn = { ...rotation, elapsed: 0, duration: 0.16 + 0.46 * angle / Math.PI }
      }
    }
  }
  folded.value = !folded.value
  foldTarget = folded.value ? 1 : 0
  if (props.active) {
    startLoop()
    return
  }
  foldProgress = foldTarget
  applyFold()
  renderFrame()
}

function togglePan() {
  autoPan.value = !autoPan.value
  if (props.active) startLoop()
}

function onMotionPreference(event) {
  reducedMotion = event.matches
  if (reducedMotion) autoPan.value = false
  if (props.active) startLoop()
}

function cleanupScene() {
  stopLoop()
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  }
  if (model) {
    scene?.remove(model)
    disposePhoneModel(model)
    model = null
  }
  if (environmentTarget) {
    environmentTarget.dispose()
    environmentTarget = null
  }
  if (scene) {
    scene.environment = null
    scene.clear()
    scene = null
  }
  if (renderer) {
    renderer.dispose()
    renderer.forceContextLoss?.()
    renderer = null
  }
  camera = null
}

onMounted(async () => {
  motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)')
  reducedMotion = motionQuery.matches
  motionQuery.addEventListener('change', onMotionPreference)
  try {
    setupScene()
    await setupModel()
    await nextTick()
    if (disposed) return
    resizeObserver = new ResizeObserver(() => fitCamera())
    if (containerRef.value) resizeObserver.observe(containerRef.value)
    if (cameraDialog.value) resizeObserver.observe(cameraDialog.value)
    fitCamera()
    initializing.value = false
    if (props.active) startLoop()
  } catch (error) {
    console.warn('3D 手机模型初始化失败，已回退到产品图', error)
    failed.value = true
    initializing.value = false
    cleanupScene()
  }
})

onBeforeUnmount(() => {
  disposed = true
  motionQuery?.removeEventListener('change', onMotionPreference)
  cleanupScene()
})

// 仅当前展示的模型需要刷新时间。切回前台时立即校准，避免后台定时器延迟。
watch([imported, () => props.active], ([enabled, active], _, onCleanup) => {
  const updateClock = model?.userData.updateClock
  if (!enabled || !active || !updateClock) return
  let timer
  function syncClock() {
    clearTimeout(timer)
    if (disposed || document.hidden) return
    const now = new Date()
    if (updateClock(now)) renderFrame()
    timer = setTimeout(syncClock, 60000 - now.getTime() % 60000)
  }
  syncClock()
  document.addEventListener('visibilitychange', syncClock)
  window.addEventListener('pageshow', syncClock)
  onCleanup(() => {
    clearTimeout(timer)
    document.removeEventListener('visibilitychange', syncClock)
    window.removeEventListener('pageshow', syncClock)
  })
})

watch(() => props.active, (active) => {
  if (active) {
    if (imported.value) orbitResumeAt = performance.now() + 2800
    startLoop()
  } else {
    cameraOpen.value = false
    touchEnd()
    endDrag()
    stopLoop()
  }
})

// 取景期间复用同一块 WebGL 画布，保留用户的机身角度，退出时恢复。
watch(cameraOpen, (open) => {
  stopLoop()
  if (open) {
    touchEnd()
    endDrag()
    cameraDialog.value.showModal()
  } else {
    cameraDialog.value.close()
    deviceTarget.set(0, 0, 0)
    deviceOffset.set(0, 0, 0)
    model.userData.gimbal.applyOrientation(deviceOffset, facingSelf.value)
    applyRotation()
    pendingLensTurn = true
    orbitResumeAt = performance.now() + ORBIT_RESUME_DELAY
    if (props.active) startLoop()
  }
  fitCamera()
}, { flush: 'post' })

watch(() => props.autoOrbit, (enabled) => {
  if (enabled && props.active) {
    holdPose = false
    startLoop()
  }
})
</script>

<template>
  <div
    ref="containerRef"
    class="phone-model"
    :inert="preview"
    :class="{ 'with-controls': !preview && phone.model, 'manual-fold': !preview && manualFold }"
  >
    <dialog
      v-if="!preview && panAvailable"
      ref="cameraDialog"
      class="camera-stage"
      aria-label="云台相机"
      @cancel.prevent="cameraOpen = false"
      @keydown.stop
      @wheel.stop
      @click.self="cameraOpen = false"
    >
      <GimbalCamera
        v-if="cameraOpen"
        :selfie="facingSelf"
        @facing="syncCameraSide"
        @orientation="syncOrientation"
        @close="cameraOpen = false"
      />
    </dialog>
    <Teleport :to="cameraDialog || 'body'" :disabled="!cameraOpen">
      <canvas
        ref="canvasRef"
        class="model-canvas"
        :class="{ 'is-dragging': dragging, 'over-wing': overWing, 'vertical-fold': verticalFold || portrait, 'portrait-fold': portrait }"
        role="img"
        :tabindex="cameraOpen ? -1 : 0"
        :aria-label="modelLabel"
        @pointerdown="onPointerDown"
        @pointermove="onPointerMove"
        @pointerleave="overWing = false"
        @pointerup="onPointerEnd"
        @pointercancel="onPointerEnd"
        @lostpointercapture="onPointerEnd"
        @wheel="!preview && !cameraOpen && model && onWheel($event)"
        @keydown="onKeyDown"
        @dragstart.prevent
      ></canvas>
    </Teleport>
    <div v-if="initializing" class="model-state" aria-hidden="true">
      <span class="model-loader"></span>
      <span>正在构建立体模型</span>
    </div>
    <div v-else-if="failed" class="model-state model-fallback">
      <img
        v-if="imageUrl && !imageFailed"
        :src="imageUrl"
        :alt="`${phone.name} 产品图`"
        @error="imageFailed = true"
      >
      <span v-else>3D 模型暂不可用</span>
    </div>
    <template v-else-if="!preview">
      <button
        v-if="!cameraOpen && zoom !== 1"
        type="button"
        class="zoom-reset"
        title="恢复原始大小"
        :aria-label="`当前缩放 ${Math.round(zoom * 100)}%，恢复原始大小`"
        @click="resetZoom"
      >
        <RefreshLeft aria-hidden="true" />
        {{ Math.round(zoom * 100) }}%
      </button>
      <button
        v-if="panAvailable && folded"
        ref="cameraLaunch"
        hidden
        type="button"
        class="camera-launch"
        aria-label="拍照"
        aria-haspopup="dialog"
        title="使用本机摄像头拍照"
        @click="cameraOpen = true"
      >
        <Camera aria-hidden="true" /><span>拍照</span>
      </button>
      <div v-if="manualFold" class="wing-controls">
        <label v-for="(label, wing) in wingLabels" :key="wing">
          {{ label }}
          <input
            type="range" min="0" max="180" step="1"
            :aria-label="label + '折叠角度'"
            :aria-valuetext="Math.round(angles[wing]) + ' 度'"
            :value="Math.round(angles[wing])"
            @input="onWingInput(wing, $event)"
          >
          <span>{{ Math.round(angles[wing]) }}°</span>
        </label>
      </div>
      <div class="model-controls" :class="{ 'gimbal-controls': panAvailable && folded }">
        <div v-if="finishes" class="finish-options" role="group" aria-label="机身配色">
          <button
            v-for="(finish, index) in finishes"
            :key="finish.node"
            type="button"
            class="fold-toggle"
            :aria-pressed="finishIndex === index"
            @click="selectFinish(index)"
          >
            <span :style="{ background: finish.color }" aria-hidden="true"></span>
            {{ finish.label }}
          </button>
        </div>
        <p v-else-if="!panAvailable || !folded" class="model-hint" aria-hidden="true">
          {{ manualFold ? foldHint : imported ? '拖动旋转' : hintText }}<span v-if="canTurnScreen" class="turn-hint">，Shift + 上下拖动转屏</span>
        </p>
        <button v-if="imported" type="button" class="fold-toggle" @click="turnAround">翻面</button>
        <button v-if="manualFold && model?.userData.wings?.setDesktop" type="button" class="fold-toggle" :disabled="desktopLoading" @click="toggleDesktop">
          {{ desktopLoading ? '加载中' : desktopVisible ? '锁屏' : '桌面' }}
        </button>
        <button
          v-if="imported && model?.userData.updateHiLight"
          type="button" class="fold-toggle hilight-toggle"
          :aria-pressed="hiLightOn"
          @click="toggleHiLight"
        >
          HiLight 通知灯
        </button>
        <button v-if="canTurnScreen" type="button" class="fold-toggle" @click="turnScreen">
          {{ portrait ? '转为横屏' : '转为竖屏' }}
        </button>
        <button
          v-if="foldable || gimbal"
          type="button"
          class="fold-toggle"
          :aria-pressed="folded"
          @click="toggleFold"
        >
          {{ motionLabel }}
        </button>
        <template v-if="panAvailable && folded">
          <button type="button" class="fold-toggle" @click="switchGimbalSide">
            {{ facingSelf ? '朝向外侧' : '朝向自己' }}
          </button>
          <button type="button" class="fold-toggle" @click="togglePan">
            {{ autoPan ? '暂停云台' : '随机转动' }}
          </button>
        </template>
      </div>
    </template>
  </div>
</template>

<style scoped>
.phone-model {
  position: relative;
  inline-size: 100%;
  block-size: 100%;
  min-inline-size: 0;
  min-block-size: 0;
}

.model-canvas {
  display: block;
  inline-size: 100%;
  block-size: 100%;
  cursor: grab;
  touch-action: pan-y;
  user-select: none;
  -webkit-user-select: none;
  outline: none;
}

.zoom-reset {
  position: absolute;
  inset-block-start: 0.5rem;
  inset-inline-end: 0;
  display: flex;
  align-items: center;
  gap: 0.4rem;
  min-block-size: 2.75rem;
  padding-inline: 0.85rem;
  border: 1px solid var(--border-color);
  border-radius: 999px;
  background: color-mix(in srgb, var(--bg-surface) 92%, transparent);
  color: var(--text-primary);
  font: inherit;
  font-size: 0.85rem;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
}

.zoom-reset svg {
  inline-size: 1rem;
}

.with-controls {
  container-type: inline-size;
  block-size: calc(100% - 2.35rem);
  align-self: start;
}

.with-controls .model-controls {
  inset-block-end: -2.25rem;
}

.manual-fold {
  block-size: calc(100% - 4.6rem);
}

.manual-fold .model-controls {
  inset-block-end: -4.45rem;
}

.wing-controls {
  position: absolute;
  inset-inline: 0;
  inset-block-end: -2rem;
  margin-inline: auto;
  inline-size: min(100%, 27rem);
  display: flex;
  gap: 1rem;
  color: var(--text-primary);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.wing-controls label {
  flex: 1;
  display: flex;
  align-items: center;
  gap: 0.45rem;
  white-space: nowrap;
  min-inline-size: 0;
}

.wing-controls input {
  flex: 1;
  min-inline-size: 0;
  margin: 0;
  block-size: 2rem;
  accent-color: #8557a8;
  cursor: ew-resize;
}

.wing-controls span {
  min-inline-size: 4ch;
  text-align: end;
}

@container (max-width: 25rem) {
  .gimbal-controls {
    gap: 0.35rem;
  }
  .gimbal-controls .fold-toggle {
    padding-inline: 0.5rem;
    white-space: nowrap;
  }
}

@container (max-width: 22rem) {
  .manual-fold .fold-toggle {
    padding-inline: 0.55rem;
    white-space: nowrap;
  }
  .manual-fold .model-hint {
    max-inline-size: 12em;
    line-height: 1.25;
  }
}

.model-canvas.is-dragging {
  cursor: grabbing;
}

.camera-stage {
  position: fixed;
  inset: 0;
  margin: auto;
  width: min(100vw, 58dvh);
  height: 100dvh;
  max-width: none;
  max-height: none;
  background: transparent;
  border: 0;
  padding: 0;
  overflow: hidden;
}

.camera-stage::backdrop {
  background: radial-gradient(ellipse at center, #545660ed, #15151bfa);
  backdrop-filter: blur(12px);
}

.camera-stage .model-canvas {
  pointer-events: none;
}

.camera-launch[hidden] {
  display: none;
}

.camera-launch {
  position: absolute;
  transform: translate(-50%, -50%);
  display: inline-flex;
  gap: 0.35rem;
  align-items: center;
  padding: 0.55rem 0.85rem;
  border: 0;
  border-radius: 999px;
  background: #19191ee8;
  color: #eaf8ff;
  box-shadow: 0 0 0 1px #ffffff5c, 0 2px 8px #08081821;
  font: inherit;
  font-size: 0.8125rem;
  cursor: pointer;
}

.camera-launch:hover {
  background: #42424c;
}

.camera-launch.compact {
  padding: 4px;
}

.camera-launch.compact span {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
}

.camera-launch.compact::after {
  content: '';
  position: absolute;
  inset: -9px;
}

.camera-launch svg {
  width: 1.15rem;
  height: 1.15rem;
}

@container (max-width: 22rem) {
  .camera-launch {
    padding: 0.5rem;
    gap: 0.2rem;
    font-size: 0.75rem;
  }
  .camera-launch svg {
    width: 1rem;
    height: 1rem;
  }
}

.model-canvas.over-wing {
  cursor: ew-resize;
}

.model-canvas.over-wing.vertical-fold {
  cursor: ns-resize;
}

.model-canvas.portrait-fold {
  touch-action: none;
}

@container (max-width: 32rem) {
  .turn-hint {
    display: none;
  }
}

.model-canvas:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 4px;
  border-radius: var(--radius-md);
}

.model-state {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 0.75rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  pointer-events: none;
}

.model-loader {
  inline-size: 2rem;
  block-size: 2rem;
  border: 2px solid color-mix(in srgb, var(--text-muted) 30%, transparent);
  border-block-start-color: var(--color-primary);
  border-radius: 50%;
  animation: model-spin 0.9s linear infinite;
}

@keyframes model-spin {
  to {
    transform: rotate(360deg);
  }
}

.model-fallback {
  pointer-events: auto;
}

.model-fallback img {
  inline-size: min(62%, 17rem);
  max-block-size: 78%;
  object-fit: contain;
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  box-shadow: var(--shadow-sm);
}

.model-controls {
  position: absolute;
  inset-inline: 0;
  inset-block-end: 0.25rem;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 0.65rem;
  pointer-events: none;
}

.model-hint {
  margin: 0;
  color: var(--text-muted);
  font-size: var(--text-xs);
  letter-spacing: 0.04em;
  text-align: center;
  pointer-events: none;
}

.fold-toggle {
  pointer-events: auto;
  white-space: nowrap;
  cursor: pointer;
  padding: 0.3rem 0.9rem;
  border: 1px solid var(--border-color);
  border-radius: 999px;
  background: color-mix(in srgb, var(--bg-surface) 88%, transparent);
  color: var(--text-primary);
  font: inherit;
  font-size: var(--text-xs);
  letter-spacing: 0.06em;
  cursor: pointer;
  transition: border-color var(--dur-fast) var(--ease-out), color var(--dur-fast) var(--ease-out);
}

.fold-toggle:hover {
  border-color: var(--color-primary);
  color: var(--color-primary-ink);
}

.finish-options {
  display: flex;
  gap: 0.35rem;
}

.finish-options .fold-toggle {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  padding-inline: 0.55rem;
}

.finish-options span {
  inline-size: 0.85rem;
  block-size: 0.85rem;
  border-radius: 50%;
  box-shadow: inset 0 0 0 1px #0002;
}

.hilight-toggle[aria-pressed="true"],
.finish-options [aria-pressed="true"] {
  border-color: currentColor;
}

.hilight-toggle::before {
  content: '';
  display: inline-block;
  vertical-align: middle;
  width: 0.75em;
  height: 0.75em;
  margin-inline-end: 0.4em;
  border: 1px solid #8887;
  border-radius: 50%;
}

.hilight-toggle[aria-pressed="true"]::before {
  background: linear-gradient(155deg, #ffce58 8%, #31dbeb 40%, #5c69ff 66%, #dc52c2);
}

.fold-toggle:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

@media (prefers-reduced-motion: reduce) {
  .model-loader {
    animation: none;
  }
}

@media (pointer: coarse) {
  .model-hint {
    font-size: 0.75rem;
  }
}
</style>
