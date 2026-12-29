<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { headerJourneyTone, theme } from '../../utils/core/theme.js'

const emit = defineEmits(['seek'])
const bar = ref(null)
let observer

// 与原生视口共用滚动位置，避免给一镜到底再套一层滚动容器。
function sync() {
  bar.value.valueAsNumber = window.scrollY
}

function measure() {
  const root = document.documentElement
  const max = Math.max(0, root.scrollHeight - root.clientHeight)
  const size = bar.value.clientHeight * root.clientHeight / root.scrollHeight
  bar.value.max = max
  bar.value.disabled = !max
  bar.value.style.setProperty('--thumb-height', Math.max(32, size) + 'px')
  sync()
}

function seek(top) {
  emit('seek')
  window.scrollTo({ top, behavior: 'instant' })
}

function onKey(event) {
  const page = window.innerHeight * .9
  const steps = { ArrowDown: 40, ArrowUp: -40, PageDown: page, PageUp: -page }
  if (!Object.hasOwn(steps, event.key)) return
  event.preventDefault()
  seek(window.scrollY + steps[event.key])
}

onMounted(() => {
  observer = new ResizeObserver(measure)
  observer.observe(document.body)
  observer.observe(bar.value)
  window.addEventListener('scroll', sync, { passive: true })
  measure()
})

onBeforeUnmount(() => {
  observer.disconnect()
  window.removeEventListener('scroll', sync)
})
</script>

<template>
  <Teleport to="body">
    <input
      ref="bar"
      type="range"
      class="journey-scrollbar"
      :class="{ 'on-dark': (headerJourneyTone || theme) === 'dark' }"
      aria-label="页面滚动位置"
      aria-orientation="vertical"
      aria-controls="main-content"
      min="0"
      @input="seek($event.target.valueAsNumber)"
      @keydown="onKey"
    />
  </Teleport>
</template>

<style scoped>
.journey-scrollbar {
  position: fixed;
  /* 顶栏外层覆盖整行，滑块位于页首时也要能直接拖动。 */
  z-index: 101;
  right: var(--ai-sidebar-offset, 0px);
  top: 4px;
  width: 14px;
  height: calc(100% - 8px);
  margin: 0;
  border: 0;
  padding: 0;
  appearance: none;
  writing-mode: vertical-lr;
  direction: ltr;
  background: transparent;
  color: #182438;
  opacity: .38;
  cursor: pointer;
  transition: color 200ms ease, opacity 180ms ease;
}

.journey-scrollbar.on-dark { color: #fff; }
.journey-scrollbar:is(:hover, :focus-visible, :active) { opacity: .76; }
.journey-scrollbar:focus-visible {
  outline: none;
  --thumb-focus: 0 0 0 2px var(--color-selection);
}
.journey-scrollbar:active { cursor: grabbing; }

.journey-scrollbar::-webkit-slider-thumb {
  appearance: none;
  width: 5px;
  height: var(--thumb-height);
  border-radius: 6px;
  background: currentColor;
  box-shadow: var(--thumb-focus, none);
}

.journey-scrollbar::-moz-range-thumb {
  width: 5px;
  height: var(--thumb-height);
  border: 0;
  border-radius: 6px;
  background: currentColor;
  box-shadow: var(--thumb-focus, none);
}

html.is-journey-playing .journey-scrollbar,
.journey-scrollbar:disabled {
  opacity: 0;
  pointer-events: none;
  visibility: hidden;
  transition: opacity 180ms ease, visibility 0s 180ms;
}

@media (forced-colors: active), not (pointer: fine) {
  .journey-scrollbar { display: none; }
}
</style>
