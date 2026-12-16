<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as THREE from 'three'
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js'
import { buildPhoneModel, disposePhoneModel } from '../../utils/phoneModel.js'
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
  active: { type: Boolean, default: false }
})

const containerRef = ref(null)
const canvasRef = ref(null)
const initializing = ref(true)
const failed = ref(false)
const dragging = ref(false)
const foldable = ref(false)
const folded = ref(false)
const imageFailed = ref(false)

const imageUrl = computed(() => normalizeAssetUrl(props.phone?.image))
const modelLabel = computed(() => `${props.phone.name} 的 3D 模型，可拖动或用方向键 360° 旋转观察`)
const hintText = computed(() => (
  foldable.value ? '拖动 360° 旋转 · 可切换折叠形态' : '拖动 360° 旋转 · 观察机身细节'
))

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

const modelSize = new THREE.Vector3(3, 6.35, 0.4)
const rotation = { x: BASE_PITCH, y: START_YAW }
const target = { x: BASE_PITCH, y: START_YAW }
const drag = { active: false, pointerId: null, lastX: 0, lastY: 0 }

function applyRotation() {
  if (!model) return
  model.rotation.x = rotation.x
  model.rotation.y = rotation.y
}

function renderFrame() {
  if (!renderer || !scene || !camera) return
  renderer.render(scene, camera)
}

function applyCamera() {
  if (!camera) return
  const fov = THREE.MathUtils.degToRad(camera.fov)
  const fitHeight = (modelSize.y + modelSize.z * 0.4) / (2 * Math.tan(fov / 2))
  const fitWidth = Math.max(modelSize.x, modelSize.z) / (2 * Math.tan(fov / 2) * camera.aspect)
  const distance = Math.max(fitHeight, fitWidth) * 1.14
  camera.position.set(0, 0, distance)
  camera.near = Math.max(0.1, distance - 20)
  camera.far = distance + 30
  camera.updateProjectionMatrix()
}

