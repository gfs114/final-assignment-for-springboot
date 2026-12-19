<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowUp } from '@element-plus/icons-vue'
import { compareList } from '../../utils/compare.js'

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
      <el-icon aria-hidden="true"><ArrowUp /></el-icon>
    </button>
  </transition>
</template>

<style scoped>
.back-to-top {
  position: fixed;
  inset-inline-end: 1.5rem;
  inset-block-end: 1.5rem;
  z-index: 85;
  display: inline-grid;
  place-items: center;
  inline-size: 2.75rem;
  block-size: 2.75rem;
  padding: 0;
  border: 1px solid var(--border-color);
  border-radius: 50%;
  background: var(--bg-elevated);
  color: var(--text-primary);
  box-shadow: var(--shadow-sm);
  cursor: pointer;
  transition:
    opacity var(--dur-normal) var(--ease-out),
    transform var(--dur-fast) var(--ease-out),
    inset-block-end var(--dur-normal) var(--ease-out),
    border-color var(--dur-fast) ease,
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.back-to-top.with-compare-bar {
  inset-block-end: 6.5rem;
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
    border-color: var(--color-primary);
    color: var(--color-primary-ink);
  }
}

@media (max-width: 40rem) {
  .back-to-top {
    inset-inline-end: 1rem;
    inset-block-end: 1rem;
  }

  .back-to-top.with-compare-bar {
    inset-block-end: 5.5rem;
  }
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
