<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import * as THREE from 'three'
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js'
import gsap from 'gsap'
import { Aim, Camera, Expand, Fold, Minus, Monitor, Plus, RefreshRight, Switch } from '@element-plus/icons-vue'
import { useModelZoom } from './useModelZoom.js'
import GimbalCamera from './GimbalCamera.vue'
import GlassSurface from '../layout/GlassSurface.vue'
import { buildPhoneModel, disposePhoneModel } from '../../utils/annual/phoneModel.js'
import { loadAnnualGlb } from '../../utils/annual/annualGlb.js'
import { createAwardMotion } from '../../utils/annual/annualMotion.js'
import { loadHarmonyFont } from '../../utils/annual/display/harmonyFonts.js'
import { normalizeAssetUrl } from '../../utils/core/format.js'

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
  replay: { type: Number, default: 0 },
  autoOrbit: { type: Boolean, default: true }
})

const rootRef = ref(null)
const dialRef = ref(null)
const containerRef = ref(null)
const canvasRef = ref(null)
const { zoom, minZoom, maxZoom, stepZoom, applyZoom, onWheel, touchStart, touchMove, touchEnd } = useModelZoom(canvasRef, () => {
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
const trackingViewer = ref(false)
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
const supportsTurn = computed(() => manualFold.value && !!model?.userData.wings?.setOrientation)
const canTurnScreen = computed(() => supportsTurn.value && angles.inner <= 6)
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
const motionLabel = computed(() => {
  if (gimbal.value) return folded.value ? '收回云台' : '升起云台'
  return folded.value ? '展开' : '折叠'
})

let renderer = null
let scene = null
let camera = null
let keyLight = null
let exploreMedia = null
let entrance = null
let entranceStart = 0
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
  // 刻度跟随实际机身角度，翻面和拖动共用一圈 72 格的标尺。
  if (dialRef.value) {
    const shift = (rotation.y * 288 / Math.PI) % 40
    dialRef.value.style.setProperty('--shift', shift + 'px')
  }
  // 绕机身法线转屏，与查看背面的左右翻转、上下俯仰分开。
  const pose = entrance?.pose
  model.rotation.set(
    rotation.x + (pose?.pitch ?? 0),
    rotation.y + (pose?.yaw ?? 0),
    pose?.roll ?? -screenTurn * Math.PI / 2
  )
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
  const roll = Math.abs(entrance?.pose.roll ?? screenTurn * Math.PI / 2)
  const sin = Math.sin(roll)
  const cos = Math.cos(roll)
  const height = modelSize.y * cos + modelSize.x * sin
  const width = modelSize.x * cos + modelSize.y * sin
  const fitHeight = (height + modelSize.z * 0.4) / (2 * Math.tan(fov / 2))
  const fitWidth = Math.max(width, modelSize.z) / (2 * Math.tan(fov / 2) * camera.aspect)
  // 拉折时中板不随包围盒移动，预留机翼朝镜头转动时的空间。
  // 横向展开的机身在窄屏上多用一些宽度，转屏经过长宽临界点时平滑过渡。
  const widthLimit = props.preview ? 0 : THREE.MathUtils.smoothstep(fitWidth / fitHeight, 1, 1.35)
  const framing = THREE.MathUtils.lerp(1.14, 1.07, widthLimit)
  const distance = Math.max(fitHeight, fitWidth) * framing + (manualFold.value ? 0.95 : 0)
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
  if (entrance) {
    const { focus, lift } = entrance.pose
    // 镜头模组位于机身上部，窄屏按画布宽度收紧特写倍率，避免切掉镜圈。
    const closeZoom = Math.max(1, Math.min(2.18, camera.aspect * 2.35))
    camera.position.y = modelSize.y * ((props.phone.showcase === 'ai' ? 0.32 : 0.265) * focus - lift)
    camera.zoom = 1 + (closeZoom - 1) * focus - Math.abs(lift) * 1.65
    camera.updateProjectionMatrix()
  } else if (cameraOpen.value) {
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

  keyLight = new THREE.DirectionalLight(0xffffff, 2.1)
  keyLight.position.set(4.5, 6, 8)
  scene.add(keyLight)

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

function applyEntrance() {
  const { pose } = entrance
  if (manualFold.value) {
    angles.inner = pose.inner
    angles.outer = pose.outer
    applyWingPose()
  }
  keyLight.position.x = pose.keyX
  applyRotation()
  applyCamera()
}

// 预加载的相邻页只摆好首帧。切回、重播或改变动态偏好时，从同一机位重新取景。
function resetPreview() {
  if (!props.preview || !imported.value || !model) return
  entrance?.timeline.kill()
  entrance = null
  const animate = !reducedMotion
  // 从探索返回后重播时，先清除手动转屏与折叠进度，避免两条动画同时控制铰链。
  if (manualFold.value) {
    wingMotion = null
    folded.value = false
    turnTarget.value = screenTurn = 0
    model.userData.wings.setOrientation?.(0)
  }
  rotation.x = target.x = props.phone.model.pitch ?? BASE_PITCH
  rotation.y = target.y = props.phone.model.yaw
  keyLight.position.x = 4.5
  applyRotation()
  if (panAvailable.value) {
    gimbalTurn = null
    pendingLensTurn = false
    model.userData.gimbal.park(0, true)
    foldProgress = 0
    foldTarget = animate ? 1 : 0
    autoPan.value = animate
    applyFold()
  } else if (animate) {
    entrance = createAwardMotion(props.phone)
    applyEntrance()
  } else {
    if (manualFold.value) {
      angles.inner = angles.outer = 0
      applyWingPose()
    }
    applyCamera()
  }
  model.userData.updateHiLight?.(false, 0)
  entranceStart = performance.now()
  orbitResumeAt = entranceStart + 1000 * ((entrance?.timeline.duration() ?? model.userData.duration) + 0.85)
  renderFrame()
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
  const ease = reducedMotion ? 1 : 1 - Math.exp(-DAMPING * delta)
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
  const orbiting = canOrbit && !entrance && !drag.active && foldProgress === foldTarget && now >= orbitResumeAt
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
  if (entrance) {
    const { timeline } = entrance
    timeline.time(Math.max(0, now - entranceStart) / 1000)
    applyEntrance()
    if (timeline.progress() === 1) {
      timeline.kill()
      entrance = null
      model.userData.updateHiLight?.(false, 0)
    }
  } else {
    applyRotation()
  }
  if (changingFold) applyFold()
  const backEffect = !reducedMotion && Math.cos(rotation.y) > 0 && model.userData.updateBackEffect?.(delta)
  const showLight = hiLightOn.value || (entrance && props.phone.showcase === 'ai')
  const pulsing = showLight && !!model.userData.updateHiLight && !reducedMotion && Math.cos(rotation.y) > 0
  if (pulsing) model.userData.updateHiLight(true, delta)
  if (head && foldProgress === 1 && foldTarget === 1) {
    if (trackingViewer.value) {
      // 只有用户开启追踪后，镜头才会补偿机身旋转，始终朝向观看者。
      head.trackViewer(camera)
    } else {
      if (pendingLensTurn) {
        pendingLensTurn = false
        head.face(camera, facingSelf.value)
      } else if (!head.turning) {
        facingSelf.value = head.facesViewer(camera)
      }
      if (autoPan.value || head.turning) head.lookAround(delta, reducedMotion)
    }
  }
  renderFrame()
  const needsPan = head && !trackingViewer.value && foldTarget === 1 && (autoPan.value || head.turning)
  if (props.active && (entrance || moving || wingMotion || screenTurn !== turnTarget.value || foldProgress !== foldTarget || canOrbit || needsPan || backEffect || pulsing)) {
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
}

function onKeyDown(event) {
  const delta = KEY_DELTAS[event.key]
  if (!delta) return
  gimbalTurn = null
  event.preventDefault()
  event.stopPropagation()
  target.y += delta[0]
  target.x = THREE.MathUtils.clamp(target.x + delta[1], -MAX_PITCH, MAX_PITCH)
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

function toggleTracking() {
  trackingViewer.value = !trackingViewer.value
  if (trackingViewer.value) {
    autoPan.value = false
    pendingLensTurn = false
    facingSelf.value = true
    startLoop()
  }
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
  if (!self) trackingViewer.value = false
  facingSelf.value = self
  model.userData.gimbal.face(camera, self)
  startLoop()
}

function switchGimbalSide() {
  trackingViewer.value = false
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
    trackingViewer.value = false
    autoPan.value = false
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
  trackingViewer.value = false
  autoPan.value = !autoPan.value
  if (props.active) startLoop()
}

function onMotionPreference(event) {
  reducedMotion = event.matches
  if (reducedMotion) {
    autoPan.value = false
    transfer?.progress(1)
  }
  if (!initializing.value) resetPreview()
  if (props.active) startLoop()
}

function enterExplore() {
  exploreMedia = gsap.matchMedia()
  exploreMedia.add('(prefers-reduced-motion: no-preference)', () => {
    // 入场转动沿用模型阻尼，用户随时可以拖动接管。
    rotation.y -= 0.26
    startLoop()
    gsap.timeline({ defaults: { ease: 'power3.out', clearProps: 'opacity,transform' } })
      .from(canvasRef.value, { opacity: 0, duration: 0.45 })
      .from('.tool-panel', { opacity: 0, y: 14, duration: 0.42 }, 0.08)
      .from('.model-hint', { opacity: 0, y: 6, duration: 0.35 }, 0.19)
  }, rootRef.value)
}

// 跨页面只移动同一个模型。用投影高度和机距换算比例，避免宽画布换成窄画布时机身变形。
let transfer
watch(() => props.preview, async preview => {
  if (initializing.value || failed.value || !props.active) return
  const stage = containerRef.value
  const from = stage.getBoundingClientRect()
  // 镜头特写和双指缩放都会偏离画布中心，转场从机身原点的实际投影出发。
  const origin = new THREE.Vector3().project(camera)
  const oldScale = from.height * camera.zoom / camera.position.z
  const roll = entrance?.pose.roll ?? 0
  const closeUp = entrance?.pose.focus > 0 || (gimbal.value && foldProgress > 0 && foldProgress < 1)
  transfer?.revert()
  exploreMedia?.revert()
  touchEnd()
  endDrag()
  autoPan.value = false
  if (preview) {
    cameraOpen.value = false
    trackingViewer.value = false
    orbitResumeAt = performance.now() + ORBIT_RESUME_DELAY
    stepZoom(0, true)
  } else {
    // 若在展示动画中途进入，保留该帧的朝向，交给原有阻尼平滑回正。
    if (entrance) {
      rotation.x = model.rotation.x
      rotation.y = model.rotation.y
      entrance.timeline.kill()
      entrance = null
      applyRotation()
      keyLight.position.x = 4.5
      model.userData.updateHiLight?.(hiLightOn.value, 0)
      if (manualFold.value) {
        folded.value = false
        wingMotion = nextWing()
      }
    }
    if (gimbal.value) folded.value = foldTarget === 1
  }
  await nextTick()
  if (disposed || props.preview !== preview) return
  if (cameraDialog.value) resizeObserver?.observe(cameraDialog.value)
  fitCamera()
  startLoop()
  if (reducedMotion || !from.height) return
  const to = stage.getBoundingClientRect()
  if (!to.height) return
  const scale = oldScale * camera.position.z / (to.height * camera.zoom)
  const destination = new THREE.Vector3().project(camera)
  transfer = gsap.timeline({ defaults: { ease: 'power3.inOut', clearProps: 'transform,opacity' } })
  transfer.from(stage, {
    x: from.left + from.width * (1 + origin.x) / 2 - to.left - to.width * (1 + scale * destination.x) / 2,
    y: from.top + from.height * (1 - origin.y) / 2 - to.top - to.height * (1 - scale * destination.y) / 2,
    rotation: -THREE.MathUtils.radToDeg(roll),
    scale, duration: 0.62
  })
  if (!preview) {
    // 特写原本在专题画布底部渐隐，等文案淡出后再展露下半段机身。
    if (closeUp) {
      const bounds = rootRef.value.getBoundingClientRect()
      const edge = from.bottom - bounds.top
      transfer.fromTo(rootRef.value, {
        maskImage: `linear-gradient(black ${edge - from.height * 0.06}px, transparent ${edge}px)`
      }, {
        maskImage: `linear-gradient(black ${bounds.height}px, transparent ${bounds.height + 1}px)`,
        duration: 0.46, clearProps: 'maskImage'
      }, 0)
    }
    transfer.from(rootRef.value.querySelector('.control-dock'), {
      y: 22, opacity: 0, duration: 0.36, ease: 'power2.out'
    }, 0.31)
  }
})

function cleanupScene() {
  transfer?.revert()
  exploreMedia?.revert()
  stopLoop()
  entrance?.timeline.kill()
  entrance = null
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
    if (disposed) return
    initializing.value = false
    await nextTick()
    if (disposed) return
    resizeObserver = new ResizeObserver(() => fitCamera())
    if (containerRef.value) resizeObserver.observe(containerRef.value)
    if (cameraDialog.value) resizeObserver.observe(cameraDialog.value)
    fitCamera()
    if (props.preview) resetPreview()
    else enterExplore()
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

watch([() => props.active, () => props.replay], ([active]) => {
  if (initializing.value) return
  if (active) {
    if (imported.value) orbitResumeAt = performance.now() + 2800
    resetPreview()
    startLoop()
  } else {
    cameraOpen.value = false
    touchEnd()
    endDrag()
    stopLoop()
    resetPreview()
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
    cameraDialog.value?.close()
    deviceTarget.set(0, 0, 0)
    deviceOffset.set(0, 0, 0)
    model.userData.gimbal.applyOrientation(deviceOffset, facingSelf.value)
    applyRotation()
    pendingLensTurn = !trackingViewer.value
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
    ref="rootRef"
    class="phone-model"
    :inert="preview"
    :class="{ 'with-controls': !preview }"
  >
    <div ref="containerRef" class="model-stage">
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
      <button
        v-if="!preview && panAvailable && folded"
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
    </div>
    <div v-if="!preview && !initializing && !failed" class="control-dock">
      <div class="model-hint" aria-hidden="true">
        <span ref="dialRef" class="rotation-dial"></span>
        <p v-if="zoom !== 1 && !dragging">点击缩放比例恢复原始大小</p>
        <p v-else-if="manualFold">{{ foldHint }}<span v-if="canTurnScreen" class="turn-hint">，Shift + 上下拖动转屏</span></p>
        <p v-else class="zoom-hint">
          拖动旋转，<span>滚轮</span><span>双指</span>缩放
        </p>
      </div>
      <div class="tool-panel">
        <GlassSurface wide />
        <div v-if="manualFold" class="wing-controls">
          <label v-for="(label, wing) in wingLabels" :key="wing">
            {{ label }}
            <input
              type="range" min="0" max="180" step="1"
              :aria-label="label + '折叠角度'"
              :aria-valuetext="Math.round(angles[wing]) + ' 度'"
              :value="Math.round(angles[wing])"
              :style="{ '--progress': angles[wing] / 1.8 + '%' }"
              @input="onWingInput(wing, $event)"
            >
            <span>{{ Math.round(angles[wing]) }}°</span>
          </label>
        </div>
        <div class="tool-row" :class="{ 'gimbal-tools': panAvailable }">
          <div class="zoom-tools" role="group" aria-label="缩放模型">
            <button type="button" :disabled="zoom <= minZoom" aria-label="缩小" @click="stepZoom(-0.2, reducedMotion)">
              <el-icon><Minus /></el-icon>
            </button>
            <button
              type="button"
              class="zoom-reset"
              title="恢复原始大小"
              :aria-label="`当前缩放 ${Math.round(zoom * 100)}%，恢复原始大小`"
              @click="stepZoom(0, reducedMotion)"
            >
              {{ Math.round(zoom * 100) }}%
            </button>
            <button type="button" :disabled="zoom >= maxZoom" aria-label="放大" @click="stepZoom(0.2, reducedMotion)">
              <el-icon><Plus /></el-icon>
            </button>
          </div>
          <button
            v-if="panAvailable && folded"
            class="tracking-toggle"
            type="button"
            aria-label="追踪"
            :aria-pressed="trackingViewer"
            title="旋转机身时让镜头始终朝向自己"
            @click="toggleTracking"
          >
            <el-icon><Aim /></el-icon>{{ trackingViewer ? '停止追踪' : '追踪' }}
          </button>
          <div class="model-controls">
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
            <button type="button" class="fold-toggle flip" @click="turnAround">
              <el-icon><RefreshRight /></el-icon>翻面
            </button>
            <button v-if="manualFold && model?.userData.wings?.setDesktop" type="button" class="fold-toggle" :disabled="desktopLoading" @click="toggleDesktop">
              <el-icon><Monitor /></el-icon>{{ desktopLoading ? '加载中' : desktopVisible ? '锁屏' : '桌面' }}
            </button>
            <button
              v-if="imported && model?.userData.updateHiLight"
              type="button" class="fold-toggle hilight-toggle"
              :aria-pressed="hiLightOn"
              @click="toggleHiLight"
            >
              HiLight 通知灯
            </button>
            <button
              v-if="supportsTurn" type="button" class="fold-toggle"
              :disabled="!canTurnScreen" :title="canTurnScreen ? undefined : '展开机身后可转屏'"
              @click="turnScreen"
            >
              <el-icon><Switch /></el-icon>{{ portrait ? '转为横屏' : '转为竖屏' }}
            </button>
            <button
              v-if="foldable || gimbal"
              type="button"
              class="fold-toggle primary"
              :aria-pressed="folded"
              @click="toggleFold"
            >
              <el-icon><Camera v-if="gimbal" /><Expand v-else-if="folded" /><Fold v-else /></el-icon>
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
        </div>
      </div>
    </div>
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

.with-controls {
  container-type: inline-size;
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr) auto;
}

.model-stage {
  position: relative;
  min-inline-size: 0;
  min-block-size: 0;
  block-size: 100%;
}

.with-controls .model-canvas {
  touch-action: none;
}

.control-dock {
  justify-self: center;
  min-inline-size: 0;
  max-inline-size: 100%;
  padding-top: 0.5rem;
  font-size: 0.875rem;
  font-variant-numeric: tabular-nums;
}

.model-hint {
  display: grid;
  justify-items: center;
  gap: 0.5rem;
  margin-bottom: 1rem;
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.model-hint p {
  margin: 0;
}

.control-dock:has(.wing-controls) {
  inline-size: min(100%, 31rem);
}

.rotation-dial {
  position: relative;
  inline-size: min(17rem, 72cqw);
  block-size: 1.125rem;
  background:
    repeating-linear-gradient(to right, currentColor 0 1px, transparent 1px 40px) 0 100% / 100% 0.75rem repeat-x,
    repeating-linear-gradient(to right, currentColor 0 1px, transparent 1px 8px) 0 100% / 100% 0.375rem repeat-x;
  background-position-x: calc(50% + 20px + var(--shift, 0px));
  background-size: 40px 0.75rem, 8px 0.375rem;
  color: color-mix(in srgb, var(--text-primary) 48%, transparent);
  mask-image: linear-gradient(90deg, transparent, black 40% 60%, transparent);
}

.rotation-dial::after {
  content: '';
  position: absolute;
  left: 50%;
  height: 100%;
  width: 3px;
  border-radius: 2px;
  background: var(--tone);
}

.zoom-hint span:last-child {
  display: none;
}

.tool-panel {
  position: relative;
  isolation: isolate;
  padding: 0.5625rem;
}

.wing-controls {
  display: flex;
  gap: 1.5rem;
  padding: 0 0.75rem 0.35rem;
  margin-bottom: 0.5rem;
  border-bottom: 1px solid var(--rule);
}

.wing-controls label {
  flex: 1;
  display: flex;
  align-items: center;
  gap: 0.6rem;
  white-space: nowrap;
  min-inline-size: 0;
}

.wing-controls span {
  min-inline-size: 4ch;
  text-align: end;
  color: var(--tone);
  font-weight: 600;
}

.wing-controls input {
  flex: 1;
  min-inline-size: 0;
  height: 2.5rem;
  margin: 0;
  appearance: none;
  background: linear-gradient(to right, var(--tone) var(--progress), var(--rule) var(--progress)) center / 100% 4px no-repeat;
  cursor: ew-resize;
}

.wing-controls input::-webkit-slider-thumb {
  appearance: none;
  background: var(--tone);
  height: 1.125rem;
  width: 1.125rem;
  border-radius: 50%;
  border: 2px solid var(--surface);
  box-shadow: 0 0 0 1px var(--rule), 0 2px 4px #0002;
}

.wing-controls input::-moz-range-thumb {
  background: var(--tone);
  border: 2px solid var(--surface);
  border-radius: 50%;
}

.tool-row,
.model-controls,
.zoom-tools,
.finish-options {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 0.25rem;
}

.tool-row {
  flex-wrap: wrap;
  gap: 0.5rem 0.75rem;
}

.tool-row button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.4rem;
  min-block-size: 2.75rem;
  white-space: nowrap;
  cursor: pointer;
  padding-inline: 0.95rem;
  border: 0;
  border-radius: 1rem;
  color: var(--text-primary);
  background: transparent;
  font: inherit;
  font-weight: 550;
  transition: background-color 180ms, transform 150ms;
}

.tool-row .el-icon {
  font-size: 1.1rem;
}

.zoom-tools {
  gap: 0;
  border-radius: 1.125rem;
  background: color-mix(in srgb, var(--text-primary) 7%, transparent);
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--text-primary) 8%, transparent);
}

.zoom-tools button {
  min-inline-size: 2.75rem;
  padding-inline: 0.3rem;
}

.zoom-tools .zoom-reset {
  min-inline-size: 3.6rem;
  font-variant-numeric: tabular-nums;
}

.tool-row button:disabled {
  opacity: 0.4;
  cursor: default;
}

.tool-row .primary,
.tool-row .flip:only-child {
  background: var(--text-primary);
  color: var(--surface);
  padding-inline: 1.3rem;
}

@media (hover: hover) {
  .tool-row button:enabled:hover {
    background: var(--rule);
    color: var(--text-primary);
  }

  .tool-row .primary:enabled:hover,
  .tool-row .flip:only-child:hover {
    background: var(--tone);
    color: var(--surface);
  }
}

.tool-row button:enabled:active {
  transform: scale(0.95);
}

.finish-options span,
.hilight-toggle::before {
  inline-size: 1.1rem;
  block-size: 1.1rem;
  border-radius: 50%;
  box-shadow: inset 0 0 0 1px #8885;
}

.hilight-toggle::before {
  content: '';
}

.hilight-toggle[aria-pressed="true"],
.finish-options [aria-pressed="true"] {
  box-shadow: inset 0 0 0 1px var(--text-primary);
}

.hilight-toggle[aria-pressed="true"]::before {
  background: linear-gradient(155deg, #ffce58 8%, #31dbeb 40%, #5c69ff 66%, #dc52c2);
}

@media (pointer: coarse) {
  .turn-hint,
  .zoom-hint span:first-child {
    display: none;
  }

  .zoom-hint span:last-child {
    display: inline;
  }
}

@container (max-width: 36rem) {
  .control-dock {
    font-size: 0.8125rem;
  }

  .tool-row button {
    padding-inline: 0.55rem;
    gap: 0.25rem;
  }

  .wing-controls {
    gap: 0.75rem;
    padding-inline: 0.35rem;
  }

  .wing-controls label {
    gap: 0.35rem;
  }
}

.tool-row .tracking-toggle {
  min-inline-size: 7rem;
  box-shadow: inset 0 0 0 1px var(--rule);
}

.tool-row .tracking-toggle[aria-pressed="true"],
.tool-row .tracking-toggle[aria-pressed="true"]:enabled:hover {
  background: var(--tone);
  color: var(--surface);
}

@container (max-width: 44rem) {
  .gimbal-tools {
    display: grid;
    grid-template-columns: auto auto;
    inline-size: min(25rem, 96cqw - 1.2rem);
    justify-items: center;
  }

  .gimbal-tools .model-controls,
  .gimbal-tools:not(:has(.tracking-toggle)) .zoom-tools {
    grid-column: 1 / -1;
  }
}

@container (max-width: 27rem) {
  .tool-row button,
  .tool-row .primary {
    padding-inline: 0.45rem;
  }

  .tool-row {
    column-gap: 0.45rem;
  }

  .model-controls:has(> :nth-child(3)) .fold-toggle:not(.primary) .el-icon,
  .model-controls:has(> :nth-child(4)) .el-icon {
    display: none;
  }
}

@container (max-width: 22rem) {
  .model-controls:has(> :nth-child(3)) .el-icon {
    display: none;
  }

  .zoom-tools button {
    min-inline-size: 2.5rem;
  }

  .zoom-tools .zoom-reset {
    min-inline-size: 3.25rem;
  }
}

@media (max-height: 38rem) {
  .rotation-dial {
    display: none;
  }

  .model-hint {
    margin-bottom: 0.4rem;
  }

  .wing-controls {
    margin-bottom: 0.2rem;
    padding-bottom: 0.1rem;
  }
}

@media (max-height: 28rem) {
  .model-hint {
    display: none;
  }

  .control-dock {
    padding-top: 0;
  }
}

@media (prefers-reduced-motion: reduce) {
  .model-loader {
    animation: none;
  }

  .tool-row button {
    transition: none;
  }

  .tool-row button:enabled:active {
    transform: none;
  }
}
</style>
