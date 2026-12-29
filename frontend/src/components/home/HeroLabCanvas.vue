<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { theme } from '../../utils/core/theme.js'

const props = defineProps({
  active: Boolean,
  enabled: Boolean,
  activeIndex: {
    type: Number,
    default: 0
  }
})

const hostRef = ref(null)
const webglReady = ref(false)

let renderer = null
let scene = null
let camera = null
let pointsMesh = null
let pointsMaterial = null
let gridLines = null
let gridMaterial = null
let rafId = null
let resizeObserver = null
let THREE = null
let loading = false
let unavailable = false
let pointerTargetX = 0
let pointerTargetY = 0
let pointerX = 0
let pointerY = 0
let phaseTarget = 0
let phaseCurrent = 0
let startTime = 0

const finePointerQuery = typeof window !== 'undefined'
  ? window.matchMedia('(hover: hover) and (pointer: fine)')
  : null

// 亮/暗双主题光场配色（严格匹配工业精密实验室色板）
const PALETTE = {
  light: {
    baseColor: '#94a3b8',
    accentColor: '#1d4ed8',
    gridColor: '#cbd5e1',
    gridOpacity: 0.36,
    pointAlpha: 0.56
  },
  dark: {
    baseColor: '#475569',
    accentColor: '#3b82f6',
    gridColor: '#1e293b',
    gridOpacity: 0.42,
    pointAlpha: 0.72
  }
}

const VERTEX_SHADER = `
  uniform float uTime;
  uniform float uPhase;
  uniform vec2 uPointer;
  uniform float uPixelRatio;
  varying float vElevation;
  varying float vFade;

  void main() {
    vec3 pos = position;
    float waveA = sin(pos.x * 0.42 + uTime * 0.55 + uPhase) * 0.24;
    float waveB = cos(pos.z * 0.52 - uTime * 0.38 + uPhase * 0.6) * 0.18;
    float distPointer = length(pos.xz - vec2(uPointer.x * 5.0 + 2.2, uPointer.y * 2.8));
    float ripple = exp(-distPointer * 0.28) * 0.48;
    pos.y += waveA + waveB + ripple;

    vElevation = clamp((pos.y + 0.45) / 1.15, 0.0, 1.0);
    // 边缘径向渐隐，避免生硬截断边界
    float radial = length(vec2(pos.x / 13.5, pos.z / 7.8));
    vFade = smoothstep(1.12, 0.22, radial);

    vec4 mvPosition = modelViewMatrix * vec4(pos, 1.0);
    gl_Position = projectionMatrix * mvPosition;
    float baseSize = mix(2.2, 4.4, vElevation);
    gl_PointSize = baseSize * uPixelRatio * (10.5 / max(1.0, -mvPosition.z));
  }
`

const FRAGMENT_SHADER = `
  uniform vec3 uBaseColor;
  uniform vec3 uAccentColor;
  uniform float uAlpha;
  varying float vElevation;
  varying float vFade;

  void main() {
    vec2 uv = gl_PointCoord - vec2(0.5);
    float d = length(uv);
    if (d > 0.5) discard;
    float circle = smoothstep(0.5, 0.18, d);
    vec3 col = mix(uBaseColor, uAccentColor, smoothstep(0.45, 0.98, vElevation));
    float alpha = circle * vFade * uAlpha * mix(0.55, 1.0, vElevation);
    gl_FragColor = vec4(col, alpha);
  }
`

function applyThemeColors(mode) {
  const palette = mode === 'dark' ? PALETTE.dark : PALETTE.light
  if (pointsMaterial) {
    pointsMaterial.uniforms.uBaseColor.value.set(palette.baseColor)
    pointsMaterial.uniforms.uAccentColor.value.set(palette.accentColor)
    pointsMaterial.uniforms.uAlpha.value = palette.pointAlpha
  }
  if (gridMaterial) {
    gridMaterial.color.set(palette.gridColor)
    gridMaterial.opacity = palette.gridOpacity
  }
}

function stopLoop() {
  if (rafId !== null) {
    window.cancelAnimationFrame(rafId)
    rafId = null
  }
}

function renderFrame(now) {
  if (!renderer || !scene || !camera) return
  if (!props.active || !props.enabled) {
    rafId = null
    return
  }

  const elapsed = (now - startTime) * 0.001
  pointerX += (pointerTargetX - pointerX) * 0.06
  pointerY += (pointerTargetY - pointerY) * 0.06
  phaseCurrent += (phaseTarget - phaseCurrent) * 0.045

  if (pointsMaterial) {
    pointsMaterial.uniforms.uTime.value = elapsed
    pointsMaterial.uniforms.uPhase.value = phaseCurrent
    pointsMaterial.uniforms.uPointer.value.set(pointerX, pointerY)
  }

  camera.position.x = pointerX * 0.55
  camera.position.y = 3.85 - pointerY * 0.32
  camera.lookAt(0.6, -0.35, 0)

  renderer.render(scene, camera)
  rafId = window.requestAnimationFrame(renderFrame)
}

