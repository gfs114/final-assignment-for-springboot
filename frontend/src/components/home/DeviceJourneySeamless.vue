<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ArrowDown, ArrowRight, Box, Cpu, Headset, Iphone, Monitor, Platform, Switch } from '@element-plus/icons-vue'
import { chapters as baseChapters, ease, passage } from './journeyTimeline.js'
import { PARTING_END } from './journeyParting.js'

const emit = defineEmits(['available', 'stage-tone'])
const props = defineProps({
  desktop: Boolean,
  motion: Boolean,
  darkMode: Boolean,
  stats: { type: Array, default: () => [] },
  totalCount: { type: Number, default: 0 }
})

const CATEGORY_ICON_MAP = {
  phones: Iphone,
  tablets: Platform,
  laptops: Monitor,
  headphones: Headset,
  'mobile-socs': Cpu,
  cpus: Cpu,
  gpus: Box
}

// 将 1~6 幕与站内真实设备品类绑定，形成「观影即真实数据入口」的极简导览胶囊。
const CHAPTER_CATEGORY_MAP = {
  0: { value: 'phones', label: '手机' },
  1: { value: 'phones', label: '手机' },
  2: { value: 'tablets', label: '平板电脑' },
  3: { value: 'tablets', label: '平板电脑' },
  4: { value: 'headphones', label: '耳机' },
  5: { value: 'headphones', label: '耳机' }
}

const navChapters = [
  ...baseChapters.map((item) => ({ title: item.title, mark: item.mark })),
  { title: '按品类探索', mark: 115 }
]

const track = ref(null)
const stage = ref(null)
const canvas = ref(null)
const optedIn = ref(false)
const failed = ref(false)
const enabled = computed(() => props.motion && !failed.value && (props.desktop || optedIn.value))
const playing = ref(false)
const showDown = ref(true)
const ready = ref(false)
const linksReady = ref(false)
const portalInteractive = ref(false)
const chapter = ref(0)
const daylight = ref(false)
const title = ref(baseChapters[0].title)
const hoveredCategory = ref('')

const hoverWeights = { phones: 0, tablets: 0, headphones: 0 }

let world, observer, sizing, raf, generation = 0
let last = 0, progress = 0, target = 0, range = 1, top = 0
let px = 0, py = 0, aimX = 0, aimY = 0
let visible = false, continuous = false
let lastToneKey = ''

const chapterCategoryEntry = computed(() => {
  const mapping = CHAPTER_CATEGORY_MAP[chapter.value]
  if (!mapping) return null
  const found = (props.stats || []).find((item) => item.value === mapping.value)
  return {
    value: mapping.value,
    label: found?.label || mapping.label,
    count: found?.count ?? null
  }
})

function categoryIcon(value) {
  return CATEGORY_ICON_MAP[value] || Box
}

function padTwo(val) {
  const num = Number(val)
  if (!Number.isFinite(num)) return '--'
  return num < 10 ? `0${num}` : String(num)
}

function emitTone(active, dark) {
  const key = `${active ? 1 : 0}:${dark ? 1 : 0}`
  if (key === lastToneKey) return
  lastToneKey = key
  emit('stage-tone', { active, dark })
}

function interrupt(event) {
  if (['PageUp', 'PageDown', 'ArrowUp', 'ArrowDown', 'Home', 'End'].includes(event.key)) stop()
}

function stop() {
  playing.value = false
}

function schedule() {
  if (!raf && visible && world && !document.hidden) raf = requestAnimationFrame(tick)
}

function seek(u, behavior = 'instant') {
  window.scrollTo({ top: top + (u / PARTING_END) * range, behavior })
}

function jump(i) {
  stop()
  seek(navChapters[i].mark, 'smooth')
}

function enterCorridor() {
  stop()
  seek(115, 'smooth')
}

