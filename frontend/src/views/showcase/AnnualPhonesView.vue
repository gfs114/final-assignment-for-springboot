<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, ArrowUp } from '@element-plus/icons-vue'
import { annualPhones2026 } from '../../data/annualPhones2026.js'
import PhoneModel3D from '../../components/device/PhoneModel3D.vue'
import harmonyLicense from '../../assets/harmonyos-sans/LICENSE.txt?url'

const TOTAL = annualPhones2026.length
const WHEEL_THRESHOLD = 40
const WHEEL_GESTURE_IDLE_MS = 160
const NAVIGATION_LOCK_MS = 500
const route = useRoute()
const router = useRouter()
const scrollerRef = ref(null)
const activeIndex = ref(normalizeSlide(route.query.slide))
const scrollPosition = ref(activeIndex.value)
const slideElements = []

let scrollFrame = null
let wheelAccumulator = 0
let wheelTriggered = false
let wheelEndTimer = null
let navigationLockedUntil = 0

const activePhone = computed(() => annualPhones2026[activeIndex.value] || annualPhones2026[0])
const progressStyle = computed(() => ({
  inlineSize: `${((scrollPosition.value + 1) / TOTAL) * 100}%`
}))
const deckStyle = computed(() => {
  const position = Math.min(TOTAL - 1, Math.max(0, scrollPosition.value))
  const fromIndex = Math.floor(position)
  const toIndex = Math.min(TOTAL - 1, fromIndex + 1)
  const amount = position - fromIndex
  const from = annualPhones2026[fromIndex].palette
  const to = annualPhones2026[toIndex].palette
  return {
    '--slide-accent': mixColor(from.accent, to.accent, amount),
    '--slide-back': mixColor(from.back, to.back, amount),
    '--slide-frame': mixColor(from.frame, to.frame, amount),
    '--slide-ink-base': mixColor(from.ink, to.ink, amount)
  }
})

function normalizeSlide(value) {
  const raw = Array.isArray(value) ? value[0] : value
  const parsed = Number.parseInt(raw, 10)
  if (!Number.isInteger(parsed)) return 0
  return Math.min(TOTAL - 1, Math.max(0, parsed - 1))
}

function pad(value) {
  return String(value).padStart(2, '0')
}

function clamp01(value) {
  return Math.min(1, Math.max(0, value))
}