function startLoop() {
  if (rafId !== null || !renderer || !props.active || !props.enabled) return
  rafId = window.requestAnimationFrame(renderFrame)
}

function disposeScene() {
  stopLoop()
  if (pointsMesh) {
    pointsMesh.geometry?.dispose()
    pointsMesh = null
  }
  if (pointsMaterial) {
    pointsMaterial.dispose()
    pointsMaterial = null
  }
  if (gridLines) {
    gridLines.geometry?.dispose()
    gridLines = null
  }
  if (gridMaterial) {
    gridMaterial.dispose()
    gridMaterial = null
  }
  if (renderer) {
    const dom = renderer.domElement
    dom.removeEventListener('webglcontextlost', onContextLost)
    renderer.dispose()
    if (dom && dom.parentNode) dom.parentNode.removeChild(dom)
    renderer = null
  }
  scene = null
  camera = null
  webglReady.value = false
}

// 初始化轻量程序化精密点阵与基准网格（无外部模型或贴图依赖）
function initWebGL() {
  const host = hostRef.value
  if (!host || renderer || !props.enabled || !props.active) return

  const width = host.clientWidth || window.innerWidth
  const height = host.clientHeight || 540
  const pixelRatio = Math.min(window.devicePixelRatio || 1, 1.5)

  const canvas = document.createElement('canvas')
  const context = canvas.getContext('webgl2', { antialias: true, alpha: true, powerPreference: 'low-power' })
  if (!context) {
    unavailable = true
    return
  }
  renderer = new THREE.WebGLRenderer({ canvas, context, alpha: true })
  canvas.addEventListener('webglcontextlost', onContextLost)
  renderer.setPixelRatio(pixelRatio)
  renderer.setSize(width, height, false)
  renderer.domElement.className = 'hero-lab-webgl'
  host.appendChild(renderer.domElement)

  scene = new THREE.Scene()
  camera = new THREE.PerspectiveCamera(42, width / Math.max(1, height), 0.1, 60)
  camera.position.set(0, 3.85, 10.6)
  camera.lookAt(0.6, -0.35, 0)

  // 36 x 22 = 792 顶点的精密采样点阵
  const cols = 36
  const rows = 22
  const spanX = 24
  const spanZ = 13.5
  const positions = new Float32Array(cols * rows * 3)
  let ptr = 0
  for (let r = 0; r < rows; r += 1) {
    const z = (r / (rows - 1) - 0.5) * spanZ
    for (let c = 0; c < cols; c += 1) {
      const x = (c / (cols - 1) - 0.5) * spanX
      positions[ptr] = x
      positions[ptr + 1] = -0.8
      positions[ptr + 2] = z
      ptr += 3
    }
  }

  const pointGeometry = new THREE.BufferGeometry()
  pointGeometry.setAttribute('position', new THREE.BufferAttribute(positions, 3))

  const palette = theme.value === 'dark' ? PALETTE.dark : PALETTE.light
  pointsMaterial = new THREE.ShaderMaterial({
    transparent: true,
    depthWrite: false,
    uniforms: {
      uTime: { value: 0 },
      uPhase: { value: 0 },
      uPointer: { value: new THREE.Vector2(0, 0) },
      uPixelRatio: { value: pixelRatio },
      uBaseColor: { value: new THREE.Color(palette.baseColor) },
      uAccentColor: { value: new THREE.Color(palette.accentColor) },
      uAlpha: { value: palette.pointAlpha }
    },
    vertexShader: VERTEX_SHADER,
    fragmentShader: FRAGMENT_SHADER
  })
  pointsMesh = new THREE.Points(pointGeometry, pointsMaterial)
  scene.add(pointsMesh)

  // 底层稀疏建筑标尺线网，强化工业测量台纵深
  const lineVerts = []
  const gridHalfX = 11.5
  const gridHalfZ = 6.2
  const lineY = -1.28
  for (let i = -5; i <= 5; i += 1) {
    const x = (i / 5) * gridHalfX
    lineVerts.push(x, lineY, -gridHalfZ, x, lineY, gridHalfZ)
  }
  for (let j = -3; j <= 3; j += 1) {
    const z = (j / 3) * gridHalfZ
    lineVerts.push(-gridHalfX, lineY, z, gridHalfX, lineY, z)
  }
  const lineGeometry = new THREE.BufferGeometry()
  lineGeometry.setAttribute('position', new THREE.Float32BufferAttribute(lineVerts, 3))
  gridMaterial = new THREE.LineBasicMaterial({
    color: new THREE.Color(palette.gridColor),
    transparent: true,
    opacity: palette.gridOpacity
  })
  gridLines = new THREE.LineSegments(lineGeometry, gridMaterial)
  scene.add(gridLines)

  startTime = performance.now()
  webglReady.value = true
  startLoop()
}