function scrollBelowStage() {
  stop()
  const next = track.value?.nextElementSibling
  if (!next) return
  const headerEl = document.querySelector('.app-header')
  const headerBottom = headerEl ? headerEl.getBoundingClientRect().bottom : 84
  const dest = window.scrollY + next.getBoundingClientRect().top - headerBottom - 16
  window.scrollTo({ top: Math.max(0, dest), behavior: 'smooth' })
}

function skip() {
  enterCorridor()
}

function replay() {
  if (!enabled.value) {
    optedIn.value = true
    return
  }
  stop()
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

defineExpose({ replay, enterCorridor })

function play() {
  if (!world) return
  if (progress >= 99.5) {
    progress = 0
    seek(0)
  }
  playing.value = !playing.value
  last = 0
  schedule()
}

function pointer(event) {
  if (event.pointerType !== 'mouse') return
  const rect = stage.value.getBoundingClientRect()
  aimX = (event.clientX - rect.left) / rect.width - .5
  aimY = (event.clientY - rect.top) / rect.height - .5
  schedule()
}

function leave() {
  aimX = aimY = 0
  schedule()
}

function onHoverCategory(cat) {
  hoveredCategory.value = cat
  schedule()
}

function scroll() {
  const ratio = (window.scrollY - top) / range
  target = Math.max(0, Math.min(PARTING_END, ratio * PARTING_END))
  if (!visible || ratio > 1.02) {
    emitTone(false, false)
  }
  schedule()
}

function resize() {
  const panel = stage.value
  if (!world || !panel) return
  const oldRange = range
  top = window.scrollY + track.value.getBoundingClientRect().top
  range = Math.max(1, track.value.offsetHeight - panel.offsetHeight)
  world.resize(panel.clientWidth, panel.clientHeight)
  if (visible && ready.value && oldRange !== range && target > 0 && target < PARTING_END) seek(target)
  scroll()
}

function tick(now) {
  raf = 0
  if (!visible || !world || document.hidden) return
  const dt = last ? Math.min(64, now - last) : 16
  last = now

  if (playing.value && ready.value) {
    // 自动播放完成 7 幕后在全家福平滑停驻，保留用户自主向下探索第 8 幕破壁走廊的掌控权。
    progress = Math.min(100, progress + dt / 400)
    seek(progress)
    if (progress >= 100) stop()
  } else {
    progress += (target - progress) * (1 - Math.exp(-dt / 86))
    if (Math.abs(progress - target) < .008) progress = target
  }

  px += (aimX - px) * (1 - Math.exp(-dt / 180))
  py += (aimY - py) * (1 - Math.exp(-dt / 180))

  // 品类悬停权重阻尼插值，驱动 3D 对应真机丝滑前探与复位
  let hoverMoving = false
  const hoverDecay = 1 - Math.exp(-dt / 130)
  for (const key of ['phones', 'tablets', 'headphones']) {
    const goal = hoveredCategory.value === key && progress >= 104 ? 1 : 0
    hoverWeights[key] += (goal - hoverWeights[key]) * hoverDecay
    if (Math.abs(goal - hoverWeights[key]) > 0.004) hoverMoving = true
    else hoverWeights[key] = goal
  }

  const clampedT = Math.min(100, progress)
  const shot = passage(clampedT)
  const inParting = progress >= 101.5
  chapter.value = inParting ? 7 : shot.index
  title.value = shot.title

  // 第 7 幕标题在 u = 100.5~104.5 随破壁过程柔和上浮淡出，避免与第 8 幕品类矩阵重叠
  const finaleFadeOut = 1 - ease(progress, 100.5, 104.8)
  const copyOpacity = progress > 100 ? shot.opacity * finaleFadeOut : shot.opacity
  linksReady.value = progress >= 97.5 && progress < 103.5
  showDown.value = progress < 9

  // 第 8 幕破壁走廊参数：先等设备散阵腾出中轴空间（u=106.5），再清晰浮现居中单行品类面板，避免中段穿帮
  const partBgMix = ease(progress, 100.8, 112.5)
  const portalAlpha = ease(progress, 106.8, 113.5)
  const transportAlpha = 1 - ease(progress, 109.5, 114.5)
  portalInteractive.value = portalAlpha > 0.65

  const style = stage.value.style
  style.setProperty('--progress', (progress / PARTING_END) * 100 + '%')
  style.setProperty('--ink', String(copyOpacity))
  style.setProperty('--field', String(shot.field))
  style.setProperty('--portal-alpha', String(portalAlpha))
  style.setProperty('--portal-shift', `${(1 - portalAlpha) * 28}px`)
  style.setProperty('--transport-alpha', String(transportAlpha))
  style.setProperty('--finale-shift', `${(1 - finaleFadeOut) * -24}px`)

  const baseLight = ease(clampedT, 46.7, 49.5) * (1 - ease(clampedT, 78, 84))
  const endLight = props.darkMode ? 0 : partBgMix
  const light = Math.max(baseLight, endLight)
  daylight.value = light >= 0.5
  style.setProperty('--day', light * 100 + '%')
  style.setProperty('--spot', shot.from === 5 ? 67 - 17 * shot.mix + '%' : '67%')

  if (progress <= 100.2) {
    const a = baseChapters[shot.from], b = baseChapters[shot.from + 1]
    for (const key of ['bg', 'glow', 'accent']) {
      const blend = key === 'accent' && shot.from === 2 ? baseLight : shot.mix
      style.setProperty('--' + key, 'color-mix(in oklab, ' + a[key] + ', ' + b[key] + ' ' + blend * 100 + '%)')
    }
  } else {
    const finaleChapter = baseChapters[6]
    const targetBg = props.darkMode ? '#0a0b0e' : '#f2f3f5'
    const targetAccent = props.darkMode ? '#60a5fa' : '#1d4ed8'
    style.setProperty('--bg', `color-mix(in oklab, ${finaleChapter.bg}, ${targetBg} ${partBgMix * 100}%)`)
    style.setProperty('--glow', `color-mix(in oklab, ${finaleChapter.glow}, transparent ${partBgMix * 100}%)`)
    style.setProperty('--accent', `color-mix(in oklab, ${finaleChapter.accent}, ${targetAccent} ${partBgMix * 100}%)`)
  }

  // 同步通知顶部导航栏当前 3D 舞台处于暗影棚还是亮色/正文区
  const stageStillInView = visible && progress < 113.5
  emitTone(stageStillInView, stageStillInView && !daylight.value)

  try {
    ready.value = world.draw(progress, shot, px, py, continuous ? dt : 0, hoverWeights)
  } catch {
    fallback()
    return
  }

  continuous = (playing.value && ready.value)
    || progress !== target
    || Math.abs(aimX - px) + Math.abs(aimY - py) > .001
    || hoverMoving
  if (continuous) schedule()
}

function dispose() {
  emit('available', false)
  emitTone(false, false)
  generation++
  stop()
  cancelAnimationFrame(raf)
  raf = 0
  visible = continuous = ready.value = false
  observer?.disconnect()
  sizing?.disconnect()
  world?.dispose()
  world = null
}

function fallback() {
  if (window.scrollY > top && window.scrollY < top + range) seek(0)
  failed.value = true
}

async function start() {
  dispose()
  if (!enabled.value) return
  const token = generation
  try {
    const { WebGLRenderer } = await import('./heroLabThree.js')
    if (token !== generation) return
    const gl = canvas.value.getContext('webgl2', { alpha: true, antialias: false })
    if (!gl) return fallback()
    const { createSeamlessJourney } = await import('./journeySceneSeamless.js')
    if (token !== generation) return
    const renderer = new WebGLRenderer({ canvas: canvas.value, context: gl, alpha: true })
    world = createSeamlessJourney(renderer, schedule, fallback)
    emit('available', true)
    sizing = new ResizeObserver(resize)
    sizing.observe(stage.value)
    sizing.observe(track.value)
    resize()
    progress = target
    observer = new IntersectionObserver(([entry]) => {
      visible = entry.isIntersecting
      if (!visible) {
        stop()
        emitTone(false, false)
      } else {
        scroll()
      }
    })
    observer.observe(stage.value)
  } catch {
    if (token === generation) fallback()
  }
}

function visibility() {
  if (document.hidden) stop()
  else scroll()
}

watch(enabled, start, { flush: 'post' })
watch(() => props.darkMode, () => schedule())

onMounted(() => {
  window.addEventListener('scroll', scroll, { passive: true })
  window.addEventListener('wheel', stop, { passive: true })
  window.addEventListener('touchmove', stop, { passive: true })
  window.addEventListener('keydown', interrupt)
  document.addEventListener('visibilitychange', visibility)
  start()
})

onBeforeUnmount(() => {
  dispose()
  window.removeEventListener('scroll', scroll)
  window.removeEventListener('wheel', stop)
  window.removeEventListener('touchmove', stop)
  window.removeEventListener('keydown', interrupt)
  document.removeEventListener('visibilitychange', visibility)
})
</script>

<template>
  <section v-if="enabled" ref="track" class="journey-seamless" aria-label="数码设备一镜到底漫游">
    <div
      ref="stage"
      class="cinema"
      :class="{ daylight, finale: chapter === 6, parting: chapter === 7, 'is-dark-theme': darkMode }"
      @pointermove="pointer"
      @pointerleave="leave"
    >
      <canvas ref="canvas" aria-hidden="true" @webglcontextlost.prevent="fallback"></canvas>

      <!-- 第 1~7 幕文案与实库品类胶囊 -->
      <div
        v-show="chapter < 7 || !portalInteractive"
        class="copy"
        :class="{ backlit: chapter === 2 }"
        :inert="chapter === 6 && !linksReady"
      >
        <h2>{{ title }}</h2>

        <router-link
          v-if="chapter < 6 && chapterCategoryEntry"
          class="chapter-live-pill"
          :to="`/category/${chapterCategoryEntry.value}`"
        >
          <span>{{ chapterCategoryEntry.label }}</span>
          <span v-if="chapterCategoryEntry.count != null" class="pill-count">{{ chapterCategoryEntry.count }} 款</span>
          <el-icon aria-hidden="true"><ArrowRight /></el-icon>
        </router-link>

        <div v-if="chapter === 6" class="explore">
          <router-link to="/devices">浏览全部机型</router-link>
          <router-link to="/compare">参数对比</router-link>
          <router-link to="/chip-map">芯片图谱</router-link>
          <button type="button" class="explore-continue" @click="enterCorridor">
            <span>继续探索</span>
            <el-icon aria-hidden="true"><ArrowDown /></el-icon>
          </button>
        </div>
      </div>

      <!-- 第 8 幕破壁通道：全家福向左右散阵让位后，真实「按品类探索」面板直接浮现于 3D 中央空间 -->
      <div class="corridor-portal" :class="{ 'is-ready': portalInteractive }" :inert="!portalInteractive">
        <div class="corridor-card">
          <div class="corridor-head">
            <div class="corridor-title-group">
              <h2 id="home-categories">按品类探索</h2>
              <span v-if="totalCount > 0" class="corridor-stat">已收录 {{ totalCount }} 款</span>
            </div>
            <router-link class="corridor-all-link" to="/devices">
              <span>全部机型</span>
              <el-icon aria-hidden="true"><ArrowRight /></el-icon>
            </router-link>
          </div>

          <ul class="corridor-ruler" aria-label="按品类筛选设备">
            <li v-for="item in stats" :key="item.value">
              <router-link
                class="corridor-cell"
                :class="{ 'is-hovered': hoveredCategory === item.value }"
                :to="`/category/${item.value}`"
                @mouseenter="onHoverCategory(item.value)"
                @mouseleave="onHoverCategory('')"
                @focus="onHoverCategory(item.value)"
                @blur="onHoverCategory('')"
              >
                <div class="cell-top">
                  <el-icon class="cell-icon" aria-hidden="true">
                    <component :is="categoryIcon(item.value)" />
                  </el-icon>
                  <span class="cell-count">{{ item.count == null ? '--' : padTwo(item.count) }}</span>
                </div>
                <span class="cell-label">{{ item.label }}</span>
              </router-link>
            </li>
          </ul>

          <div class="corridor-foot">
            <div class="corridor-tools">
              <router-link class="tool-chip" to="/compare">
                <el-icon aria-hidden="true"><Switch /></el-icon>
                <span>AI 场景裁决</span>
              </router-link>
              <router-link class="tool-chip" to="/compare?mode=upgrade">
                <el-icon aria-hidden="true"><Switch /></el-icon>
                <span>换机体检</span>
              </router-link>
              <router-link class="tool-chip" to="/chip-map">
                <el-icon aria-hidden="true"><Cpu /></el-icon>
                <span>芯片图谱</span>
              </router-link>
            </div>
            <button type="button" class="corridor-next-btn" @click="scrollBelowStage">
              <span>进入热门榜单</span>
              <el-icon aria-hidden="true"><ArrowDown /></el-icon>
            </button>
          </div>
        </div>
      </div>

      <nav class="chapter-dots" aria-label="漫游章节">
        <button
          v-for="(item, i) in navChapters"
          :key="item.title"
          type="button"
          :aria-label="item.title"
          :title="item.title"
          :aria-current="chapter === i ? 'step' : undefined"
          @click="jump(i)"
        ><span /></button>
      </nav>

      <div class="transport" :inert="chapter === 7 && portalInteractive">
        <button type="button" class="play" :disabled="!ready" :aria-label="playing ? '暂停漫游' : '播放漫游'" @click="play">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="currentColor" aria-hidden="true">
            <path v-if="playing" d="M6 4h4v16H6zm8 0h4v16h-4z"/>
            <path v-else d="M7 4 20 12 7 20Z"/>
          </svg>
        </button>
        <span class="count">0{{ chapter + 1 }} <span>/ 08</span></span>
        <div class="meter" aria-hidden="true"></div>
        <button type="button" class="skip" @click="skip">跳过动画 <span aria-hidden="true">↓</span></button>
      </div>

      <div v-if="!ready" class="loading" role="status" aria-label="正在载入模型"></div>
      <button v-else-if="chapter === 0 && !playing && showDown" type="button" class="down" @click="jump(1)">
        向下滚动 <span aria-hidden="true">↓</span>
      </button>
    </div>
  </section>
  <button v-else-if="motion && !failed" type="button" class="enter-mobile" @click="optedIn = true">
    播放 3D 一镜到底漫游 ▷
  </button>
</template>

<style scoped>
.journey-seamless {
  position: relative;
  height: 920svh;
  margin-top: calc(-1 * var(--header-height));
  background: #100e10;
  overflow-anchor: none;
}

.cinema {
  --accent: #ffab71;
  --glow: #693620;
  --bg: #100e10;
  --ink: 1;
  --portal-alpha: 0;
  --portal-shift: 28px;
  --transport-alpha: 1;
  --finale-shift: 0px;
  position: sticky;
  top: 0;
  isolation: isolate;
  overflow: clip;
  height: 100svh;
  color: #fff9f3;
  background: radial-gradient(ellipse 57% 76% at var(--spot, 67%) 44%, var(--glow), transparent 94%), var(--bg);
  transition: color 180ms ease;
}

.cinema.daylight {
  color: color-mix(in srgb, #10253c, #f6fdff calc(100% * var(--field, 0)));
}

.cinema::after {
  content: '';
  position: absolute;
  inset: 0;
  pointer-events: none;
  opacity: calc((1 - var(--field, 0)) * (1 - var(--portal-alpha, 0)));
  background: linear-gradient(transparent 79%, color-mix(in srgb, rgb(2 8 19 / 46%), rgb(221 239 250 / 65%) var(--day, 0%)));
}

canvas {
  width: 100%;
  height: 100%;
  display: block;
}

.chapter-dots,
.copy,
.transport,
.corridor-portal {
  z-index: 2;
}

button,
.explore a,
.chapter-live-pill {
  font: inherit;
  background: transparent;
  border: 0;
  padding: 0;
  color: inherit;
  text-decoration: none;
  cursor: pointer;
  touch-action: manipulation;
}

.copy {
  position: absolute;
  top: 47%;
  left: 7.5%;
  width: 35%;
  transform: translateY(calc(-50% + var(--finale-shift)));
  opacity: var(--ink);
  pointer-events: none;
}

.copy h2 {
  color: inherit;
  margin: 0;
  font-size: clamp(2rem, 4.55vw, 5.75rem);
  font-weight: 630;
  line-height: 1.14;
  letter-spacing: 0;
  text-wrap: balance;
}

.backlit h2 {
  text-shadow: 0 2px 14px rgb(7 26 53 / 62%);
}

.chapter-live-pill {
  margin-top: 1.15rem;
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
  padding: 0.45rem 0.95rem;
  border-radius: 999px;
  border: 1px solid color-mix(in srgb, currentColor 28%, transparent);
  background: color-mix(in srgb, currentColor 10%, transparent);
  backdrop-filter: blur(12px);
  font-size: 0.84rem;
  font-weight: 500;
  pointer-events: auto;
  transition: background-color 180ms ease, border-color 180ms ease, transform 180ms ease;
}

.chapter-live-pill:hover {
  border-color: var(--accent);
  background: color-mix(in srgb, var(--accent) 22%, transparent);
  transform: translateX(3px);
}

.pill-count {
  font-family: "JetBrains Mono Variable", ui-monospace, monospace;
  font-size: 0.78rem;
  opacity: 0.85;
}

.finale .copy,
.parting .copy {
  top: 79%;
  left: 10%;
  width: 80%;
  text-align: center;
}

.finale .copy h2,
.parting .copy h2 {
  font-size: clamp(1.5rem, 4.4svh, 3.35rem);
}

.explore {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 0.7rem;
  margin-top: 1.8svh;
  pointer-events: auto;
}

.explore a,
.explore-continue,
.down {
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  font-size: 0.88rem;
  border-radius: 999px;
  padding: 0.62rem 1.25rem;
  border: 1px solid color-mix(in srgb, currentColor 38%, transparent);
  transition: background-color 160ms ease, color 160ms ease, border-color 160ms ease;
}

.explore a:first-child {
  background: #f4f6ff;
  color: #132239;
  border-color: #f4f6ff;
  font-weight: 600;
}

.explore a:hover,
.explore-continue:hover,
.down:hover {
  background: var(--accent);
  border-color: var(--accent);
  color: var(--bg);
}

.down,
.loading {
  position: absolute;
  top: 64%;
  left: 7.5%;
}

.down {
  opacity: var(--ink);
  gap: 0.85rem;
}

.loading {
  width: 3rem;
  height: 2px;
  background: var(--accent);
  animation: breathe 1.3s ease-in-out infinite alternate;
}

/* ==================== 第 8 幕：3D 破壁走廊中的真实「按品类探索」面板 ==================== */
.corridor-portal {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: calc(var(--header-height) + 1.5rem) clamp(1rem, 4vw, 3rem) 2.5rem;
  opacity: var(--portal-alpha);
  transform: translateY(var(--portal-shift));
  pointer-events: none;
}

.corridor-portal.is-ready {
  pointer-events: auto;
}

.corridor-card {
  inline-size: min(100%, 49rem);
  display: flex;
  flex-direction: column;
  gap: 0.9375rem;
  padding: clamp(1.125rem, 2.2vw, 1.5rem) clamp(1.125rem, 2.4vw, 1.625rem);
  border-radius: 1.25rem;
  border: 1px solid rgb(15 23 42 / 11%);
  background: rgb(255 255 255 / 84%);
  backdrop-filter: blur(22px) saturate(140%);
  box-shadow: 0 24px 64px rgb(15 23 42 / 10%);
  color: #090b10;
}

.is-dark-theme .corridor-card {
  border-color: rgb(255 255 255 / 12%);
  background: rgb(16 19 27 / 78%);
  box-shadow: 0 28px 70px rgb(0 0 0 / 50%);
  color: #f5f7fb;
}

.corridor-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
}

.corridor-title-group {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}

.corridor-head h2 {
  margin: 0;
  font-size: clamp(1.375rem, 2.2vw, 1.875rem);
  font-weight: 600;
  letter-spacing: 0;
  line-height: 1.2;
}

.corridor-stat {
  padding: 0.2rem 0.6875rem;
  border-radius: 999px;
  background: rgb(29 78 216 / 10%);
  color: #1d4ed8;
  font-family: "JetBrains Mono Variable", ui-monospace, monospace;
  font-size: 0.78rem;
  font-weight: 600;
}

.is-dark-theme .corridor-stat {
  background: rgb(96 165 250 / 16%);
  color: #93c5fd;
}

.corridor-all-link {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  font-size: 0.875rem;
  font-weight: 500;
  color: #1d4ed8;
  text-decoration: none;
}

.is-dark-theme .corridor-all-link {
  color: #93c5fd;
}

.corridor-all-link:hover {
  text-decoration: underline;
}

.corridor-ruler {
  margin: 0;
  padding: 0;
  list-style: none;
  display: grid;
  grid-template-columns: repeat(7, minmax(0, 1fr));
  gap: 0.5rem;
}

.corridor-cell {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  padding: 0.75rem 0.6875rem;
  border: 1px solid rgb(15 23 42 / 10%);
  border-radius: 0.75rem;
  background: rgb(255 255 255 / 90%);
  color: inherit;
  text-decoration: none;
  transition: border-color 160ms ease, transform 160ms ease, box-shadow 160ms ease, background-color 160ms ease;
}

.is-dark-theme .corridor-cell {
  border-color: rgb(255 255 255 / 10%);
  background: rgb(24 28 40 / 82%);
}

.corridor-cell:hover,
.corridor-cell.is-hovered {
  border-color: #1d4ed8;
  transform: translateY(-2px);
  box-shadow: 0 10px 24px rgb(29 78 216 / 12%);
}

.is-dark-theme .corridor-cell:hover,
.is-dark-theme .corridor-cell.is-hovered {
  border-color: #60a5fa;
  box-shadow: 0 12px 26px rgb(0 0 0 / 40%);
}

.cell-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.cell-icon {
  font-size: 1.125rem;
  color: #1d4ed8;
}

.is-dark-theme .cell-icon {
  color: #60a5fa;
}

.cell-count {
  font-family: "JetBrains Mono Variable", ui-monospace, monospace;
  font-size: 0.8125rem;
  font-weight: 600;
  opacity: 0.72;
}

.cell-label {
  font-size: 0.8125rem;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.corridor-foot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.625rem;
  padding-top: 0.75rem;
  border-top: 1px solid rgb(15 23 42 / 9%);
}

.is-dark-theme .corridor-foot {
  border-top-color: rgb(255 255 255 / 10%);
}

.corridor-tools {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.tool-chip {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  height: 2rem;
  padding-inline: 0.875rem;
  border-radius: 999px;
  border: 1px solid rgb(15 23 42 / 14%);
  background: rgb(255 255 255 / 72%);
  color: inherit;
  font-size: 0.8125rem;
  font-weight: 500;
  text-decoration: none;
  transition: border-color 150ms ease, background-color 150ms ease;
}

.is-dark-theme .tool-chip {
  border-color: rgb(255 255 255 / 16%);
  background: rgb(255 255 255 / 6%);
}

.tool-chip:hover {
  border-color: #1d4ed8;
  background: rgb(29 78 216 / 10%);
}

.is-dark-theme .tool-chip:hover {
  border-color: #60a5fa;
  background: rgb(96 165 250 / 16%);
}

.corridor-next-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  height: 2.125rem;
  padding-inline: 1rem;
  border-radius: 999px;
  background: #090b10;
  color: #ffffff;
  font-size: 0.8125rem;
  font-weight: 500;
  transition: opacity 150ms ease;
}

.is-dark-theme .corridor-next-btn {
  background: #f5f7fb;
  color: #090b10;
}

.corridor-next-btn:hover {
  opacity: 0.88;
}

/* ==================== 章节圆点与电影进度条 ==================== */
.chapter-dots {
  position: absolute;
  top: 50%;
  right: 1.8%;
  transform: translateY(-50%);
  display: flex;
  flex-direction: column;
}

.chapter-dots button {
  width: 40px;
  height: min(5.5svh, 38px);
  display: grid;
  place-items: center;
}

.chapter-dots span {
  width: 5px;
  height: 5px;
  border-radius: 9px;
  background: currentColor;
  opacity: 0.42;
  transition: height 280ms ease;
}

.chapter-dots button[aria-current] span,
.chapter-dots button:hover span {
  opacity: 1;
  background: var(--accent);
  height: 22px;
}

.transport {
  position: absolute;
  left: 7.5%;
  right: max(8%, 6rem);
  bottom: max(1rem, 4svh);
  display: flex;
  gap: clamp(0.7rem, 1.8vw, 2rem);
  align-items: center;
  opacity: var(--transport-alpha);
  transition: opacity 160ms ease;
}

.play {
  display: grid;
  place-items: center;
  border: 1px solid color-mix(in srgb, currentColor 45%, transparent);
  border-radius: 50%;
  width: 42px;
  height: 42px;
}

.play:hover,
.skip:hover {
  color: var(--accent);
}

.count {
  font: 0.85rem 'JetBrains Mono Variable', monospace;
}

.count span {
  opacity: 0.65;
}

.meter {
  flex: 1;
  height: 2px;
  background: color-mix(in srgb, currentColor 20%, transparent);
}

.meter::before {
  content: '';
  display: block;
  width: 100%;
  height: 100%;
  transform-origin: left;
  scale: var(--progress, 0%) 1;
  background: var(--accent);
}

.skip {
  font-size: 0.86rem;
  min-height: 42px;
}

.skip span {
  margin-left: 0.4rem;
}

.enter-mobile {
  display: block;
  position: relative;
  z-index: 1;
  margin: 0 auto;
  padding: 0.65rem 1rem;
  font-size: 0.88rem;
  color: var(--color-primary);
}

@keyframes breathe {
  from { opacity: 0.22; transform: scaleX(0.5); }
  to { opacity: 1; transform: scaleX(1.4); }
}

@media (max-width: 960px) {
  .corridor-ruler { grid-template-columns: repeat(4, minmax(0, 1fr)); }
}

@media (max-aspect-ratio: 6/5), (max-width: 767px) {
  .journey-seamless { height: 740svh; }
  .copy { top: 15%; text-align: center; left: 5%; width: 90%; }
  .copy h2 { font-size: clamp(1.5rem, 6.8vw, 3rem); }
  .down, .loading { left: 50%; top: 76%; transform: translateX(-50%); }
  .transport { left: 5%; right: 4.8rem; bottom: max(1rem, 4svh); }
  .chapter-dots { right: 0; }
  .chapter-dots button { width: 30px; }
  .finale .copy, .parting .copy { top: 74%; }
  .finale .copy h2, .parting .copy h2 { font-size: 1.4rem; }
  .corridor-ruler { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
