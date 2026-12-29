<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { CANVAS_HEIGHT, CANVAS_WIDTH, createDinoEngine } from '../../utils/game/dinoEngine.js'
import { createDinoAudio } from '../../utils/game/dinoAudio.js'
import { theme } from '../../utils/core/theme.js'

const canvasRef = ref(null)
const gameStatus = ref('idle')
const announcement = ref('')

let engine = null
let audio = null
let motionMedia = null
let touchStartY = 0
let touchSwipingDown = false

function isEditableElement(target) {
  if (!(target instanceof Element)) return false
  return Boolean(target.closest('input, textarea, select, [contenteditable="true"], [role="textbox"]'))
}

function isInteractiveControl(target) {
  if (!(target instanceof Element)) return false
  if (target === canvasRef.value) return false
  return Boolean(target.closest('a, button, summary, [role="button"], [role="menuitem"], [role="tab"]'))
}

// 监听整个页面的游戏按键时，保留输入框打字和按钮键盘激活行为。
function onKeyDown(event) {
  if (!engine || event.metaKey || event.ctrlKey || event.altKey) return
  if (isEditableElement(event.target)) return

  const isJumpKey = event.code === 'Space' || event.code === 'ArrowUp' || event.code === 'KeyW'
  const isDuckKey = event.code === 'ArrowDown' || event.code === 'KeyS'
  const isRestartEnter = event.code === 'Enter' && event.target === canvasRef.value && gameStatus.value === 'gameover'

  if (!isJumpKey && !isDuckKey && !isRestartEnter) return
  if ((event.code === 'Space' || event.code === 'Enter') && isInteractiveControl(event.target)) return

  event.preventDefault()
  if (isJumpKey || isRestartEnter) {
    if (!event.repeat) {
      engine.startJump()
    }
    return
  }
  if (isDuckKey) {
    engine.setDuck(true)
  }
}

function onKeyUp(event) {
  if (!engine) return
  if (event.code === 'Space' || event.code === 'ArrowUp' || event.code === 'KeyW') {
    engine.releaseJump()
  }
  if (event.code === 'ArrowDown' || event.code === 'KeyS') {
    engine.setDuck(false)
  }
}

function onCanvasPointerDown(event) {
  if (!engine) return
  if (event.pointerType === 'touch') return
  if (event.button !== 0) return
  canvasRef.value?.focus({ preventScroll: true })
  engine.startJump()
}

function onCanvasPointerUp(event) {
  if (!engine || event.pointerType === 'touch') return
  engine.releaseJump()
}

function onCanvasTouchStart(event) {
  if (!engine || !event.touches.length) return
  touchStartY = event.touches[0].clientY
  touchSwipingDown = false
  canvasRef.value?.focus({ preventScroll: true })
  engine.startJump()
}

// 触屏按下先起跳，下滑超过阈值后转为快速下落，松手解除下蹲。
function onCanvasTouchMove(event) {
  if (!engine || !event.touches.length) return
  const deltaY = event.touches[0].clientY - touchStartY
  if (deltaY > 28 && !touchSwipingDown) {
    touchSwipingDown = true
    engine.releaseJump()
    engine.setDuck(true)
  }
}

function onCanvasTouchEnd() {
  if (!engine) return
  engine.releaseJump()
  if (touchSwipingDown) {
    touchSwipingDown = false
    engine.setDuck(false)
  }
}

function onTouchJumpStart() {
  engine?.startJump()
}

function onTouchJumpEnd() {
  engine?.releaseJump()
}

function onTouchDuckStart() {
  engine?.setDuck(true)
}

function onTouchDuckEnd() {
  engine?.setDuck(false)
}

function handleMotionChange(event) {
  engine?.setReducedMotion(event.matches)
}

watch(theme, (nextTheme) => {
  engine?.setThemeMode(nextTheme)
})

