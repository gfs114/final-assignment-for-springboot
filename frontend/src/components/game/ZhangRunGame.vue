<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import qiaoleziImgSrc from '../../assets/zhang-run/qiaolezi.png'
import spriteBottleImgSrc from '../../assets/zhang-run/sprite-bottle.png'
import treadmillImgSrc from '../../assets/zhang-run/treadmill.png'
import {
  MAX_PURPLE,
  MAX_TREADMILL,
  ZHANG_CANVAS_W_DESKTOP,
  ZHANG_CANVAS_W_NARROW,
  createZhangRunEngine
} from '../../utils/zhangRunEngine.js'
import { theme } from '../../utils/theme.js'

const MUTE_STORAGE_KEY = 'zhang-run-muted'

function readStoredMute() {
  try {
    return localStorage.getItem(MUTE_STORAGE_KEY) === '1'
  } catch {
    return false
  }
}

function writeStoredMute(value) {
  try {
    localStorage.setItem(MUTE_STORAGE_KEY, value ? '1' : '0')
  } catch {
  }
}

const canvasRef = ref(null)
const announcement = ref('')
const isMuted = ref(readStoredMute())
const isNarrow = ref(false)

const snapshot = reactive({
  gameState: 'waiting',
  imagesReady: false,
  imagesLoaded: 0,
  imagesTotal: 5,
  displayScore: 0,
  highScore: 0,
  isNewRecord: false,
  isMonoMode: false,
  purpleLevel: 0,
  treadmillCount: 0,
  deathMessage: ''
})

const canvasLogicalWidth = computed(() =>
  isNarrow.value ? ZHANG_CANVAS_W_NARROW : ZHANG_CANVAS_W_DESKTOP
)

const purplePercent = computed(() =>
  Math.min(100, Math.round((snapshot.purpleLevel / MAX_PURPLE) * 100))
)

const treadmillPercent = computed(() =>
  Math.min(100, Math.round((snapshot.treadmillCount / MAX_TREADMILL) * 100))
)

let engine = null
let motionMedia = null
let narrowMedia = null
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

function startRun() {
  if (!engine || !snapshot.imagesReady) return
  canvasRef.value?.scrollIntoView({
    behavior: motionMedia?.matches ? 'auto' : 'smooth',
    block: 'nearest'
  })
  canvasRef.value?.focus({ preventScroll: true })
  engine.startGame()
}

function start() {
  canvasRef.value?.focus({ preventScroll: true })
  if (snapshot.gameState === 'playing') return
  startRun()
}

defineExpose({ start })

function toggleMute(event) {
  isMuted.value = !isMuted.value
  writeStoredMute(isMuted.value)
  engine?.setMuted(isMuted.value)
  announcement.value = isMuted.value ? '声音：关' : '声音：开'
  if (event && event.detail > 0 && event.currentTarget instanceof HTMLElement) {
    event.currentTarget.blur()
  }
}

function onKeyDown(event) {
  if (!engine || event.metaKey || event.ctrlKey || event.altKey) return
  if (isEditableElement(event.target)) return

  const isJumpKey = event.code === 'Space' || event.code === 'ArrowUp' || event.code === 'KeyW'
  const isDuckKey = event.code === 'ArrowDown' || event.code === 'KeyS'
  const isEnterStart =
    event.code === 'Enter' &&
    event.target === canvasRef.value &&
    snapshot.gameState !== 'playing'

  if (isDuckKey) {
    if (snapshot.gameState !== 'playing') return
    event.preventDefault()
    engine.setDuck(true)
    return
  }

  if (!isJumpKey && !isEnterStart) return
  if ((event.code === 'Space' || event.code === 'Enter') && isInteractiveControl(event.target)) return

  event.preventDefault()
  if (event.repeat) return
  if (snapshot.gameState === 'waiting' || snapshot.gameState === 'gameOver') {
    if (snapshot.imagesReady) {
      startRun()
    }
  } else {
    engine.jump()
  }
}

