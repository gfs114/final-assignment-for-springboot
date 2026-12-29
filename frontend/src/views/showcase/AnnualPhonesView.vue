<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import gsap from 'gsap'
import { theme, toggleTheme } from '../../utils/core/theme.js'
import { ArrowDown, ArrowRight, ArrowUp, Back, Close, Grid, Moon, RefreshRight, Sunny } from '@element-plus/icons-vue'
import GlassSurface from '../../components/layout/GlassSurface.vue'
import { annualPhones2026 } from '../../data/annualPhones2026.js'
import PhoneModel3D from '../../components/device/PhoneModel3D.vue'
import AnnualAwardBackdrop from '../../components/device/AnnualAwardBackdrop.vue'
import AnnualPhoneExploreView from './AnnualPhoneExploreView.vue'
import harmonyLicense from '../../assets/harmonyos-sans/LICENSE.txt?url'

const catalogBase = import.meta.env.BASE_URL + 'annual-catalog/'
const TOTAL = annualPhones2026.length
const WHEEL_THRESHOLD = 40
const WHEEL_GESTURE_IDLE_MS = 160
const NAVIGATION_LOCK_MS = 500
const route = useRoute()
const router = useRouter()
const scrollerRef = ref(null)
const exploring = computed(() => route.name === 'annual-phone-explore')
const activeIndex = ref(0)
const slideElements = []

let scrollFrame = null
let wheelAccumulator = 0
let wheelTriggered = false
let wheelEndTimer = null
let navigationLockedUntil = 0

const activePhone = computed(() => annualPhones2026[activeIndex.value])
const catalogOpen = ref(false)
const catalogRef = ref(null)
const replay = ref(0)
let motion

function leaveShowcase() {
  if (window.history.state?.back) router.back()
  else router.replace('/')
}

function selectPhone(index) {
  catalogOpen.value = false
  goTo(index, true)
}

function focusCurrentPhone() {
  const list = catalogRef.value
  const current = list?.querySelector('[aria-current="true"]')
  if (!current) return
  // 目录随屏宽切换列数，按当前封面的实际位置居中，无需假设每行等高。
  list.scrollTop = current.offsetTop - (list.clientHeight - current.offsetHeight) / 2
  current.focus({ preventScroll: true })
}

// 型号后缀和代数一起换行，避免 Max 或单个数字落在下一行。
function displayName(name) {
  return name.replace(/Pro Max|XT 2|90 RS|Z Fold Wide|1 VIII/g, part => part.replaceAll(' ', '\u00a0'))
}

// 翻页中断时先还原上一款，避免快速切换后再返回时保留半透明或缩放状态。
function enterSlide(index, previous, replaying = false) {
  motion?.revert()
  const slide = slideElements[index]
  if (!slide) return
  const direction = index < previous ? -1 : 1
  motion = gsap.matchMedia()
  motion.add('(prefers-reduced-motion: no-preference)', () => {
    const timeline = gsap.timeline({ defaults: { ease: 'power3.out' } })
    if (!replaying) {
      timeline.from('.award, .phone-name, .highlights, .slide-actions', {
        y: direction * 14, opacity: previous == null ? 0 : 0.65, duration: 0.36, stagger: 0.045
      }, 0.03)
    }
    timeline.from('.laurel', { scale: 0.65, opacity: 0, duration: 0.48 }, 0.1)
    const counter = slide.querySelector('.capacity')
    if (counter) {
      const capacity = counter.dataset.value
      timeline.fromTo(counter, { textContent: 0 }, {
        textContent: Number(capacity), snap: { textContent: 1 }, duration: 1.45, ease: 'power2.out'
      }, 0.22)
      // 用户可能在数字递增到一半时翻页或开启减少动态效果。
      return () => { counter.textContent = capacity }
    }
  }, slide)
}

function replayMotion() {
  replay.value++
  enterSlide(activeIndex.value, activeIndex.value, true)
}

function normalizeSlide(value) {
  const raw = Array.isArray(value) ? value[0] : value
  const parsed = Number.parseInt(raw, 10)
  if (!Number.isInteger(parsed)) return 0
  return Math.min(TOTAL - 1, Math.max(0, parsed - 1))
}

function pad(value) {
  return String(value).padStart(2, '0')
}

function detailPath(phone) {
  return `/device/${encodeURIComponent(phone.slug)}`
}

function setSlideRef(element, index) {
  slideElements[index] = element
}

