<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  ShaderFitOptions,
  ShaderMount,
  getShaderColorFromString,
  meshGradientFragmentShader
} from '@paper-design/shaders'
import { theme } from '../../utils/theme.js'

const props = defineProps({
  // 登录页与注册页通过不同相位错开画面构图，避免两页完全静止雷同
  frameOffset: {
    type: Number,
    default: 12000
  }
})

const ACTIVE_SPEED = 0.22

// 亮/暗双主题色板：与认证页既有中性灰白/深碳黑及品牌主红自然融合，保持高可读克制氛围
const PALETTES = {
  light: ['#f4f4f6', '#dfe3ec', '#efc8cf', '#e9ebf0'],
  dark: ['#0c0c0f', '#1c1d24', '#630d16', '#14151b']
}

const hostRef = ref(null)
const shaderReady = ref(false)

let mount = null
let reducedMotion = false

const reducedMotionQuery = typeof window !== 'undefined'
  ? window.matchMedia('(prefers-reduced-motion: reduce)')
  : null

function buildUniforms(mode) {
  const colors = (mode === 'dark' ? PALETTES.dark : PALETTES.light).map(getShaderColorFromString)
  return {
    u_colors: colors,
    u_colorsCount: colors.length,
    u_distortion: 0.65,
    u_swirl: 0.36,
    u_grainMixer: 0.06,
    u_grainOverlay: mode === 'dark' ? 0.05 : 0.035,
    u_fit: ShaderFitOptions.cover,
    u_scale: 1.05,
    u_rotation: 0,
    u_originX: 0.5,
    u_originY: 0.5,
    u_offsetX: 0,
    u_offsetY: 0,
    u_worldWidth: 0,
    u_worldHeight: 0
  }
}

function onReducedMotionChange(event) {
  reducedMotion = event.matches
  mount?.setSpeed(reducedMotion ? 0 : ACTIVE_SPEED)
}

watch(theme, (mode) => {
  if (!mount) return
  mount.setUniforms(buildUniforms(mode))
})

onMounted(() => {
  const host = hostRef.value
  if (!host) return
  reducedMotion = Boolean(reducedMotionQuery?.matches)
  reducedMotionQuery?.addEventListener('change', onReducedMotionChange)

  try {
    // 严格控制单实例 WebGL 像素上限，兼顾清晰度与中低配设备流畅度
    mount = new ShaderMount(
      host,
      meshGradientFragmentShader,
      buildUniforms(theme.value),
      undefined,
      reducedMotion ? 0 : ACTIVE_SPEED,
      props.frameOffset,
      1,
      1920 * 1080
    )
    shaderReady.value = true
  } catch {
    shaderReady.value = false
  }
})

onBeforeUnmount(() => {
  reducedMotionQuery?.removeEventListener('change', onReducedMotionChange)
  mount?.dispose()
  mount = null
})
</script>

<template>
  <div class="auth-shader-backdrop" :class="{ 'is-ready': shaderReady }" aria-hidden="true">
    <div class="auth-shader-fallback"></div>
    <div ref="hostRef" class="auth-shader-mount"></div>
    <div class="auth-shader-scrim"></div>
  </div>
</template>

<style scoped>
.auth-shader-backdrop {
  position: fixed;
  inset: 0;
  z-index: 0;
  overflow: hidden;
  background: var(--bg-page);
  pointer-events: none;
}

.auth-shader-fallback {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(
      ellipse 70% 55% at 50% 0%,
      color-mix(in srgb, var(--color-primary) 18%, transparent),
      transparent 70%
    ),
    var(--bg-page);
}

.auth-shader-mount {
  position: absolute;
  inset: 0;
  opacity: 0;
  transition: opacity 420ms ease;
}

.auth-shader-backdrop.is-ready .auth-shader-mount {
  opacity: 1;
}

.auth-shader-mount :deep(canvas) {
  display: block;
  inline-size: 100%;
  block-size: 100%;
}

/* 柔和居中暗角/亮雾保护层，保障居中表单卡片边缘与左上角返回按钮始终清晰可读 */
.auth-shader-scrim {
  position: absolute;
  inset: 0;
  background: radial-gradient(
    ellipse 76% 72% at 50% 50%,
    transparent 35%,
    color-mix(in srgb, var(--bg-page) 46%, transparent) 100%
  );
}

@media (prefers-reduced-motion: reduce) {
  .auth-shader-mount {
    transition: none;
  }
}
</style>