function onKeyUp(event) {
  if (!engine) return
  if (event.code === 'ArrowDown' || event.code === 'KeyS') {
    engine.setDuck(false)
  }
}

function onCanvasPointerDown(event) {
  if (!engine || event.pointerType === 'touch' || event.button !== 0) return
  canvasRef.value?.focus({ preventScroll: true })
  if (snapshot.gameState === 'playing') {
    engine.jump()
  } else if (snapshot.imagesReady) {
    engine.startGame()
  }
}

function onCanvasTouchStart(event) {
  if (!engine || !event.touches.length) return
  touchStartY = event.touches[0].clientY
  touchSwipingDown = false
  canvasRef.value?.focus({ preventScroll: true })
  if (snapshot.gameState === 'playing') {
    engine.jump()
  } else if (snapshot.imagesReady) {
    engine.startGame()
  }
}

function onCanvasTouchMove(event) {
  if (!engine || !event.touches.length || snapshot.gameState !== 'playing') return
  const deltaY = event.touches[0].clientY - touchStartY
  if (deltaY > 28 && !touchSwipingDown) {
    touchSwipingDown = true
    engine.setDuck(true)
  }
}

function onCanvasTouchEnd() {
  if (!engine) return
  if (touchSwipingDown) {
    touchSwipingDown = false
    engine.setDuck(false)
  }
}

function onTouchJump() {
  if (!engine) return
  if (snapshot.gameState === 'playing') {
    engine.jump()
  } else if (snapshot.imagesReady) {
    engine.startGame()
  }
}

function onTouchDuckStart() {
  engine?.setDuck(true)
}

function onTouchDuckEnd() {
  engine?.setDuck(false)
}

function handleVisibilityChange() {
  engine?.handleVisibilityChange()
}

function handleMotionChange(event) {
  engine?.setReducedMotion(event.matches)
}

function handleNarrowChange(event) {
  isNarrow.value = event.matches
}

watch(theme, (nextTheme) => {
  engine?.setThemeMode(nextTheme)
})

watch(canvasLogicalWidth, (nextWidth) => {
  engine?.setLogicalWidth(nextWidth)
})

onMounted(() => {
  const canvas = canvasRef.value
  if (!canvas) return

  motionMedia = window.matchMedia('(prefers-reduced-motion: reduce)')
  narrowMedia = window.matchMedia('(max-width: 640px)')
  isNarrow.value = narrowMedia.matches

  engine = createZhangRunEngine(canvas, {
    theme: theme.value,
    reducedMotion: motionMedia.matches,
    muted: isMuted.value,
    logicalWidth: canvasLogicalWidth.value,
    onUpdate(next) {
      const prevState = snapshot.gameState
      const prevMono = snapshot.isMonoMode
      snapshot.gameState = next.gameState
      snapshot.imagesReady = next.imagesReady
      snapshot.imagesLoaded = next.imagesLoaded
      snapshot.imagesTotal = next.imagesTotal
      snapshot.displayScore = next.displayScore
      snapshot.highScore = next.highScore
      snapshot.isNewRecord = next.isNewRecord
      snapshot.isMonoMode = next.isMonoMode
      snapshot.purpleLevel = next.purpleLevel
      snapshot.treadmillCount = next.treadmillCount
      snapshot.deathMessage = next.deathMessage

      if (prevState !== 'playing' && next.gameState === 'playing') {
        announcement.value = '张雪峰快跑游戏开始'
      } else if (prevState !== 'gameOver' && next.gameState === 'gameOver') {
        announcement.value = `游戏结束，${next.deathMessage}，最终得分 ${next.displayScore}，最高分 ${next.highScore}`
      } else if (prevState === 'playing' && next.gameState === 'playing' && prevMono !== next.isMonoMode) {
        announcement.value = next.isMonoMode ? '已切换为黑白画面' : '已恢复彩色画面'
      }
    }
  })

  window.addEventListener('keydown', onKeyDown)
  window.addEventListener('keyup', onKeyUp)
  document.addEventListener('visibilitychange', handleVisibilityChange)
  motionMedia.addEventListener('change', handleMotionChange)
  narrowMedia.addEventListener('change', handleNarrowChange)
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeyDown)
  window.removeEventListener('keyup', onKeyUp)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  motionMedia?.removeEventListener('change', handleMotionChange)
  narrowMedia?.removeEventListener('change', handleNarrowChange)
  engine?.destroy()
  engine = null
})
</script>