function updateScrollState() {
  const scroller = scrollerRef.value
  if (exploring.value || !scroller?.clientHeight) return
  // 每款机型正好占满滚动区，跨过半屏后更新目录、进度和相邻模型。
  const position = scroller.scrollTop / scroller.clientHeight
  // 只更新相邻两屏。跟手滚动时机身向后退，跨过半屏再切换整页背景。
  const first = Math.max(0, Math.floor(position))
  for (let index = first; index <= Math.min(TOTAL - 1, first + 1); index++) {
    const offset = position - index
    slideElements[index]?.style.setProperty('--offset', offset.toFixed(4))
  }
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

function goTo(index, instant = false) {
  const scroller = scrollerRef.value
  if (!scroller) return
  const next = Math.min(TOTAL - 1, Math.max(0, index))
  const slide = slideElements[next]
  if (!slide) return
  const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const distance = Math.abs(next - activeIndex.value)
  scroller.scrollTo({
    top: slide.offsetTop,
    behavior: instant || reduced || distance > 1 ? 'auto' : 'smooth'
  })
}

function normalizeWheelDelta(event) {
  if (event.deltaMode === 1) return event.deltaY * 16
  if (event.deltaMode === 2) return event.deltaY * (scrollerRef.value?.clientHeight || 800)
  return event.deltaY
}

// 触控板有惯性尾段，同一次连续滚动只触发一次翻页。
function onWheel(event) {
  if (exploring.value || event.ctrlKey || event.deltaY === 0) return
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
  if (exploring.value || catalogOpen.value || event.defaultPrevented || event.altKey || event.ctrlKey || event.metaKey) return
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
  if (!exploring.value) enterSlide(activeIndex.value)
  scroller.addEventListener('scroll', onScroll, { passive: true })
  scroller.addEventListener('wheel', onWheel, { passive: false })
  window.addEventListener('keydown', onKeydown)
  window.addEventListener('resize', updateScrollState)
})

