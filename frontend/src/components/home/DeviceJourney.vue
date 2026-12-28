<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { chapters, ease, passage } from './journeyTimeline.js'

const emit = defineEmits(['available'])
const props = defineProps({ desktop: Boolean, motion: Boolean })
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
const chapter = ref(0)
const daylight = ref(false)
const title = ref(chapters[0].title)
let world, observer, sizing, raf, generation = 0
let last = 0, progress = 0, target = 0, range = 1, top = 0
let px = 0, py = 0, aimX = 0, aimY = 0
let visible = false, continuous = false

function interrupt(event) {
  if (['PageUp', 'PageDown', 'ArrowUp', 'ArrowDown', 'Home', 'End'].includes(event.key)) stop()
}

function stop() {
  playing.value = false
}

function schedule() {
  if (!raf && visible && world && !document.hidden) raf = requestAnimationFrame(tick)
}

function seek(t, behavior = 'instant') {
  window.scrollTo({ top: top + t * range / 100, behavior })
}

function jump(i) {
  stop()
  seek(chapters[i].mark, 'smooth')
}

function skip() {
  stop()
  const next = track.value.nextElementSibling
  next.focus({ preventScroll: true })
  window.scrollTo({ top: window.scrollY + next.getBoundingClientRect().top - parseFloat(getComputedStyle(stage.value).top), behavior: 'instant' })
}