<template>
  <div class="zhang-stage">
    <figure class="zhang-figure" aria-label="张雪峰快跑游戏">
      <div class="zhang-viewport" :class="{ 'is-mono': snapshot.isMonoMode }">
        <canvas
          ref="canvasRef"
          class="zhang-canvas"
          :class="{ 'is-narrow': isNarrow }"
          width="1200"
          height="300"
          tabindex="0"
          role="application"
          aria-roledescription="张雪峰快跑游戏"
          aria-label="张雪峰快跑游戏，按空格键或向上键跳跃，向下键下蹲躲避空中雪碧"
          @pointerdown="onCanvasPointerDown"
          @touchstart.prevent="onCanvasTouchStart"
          @touchmove.prevent="onCanvasTouchMove"
          @touchend="onCanvasTouchEnd"
          @touchcancel="onCanvasTouchEnd"
        >
          你的浏览器不支持 Canvas，无法运行张雪峰快跑游戏。
        </canvas>

        <div v-if="snapshot.gameState === 'playing'" class="zhang-hud" aria-hidden="true">
          <div class="zhang-hud-score-row">
            <span class="zhang-hud-score-label">得分</span>
            <span class="zhang-hud-score-val">{{ snapshot.displayScore }}</span>
          </div>
          <div class="zhang-hud-meter-row" :class="{ 'is-purple-danger': snapshot.purpleLevel >= 6 }">
            <img :src="qiaoleziImgSrc" alt="" class="zhang-hud-icon">
            <span class="zhang-meter-track">
              <span class="zhang-meter-fill zhang-meter-purple" :style="{ inlineSize: `${purplePercent}%` }"></span>
            </span>
            <span class="zhang-hud-count">{{ snapshot.purpleLevel }}/{{ MAX_PURPLE }}</span>
          </div>
          <div class="zhang-hud-meter-row">
            <img :src="treadmillImgSrc" alt="" class="zhang-hud-icon">
            <span class="zhang-meter-track">
              <span class="zhang-meter-fill zhang-meter-boost" :style="{ inlineSize: `${treadmillPercent}%` }"></span>
            </span>
            <span class="zhang-hud-count">{{ snapshot.treadmillCount }}/{{ MAX_TREADMILL }}</span>
          </div>
        </div>

        <div
          v-if="snapshot.gameState === 'waiting'"
          class="zhang-overlay zhang-overlay-waiting"
          @click="startRun"
        >
          <p class="zhang-overlay-title">张雪峰快跑</p>
          <ul class="zhang-legend">
            <li class="zhang-legend-item">
              <img :src="spriteBottleImgSrc" alt="" class="zhang-legend-icon" aria-hidden="true">
              <span>雪碧：碰到即输</span>
            </li>
            <li class="zhang-legend-item">
              <img :src="qiaoleziImgSrc" alt="" class="zhang-legend-icon" aria-hidden="true">
              <span>巧乐兹：满 9 个会输</span>
            </li>
            <li class="zhang-legend-item">
              <img :src="treadmillImgSrc" alt="" class="zhang-legend-icon" aria-hidden="true">
              <span>跑步机：加速，满 30 次会输</span>
            </li>
          </ul>
          <p v-if="snapshot.highScore > 0" class="zhang-overlay-best">
            最高分 <span class="zhang-num">{{ snapshot.highScore }}</span>
          </p>
          <button
            type="button"
            class="primary-action zhang-overlay-btn"
            :disabled="!snapshot.imagesReady"
            @click.stop="startRun"
          >
            {{ snapshot.imagesReady ? '开始快跑' : '加载中…' }}
          </button>
          <p class="zhang-overlay-hint">按空格键 / ↑ 或点击画面开始</p>
        </div>

        <div v-if="snapshot.gameState === 'gameOver'" class="zhang-overlay zhang-overlay-gameover">
          <p class="zhang-death-msg">{{ snapshot.deathMessage }}</p>
          <div class="zhang-final-score">
            <span class="zhang-final-score-num">{{ snapshot.displayScore }}</span>
            <el-tag
              v-if="snapshot.isNewRecord"
              type="danger"
              effect="dark"
              size="small"
              class="zhang-record-tag"
            >
              新纪录！
            </el-tag>
          </div>
          <dl class="zhang-stats">
            <div class="zhang-stat-item">
              <dt>最高分</dt>
              <dd>{{ snapshot.highScore }}</dd>
            </div>
            <div class="zhang-stat-item">
              <dt>巧乐兹</dt>
              <dd>{{ snapshot.purpleLevel }}/{{ MAX_PURPLE }}</dd>
            </div>
            <div class="zhang-stat-item">
              <dt>跑步机</dt>
              <dd>{{ snapshot.treadmillCount }}/{{ MAX_TREADMILL }}</dd>
            </div>
          </dl>
          <button type="button" class="primary-action zhang-overlay-btn" @click.stop="startRun">
            重新开始
          </button>
        </div>

        <output class="visually-hidden" aria-live="polite" aria-atomic="true">{{ announcement }}</output>
      </div>
    </figure>

    <div class="zhang-touch-controls" role="group" aria-label="触控游戏操作">
      <button
        type="button"
        class="secondary-action zhang-touch-button"
        @pointerdown.prevent="onTouchDuckStart"
        @pointerup="onTouchDuckEnd"
        @pointercancel="onTouchDuckEnd"
        @pointerleave="onTouchDuckEnd"
      >
        <span aria-hidden="true">↓</span>
        <span>下蹲</span>
      </button>
      <button
        type="button"
        class="primary-action zhang-touch-button"
        :disabled="snapshot.gameState !== 'playing' && !snapshot.imagesReady"
        @pointerdown.prevent="onTouchJump"
      >
        <span aria-hidden="true">↑</span>
        <span>{{ snapshot.gameState === 'playing' ? '跳跃' : '开始' }}</span>
      </button>
    </div>

    <div class="zhang-toolbar">
      <p class="zhang-key-hint"><kbd>空格</kbd> / <kbd>↑</kbd> 跳跃 · <kbd>↓</kbd> 下蹲</p>
      <button
        type="button"
        class="zhang-mute-button"
        :aria-pressed="isMuted"
        :aria-label="isMuted ? '取消静音' : '静音'"
        @click="toggleMute($event)"
      >
        <svg
          v-if="!isMuted"
          class="zhang-audio-icon"
          viewBox="0 0 24 24"
          width="16"
          height="16"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
        >
          <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
          <path d="M15.54 8.46a5 5 0 0 1 0 7.07" />
          <path d="M19.07 4.93a10 10 0 0 1 0 14.14" />
        </svg>
        <svg
          v-else
          class="zhang-audio-icon"
          viewBox="0 0 24 24"
          width="16"
          height="16"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
        >
          <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
          <line x1="22" y1="9" x2="16" y2="15" />
          <line x1="16" y1="9" x2="22" y2="15" />
        </svg>
        <span>{{ isMuted ? '取消静音' : '静音' }}</span>
      </button>
    </div>
  </div>