onMounted(() => {
  const canvas = canvasRef.value
  if (!canvas) return

  motionMedia = window.matchMedia('(prefers-reduced-motion: reduce)')
  audio = createDinoAudio(false)
  engine = createDinoEngine(canvas, {
    audio,
    theme: theme.value,
    reducedMotion: motionMedia.matches,
    onStatusChange(payload) {
      gameStatus.value = payload.status
      if (payload.status === 'intro') {
        announcement.value = '小恐龙游戏开始'
      } else if (payload.status === 'gameover') {
        announcement.value = `游戏结束，本局得分 ${payload.score}，最高分 ${payload.highScore}，按空格键重新开始`
      }
    },
    onMilestone(score) {
      announcement.value = `达成 ${score} 分`
    }
  })

  window.addEventListener('keydown', onKeyDown)
  window.addEventListener('keyup', onKeyUp)
  motionMedia.addEventListener('change', handleMotionChange)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeyDown)
  window.removeEventListener('keyup', onKeyUp)
  motionMedia?.removeEventListener('change', handleMotionChange)
  engine?.destroy()
  audio?.dispose()
  engine = null
  audio = null
})
</script>

<template>
  <div class="dino-stage">
    <figure class="dino-figure" aria-label="小恐龙跑酷游戏">
      <div class="dino-viewport" :class="{ 'is-gameover': gameStatus === 'gameover' }">
        <canvas
          ref="canvasRef"
          class="dino-canvas"
          :width="CANVAS_WIDTH"
          :height="CANVAS_HEIGHT"
          tabindex="0"
          role="application"
          aria-roledescription="小恐龙跑酷游戏"
          aria-label="像素小恐龙跑酷游戏，按空格键或向上键跳跃，向下键下蹲"
          @pointerdown="onCanvasPointerDown"
          @pointerup="onCanvasPointerUp"
          @pointerleave="onCanvasPointerUp"
          @touchstart.prevent="onCanvasTouchStart"
          @touchmove.prevent="onCanvasTouchMove"
          @touchend="onCanvasTouchEnd"
          @touchcancel="onCanvasTouchEnd"
        >
          你的浏览器不支持 Canvas，无法运行小恐龙跑酷游戏。
        </canvas>
        <output class="visually-hidden" aria-live="polite" aria-atomic="true">{{ announcement }}</output>
      </div>
    </figure>

    <div class="dino-touch-controls" role="group" aria-label="触控游戏操作">
      <button
        type="button"
        class="dino-touch-button"
        @pointerdown.prevent="onTouchDuckStart"
        @pointerup="onTouchDuckEnd"
        @pointercancel="onTouchDuckEnd"
        @pointerleave="onTouchDuckEnd"
      >
        下蹲
      </button>
      <button
        type="button"
        class="dino-touch-button dino-touch-jump"
        @pointerdown.prevent="onTouchJumpStart"
        @pointerup="onTouchJumpEnd"
        @pointercancel="onTouchJumpEnd"
        @pointerleave="onTouchJumpEnd"
      >
        {{ gameStatus === 'gameover' ? '重新开始' : '跳跃' }}
      </button>
    </div>
  </div>
</template>

<style scoped>
.dino-stage {
  inline-size: min(100%, 45rem);
}

.dino-figure {
  margin: 0;
}

.dino-viewport {
  overflow: hidden;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  transition: border-color var(--dur-fast) ease;
}

.dino-viewport:focus-within {
  border-color: var(--border-color);
}

.dino-canvas {
  display: block;
  inline-size: 100%;
  block-size: auto;
  aspect-ratio: 4 / 1;
  cursor: pointer;
  image-rendering: pixelated;
  image-rendering: crisp-edges;
  touch-action: none;
  user-select: none;
}

.dino-canvas:focus-visible {
  outline: 3px solid var(--color-selection);
  outline-offset: -3px;
}

.dino-touch-controls {
  display: none;
  grid-template-columns: 1fr 1fr;
  gap: 0.625rem;
  margin-block-start: 0.75rem;
}

.dino-touch-button {
  min-block-size: 2.75rem;
  padding: 0.5rem 1rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 600;
  touch-action: manipulation;
  user-select: none;
  transition:
    transform var(--dur-press) var(--ease-out),
    background-color var(--dur-fast) ease,
    border-color var(--dur-fast) ease;
}

.dino-touch-button:active {
  background: var(--bg-surface-muted);
  transform: scale(0.98);
}

@media (pointer: coarse) {
  .dino-touch-controls {
    display: grid;
  }
}

@media (prefers-reduced-motion: reduce) {
  .dino-viewport,
  .dino-touch-button {
    transition-property: opacity;
  }

  .dino-touch-button:active {
    transform: none;
  }
}
</style>
