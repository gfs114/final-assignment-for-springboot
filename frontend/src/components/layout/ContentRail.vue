<script setup>
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { ArrowLeft, ArrowRight } from '@element-plus/icons-vue'

defineProps({
  title: { type: String, required: true },
  headingId: { type: String, required: true },
  moreTo: { type: String, default: '' },
  moreLabel: { type: String, default: '查看全部' },
  ariaLabel: { type: String, default: '' }
})

const trackRef = ref(null)
const prevBtnRef = ref(null)
const nextBtnRef = ref(null)
const canPrev = ref(false)
const canNext = ref(false)

let rafId = 0
let resizeObserver = null
let mutationObserver = null

function updateEdges() {
  const track = trackRef.value
  if (!track) return
  const wasPrev = canPrev.value
  const wasNext = canNext.value
  const nextPrev = track.scrollLeft > 4
  const nextNext = track.scrollLeft + track.clientWidth < track.scrollWidth - 4
  canPrev.value = nextPrev
  canNext.value = nextNext
  if (wasPrev && !nextPrev && document.activeElement === prevBtnRef.value && nextNext) {
    nextBtnRef.value?.focus()
  } else if (wasNext && !nextNext && document.activeElement === nextBtnRef.value && nextPrev) {
    prevBtnRef.value?.focus()
  }
}

function scheduleUpdate() {
  if (rafId) return
  rafId = window.requestAnimationFrame(() => {
    rafId = 0
    updateEdges()
  })
}

function scrollStep(direction) {
  const track = trackRef.value
  if (!track) return
  const list = track.firstElementChild
  const items = list ? Array.from(list.children) : []
  let distance = Math.max(track.clientWidth * 0.82, 240)
  if (items.length >= 2) {
    const firstRect = items[0].getBoundingClientRect()
    const secondRect = items[1].getBoundingClientRect()
    const unit = Math.abs(secondRect.left - firstRect.left)
    if (unit > 40) {
      const visibleCount = Math.max(1, Math.floor((track.clientWidth - 24) / unit))
      distance = unit * visibleCount
    }
  }
  track.scrollBy({ left: direction * distance })
}

onMounted(() => {
  nextTick(() => {
    updateEdges()
    const track = trackRef.value
    if (!track) return
    resizeObserver = new ResizeObserver(scheduleUpdate)
    resizeObserver.observe(track)
    if (track.firstElementChild) {
      resizeObserver.observe(track.firstElementChild)
      mutationObserver = new MutationObserver(scheduleUpdate)
      mutationObserver.observe(track.firstElementChild, { childList: true })
    }
  })
})

onBeforeUnmount(() => {
  if (rafId) window.cancelAnimationFrame(rafId)
  resizeObserver?.disconnect()
  mutationObserver?.disconnect()
})
</script>

<template>
  <section class="rail-section" :aria-labelledby="headingId">
    <div class="section-header">
      <h2 :id="headingId">{{ title }}</h2>
      <slot name="header-extra">
        <router-link v-if="moreTo" :to="moreTo">{{ moreLabel }}</router-link>
      </slot>
    </div>
    <div class="rail-stage">
      <div class="rail-controls">
        <button
          ref="prevBtnRef"
          type="button"
          class="rail-btn rail-prev"
          :disabled="!canPrev"
          :aria-label="`向左浏览${title}`"
          @click="scrollStep(-1)"
        >
          <el-icon aria-hidden="true"><ArrowLeft /></el-icon>
        </button>
        <button
          ref="nextBtnRef"
          type="button"
          class="rail-btn rail-next"
          :disabled="!canNext"
          :aria-label="`向右浏览${title}`"
          @click="scrollStep(1)"
        >
          <el-icon aria-hidden="true"><ArrowRight /></el-icon>
        </button>
      </div>
      <div
        ref="trackRef"
        class="rail-track"
        :class="{ 'more-start': canPrev, 'more-end': canNext }"
        tabindex="0"
        role="region"
        :aria-label="ariaLabel || `${title}横向浏览`"
        @scroll.passive="scheduleUpdate"
      >
        <slot />
      </div>
    </div>
  </section>
</template>

<style scoped>
.rail-section {
  margin-block-end: 2.5rem;
}

.rail-stage {
  position: relative;
}

.rail-controls {
  position: absolute;
  inset: 0;
  z-index: 4;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-inline: 0.25rem;
  pointer-events: none;
}

.rail-btn {
  display: inline-grid;
  place-items: center;
  inline-size: 2.5rem;
  block-size: 2.5rem;
  padding: 0;
  border: 1px solid var(--border-color);
  border-radius: 50%;
  background: color-mix(in srgb, var(--bg-elevated) 92%, transparent);
  color: var(--text-primary);
  box-shadow: var(--shadow-md);
  touch-action: manipulation;
  pointer-events: auto;
  transition:
    transform var(--dur-press) var(--ease-out),
    opacity var(--dur-fast) ease,
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.rail-btn:disabled {
  opacity: 0;
  pointer-events: none;
}

.rail-btn:active {
  transform: scale(0.95);
}

.rail-track {
  --fade-size: 2.25rem;
  --fade-dir: right;
  --fade-start-pos: 0;
  --fade-end-pos: 100%;
  overflow-x: auto;
  overscroll-behavior-x: contain;
  scroll-snap-type: x proximity;
  scroll-padding-inline: var(--fade-size);
  padding-block: 0.5rem 0.875rem;
  touch-action: manipulation;
  scrollbar-width: thin;
  mask:
    linear-gradient(black, black) no-clip subtract,
    linear-gradient(to var(--fade-dir), black, transparent) var(--fade-start-pos) 0 / var(--fade-start) 100% no-repeat no-clip,
    linear-gradient(to var(--fade-dir), transparent, black) var(--fade-end-pos) 0 / var(--fade-end) 100% no-repeat no-clip;
}

.rail-track:dir(rtl) {
  --fade-dir: left;
  --fade-start-pos: 100%;
  --fade-end-pos: 0;
}

@supports (animation-timeline: scroll()) {
  .rail-track {
    animation: rail-fade-start linear both, rail-fade-end linear both;
    animation-timeline: scroll(self inline);
    animation-range: 0 var(--fade-size), calc(100% - var(--fade-size)) 100%;
  }
}

@supports not (animation-timeline: scroll()) {
  .rail-track {
    transition: --fade-start 180ms ease, --fade-end 180ms ease;
  }

  .rail-track.more-start {
    --fade-start: var(--fade-size);
  }

  .rail-track.more-end {
    --fade-end: var(--fade-size);
  }
}

@keyframes rail-fade-start {
  to {
    --fade-start: var(--fade-size);
  }
}

@keyframes rail-fade-end {
  from {
    --fade-end: var(--fade-size);
  }
}

@media (prefers-reduced-motion: no-preference) {
  .rail-track {
    scroll-behavior: smooth;
  }
}

@media (hover: hover) and (pointer: fine) {
  .rail-btn:hover:not(:disabled) {
    border-color: var(--color-primary);
    background: var(--color-primary);
    color: var(--color-on-primary);
  }
}

@media (max-width: 40rem) {
  .rail-controls {
    display: none;
  }

  .rail-track {
    --fade-size: 1.25rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .rail-btn {
    transition-property: opacity;
  }

  .rail-btn:active {
    transform: none;
  }
}
</style>