</template>

<style scoped>
.zhang-stage {
  inline-size: 100%;
}

.zhang-figure {
  margin: 0;
}

.zhang-viewport {
  position: relative;
  overflow: hidden;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  filter: grayscale(0);
  transition:
    border-color var(--dur-fast) ease,
    filter 650ms ease;
}

.zhang-viewport.is-mono {
  filter: grayscale(1) contrast(1.06);
}

.zhang-viewport:focus-within {
  border-color: var(--border-color);
}

.zhang-canvas {
  display: block;
  inline-size: 100%;
  block-size: auto;
  aspect-ratio: 1200 / 300;
  cursor: pointer;
  touch-action: none;
  user-select: none;
}

.zhang-canvas.is-narrow {
  aspect-ratio: 640 / 300;
}

.zhang-canvas:focus-visible {
  outline: 3px solid var(--color-primary);
  outline-offset: -3px;
}

.zhang-hud {
  position: absolute;
  inset-block-start: 0.375rem;
  inset-inline-end: 0.5rem;
  z-index: 2;
  display: grid;
  gap: 0.2rem;
  min-inline-size: 8.25rem;
  padding: 0.35rem 0.5rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  background: color-mix(in srgb, var(--bg-surface) 86%, transparent);
  backdrop-filter: blur(4px);
  pointer-events: none;
  font-variant-numeric: tabular-nums;
}