function fitCamera() {
  if (!renderer || !camera) return
  const container = containerRef.value
  if (!container) return
  const width = container.clientWidth
  const height = container.clientHeight
  if (!width || !height) return
  renderer.setSize(width, height, false)
  camera.aspect = width / height
  applyCamera()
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
  camera = new THREE.PerspectiveCamera(30, 1, 0.1, 200)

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

function setupModel() {
  model = buildPhoneModel(props.phone)
  foldable.value = Boolean(model.userData.foldable)
  modelSize.copy(model.userData.recenter())
  scene.add(model)
  applyRotation()
}

function applyFold() {
  if (!model) return
  const eased = foldProgress * foldProgress * (3 - 2 * foldProgress)
  model.userData.setFold(eased)
  modelSize.copy(model.userData.recenter())
  applyCamera()
}

function renderNow() {
  if (props.active) return
  rotation.x = target.x
  rotation.y = target.y
  applyRotation()
  renderFrame()
}

function tick(now) {
  animationFrame = null
  if (disposed || !renderer) return
  const delta = Math.min(0.05, Math.max(0, (now - lastFrame) / 1000))
  lastFrame = now
  if (!drag.active && !reducedMotion && now >= orbitResumeAt) {
    target.y += AUTO_ORBIT_SPEED * delta
  }
  if (foldProgress !== foldTarget) {
    const step = delta / FOLD_DURATION
    foldProgress = foldTarget > foldProgress
      ? Math.min(foldTarget, foldProgress + step)
      : Math.max(foldTarget, foldProgress - step)
    applyFold()
  }
  const ease = 1 - Math.exp(-DAMPING * delta)
  rotation.x += (target.x - rotation.x) * ease
  rotation.y += (target.y - rotation.y) * ease
  applyRotation()
  renderFrame()
  if (props.active) animationFrame = requestAnimationFrame(tick)
}

function startLoop() {
  if (disposed || !renderer || animationFrame !== null) return
  lastFrame = performance.now()
  animationFrame = requestAnimationFrame(tick)
}

function stopLoop() {
  if (animationFrame !== null) {
    cancelAnimationFrame(animationFrame)
    animationFrame = null
  }
}

function onPointerDown(event) {
  if (event.pointerType === 'mouse' && event.button !== 0) return
  const canvas = canvasRef.value
  if (!canvas) return
  drag.active = true
  dragging.value = true
  drag.pointerId = event.pointerId
  drag.lastX = event.clientX
  drag.lastY = event.clientY
  try {
    canvas.setPointerCapture(event.pointerId)
  } catch {
  }
}

function onPointerMove(event) {
  if (!drag.active || event.pointerId !== drag.pointerId) return
  const dx = event.clientX - drag.lastX
  const dy = event.clientY - drag.lastY
  drag.lastX = event.clientX
  drag.lastY = event.clientY
  target.y += dx * DRAG_SENSITIVITY
  target.x = THREE.MathUtils.clamp(target.x + dy * DRAG_SENSITIVITY, -MAX_PITCH, MAX_PITCH)
  renderNow()
}

function endDrag(event) {
  if (!drag.active) return
  if (event && event.pointerId !== undefined && event.pointerId !== drag.pointerId) return
  const pointerId = drag.pointerId
  drag.active = false
  dragging.value = false
  drag.pointerId = null
  orbitResumeAt = performance.now() + ORBIT_RESUME_DELAY
  const canvas = canvasRef.value
  if (canvas && pointerId !== null) {
    try {
      if (canvas.hasPointerCapture(pointerId)) canvas.releasePointerCapture(pointerId)
    } catch {
    }
  }
}

function onKeyDown(event) {
  const delta = KEY_DELTAS[event.key]
  if (!delta) return
  event.preventDefault()
  event.stopPropagation()
  target.y += delta[0]
  target.x = THREE.MathUtils.clamp(target.x + delta[1], -MAX_PITCH, MAX_PITCH)
  orbitResumeAt = performance.now() + ORBIT_RESUME_DELAY
  renderNow()
}

function toggleFold() {
  folded.value = !folded.value
  foldTarget = folded.value ? 1 : 0
  if (props.active) return
  foldProgress = foldTarget
  applyFold()
  renderFrame()
}

function onMotionPreference(event) {
  reducedMotion = event.matches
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

onMounted(() => {
  motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)')
  reducedMotion = motionQuery.matches
  motionQuery.addEventListener('change', onMotionPreference)
  try {
    setupScene()
    setupModel()
    resizeObserver = new ResizeObserver(() => fitCamera())
    if (containerRef.value) resizeObserver.observe(containerRef.value)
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

watch(() => props.active, (active) => {
  if (active) startLoop()
  else stopLoop()
})
</script>

<template>
  <div ref="containerRef" class="phone-model">
    <canvas
      ref="canvasRef"
      class="model-canvas"
      :class="{ 'is-dragging': dragging }"
      role="img"
      tabindex="0"
      :aria-label="modelLabel"
      @pointerdown="onPointerDown"
      @pointermove="onPointerMove"
      @pointerup="endDrag"
      @pointercancel="endDrag"
      @lostpointercapture="endDrag"
      @keydown="onKeyDown"
      @dragstart.prevent
    ></canvas>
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
    <template v-else>
      <p class="model-hint" aria-hidden="true">{{ hintText }}</p>
      <button
        v-if="foldable"
        type="button"
        class="fold-toggle"
        :aria-pressed="folded"
        @click="toggleFold"
      >
        {{ folded ? '展开' : '折叠' }}
      </button>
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

.model-canvas.is-dragging {
  cursor: grabbing;
}

.model-canvas:focus-visible {
  outline: 2px solid var(--color-primary);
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

.model-hint {
  position: absolute;
  inset-inline: 0;
  inset-block-end: 0.25rem;
  margin: 0;
  color: var(--text-muted);
  font-size: var(--text-xs);
  letter-spacing: 0.04em;
  text-align: center;
  pointer-events: none;
}

.fold-toggle {
  position: absolute;
  inset-block-end: 0.25rem;
  inset-inline-end: 0.5rem;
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
  color: var(--color-primary);
}

.fold-toggle:focus-visible {
  outline: 2px solid var(--color-primary);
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