// 加载期间可能切走路由、滚出首屏或调整系统偏好。只在当前展台依然可见时创建画布。
async function syncScene() {
  if (!props.enabled) {
    disposeScene()
    return
  }
  if (!props.active) {
    stopLoop()
    return
  }
  if (renderer) {
    handleResize()
    startLoop()
    return
  }
  if (loading || unavailable || !hostRef.value) return
  loading = true
  try {
    THREE ??= await import('./heroLabThree.js')
    initWebGL()
  } catch {
    // 可选的图形模块或驱动不可用时保留静态网格，不在每次尺寸变化时重试。
    unavailable = true
    disposeScene()
  }
  loading = false
}

function onContextLost() {
  unavailable = true
  disposeScene()
}

function handleResize() {
  const host = hostRef.value
  if (!host || !renderer || !props.active) return
  const width = host.clientWidth || window.innerWidth
  const height = host.clientHeight || 540
  const pixelRatio = Math.min(window.devicePixelRatio || 1, 1.5)
  renderer.setPixelRatio(pixelRatio)
  renderer.setSize(width, height, false)
  if (pointsMaterial) pointsMaterial.uniforms.uPixelRatio.value = pixelRatio
  camera.aspect = width / Math.max(1, height)
  camera.updateProjectionMatrix()
}

function onPointerMove(event) {
  if (!finePointerQuery?.matches || !props.active || !renderer) return
  const host = hostRef.value
  if (!host) return
  const rect = host.getBoundingClientRect()
  if (rect.width <= 0 || rect.height <= 0) return
  const nx = ((event.clientX - rect.left) / rect.width) * 2 - 1
  const ny = ((event.clientY - rect.top) / rect.height) * 2 - 1
  pointerTargetX = Math.max(-1, Math.min(1, nx))
  pointerTargetY = Math.max(-1, Math.min(1, ny))
}

watch([() => props.active, () => props.enabled], syncScene, { flush: 'post' })

watch(theme, (mode) => {
  applyThemeColors(mode)
})

watch(() => props.activeIndex, (idx) => {
  phaseTarget = idx * 1.15
})

onMounted(() => {
  phaseCurrent = phaseTarget = props.activeIndex * 1.15
  window.addEventListener('pointermove', onPointerMove, { passive: true })
  resizeObserver = new ResizeObserver(handleResize)
  resizeObserver.observe(hostRef.value)
  syncScene()
})

onBeforeUnmount(() => {
  window.removeEventListener('pointermove', onPointerMove)
  resizeObserver?.disconnect()
  disposeScene()
})
</script>

<template>
  <div ref="hostRef" class="hero-lab-canvas" :class="{ 'has-webgl': webglReady }" aria-hidden="true">
    <!-- 移动端、减弱动态效果或无 WebGL 环境下的精密点阵静态兜底 -->
    <div class="hero-lab-grid-fallback"></div>
    <div class="hero-lab-edge-fade"></div>
  </div>
</template>

<style scoped>
.hero-lab-canvas {
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
}

.hero-lab-canvas :deep(.hero-lab-webgl) {
  position: absolute;
  inset: 0;
  inline-size: 100%;
  block-size: 100%;
  display: block;
}

.hero-lab-grid-fallback {
  position: absolute;
  inset: 0;
  background-image:
    radial-gradient(circle at 1px 1px, color-mix(in srgb, var(--border-color) 75%, transparent) 1px, transparent 0),
    linear-gradient(to right, color-mix(in srgb, var(--border-subtle) 50%, transparent) 1px, transparent 1px),
    linear-gradient(to bottom, color-mix(in srgb, var(--border-subtle) 50%, transparent) 1px, transparent 1px);
  background-size: 28px 28px, 112px 112px, 112px 112px;
  mask-image: radial-gradient(ellipse 84% 78% at 62% 45%, #000 32%, transparent 94%);
  opacity: 0.72;
  transition: opacity 320ms ease;
}

.hero-lab-canvas.has-webgl .hero-lab-grid-fallback {
  opacity: 0.22;
}

.hero-lab-edge-fade {
  position: absolute;
  inset: 0;
  background:
    linear-gradient(
      to right,
      var(--bg-page) 0%,
      color-mix(in srgb, var(--bg-page) 56%, transparent) 34%,
      transparent 66%
    ),
    linear-gradient(
      to top,
      var(--bg-page) 0%,
      color-mix(in srgb, var(--bg-page) 40%, transparent) 18%,
      transparent 44%
    );
}
@media (prefers-reduced-motion: reduce) {
  .hero-lab-grid-fallback {
    transition: none;
  }
}
</style>