.zhang-hud-score-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.5rem;
}

.zhang-hud-score-label {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
  letter-spacing: 0;
}

.zhang-hud-score-val {
  color: var(--text-primary);
  font-size: 1rem;
  font-weight: 800;
  letter-spacing: -0.02em;
  line-height: 1.1;
}

.zhang-hud-meter-row {
  display: grid;
  grid-template-columns: 1rem 1fr auto;
  align-items: center;
  gap: 0.375rem;
}

.zhang-hud-icon {
  inline-size: 1rem;
  block-size: 1rem;
  object-fit: contain;
}

.zhang-meter-track {
  display: block;
  overflow: hidden;
  inline-size: 100%;
  block-size: 0.375rem;
  border-radius: 999px;
  background: var(--bg-surface-muted);
}

.zhang-meter-fill {
  display: block;
  block-size: 100%;
  border-radius: 999px;
  transition: inline-size var(--dur-fast) var(--ease-out), background-color var(--dur-fast) ease;
}

.zhang-meter-purple {
  background: #9b59b6;
}

.zhang-meter-boost {
  background: #d97706;
}

.is-purple-danger .zhang-meter-purple {
  background: #6b21a8;
  background: light-dark(#6b21a8, #c084fc);
  animation: purple-pulse 0.9s ease-in-out infinite;
}

.is-purple-danger .zhang-hud-count {
  color: var(--color-primary-ink);
}

.zhang-hud-count {
  min-inline-size: 2.35rem;
  color: var(--text-primary);
  font-size: var(--text-xs);
  font-weight: 700;
  text-align: end;
}

@keyframes purple-pulse {
  0%,
  100% {
    opacity: 1;
  }

  50% {
    opacity: 0.55;
  }
}

.zhang-overlay {
  position: absolute;
  inset: 0;
  z-index: 3;
  display: grid;
  align-content: center;
  justify-items: center;
  gap: 0.25rem;
  padding: 0.45rem 0.75rem;
  text-align: center;
  cursor: pointer;
}

.zhang-overlay-waiting {
  background: var(--bg-surface);
  background: color-mix(in srgb, var(--bg-surface) 72%, transparent);
  backdrop-filter: blur(2px);
}

.zhang-overlay-gameover {
  background: var(--bg-surface);
  background: color-mix(in srgb, var(--bg-surface) 88%, transparent);
  backdrop-filter: blur(3px);
}

.zhang-overlay-title {
  color: var(--text-primary);
  font-size: clamp(1rem, 0.92rem + 0.4vw, 1.15rem);
  font-weight: 800;
  letter-spacing: 0;
  line-height: 1.2;
}

.zhang-legend {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 0.35rem 0.875rem;
  list-style: none;
  margin: 0;
  padding: 0;
}

.zhang-legend-item {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  color: var(--text-primary);
  font-size: var(--text-xs);
  font-weight: 500;
  letter-spacing: 0;
  line-height: 1.35;
}

.zhang-legend-icon {
  inline-size: 1.05rem;
  block-size: 1.05rem;
  object-fit: contain;
  flex: none;
}

.zhang-overlay-best {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
  letter-spacing: 0;
  font-variant-numeric: tabular-nums;
}

.zhang-num {
  color: var(--text-primary);
  font-weight: 800;
}

.zhang-overlay-hint {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  letter-spacing: 0;
}

.zhang-death-msg {
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 700;
  letter-spacing: 0;
  line-height: 1.4;
}

.zhang-final-score {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.5rem;
}

.zhang-final-score-num {
  color: var(--text-primary);
  font-size: clamp(1.375rem, 1.15rem + 1vw, 1.75rem);
  font-weight: 800;
  letter-spacing: -0.04em;
  line-height: 1;
  font-variant-numeric: tabular-nums;
}

.zhang-record-tag {
  letter-spacing: 0;
}

.zhang-stats {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 0.375rem 1rem;
  margin: 0;
  font-variant-numeric: tabular-nums;
}

.zhang-stat-item {
  display: flex;
  align-items: baseline;
  gap: 0.25rem;
  font-size: var(--text-xs);
}

.zhang-stat-item dt {
  color: var(--text-secondary);
}

.zhang-stat-item dd {
  margin: 0;
  color: var(--text-primary);
  font-weight: 700;
}

.zhang-overlay-btn {
  min-block-size: 1.95rem;
  padding: 0.25rem 0.95rem;
  margin-block-start: 0.1rem;
  font-size: var(--text-xs);
}

.zhang-touch-controls {
  display: none;
  grid-template-columns: 1fr 2fr;
  gap: 0.625rem;
  margin-block-start: 0.75rem;
}

.zhang-touch-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.375rem;
  min-block-size: 2.75rem;
  touch-action: manipulation;
  user-select: none;
}