onBeforeUnmount(() => {
  motion?.revert()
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
watch(activeIndex, (index, previous) => {
  if (route.path !== '/annual-2026') return
  enterSlide(index, previous)
  if (normalizeSlide(route.query.slide) === index) return
  router.replace({ query: { ...route.query, slide: index + 1 } })
}, { flush: 'post' })

// 直达探索链接也按 slug 选中对应机型，返回和浏览器前进时同步到同一屏。
watch(() => route.fullPath, () => {
  if (!exploring.value && route.path !== '/annual-2026') return
  const index = exploring.value
    ? annualPhones2026.findIndex(phone => phone.slug === route.params.slug)
    : normalizeSlide(route.query.slide)
  if (index < 0) {
    router.replace('/annual-2026')
    return
  }
  if (activeIndex.value === index) return
  activeIndex.value = index
  const scroller = scrollerRef.value
  if (scroller && !exploring.value && Math.abs(scroller.scrollTop - slideElements[index].offsetTop) > 1) {
    scroller.scrollTop = slideElements[index].offsetTop
    updateScrollState()
  }
}, { immediate: true })

watch(exploring, async open => {
  if (open) {
    catalogOpen.value = false
    motion?.revert()
  }
  await nextTick()
  if (!open) {
    goTo(activeIndex.value, true)
    updateScrollState()
  }
  const focus = open ? document.querySelector('.explore-page .back') : slideElements[activeIndex.value]?.querySelector('.explore-link')
  focus?.focus({ preventScroll: true })
})
</script>

<template>
  <main class="annual-deck" :class="{ exploring }" :style="{ '--accent': activePhone.palette.accent }">
    <Transition name="scenery">
      <AnnualAwardBackdrop :key="activePhone.slug" :phone="activePhone" :replay="replay" :explore="exploring" />
    </Transition>
    <AnnualPhoneExploreView :phone="activePhone" :active="exploring" />
    <header class="masthead" :inert="exploring">
      <button type="button" class="back" aria-label="返回" @click="leaveShowcase">
        <GlassSurface />
        <el-icon><Back /></el-icon><span>返回</span>
      </button>
      <h1><b>2026</b> 年度手机</h1>
      <nav aria-label="专题工具">
        <GlassSurface />
        <button type="button" class="theme" :aria-label="theme === 'dark' ? '切换为浅色主题' : '切换为深色主题'" @click="toggleTheme">
          <el-icon><Moon v-if="theme === 'light'" /><Sunny v-else /></el-icon>
        </button>
        <button type="button" class="catalog-link" aria-label="获奖目录" aria-haspopup="dialog" @click="catalogOpen = true">
          <el-icon><Grid /></el-icon><span>获奖目录</span>
        </button>
      </nav>
    </header>

    <div ref="scrollerRef" class="deck-scroll" :inert="exploring" role="region" aria-label="年度手机，可上下滚动或使用方向键切换">
      <section
        v-for="(phone, index) in annualPhones2026"
        :key="phone.slug"
        :ref="(element) => setSlideRef(element, index)"
        class="phone-slide"
        :class="{ 'is-active': index === activeIndex }"
        :style="{ '--accent': phone.palette.accent }"
        :aria-label="`第 ${index + 1} 页，共 ${TOTAL} 页：${phone.name}`"
        :inert="index !== activeIndex"
      >
        <div class="slide-copy">
          <div class="award">
            <span class="award-title">
              <svg v-for="side in ['left', 'right']" :key="side" class="laurel" :class="side" viewBox="0 0 24 40" aria-hidden="true">
                <path fill="none" stroke="currentColor" stroke-width="1.1" d="M22 38C5 33 2 16 10 5"/>
                <path fill="currentColor" d="M8 10Q8 3 15 1Q14 7 8 10M6 16Q1 12 4 5Q8 11 6 16M6 22Q0 19 1 12Q6 16 6 22M9 29Q2 27 1 21Q7 23 9 29M15 35Q7 35 4 29Q11 30 15 35M7 16Q8 10 15 9Q13 15 7 16M7 22Q8 16 14 15Q13 20 7 22M10 28Q9 22 14 20Q15 25 10 28M16 34Q11 29 16 25Q19 29 16 34M22 37Q17 34 19 29Q23 31 22 37"/>
              </svg>
              {{ phone.award }}
            </span>
            <time :datetime="phone.released.replace('.', '-')">{{ phone.released }} 发布</time>
          </div>
          <h2 class="phone-name">{{ displayName(phone.name) }}</h2>
          <dl class="highlights" aria-label="核心亮点">
            <div v-for="item in phone.highlights" :key="item.label">
              <dt>{{ item.label }}</dt>
              <dd v-if="phone.showcase === 'battery' && item.label === '电池容量'">
                <span class="visually-hidden">{{ item.value }}</span>
                <span aria-hidden="true">
                  <span class="capacity" :data-value="parseInt(item.value, 10)">{{ parseInt(item.value, 10) }}</span> mAh
                </span>
              </dd>
              <dd v-else>{{ item.value }}</dd>
            </div>
          </dl>
          <div class="slide-actions">
            <router-link class="explore-link" :to="{ name: 'annual-phone-explore', params: { slug: phone.slug } }">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" aria-hidden="true">
                <path d="m12 2 8 4.5v9L12 20l-8-4.5v-9zM4 6.5l8 4.5 8-4.5M12 11v9"/>
                <path d="M2 13q-2 10 14 8.5m-3-2.5 3 2.5-3 2"/>
              </svg>
              3D 探索
            </router-link>
            <router-link class="detail-link" :to="detailPath(phone)">
              完整参数<el-icon><ArrowRight /></el-icon>
            </router-link>
            <span class="price"><span class="visually-hidden">参考价</span>{{ phone.price }}</span>
          </div>
        </div>

        <div class="slide-stage" :class="{ 'close-up': phone.showcase === 'camera' || phone.showcase === 'ai' || phone.model.motion === 'gimbal' }">
          <Teleport
            v-if="index === activeIndex || (!exploring && Math.abs(activeIndex - index) === 1)"
            defer to="#annual-explore-model" :disabled="!exploring"
          >
            <PhoneModel3D
              :preview="!exploring"
              :auto-orbit="!exploring"
              :replay="index === activeIndex ? replay : 0"
              :phone="phone"
              :active="index === activeIndex"
            />
          </Teleport>
          <router-link
            class="stage-link"
            :to="{ name: 'annual-phone-explore', params: { slug: phone.slug } }"
            :aria-label="`探索 ${phone.name} 立体模型`"
            tabindex="-1"
          />
        </div>
        <a v-if="phone.brand === 'HUAWEI'" class="font-credit" :href="harmonyLicense" target="_blank" rel="noopener">
          屏幕字体 HarmonyOS Sans
        </a>
      </section>
    </div>

    <footer class="deck-bar" :inert="exploring">
      <GlassSurface wide :radius="30" />
      <span class="count">{{ pad(activeIndex + 1) }} <small>/ {{ pad(TOTAL) }}</small></span>
      <div class="progress" role="progressbar" aria-label="浏览进度" :aria-valuemin="1" :aria-valuemax="TOTAL" :aria-valuenow="activeIndex + 1">
        <i v-for="step in TOTAL" :key="step" :class="{ filled: step <= activeIndex + 1 }"></i>
      </div>
      <button v-if="activeIndex < TOTAL - 1" class="next-name" type="button" @click="goTo(activeIndex + 1)">
        <span>下一款</span>{{ annualPhones2026[activeIndex + 1].name }}
      </button>
      <button v-else class="next-name" type="button" @click="goTo(0)">回到第一款</button>
      <div class="arrows">
        <button type="button" class="replay" aria-label="重播展示动效" title="重播展示动效" @click="replayMotion">
          <el-icon><RefreshRight /></el-icon>
        </button>
        <button type="button" :disabled="activeIndex === 0" aria-label="上一部手机" @click="goTo(activeIndex - 1)">
          <el-icon><ArrowUp /></el-icon>
        </button>
        <button type="button" :disabled="activeIndex === TOTAL - 1" aria-label="下一部手机" @click="goTo(activeIndex + 1)">
          <el-icon><ArrowDown /></el-icon>
        </button>
      </div>
    </footer>
    <p class="visually-hidden" role="status" aria-live="polite">
      第 {{ activeIndex + 1 }} 页，共 {{ TOTAL }} 页：{{ activePhone.name }}
    </p>

    <el-dialog v-model="catalogOpen" class="award-dialog" modal-class="award-overlay" title="获奖目录" :show-close="false" width="min(72rem, 94vw)" align-center destroy-on-close @opened="focusCurrentPhone">
      <template #header="{ titleId, close }">
        <h2 :id="titleId" class="catalog-title"><i>2026</i> 获奖目录 <small>共 {{ TOTAL }} 款</small></h2>
        <button type="button" class="catalog-close" aria-label="关闭获奖目录" @click="close">
          <GlassSurface />
          <el-icon><Close /></el-icon>
        </button>
      </template>
      <GlassSurface panel />
      <div ref="catalogRef" class="catalog">
        <button
          v-for="(phone, index) in annualPhones2026"
          :key="phone.slug"
          type="button"
          :style="{ '--cover': phone.palette.accent }"
          :aria-current="index === activeIndex ? 'true' : undefined"
          @click="selectPhone(index)"
        >
          <span class="cover">
            <img :src="catalogBase + phone.slug + '.webp'" alt="" width="432" height="360" decoding="async" />
            <b>{{ pad(phone.rank) }}</b>
          </span>
          <span class="caption">
            <span class="caption-award">{{ phone.award }}<span v-if="index === activeIndex" class="current-mark">当前</span></span>
            <strong>{{ displayName(phone.name) }}</strong>
          </span>
        </button>
      </div>
    </el-dialog>
  </main>
</template>

<style scoped>
.annual-deck {
  position: relative;
  isolation: isolate;
  --text-primary: light-dark(#1b1b20, #fbfaf8);
  --text-muted: light-dark(#5c5c62, #c3c2c7);
  --paper: light-dark(#fcfbf9, #0e0e11);
  --rule: color-mix(in srgb, var(--text-primary) 14%, transparent);
  --tone: light-dark(color-mix(in srgb, var(--accent) 45%, #18120f), var(--accent));
  --gutter: max(5.6vw, (100vw - 90rem) / 2);
  display: grid;
  grid-template-rows: auto minmax(0, 1fr) auto;
  block-size: 100dvh;
  padding-block: env(safe-area-inset-top) env(safe-area-inset-bottom);
  background: var(--paper);
  color: var(--text-primary);
}

button, .slide-actions a {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-block-size: 2.75rem;
  gap: 0.55rem;
  border: 0;
  padding: 0;
  color: inherit;
  background: transparent;
  font-size: 0.95rem;
  font-weight: 500;
  text-decoration: none;
  transition: color 160ms, background-color 160ms, transform 180ms ease-out;
}

button:not(:disabled):hover, .detail-link:hover {
  color: var(--tone);
}

button:not(:disabled):active, .slide-actions a:active { transform: scale(0.96); }

.masthead, .deck-bar {
  margin-inline: var(--gutter);
  display: flex;
  align-items: center;
}

.exploring .masthead,
.exploring .slide-copy,
.exploring .font-credit,
.exploring .deck-bar {
  opacity: 0;
  visibility: hidden;
}

.exploring .deck-scroll {
  overflow: hidden;
}

.exploring:not(:has(.tracking-toggle[aria-pressed="true"])) {
  --gimbal-scan: paused;
}

@media (prefers-reduced-motion: no-preference) {
  .masthead, .slide-copy, .font-credit, .deck-bar {
    transition: opacity 320ms 120ms ease, visibility 0s;
  }

  /* 返回专题时先让机身移出文字区域，再显现奖项和参数。 */
  .slide-copy { transition: opacity 260ms 380ms ease, visibility 0s; }

  .exploring .masthead, .exploring .slide-copy, .exploring .font-credit, .exploring .deck-bar {
    transition: opacity 180ms ease, visibility 0s 180ms;
  }
}

.masthead {
  position: relative;
  justify-content: space-between;
  min-block-size: clamp(4rem, 9dvh, 5.5rem);
}

.masthead h1 {
  position: absolute;
  inset-inline-start: 50%;
  transform: translateX(-50%);
  color: light-dark(#c62828, #ff6b6b);
  font-size: 1.16rem;
  white-space: nowrap;
  letter-spacing: 0.08em;
}

.masthead b {
  display: inline-block;
  vertical-align: -0.06em;
  font: italic 700 1.65rem Georgia, serif;
  letter-spacing: -0.055em;
  margin-inline-end: 0.15rem;
}

nav, .arrows {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}

.masthead .el-icon, .arrows .el-icon {
  font-size: 1.2rem;
}

.masthead .back, .masthead nav, .catalog-close {
  position: relative;
  isolation: isolate;
  border-radius: 2rem;
}

.masthead .back { padding-inline: 1rem; }
.masthead nav { gap: 0; }
.masthead nav button { border-radius: 2rem; }
.catalog-link { position: relative; padding-inline: 0.8rem 1rem; }
.catalog-link::before {
  content: '';
  position: absolute;
  inset-inline-start: 0;
  block-size: 1rem;
  inline-size: 1px;
  background: currentColor;
  opacity: 0.22;
}

.back, .theme, .catalog-close {
  min-inline-size: 2.75rem;
}

.deck-scroll {
  position: relative;
  overflow-y: auto;
  overscroll-behavior: contain;
  scroll-snap-type: y mandatory;
  scrollbar-width: none;
}

.phone-slide {
  --tint: color-mix(in srgb, var(--accent) 52%, var(--text-primary));
  --offset: 0;
  --distance: min(1, max(var(--offset), calc(-1 * var(--offset))));
  position: relative;
  isolation: isolate;
  display: grid;
  align-items: center;
  grid-template-columns: 45% minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr);
  block-size: 100%;
  padding-inline: var(--gutter);
  scroll-snap-align: start;
  scroll-snap-stop: always;
  overflow: clip;
}

.slide-copy {
  z-index: 1;
  min-inline-size: 0;
}

.award {
  display: flex;
  align-items: center;
  gap: 1.25rem;
  font-size: clamp(1rem, 1.4vw, 1.4rem);
}

.award-title {
  display: inline-flex;
  align-items: center;
  gap: 0.32em;
  color: var(--tone);
  font-weight: 600;
  letter-spacing: 0.06em;
}

.laurel { width: 1em; height: 1.66em; }
.laurel.right { order: 1; scale: -1 1; }

.award time {
  color: var(--text-muted);
  font-size: 0.875rem;
  font-variant-numeric: tabular-nums;
  letter-spacing: 0.04em;
}

.phone-name {
  margin-block: clamp(0.75rem, 2.4vh, 1.75rem);
  font-size: clamp(2.15rem, min(4.55vw, 8.4dvh), 5rem);
  line-height: 1.14;
  font-weight: 700;
  word-break: keep-all;
  text-wrap: wrap;
}

.highlights {
  display: grid;
  grid-template-columns: auto auto auto;
  justify-content: start;
  margin: clamp(1rem, 4.8dvh, 3.5rem) 0;
  font-size: clamp(0.9rem, 1.55vw, 1.6rem);
}

.highlights div {
  display: flex;
  flex-direction: column-reverse;
  justify-content: end;
  gap: 0.28rem;
}

.highlights div + div {
  border-inline-start: 1px solid var(--rule);
  margin-inline-start: 1.25em;
  padding-inline-start: 1.25em;
}

.highlights dt { font-size: 0.84rem; color: var(--text-muted); }
.highlights dd { margin: 0; font-weight: 500; line-height: 1.3; }
.capacity { display: inline-grid; font-variant-numeric: tabular-nums; }
.capacity::after { content: attr(data-value); height: 0; visibility: hidden; }

.slide-actions {
  display: flex;
  align-items: center;
  gap: clamp(1rem, 2vw, 2rem);
  flex-wrap: wrap;
}

.slide-actions .explore-link {
  padding: 0 1.55rem;
  min-block-size: 3.2rem;
  background: color-mix(in srgb, var(--text-primary) 92%, var(--accent));
  color: var(--paper);
  border-radius: 2rem;
  font-weight: 600;
  font-size: 1rem;
}

.explore-link svg { inline-size: 1.35rem; transition: transform 260ms ease-out; }
.explore-link:hover svg { transform: rotate(-12deg); }
.explore-link:hover { background: color-mix(in srgb, var(--tint) 56%, var(--text-primary)); }
.slide-actions .detail-link { gap: 0.25rem; }
.price { font-size: 0.98rem; color: var(--text-muted); font-variant-numeric: tabular-nums; }

.slide-stage {
  position: relative;
  height: 92%;
  margin-inline: -1vw -2.5vw;
}

@media (prefers-reduced-motion: no-preference) {
  .scenery-enter-active, .scenery-leave-active { transition: opacity 380ms ease; }
  .scenery-enter-from, .scenery-leave-to { opacity: 0; }

  .slide-stage :deep(.phone-model) {
    transform: translateY(calc(var(--offset) * 6%)) scale(calc(1 - 0.2 * var(--distance)));
  }
}

.slide-stage :deep(.model-canvas) {
  filter: drop-shadow(0 1.5rem 1.2rem rgb(22 16 11 / 14%));
}

.close-up :deep(.model-stage) {
  mask-image: linear-gradient(black 94%, transparent);
}

.stage-link {
  position: absolute;
  inset: 0;
  touch-action: pan-y pinch-zoom;
  cursor: zoom-in;
}

.font-credit {
  position: absolute;
  inset: auto var(--gutter) 1rem auto;
  color: var(--text-muted);
  font-size: 0.75rem;
  text-underline-offset: 0.25em;
}

.deck-bar {
  position: relative;
  isolation: isolate;
  gap: 2.2vw;
  min-block-size: 3.75rem;
  padding-inline: 1.5rem 0.5rem;
  margin-block: clamp(0.25rem, 1dvh, 0.75rem) clamp(0.5rem, 2dvh, 1.5rem);
}

.count {
  font: 700 1.4rem Consolas, monospace;
  white-space: nowrap;
}

.count small, .next-name span {
  font-size: 0.9rem;
  font-weight: 400;
  color: var(--text-muted);
}

.progress {
  display: flex;
  gap: 0.3rem;
  flex: 1;
}

.progress i {
  flex: 1;
  block-size: 3px;
  border-radius: 2px;
  background: color-mix(in srgb, var(--text-primary) 19%, transparent);
  transition: background-color 240ms;
}

.progress .filled { background: var(--tone); }
.next-name { margin-inline-start: 2vw; }
.arrows button { width: 2.75rem; border-radius: 50%; box-shadow: inset 0 0 0 1px var(--rule); }
.arrows button:disabled { opacity: 0.35; }
.arrows button:not(:disabled):hover { background: var(--rule); }
.arrows button:last-child:not(:disabled) { background: var(--text-primary); color: var(--paper); }
.arrows button:last-child:not(:disabled):hover { background: var(--tone); }
.arrows .replay { box-shadow: none; color: var(--text-muted); }
.arrows .replay .el-icon { transition: transform 400ms ease-out; }
.arrows .replay:hover .el-icon { transform: rotate(110deg); }

@media (prefers-reduced-motion: reduce) {
  .arrows .replay { display: none; }
  button, .slide-actions a, .explore-link svg, .progress i { transition: none; }
  button:not(:disabled):active, .slide-actions a:active, .explore-link:hover svg { transform: none; }
}

:deep(.award-overlay) {
  background-color: light-dark(rgb(25 28 38 / 26%), rgb(4 5 10 / 44%));
}

:deep(.award-dialog) {
  --el-dialog-bg-color: transparent;
  --el-dialog-box-shadow: none;
  --el-dialog-padding-primary: clamp(0.9rem, 2vw, 1.75rem);
  isolation: isolate;
  border-radius: 30px;
  color: var(--text-primary);
}

.award-dialog .glass-panel {
  --glass-tint: light-dark(rgb(248 248 251 / 55%), rgb(25 26 35 / 58%));
}

/* 未生成折射滤镜时加深底色，避免专题大标题透过卡片干扰阅读。 */
.award-dialog .glass-panel:not(:has(svg)) {
  --glass-tint: light-dark(rgb(248 248 251 / 84%), rgb(25 26 35 / 86%));
}

:deep(.award-dialog .el-dialog__header) {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 1.1rem;
}

.catalog-close { font-size: 1.25rem; }

.catalog-title {
  display: flex;
  align-items: baseline;
  gap: 0.6rem;
  color: var(--text-primary);
  font-size: clamp(1.2rem, 2vw, 1.6rem);
  line-height: 2.5rem;
}

.catalog-title i {
  font: italic bold 1.14em Georgia, serif;
  color: var(--tone);
}

.catalog-title small {
  font-size: 0.8125rem;
  color: var(--text-muted);
  font-weight: 400;
  white-space: nowrap;
}

.catalog {
  position: relative;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: clamp(0.65rem, 1.35vw, 1.1rem);
  max-block-size: min(76dvh, 100dvh - 9rem);
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 0.2rem;
  scrollbar-width: thin;
  scrollbar-color: var(--rule) transparent;
}

.catalog button {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  grid-template-rows: auto 1fr;
  align-items: stretch;
  gap: 0;
  position: relative;
  border-radius: 1rem;
  color: var(--text-primary);
  text-align: start;
  overflow: hidden;
  background: light-dark(rgb(255 255 255 / 62%), rgb(26 27 34 / 64%));
  box-shadow: 0 2px 5px rgb(12 13 22 / 7%);
  transition: box-shadow 220ms, background-color 220ms;
}

/* 卡片共用弹窗的折射层，滚动时只移动封面和描边。 */
.catalog button::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: inherit;
  pointer-events: none;
  box-shadow:
    inset 0 0 0 1px light-dark(rgb(255 255 255 / 70%), rgb(255 255 255 / 16%)),
    inset 0 1px 1px rgb(255 255 255 / 38%);
}

.cover {
  display: grid;
  place-items: center;
  position: relative;
  isolation: isolate;
  overflow: hidden;
  height: clamp(8.25rem, 20dvh, 13rem);
  background:
    linear-gradient(140deg, rgb(255 255 255 / 14%), transparent 36%),
    radial-gradient(ellipse at 54% 66%, color-mix(in srgb, var(--cover) 59%, transparent), transparent 73%),
    color-mix(in srgb, var(--cover) 18%, transparent);
}

.cover::before {
  content: '';
  position: absolute;
  inset: 18% -24% -28% 4%;
  transform: rotate(-24deg);
  background: repeating-radial-gradient(ellipse, transparent 0 5px, currentColor 5px 6px);
  mask-image: radial-gradient(ellipse, black 25%, transparent 68%);
  opacity: 0.24;
  z-index: -1;
}

.cover img {
  width: 88%;
  height: 92%;
  object-fit: contain;
  position: absolute;
  filter: drop-shadow(0 0.5rem 0.5rem #19131e30);
}

.cover b {
  position: absolute;
  inset: 0.6rem auto auto 0.75rem;
  font: italic 1.35rem Georgia, serif;
  font-variant-numeric: tabular-nums;
}

.caption-award {
  display: flex;
  justify-content: space-between;
  align-items: center;
  min-block-size: 1.45em;
  gap: 0.25rem;
  text-wrap: balance;
}

.current-mark {
  flex-shrink: 0;
  padding: 0.1em 0.55em;
  border-radius: 1rem;
  font-size: 0.9em;
  color: var(--paper);
  background: var(--tone);
  box-shadow: inset 0 1px 1px rgb(255 255 255 / 35%);
}

.caption {
  display: block;
  padding: 0.85rem 1rem;
  color: light-dark(color-mix(in srgb, var(--cover) 31%, #281915), color-mix(in srgb, var(--cover) 82%, white));
  background: linear-gradient(115deg, color-mix(in srgb, var(--cover) 7%, transparent), transparent);
  border-block-start: 1px solid rgb(255 255 255 / 18%);
  font-size: 0.83rem;
  line-height: 1.35;
}

.caption strong {
  display: block;
  margin-top: 0.25rem;
  min-height: 2.7em;
  color: var(--text-primary);
  font-size: clamp(0.95rem, 1.35vw, 1.15rem);
  font-weight: 650;
  text-wrap: balance;
}

.catalog button[aria-current] {
  color: var(--text-primary);
  background-color: light-dark(rgb(255 255 255 / 86%), rgb(25 26 33 / 88%));
  box-shadow: 0 0 0 2px var(--tone), 0 3px 14px color-mix(in srgb, var(--cover) 22%, transparent);
}

@media (hover: hover) {
  .catalog button:not([aria-current]):hover {
    color: var(--text-primary);
    box-shadow: 0 0 0 1px var(--tone), 0 4px 12px rgb(15 17 24 / 10%);
  }
}

.catalog button:focus-visible { outline-offset: 0; outline: 3px solid var(--tone); }

@media (prefers-reduced-transparency: reduce), (forced-colors: active) {
  .catalog button, .catalog button[aria-current] { background-color: light-dark(#fff, #1c1c21); }
  .catalog button[aria-current] { outline: 2px solid var(--tone); }
}

@media (prefers-reduced-motion: reduce) {
  .catalog button { transition: none; }
}

@media (prefers-reduced-motion: no-preference) {
  .cover img { transition: transform 420ms cubic-bezier(.2,.72,.25,1); }
  .catalog button:hover img, .catalog button:focus-visible img { transform: translateY(-2%) scale(1.08); }
}

@media (max-width: 62rem) {
  .catalog { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}

@media (max-width: 44rem) {
  .catalog { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .cover { height: clamp(7rem, 34vw, 11rem); }
  .cover img { width: 86%; height: 80%; bottom: 3%; }
  .cover b { font-size: 1.1rem; inset: 0.4rem auto auto 0.5rem; }
  .caption { padding: 0.65rem; font-size: 0.75rem; }
  .caption strong { font-size: 0.9rem; }
}

@media (max-width: 23rem) {
  .catalog-title i { display: none; }
  .caption { padding-inline: 0.5rem; }
  .current-mark { padding-inline: 0.4em; }
}

@media (max-width: 64rem) and (orientation: portrait), (max-width: 39rem) {
  .annual-deck { --gutter: 5vw; }
  .masthead { min-block-size: 3.6rem; }
  .masthead h1 { font-size: 0.96rem; letter-spacing: normal; }
  .masthead b { font-size: 1.18rem; }
  .masthead .back { padding: 0; }
  .back span, .next-name { display: none; }
  nav button { font-size: 0.8rem; gap: 0.3rem; }
  nav .el-icon { font-size: 1rem; }
  .phone-slide {
    grid-template-columns: 1fr;
    grid-template-rows: minmax(0, 1fr) auto;
    padding-block: 0.5rem 3.5dvh;
  }
  .slide-stage { grid-row: 1; height: 95%; margin: 0 -3vw; }
  .font-credit { inset: 0.55rem var(--gutter) auto auto; }
  .award { font-size: 0.98rem; gap: 0.9rem; }
  .award time { font-size: 0.75rem; }
  .phone-name { font-size: clamp(1.4rem, 7.4vw, 3.1rem); margin-block: 0.65rem; }
  .highlights { margin-block: 2.4dvh; font-size: clamp(0.75rem, 3.65vw, 1.35rem); }
  .highlights dt { font-size: 0.75rem; }
  .highlights div + div { margin-inline-start: 1em; padding-inline-start: 1em; }
  .slide-actions { gap: 4vw; }
  .slide-actions a, .price { font-size: clamp(0.75rem, 3.6vw, 1rem); }
  .slide-actions .explore-link { min-block-size: 2.8rem; padding-inline: 1rem; font-size: clamp(0.875rem, 3.8vw, 1rem); }
  .deck-bar {
    min-block-size: 3.375rem;
    gap: 3vw;
    padding-inline: 1rem 0.3125rem;
    margin-block: 0 0.625rem;
  }
  .count { font-size: 1.1rem; }
  .count small { font-size: 0.8rem; }
  .progress { gap: 2px; }
  .arrows { gap: 0.4rem; }
}

@media (max-width: 23rem) {
  .deck-bar { gap: 0.5rem; padding-inline-start: 0.75rem; }
  .arrows { gap: 0.125rem; }
  .progress { gap: 1px; }
  .masthead h1 { font-size: 0.87rem; }
  .masthead b { font-size: 1rem; }
  .slide-actions { gap: 3vw; }
  .slide-actions .explore-link { padding-inline: 0.8rem; }
}

@media (max-width: 30rem) {
  .catalog-link { padding-inline: 0.55rem 0.75rem; }
  .catalog-link .el-icon { display: none; }
  .masthead h1 { position: static; transform: none; }
}

@media (max-width: 21rem) {
  .catalog-link { padding: 0; min-inline-size: 2.75rem; }
  .catalog-link .el-icon { display: inline-flex; }
  .catalog-link span { display: none; }
}

@media (max-height: 34rem), (max-width: 56rem) and (orientation: landscape) {
  .masthead { min-block-size: 3.1rem; }
  .deck-bar {
    min-block-size: 3rem;
    padding-inline-end: 0.125rem;
    margin-block: 0 0.25rem;
  }
  .next-name, .highlights { display: none; }
  .phone-name { font-size: clamp(1.35rem, 3.7vw, 2.4rem); margin-block: 0.45rem; }
  .slide-actions { gap: 0.75rem; margin-block-start: 0.7rem; }
  .slide-actions a, .price { font-size: 0.8rem; }
  .slide-actions .explore-link { min-block-size: 2.75rem; padding-inline: 0.8rem; }
  .font-credit { inset-block-end: 0.15rem; font-size: 0.72rem; }
}

@media (max-height: 28rem) and (orientation: landscape) {
  .annual-deck { --gutter: 3vw; }
  .phone-slide { grid-template-columns: 52% 48%; grid-template-rows: 100%; padding-block: 0; }
  .slide-stage { grid-area: 1 / 2; height: 88%; }
  .award { font-size: 0.84rem; }
  .font-credit { inset-block-start: auto; }
}

</style>
