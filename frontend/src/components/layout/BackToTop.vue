<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowUp } from '@element-plus/icons-vue'
import { compareList } from '../../utils/compare/compare.js'
import GlassSurface from './GlassSurface.vue'

const route = useRoute()
const visible = ref(false)
const hasCompareBar = computed(() => compareList.value.length > 0 && route.path !== '/compare')

let scrollCheckTimer = null
let focusFallbackTimer = null

function onScroll() {
  visible.value = window.scrollY > 600
}

function clearTimers() {
  if (scrollCheckTimer !== null) {
    window.clearTimeout(scrollCheckTimer)
    scrollCheckTimer = null
  }
  if (focusFallbackTimer !== null) {
    window.clearTimeout(focusFallbackTimer)
    focusFallbackTimer = null
  }
}

function focusMainContent() {
  const main = document.getElementById('main-content')
  main?.focus({ preventScroll: true })
}

function scrollToTop() {
  clearTimers()
  const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  window.scrollTo({ top: 0, behavior: reduced ? 'auto' : 'smooth' })
  if (reduced) {
    focusMainContent()
    return
  }
  // 平滑滚动结束后把键盘焦点移到正文，滚动被打断时由超时回调兜底。
  const checkTop = () => {
    if (window.scrollY <= 2) {
      clearTimers()
      focusMainContent()
      return
    }
    scrollCheckTimer = window.setTimeout(checkTop, 100)
  }
  scrollCheckTimer = window.setTimeout(checkTop, 200)
  focusFallbackTimer = window.setTimeout(() => {
    clearTimers()
    focusMainContent()
  }, 1200)
}

onMounted(() => {
  onScroll()
  window.addEventListener('scroll', onScroll, { passive: true })
})

onBeforeUnmount(() => {
  clearTimers()
  window.removeEventListener('scroll', onScroll)
})
</script>

<template>
  <transition name="back-to-top">
    <button
      v-if="visible"
      type="button"
      class="back-to-top"
      :class="{ 'with-compare-bar': hasCompareBar }"
      aria-label="回到顶部"
      @click="scrollToTop"
    >
      <GlassSurface />
      <el-icon aria-hidden="true"><ArrowUp /></el-icon>
    </button>
  </transition>
</template>

<style scoped>
.back-to-top {
  --glass-tint: light-dark(rgb(255 255 255 / 50%), rgb(23 26 34 / 58%));
  position: fixed;
  inset-inline-end: calc(1.5rem + var(--ai-sidebar-offset, 0px));
  inset-block-end: calc(1.5rem + env(safe-area-inset-bottom));
  z-index: 85;
  isolation: isolate;
  display: inline-grid;
  place-items: center;
  inline-size: 2.75rem;
  block-size: 2.75rem;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: light-dark(#181d26, #fafbff);
  font-size: 1.25rem;
  cursor: pointer;
  transition:
    opacity var(--dur-normal) var(--ease-out),
    transform var(--dur-fast) var(--ease-out),
    inset-block-end var(--dur-normal) var(--ease-out),
    inset-inline-end 260ms cubic-bezier(0.22, 1, 0.36, 1),
    color var(--dur-fast) ease;
}

:global(html.ai-sidebar-resizing) .back-to-top {
  transition: none;
}

.back-to-top.with-compare-bar {
  inset-block-end: calc(7rem + env(safe-area-inset-bottom));
}

.back-to-top:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.back-to-top:active {
  transform: scale(0.95);
}

.back-to-top-enter-from,
.back-to-top-leave-to {
  opacity: 0;
  transform: translateY(0.5rem);
}

@media (hover: hover) and (pointer: fine) {
  .back-to-top:hover {
    --glass-tint: light-dark(rgb(255 255 255 / 72%), rgb(32 38 50 / 76%));
    color: var(--color-selection-strong);
  }
}

@media (max-width: 48rem) {
  .back-to-top {
    inset-inline-end: 1rem;
    inset-block-end: calc(1rem + env(safe-area-inset-bottom));
  }

  .back-to-top.with-compare-bar {
    inset-block-end: calc(6rem + env(safe-area-inset-bottom));
  }
}

@media (forced-colors: active) {
  .back-to-top { border: 1px solid ButtonText; }
}

@media (prefers-reduced-motion: reduce) {
  .back-to-top {
    transition: opacity var(--dur-fast) ease;
  }

  .back-to-top:active,
  .back-to-top-enter-from,
  .back-to-top-leave-to {
    transform: none;
  }
}
</style>