.zhang-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  margin-block-start: 0.5rem;
}

.zhang-key-hint {
  margin: 0;
  color: var(--text-muted);
  font-size: var(--text-xs);
  letter-spacing: 0;
}

.zhang-key-hint kbd {
  display: inline-block;
  padding-inline: 0.3rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
  font-family: inherit;
  font-size: inherit;
  line-height: 1.4;
}

.zhang-mute-button {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  min-block-size: 2rem;
  padding: 0.25rem 0.5rem;
  margin-inline-start: auto;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-weight: 600;
  letter-spacing: 0;
  transition:
    border-color var(--dur-fast) ease,
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.zhang-mute-button:focus-visible {
  outline: 2px solid var(--color-primary);
  outline-offset: 2px;
}

.zhang-audio-icon {
  flex: none;
}

@media (hover: hover) and (pointer: fine) {
  .zhang-mute-button:hover {
    border-color: var(--border-color);
    background: var(--bg-surface-muted);
    color: var(--text-primary);
  }
}

@media (max-width: 40rem) {
  .zhang-hud {
    min-inline-size: 7.75rem;
    padding: 0.35rem 0.5rem;
    gap: 0.2rem;
  }

  .zhang-hud-score-val {
    font-size: 1rem;
  }

  .zhang-overlay {
    gap: 0.3rem;
    padding: 0.5rem 0.625rem;
  }

  .zhang-legend {
    gap: 0.2rem 0.55rem;
  }
}

@media (pointer: coarse) {
  .zhang-overlay-hint,
  .zhang-key-hint {
    display: none;
  }

  .zhang-touch-controls {
    display: grid;
  }

  .zhang-mute-button {
    min-block-size: 2.5rem;
    padding-inline: 0.875rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .zhang-viewport {
    transition: none;
  }

  .zhang-meter-fill,
  .zhang-mute-button {
    transition-property: opacity;
  }

  .is-purple-danger .zhang-meter-purple {
    animation: none;
  }
}
</style>