function play() {
  if (!world) return
  if (progress >= 99.9) {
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

function scroll() {
  target = Math.max(0, Math.min(100, (window.scrollY - top) * 100 / range))
  schedule()
}

function resize() {
  const panel = stage.value
  if (!world || !panel) return
  const oldRange = range
  const inset = parseFloat(getComputedStyle(panel).top)
  top = window.scrollY + track.value.getBoundingClientRect().top - inset
  range = Math.max(1, track.value.offsetHeight - panel.offsetHeight)
  world.resize(panel.clientWidth, panel.clientHeight)
  // 画幅改变会改变漫游区的滚动距离。只在漫游途中按原进度重定位，避免跳回上一幕。
  if (visible && ready.value && oldRange !== range && target > 0 && target < 100) seek(target)
  scroll()
}

function tick(now) {
  raf = 0
  if (!visible || !world || document.hidden) return
  const dt = last ? Math.min(64, now - last) : 16
  last = now
  if (playing.value && ready.value) {
    progress = Math.min(100, progress + dt / 400)
    seek(progress)
    if (progress >= 100) stop()
  } else {
    // 指数跟随与刷新率无关，拖动滚动条也能在停止输入后精确到达目标帧。
    progress += (target - progress) * (1 - Math.exp(-dt / 86))
    if (Math.abs(progress - target) < .008) progress = target
  }
  px += (aimX - px) * (1 - Math.exp(-dt / 180))
  py += (aimY - py) * (1 - Math.exp(-dt / 180))
  const shot = passage(progress)
  chapter.value = shot.index
  title.value = shot.title
  linksReady.value = progress >= 97.5
  showDown.value = progress < 9
  const style = stage.value.style
  style.setProperty('--progress', progress + '%')
  style.setProperty('--ink', shot.opacity)
  style.setProperty('--field', shot.field)
  // 键盘深色背板仍占满画面时沿用浅色控件，退到浅色背景出现后再换色。
  const light = ease(progress, 46.7, 49.5) * (1 - ease(progress, 78, 84))
  daylight.value = light >= .5
  style.setProperty('--day', light * 100 + '%')
  style.setProperty('--spot', shot.from === 5 ? 67 - 17 * shot.mix + '%' : '67%')
  const a = chapters[shot.from], b = chapters[shot.from + 1]
  for (const key of ['bg', 'glow', 'accent']) {
    const blend = key === 'accent' && shot.from === 2 ? light : shot.mix
    style.setProperty('--' + key, 'color-mix(in oklab, ' + a[key] + ', ' + b[key] + ' ' + blend * 100 + '%)')
  }
  try {
    ready.value = world.draw(progress, shot, px, py, continuous ? dt : 0)
  } catch (error) {
    fallback()
    return
  }
  continuous = (playing.value && ready.value) || progress !== target || Math.abs(aimX - px) + Math.abs(aimY - py) > .001
  if (continuous) schedule()
}

function dispose() {
  emit('available', false)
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
    const { createJourney } = await import('./journeyScene.js')
    if (token !== generation) return
    const renderer = new WebGLRenderer({ canvas: canvas.value, context: gl, alpha: true })
    world = createJourney(renderer, schedule, fallback)
    emit('available', true)
    sizing = new ResizeObserver(resize)
    sizing.observe(stage.value)
    sizing.observe(track.value)
    resize()
    progress = target
    observer = new IntersectionObserver(([entry]) => {
      visible = entry.isIntersecting
      if (!visible) stop()
      else scroll()
    })
    observer.observe(stage.value)
  } catch (error) {
    if (token === generation) fallback()
  }
}

function visibility() {
  if (document.hidden) stop()
  else scroll()
}

watch(enabled, start, { flush: 'post' })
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
  <section v-if="enabled" ref="track" class="journey" aria-label="数码设备漫游">
    <div ref="stage" class="cinema" :class="{ daylight, finale: chapter === 6 }"
      @pointermove="pointer" @pointerleave="leave">
      <canvas ref="canvas" aria-hidden="true" @webglcontextlost.prevent="fallback"></canvas>
      <div class="copy" :class="{ backlit: chapter === 2 }" :inert="chapter === 6 && !linksReady">
        <h2>{{ title }}</h2>
        <div v-if="chapter === 6" class="explore">
          <router-link to="/devices">浏览设备</router-link>
          <router-link to="/compare">参数对比</router-link>
        </div>
      </div>
      <nav aria-label="漫游章节">
        <button v-for="(item, i) in chapters" :key="item.title" type="button"
          :aria-label="item.title" :title="item.title" :aria-current="chapter === i ? 'step' : undefined"
          @click="jump(i)"><span /></button>
      </nav>
      <div class="transport">
        <button type="button" class="play" :disabled="!ready" :aria-label="playing ? '暂停漫游' : '播放漫游'" @click="play">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="currentColor" aria-hidden="true">
            <path v-if="playing" d="M6 4h4v16H6zm8 0h4v16h-4z"/>
            <path v-else d="M7 4 20 12 7 20Z"/>
          </svg>
        </button>
        <span class="count">0{{ chapter + 1 }} <span>/ 07</span></span>
        <div class="meter" aria-hidden="true"></div>
        <button type="button" class="skip" @click="skip">跳过动画 <span aria-hidden="true">↓</span></button>
      </div>
      <div v-if="!ready" class="loading" role="status" aria-label="正在载入模型"></div>
      <button v-else-if="chapter === 0 && !playing && showDown" type="button" class="down" @click="jump(1)">向下滚动 <span aria-hidden="true">↓</span></button>
    </div>
  </section>
  <button v-else-if="motion && !failed" type="button" class="enter" @click="optedIn = true">播放 3D 漫游 ▷</button>
</template>

<style scoped>
.journey {
  position: relative;
  height: 780svh;
  background: #100e10;
  overflow-anchor: none;
}
.cinema {
  --accent: #ffab71;
  --glow: #693620;
  --bg: #100e10;
  --ink: 1;
  position: sticky;
  top: var(--header-height);
  isolation: isolate;
  overflow: clip;
  height: calc(100svh - var(--header-height));
  color: #fff9f3;
  background: radial-gradient(ellipse 57% 76% at var(--spot,67%) 44%, var(--glow), transparent 94%), var(--bg);
}
.cinema.daylight { color: color-mix(in srgb, #10253c, #f6fdff calc(100% * var(--field, 0))) }
.cinema { transition: color .16s }
.cinema::after {
  content: '';
  position: absolute;
  inset: 0;
  pointer-events: none;
  opacity: calc(1 - var(--field, 0));
  background: linear-gradient(transparent 79%, color-mix(in srgb, rgb(2 8 19 / 46%), rgb(221 239 250 / 65%) var(--day, 0%)));
}
nav, .copy, .transport { z-index: 1 }

canvas { width: 100%; height: 100%; display: block }
button, .explore a {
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
  top: 46%;
  left: 7.5%;
  width: 34%;
  transform: translateY(-50%);
  opacity: var(--ink);
  pointer-events: none;
}
h2 {
  color: inherit;
  margin: 0;
  font-size: clamp(2rem, 4.65vw, 6rem);
  font-weight: 630;
  line-height: 1.14;
  text-wrap: balance;
}
.backlit h2 { text-shadow: 0 2px 14px rgb(7 26 53 / 62%) }
.finale .copy { top: 79%; left: 10%; width: 80%; text-align: center }
.finale h2 { font-size: clamp(1.5rem, 4.6svh, 3.5rem) }
.explore { display: flex; justify-content: center; gap: 12px; margin-top: 1.8svh; pointer-events: auto }
.explore a, .down {
  font-size: .9rem;
  border-radius: 40px;
  padding: .65rem 1.35rem;
  border: 1px solid #ffffff61;
}
.explore a:first-child { background: #f4f6ff; color: #132239 }
.explore a:hover, .down:hover { background: var(--accent); color: var(--bg) }
.down, .loading { position: absolute; top: 60%; left: 7.5% }
.down { opacity: var(--ink); display: flex; gap: 1.1rem }
.loading { width: 3rem; height: 2px; background: var(--accent); animation: breathe 1.3s ease-in-out infinite alternate }
@keyframes breathe { from { opacity: .22; transform: scaleX(.5) } to { opacity: 1; transform: scaleX(1.4) } }
nav {
  position: absolute;
  top: 48%;
  right: 2%;
  transform: translateY(-50%);
  display: flex;
  flex-direction: column;
}
nav button { width: 42px; height: min(6svh, 40px); display: grid; place-items: center }
nav span { width: 5px; height: 5px; border-radius: 9px; background: currentColor; opacity: .42; transition: height .3s }
nav button[aria-current] span, nav button:hover span { opacity: 1; background: var(--accent); height: 22px }
.transport {
  position: absolute;
  left: 7.5%;
  right: max(8%, 6rem);
  bottom: max(1rem, 4.5svh);
  display: flex;
  gap: clamp(.7rem, 1.8vw, 2rem);
  align-items: center;
}
.play { display: grid; place-items: center; border: 1px solid color-mix(in srgb,currentColor 45%,transparent); border-radius: 50%; width: 42px; height: 42px }
.play:hover, .skip:hover { color: var(--accent) }
.count { font: .85rem 'JetBrains Mono Variable',monospace }
.count span { opacity: .65 }
.meter { flex: 1; height: 2px; background: color-mix(in srgb,currentColor 20%,transparent) }
.meter::before { content: ''; display: block; width: 100%; height: 100%; transform-origin: left; scale: var(--progress, 0%) 1; background: var(--accent) }
.skip { font-size: .86rem; min-height: 42px }
.skip span { margin-left: .4rem }
.enter {
  display: block;
  position: relative;
  z-index: 1;
  margin: 0 auto;
  padding: .65rem 1rem;
  font-size: .88rem;
  color: var(--color-primary);
}
@media (max-aspect-ratio: 6/5), (max-width: 767px) {
  .journey { height: 610svh }
  .copy { top: 14%; text-align: center; left: 5%; width: 90% }
  h2 { font-size: clamp(1.5rem, 6.8vw, 3rem) }
  .down, .loading { left: 50%; top: 76%; transform: translateX(-50%) }
  .transport { left: 5%; right: 4.8rem; bottom: max(1rem, 4svh) }
  nav { right: 0 }
  nav button { width: 30px }
  .finale .copy { top: 74% }
  .finale h2 { font-size: 1.4rem }
  .explore a { font-size: .85rem; padding: .5rem 1rem }
}
@media (max-height: 550px) {
  .down, .count, nav, .finale h2 { display: none }
  .transport { bottom: .25rem; right: 4.5rem }
  .play { width: 32px; height: 32px }
  h2 { font-size: 1.75rem }
  .finale .copy { top: 74% }
}
</style>