function parseColor(value) {
  if (typeof value !== 'string') return null
  const hex = value.trim().match(/^#([0-9a-f]{3}|[0-9a-f]{6})$/i)
  if (hex) {
    const digits = hex[1].length === 3
      ? hex[1].split('').map((digit) => digit + digit).join('')
      : hex[1]
    const parsed = Number.parseInt(digits, 16)
    return [(parsed >> 16) & 255, (parsed >> 8) & 255, parsed & 255]
  }
  const rgb = value.trim().match(/^rgba?\(\s*([\d.]+)[,\s]+([\d.]+)[,\s]+([\d.]+)/i)
  return rgb ? rgb.slice(1, 4).map(Number) : null
}

function mixColor(from, to, amount) {
  const fromRgb = parseColor(from)
  const toRgb = parseColor(to)
  const ratio = clamp01(amount)
  if (!fromRgb || !toRgb) {
    return `color-mix(in srgb, ${from}, ${to} ${ratio * 100}%)`
  }
  const channels = fromRgb.map((channel, index) => (
    Math.round(channel + (toRgb[index] - channel) * ratio)
  ))
  return `rgb(${channels.join(', ')})`
}

function slideStyle(phone) {
  return {
    '--slide-accent': phone.palette.accent,
    '--slide-back': phone.palette.back,
    '--slide-frame': phone.palette.frame,
    '--slide-ink-base': phone.palette.ink
  }
}

function specRows(phone) {
  return [
    { label: '处理器', value: phone.processor },
    { label: '屏幕', value: phone.display },
    { label: '内存 / 存储', value: phone.memory },
    { label: '电池 / 充电', value: phone.battery }
  ]
}

function detailPath(phone) {
  return `/device/${encodeURIComponent(phone.slug)}`
}

function setSlideRef(element, index) {
  slideElements[index] = element
}

function getScrollPosition(scroller) {
  const firstSlide = slideElements[0]
  if (!firstSlide) return activeIndex.value
  if (scroller.scrollTop <= firstSlide.offsetTop) return 0
  for (let index = 1; index < slideElements.length; index += 1) {
    const slide = slideElements[index]
    const previousSlide = slideElements[index - 1]
    if (!slide || !previousSlide) continue
    if (scroller.scrollTop < slide.offsetTop) {
      const distance = slide.offsetTop - previousSlide.offsetTop
      if (distance <= 0) return index - 1
      return index - 1 + clamp01((scroller.scrollTop - previousSlide.offsetTop) / distance)
    }
  }
  return TOTAL - 1
}

function updateScrollState() {
  const scroller = scrollerRef.value
  if (!scroller) return
  const position = getScrollPosition(scroller)
  scrollPosition.value = position
  const nearest = Math.min(TOTAL - 1, Math.max(0, Math.round(position)))
  if (nearest !== activeIndex.value) activeIndex.value = nearest
}

function onScroll() {
  if (scrollFrame !== null) return
  scrollFrame = requestAnimationFrame(() => {
    scrollFrame = null
    updateScrollState()
  })
}

function goTo(index) {
  const scroller = scrollerRef.value
  if (!scroller) return
  const next = Math.min(TOTAL - 1, Math.max(0, index))
  const slide = slideElements[next]
  if (!slide) return
  const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const distance = Math.abs(next - activeIndex.value)
  scroller.scrollTo({
    top: slide.offsetTop,
    behavior: reduced || distance > 1 ? 'auto' : 'smooth'
  })
}

function normalizeWheelDelta(event) {
  if (event.deltaMode === 1) return event.deltaY * 16
  if (event.deltaMode === 2) return event.deltaY * (scrollerRef.value?.clientHeight || 800)
  return event.deltaY
}

function onWheel(event) {
  if (event.ctrlKey || event.deltaY === 0) return
  if (Math.abs(event.deltaX) > Math.abs(event.deltaY)) return
  const scroller = scrollerRef.value
  if (!scroller) return
  event.preventDefault()
  const now = performance.now()
  if (wheelEndTimer !== null) window.clearTimeout(wheelEndTimer)
  wheelEndTimer = window.setTimeout(() => {
    wheelEndTimer = null
    wheelAccumulator = 0
    wheelTriggered = false
  }, WHEEL_GESTURE_IDLE_MS)
  if (wheelTriggered || now < navigationLockedUntil) return
  wheelAccumulator += normalizeWheelDelta(event)
  if (Math.abs(wheelAccumulator) < WHEEL_THRESHOLD) return
  const direction = wheelAccumulator > 0 ? 1 : -1
  const next = Math.min(TOTAL - 1, Math.max(0, activeIndex.value + direction))
  wheelAccumulator = 0
  if (next === activeIndex.value) return
  wheelTriggered = true
  navigationLockedUntil = now + NAVIGATION_LOCK_MS
  goTo(next)
}

function isTypingTarget(target) {
  if (!(target instanceof Element)) return false
  const tag = target.tagName
  if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return true
  return target.isContentEditable || Boolean(target.closest('[contenteditable="true"], [contenteditable=""]'))
}

function onKeydown(event) {
  if (event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey) return
  if (isTypingTarget(event.target)) return
  if (event.key === 'ArrowDown' || event.key === 'PageDown') {
    event.preventDefault()
    goTo(activeIndex.value + 1)
  } else if (event.key === 'ArrowUp' || event.key === 'PageUp') {
    event.preventDefault()
    goTo(activeIndex.value - 1)
  } else if (event.key === 'Home') {
    event.preventDefault()
    goTo(0)
  } else if (event.key === 'End') {
    event.preventDefault()
    goTo(TOTAL - 1)
  }
}

onMounted(async () => {
  await nextTick()
  const scroller = scrollerRef.value
  if (!scroller) return
  const initialSlide = slideElements[activeIndex.value]
  if (initialSlide) scroller.scrollTop = initialSlide.offsetTop
  updateScrollState()
  scroller.addEventListener('scroll', onScroll, { passive: true })
  scroller.addEventListener('wheel', onWheel, { passive: false })
  window.addEventListener('keydown', onKeydown)
  window.addEventListener('resize', updateScrollState)
})

onBeforeUnmount(() => {
  if (scrollFrame !== null) {
    cancelAnimationFrame(scrollFrame)
    scrollFrame = null
  }
  if (wheelEndTimer !== null) {
    window.clearTimeout(wheelEndTimer)
    wheelEndTimer = null
  }
  scrollerRef.value?.removeEventListener('scroll', onScroll)
  scrollerRef.value?.removeEventListener('wheel', onWheel)
  window.removeEventListener('keydown', onKeydown)
  window.removeEventListener('resize', updateScrollState)
})

// 翻页只更新当前历史记录，退出探索时可直接回到原机型。
watch(activeIndex, (index) => {
  if (normalizeSlide(route.query.slide) === index) return
  router.replace({ query: { ...route.query, slide: index + 1 } })
})

watch(() => route.query.slide, (value) => {
  const scroller = scrollerRef.value
  if (!scroller || route.path !== '/annual-2026') return
  const next = normalizeSlide(value)
  if (next === activeIndex.value) return
  const slide = slideElements[next]
  if (!slide) return
  scroller.scrollTop = slide.offsetTop
  updateScrollState()
})
</script>

<template>
  <div class="annual-deck">
    <div
      ref="scrollerRef"
      class="deck-scroll"
      role="region"
      aria-label="2026 年度手机，共 20 页，可使用上下方向键或滚动切换"
    >
      <h1 class="visually-hidden">2026 年度手机</h1>
      <section
        v-for="(phone, index) in annualPhones2026"
        :key="phone.slug"
        :ref="(element) => setSlideRef(element, index)"
        class="phone-slide"
        :class="{ 'is-active': index === activeIndex }"
        :style="slideStyle(phone)"
        role="group"
        aria-roledescription="幻灯片"
        :aria-label="`第 ${index + 1} 页，共 ${TOTAL} 页：${phone.name}`"
        :aria-hidden="index === activeIndex ? undefined : 'true'"
        :inert="index === activeIndex ? null : ''"
      >
        <div class="slide-frame">
          <header class="slide-topline">
            <span class="topline-title">2026 年度手机<span :class="{ 'credit-suffix': phone.brand === 'HUAWEI' }"> · 年度之选</span></span>
            <a v-if="phone.brand === 'HUAWEI'" class="font-credit" :href="harmonyLicense" target="_blank" rel="noopener">
              <span class="credit-suffix">屏幕字体 </span>HarmonyOS Sans
            </a>
            <span class="topline-count"><strong>{{ pad(phone.rank) }}</strong> / {{ pad(TOTAL) }}</span>
          </header>

          <div class="slide-main">
            <div class="slide-copy">
              <div class="slide-meta">
                <span class="award-badge">{{ phone.award }}</span>
                <span class="slide-brand">{{ phone.brand }}</span>
                <span class="slide-release">{{ phone.released }}</span>
              </div>
              <h2 class="phone-name">{{ phone.name }}</h2>
              <p class="phone-tagline">{{ phone.tagline }}</p>
              <p class="phone-desc">{{ phone.description }}</p>
              <ul class="phone-highlights" aria-label="核心亮点">
                <li v-for="item in phone.highlights" :key="item">{{ item }}</li>
              </ul>
              <dl class="spec-grid">
                <div v-for="spec in specRows(phone)" :key="spec.label" class="spec-item">
                  <dt>{{ spec.label }}</dt>
                  <dd>{{ spec.value }}</dd>
                </div>
              </dl>
              <div class="slide-actions">
                <router-link class="primary-action detail-link" :to="detailPath(phone)">
                  查看完整参数
                </router-link>
                <span class="slide-price">
                  <small>参考价</small>
                  <span>{{ phone.price }}</span>
                </span>
              </div>
            </div>

            <div class="slide-stage">
              <span class="stage-rank" aria-hidden="true">{{ pad(phone.rank) }}</span>
              <span class="stage-halo" aria-hidden="true"></span>
              <PhoneModel3D
                v-if="Math.abs(activeIndex - index) <= 1"
                preview
                :phone="phone"
                :active="index === activeIndex"
              />
              <router-link
                class="explore-link"
                :to="{ name: 'annual-phone-explore', params: { slug: phone.slug } }"
                :aria-label="`点击探索 ${phone.name}`"
              >
                <svg viewBox="0 0 48 48" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linejoin="round" stroke-linecap="round" aria-hidden="true">
                  <path d="M10 10A20 20 0 0 1 44 24l-5-4M38 38A20 20 0 0 1 4 24l5 4" />
                  <path d="m24 13 10 5.5v11L24 35l-10-5.5v-11zM14 18.5 24 24l10-5.5M24 24v11" />
                </svg>
                点击探索
              </router-link>
            </div>
          </div>
        </div>
      </section>
    </div>

    <footer class="deck-bar" :style="deckStyle" aria-label="年度手机导航">
      <div class="deck-bar-info">
        <span class="deck-bar-label">2026 年度手机</span>
        <span class="deck-bar-divider" aria-hidden="true"></span>
        <span class="deck-bar-name">{{ activePhone.name }}</span>
      </div>
      <div
        class="deck-progress"
        role="progressbar"
        aria-label="浏览进度"
        :aria-valuemin="1"
        :aria-valuemax="TOTAL"
        :aria-valuenow="activeIndex + 1"
        :aria-valuetext="`第 ${activeIndex + 1} 页，共 ${TOTAL} 页`"
      >
        <span class="deck-progress-track" aria-hidden="true">
          <span class="deck-progress-fill" :style="progressStyle"></span>
        </span>
        <span class="deck-progress-count">{{ pad(activeIndex + 1) }} / {{ pad(TOTAL) }}</span>
      </div>
      <div class="deck-actions">
        <button
          type="button"
          class="deck-button"
          :disabled="activeIndex === 0"
          aria-label="上一部手机"
          @click="goTo(activeIndex - 1)"
        >
          <el-icon aria-hidden="true"><ArrowUp /></el-icon>
        </button>
        <button
          type="button"
          class="deck-button"
          :disabled="activeIndex === TOTAL - 1"
          aria-label="下一部手机"
          @click="goTo(activeIndex + 1)"
        >
          <el-icon aria-hidden="true"><ArrowDown /></el-icon>
        </button>
      </div>
    </footer>
    <p class="visually-hidden" role="status" aria-live="polite">
      第 {{ activeIndex + 1 }} 页，共 {{ TOTAL }} 页：{{ activePhone.name }}
    </p>
  </div>
</template>

<style scoped>
.annual-deck {
  --dock-clearance: clamp(4.9rem, 8vh, 5.75rem);
  position: relative;
  display: grid;
  grid-template-rows: minmax(0, 1fr);
  block-size: calc(100dvh - var(--header-height));
  min-block-size: 0;
  overflow: hidden;
}

:global(body:has(.annual-deck)) {
  overflow: hidden;
}

.deck-scroll {
  position: relative;
  block-size: 100%;
  min-block-size: 0;
  background: var(--bg-page);
  overflow-y: auto;
  overscroll-behavior: contain;
  scroll-snap-type: y mandatory;
  scrollbar-width: none;
  -ms-overflow-style: none;
  box-sizing: border-box;
}

.deck-scroll::-webkit-scrollbar {
  display: none;
}

.phone-slide,
.deck-bar {
  --slide-ink: var(--slide-ink-base);
  --text-primary: var(--slide-ink);
  --text-secondary: color-mix(in srgb, var(--slide-ink) 88%, var(--bg-page));
  --text-muted: color-mix(in srgb, var(--slide-ink) 72%, var(--bg-page));
}

@supports (color: light-dark(#fff, #000)) {
  .phone-slide,
  .deck-bar {
    --slide-ink: light-dark(
      color-mix(in srgb, var(--slide-ink-base) 45%, #000),
      color-mix(in srgb, var(--slide-ink-base) 45%, #fff)
    );
  }
}

.phone-slide {
  position: relative;
  display: flow-root;
  block-size: 100%;
  min-block-size: 100%;
  overflow: hidden;
  scroll-snap-align: start;
  scroll-snap-stop: always;
  background:
    radial-gradient(
      75% 85% at 78% 42%,
      color-mix(in srgb, var(--slide-accent) 22%, transparent),
      transparent 65%
    ),
    radial-gradient(
      60% 70% at 6% 100%,
      color-mix(in srgb, var(--slide-back) 14%, transparent),
      transparent 68%
    ),
    var(--bg-page);
  isolation: isolate;
}

.phone-slide::before {
  content: "";
  position: absolute;
  inset: 0;
  z-index: 0;
  background-image: linear-gradient(
    115deg,
    transparent 0 62%,
    color-mix(in srgb, var(--slide-accent) 6%, transparent) 62% 62.4%,
    transparent 62.4% 100%
  );
  pointer-events: none;
}

.slide-frame {
  position: relative;
  z-index: 1;
  display: grid;
  grid-template-rows: auto minmax(0, 1fr);
  gap: clamp(0.55rem, 1.6vh, 1.25rem);
  inline-size: min(100%, var(--container-max));
  block-size: 100%;
  margin-inline: auto;
  padding: clamp(0.9rem, 2.4vh, 1.75rem) clamp(1rem, 4vw, 3rem) calc(clamp(1rem, 2.8vh, 2rem) + var(--dock-clearance));
  box-sizing: border-box;
}

.slide-topline {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-weight: 600;
  letter-spacing: 0.08em;
}

.topline-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.topline-count {
  flex: none;
  font-variant-numeric: tabular-nums;
  letter-spacing: 0.04em;
}

.font-credit {
  flex: none;
  color: inherit;
  letter-spacing: normal;
  text-underline-offset: 0.18em;
}

@media (max-width: 520px) {
  .credit-suffix {
    display: none;
  }
}

.topline-count strong {
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 800;
}

.slide-main {
  display: grid;
  grid-template-columns: minmax(0, 0.95fr) minmax(0, 1.05fr);
  align-items: stretch;
  gap: clamp(1rem, 3vw, 3rem);
  min-block-size: 0;
}

.slide-copy {
  display: grid;
  align-content: center;
  gap: clamp(0.5rem, 1.15vh, 0.95rem);
  min-inline-size: 0;
  max-inline-size: 42rem;
}

.slide-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.4rem 0.75rem;
  min-inline-size: 0;
}

.award-badge {
  display: inline-flex;
  align-items: center;
  padding: 0.25rem 0.6rem;
  border: 1px solid color-mix(in srgb, var(--slide-accent) 42%, transparent);
  border-radius: 999px;
  background: color-mix(in srgb, var(--slide-accent) 16%, var(--bg-surface));
  color: var(--text-primary);
  font-size: var(--text-xs);
  font-weight: 700;
  white-space: nowrap;
}

.slide-brand {
  color: var(--text-primary);
  font-size: var(--text-xs);
  font-weight: 700;
  letter-spacing: 0.1em;
  text-transform: uppercase;
}

.slide-release {
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.slide-release::before {
  content: "·";
  margin-inline-end: 0.4rem;
}

.phone-name {
  min-inline-size: 0;
  font-size: clamp(1.8rem, 1.2rem + 2vw, 2.9rem);
  font-weight: 800;
  line-height: 1.08;
  letter-spacing: -0.015em;
  text-wrap: balance;
  overflow-wrap: break-word;
}

.phone-tagline {
  color: var(--text-secondary);
  font-size: clamp(0.95rem, 0.9rem + 0.3vw, 1.15rem);
  font-weight: 600;
  line-height: 1.45;
  text-wrap: pretty;
}

.phone-desc {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 4;
  line-clamp: 4;
  overflow: hidden;
  max-inline-size: 52ch;
  color: var(--text-secondary);
  font-size: var(--text-sm);
  line-height: 1.75;
  overflow-wrap: break-word;
  text-wrap: pretty;
}

.phone-highlights {
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.phone-highlights li {
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  padding: 0.28rem 0.6rem;
  border: 1px solid color-mix(in srgb, var(--slide-accent) 36%, var(--border-subtle));
  border-radius: 999px;
  background: color-mix(in srgb, var(--bg-surface) 58%, transparent);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
  line-height: 1.3;
}

.phone-highlights li::before {
  content: "";
  flex: none;
  inline-size: 0.38rem;
  block-size: 0.38rem;
  border-radius: 50%;
  background: var(--slide-accent);
}

.spec-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.6rem 1.25rem;
  margin: 0;
  padding-block-start: 0.8rem;
  border-block-start: 1px solid color-mix(in srgb, var(--border-color) 68%, transparent);
}

.spec-item {
  display: grid;
  gap: 0.15rem;
  min-inline-size: 0;
}

.spec-item dt {
  color: var(--text-muted);
  font-size: 0.72rem;
  letter-spacing: 0.06em;
}

.spec-item dd {
  margin: 0;
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 600;
  line-height: 1.4;
  overflow-wrap: anywhere;
}

.slide-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.85rem 1.1rem;
  margin-block-start: 0.15rem;
}

.detail-link {
  display: inline-flex;
  align-items: center;
  border-color: color-mix(in srgb, var(--slide-accent) 55%, var(--border-color));
  background: color-mix(in srgb, var(--slide-accent) 20%, var(--bg-surface));
  color: var(--slide-ink);
  text-decoration: none;
}

.slide-price {
  display: grid;
  gap: 0.05rem;
  color: var(--text-primary);
  font-size: var(--text-base);
  font-weight: 800;
  line-height: 1.25;
  font-variant-numeric: tabular-nums;
}

.slide-price small {
  color: var(--text-muted);
  font-size: 0.7rem;
  font-weight: 500;
  letter-spacing: 0.06em;
}

.slide-stage {
  position: relative;
  display: grid;
  place-items: center;
  min-block-size: 0;
  min-inline-size: 0;
}

.stage-halo {
  position: absolute;
  inset: 10% 5%;
  z-index: 0;
  border-radius: 50%;
  background: radial-gradient(
    closest-side,
    color-mix(in srgb, var(--slide-accent) 30%, transparent),
    transparent 72%
  );
  filter: blur(8px);
  pointer-events: none;
}

.stage-rank {
  position: absolute;
  inset-inline-end: 1%;
  inset-block-end: -6%;
  z-index: 0;
  color: color-mix(in srgb, var(--slide-accent) 17%, transparent);
  font-size: clamp(7rem, 17vw, 15rem);
  font-weight: 900;
  line-height: 1;
  letter-spacing: -0.08em;
  font-variant-numeric: tabular-nums;
  pointer-events: none;
  user-select: none;
}

.slide-stage > :deep(.phone-model) {
  position: relative;
  z-index: 1;
}

.explore-link {
  position: absolute;
  z-index: 2;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  inline-size: clamp(5.5rem, 13dvh, 7.5rem);
  aspect-ratio: 1;
  gap: 0.28em;
  border-radius: 50%;
  background: rgb(232 233 235 / 68%);
  backdrop-filter: blur(3px);
  box-shadow: inset 0 0 0 1px #fff5, 0 3px 16px #0001;
  color: #292b30;
  font-size: clamp(0.82rem, 1.85dvh, 1.05rem);
  font-weight: 650;
  line-height: 1.2;
  letter-spacing: 0.04em;
  text-decoration: none;
  transition: background var(--dur-fast);
}

.explore-link svg {
  inline-size: 46%;
}

.explore-link:hover,
.explore-link:focus-visible {
  color: #15171a;
  background: rgb(248 249 250 / 90%);
}

.explore-link:focus-visible {
  outline: 3px solid var(--color-selection);
  outline-offset: 3px;
}

.deck-bar {
  position: absolute;
  inset-inline-start: 50%;
  inset-block-end: max(0.85rem, env(safe-area-inset-bottom));
  z-index: 30;
  display: flex;
  align-items: center;
  gap: 1rem;
  inline-size: min(calc(100% - 1.5rem), 68rem);
  min-block-size: 3.65rem;
  padding: 0.55rem 0.6rem 0.55rem 1rem;
  border: 1px solid color-mix(in srgb, var(--slide-accent) 38%, var(--border-color));
  border-radius: 1.2rem;
  background: linear-gradient(
    110deg,
    color-mix(in srgb, var(--slide-accent) 20%, var(--bg-surface) 80%),
    color-mix(in srgb, var(--slide-back) 14%, var(--bg-surface) 86%)
  );
  box-shadow:
    0 1.25rem 3rem rgb(0 0 0 / 18%),
    0 0.25rem 0.75rem rgb(0 0 0 / 10%),
    inset 0 1px 0 rgb(255 255 255 / 38%);
  backdrop-filter: blur(24px) saturate(180%);
  -webkit-backdrop-filter: blur(24px) saturate(180%);
  transform: translateX(-50%);
}

.deck-bar::before {
  content: "";
  position: absolute;
  inset: 0;
  border-radius: inherit;
  background: linear-gradient(
    110deg,
    color-mix(in srgb, var(--slide-accent) 15%, transparent),
    transparent 42%
  );
  pointer-events: none;
}

.deck-bar > * {
  position: relative;
  z-index: 1;
}

.deck-bar-info {
  display: flex;
  align-items: center;
  gap: 0.65rem;
  flex: 1 1 0;
  min-inline-size: 0;
  overflow: hidden;
}

.deck-bar-label {
  flex: none;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-weight: 700;
  letter-spacing: 0.08em;
}

.deck-bar-divider {
  flex: none;
  inline-size: 1px;
  block-size: 0.9rem;
  background: color-mix(in srgb, var(--slide-accent) 45%, var(--border-color));
}

.deck-bar-name {
  overflow: hidden;
  color: var(--text-secondary);
  font-size: var(--text-sm);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.deck-progress {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  flex: 1.2 1 0;
  min-inline-size: 0;
  max-inline-size: 28rem;
}

.deck-progress-track {
  position: relative;
  flex: 1;
  block-size: 3px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--slide-accent) 18%, var(--border-subtle));
  overflow: hidden;
}

.deck-progress-fill {
  position: absolute;
  inset-block: 0;
  inset-inline-start: 0;
  border-radius: inherit;
  background: var(--slide-accent);
  box-shadow: 0 0 0.75rem color-mix(in srgb, var(--slide-accent) 55%, transparent);
}

.deck-progress-count {
  flex: none;
  min-inline-size: 3.75rem;
  padding: 0.25rem 0.5rem;
  border: 1px solid color-mix(in srgb, var(--slide-accent) 24%, var(--border-subtle));
  border-radius: 999px;
  background: color-mix(in srgb, var(--slide-accent) 10%, var(--bg-surface));
  color: var(--text-primary);
  font-size: var(--text-xs);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  text-align: center;
}

.deck-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 0.5rem;
  flex: 0 0 auto;
  padding-inline-start: 0.9rem;
  border-inline-start: 1px solid color-mix(in srgb, var(--slide-accent) 24%, var(--border-subtle));
}

.deck-button {
  display: inline-grid;
  place-items: center;
  flex: none;
  inline-size: 2.5rem;
  block-size: 2.5rem;
  padding: 0;
  border: 1px solid color-mix(in srgb, var(--slide-accent) 42%, var(--border-color));
  border-radius: 0.75rem;
  background: linear-gradient(
    145deg,
    color-mix(in srgb, var(--bg-surface) 92%, var(--slide-accent) 8%),
    color-mix(in srgb, var(--bg-surface) 82%, var(--slide-accent) 18%)
  );
  box-shadow:
    0 0.35rem 0.8rem rgb(0 0 0 / 10%),
    inset 0 1px 0 rgb(255 255 255 / 42%);
  color: var(--text-primary);
  cursor: pointer;
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
}

.deck-button:disabled {
  cursor: not-allowed;
  opacity: 0.35;
  box-shadow: none;
}

.deck-button:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 3px;
}

.deck-button:active:not(:disabled) {
  transform: scale(0.94);
}

@media (hover: hover) and (pointer: fine) {
  .deck-button:hover:not(:disabled) {
    border-color: var(--slide-accent);
    box-shadow:
      0 0.65rem 1.1rem rgb(0 0 0 / 16%),
      inset 0 1px 0 rgb(255 255 255 / 48%);
    color: var(--slide-ink);
    transform: translateY(-2px);
  }
}

@media (max-height: 720px) and (min-width: 56.01rem) {
  .slide-frame {
    padding-block: 0.9rem calc(1.05rem + var(--dock-clearance));
    gap: 0.7rem;
  }

  .slide-copy {
    gap: 0.5rem;
  }

  .phone-desc {
    -webkit-line-clamp: 3;
    line-clamp: 3;
  }

  .spec-grid {
    gap: 0.4rem 1rem;
    padding-block-start: 0.55rem;
  }
}

@media (max-width: 56rem) {
  .annual-deck {
    --dock-clearance: 4.75rem;
  }

  .deck-bar {
    gap: 0.55rem;
    inline-size: calc(100% - 1rem);
    min-block-size: 3.35rem;
    padding: 0.45rem;
    border-radius: 1rem;
    inset-block-end: max(0.6rem, env(safe-area-inset-bottom));
  }

  .deck-bar-info {
    display: none;
  }

  .deck-progress {
    flex: 1 1 auto;
    max-inline-size: none;
    padding-inline-start: 0.35rem;
  }

  .deck-progress-count {
    min-inline-size: 3.4rem;
    padding-inline: 0.4rem;
  }

  .deck-actions {
    flex: none;
    gap: 0.35rem;
    padding-inline-start: 0.55rem;
  }

  .deck-button {
    inline-size: 2.35rem;
    block-size: 2.35rem;
    border-radius: 0.7rem;
  }

  .slide-main {
    grid-template-columns: minmax(0, 1fr);
    grid-template-rows: minmax(9rem, 40%) minmax(0, 1fr);
    align-items: stretch;
    gap: 0.5rem;
  }

  .slide-stage {
    order: -1;
  }

  .explore-link {
    inline-size: clamp(4rem, 8.8dvh, 5.5rem);
    font-size: 0.75rem;
  }

  .slide-frame {
    gap: 0.45rem;
    padding: 0.65rem 0.875rem calc(0.85rem + var(--dock-clearance));
  }

  .slide-topline {
    font-size: 0.72rem;
  }

  .slide-copy {
    align-content: start;
    gap: 0.45rem;
    max-inline-size: none;
  }

  .phone-name {
    font-size: clamp(1.5rem, 1.25rem + 1.4vw, 2rem);
  }

  .phone-tagline {
    font-size: 0.9rem;
  }

  .phone-desc {
    -webkit-line-clamp: 3;
    line-clamp: 3;
    font-size: var(--text-xs);
    line-height: 1.65;
  }

  .phone-highlights {
    display: none;
  }

  .spec-grid {
    gap: 0.35rem 0.75rem;
    padding-block-start: 0.5rem;
  }

  .spec-item dt {
    font-size: 0.66rem;
  }

  .spec-item dd {
    font-size: var(--text-xs);
  }

  .slide-actions {
    gap: 0.6rem 0.85rem;
  }

  .detail-link {
    min-block-size: 2.25rem;
    padding: 0.4rem 0.85rem;
    font-size: var(--text-xs);
  }

  .slide-price {
    font-size: var(--text-sm);
  }

  .stage-rank {
    inset-block-end: 0;
    font-size: clamp(5rem, 22vw, 9rem);
  }

  .stage-halo {
    inset: 4% 12%;
  }
}

@media (max-width: 56rem) and (max-height: 720px) {
  .phone-desc {
    -webkit-line-clamp: 2;
    line-clamp: 2;
  }

  .slide-main {
    grid-template-rows: minmax(7rem, 31%) minmax(0, 1fr);
  }
}

@media (max-width: 56rem) and (max-height: 560px) {
  .phone-desc,
  .phone-tagline {
    display: none;
  }
}

@media (prefers-reduced-transparency: reduce) {
  .deck-bar {
    background: var(--bg-surface);
    backdrop-filter: none;
    -webkit-backdrop-filter: none;
  }
}

@media (prefers-reduced-motion: reduce) {
  .deck-progress-fill {
    transition: none;
  }

  .deck-button:active:not(:disabled),
  .deck-button:hover:not(:disabled) {
    transform: none;
  }
}
</style>
