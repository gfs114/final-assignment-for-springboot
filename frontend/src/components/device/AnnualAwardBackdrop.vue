<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import gsap from 'gsap'

const props = defineProps({
  phone: { type: Object, required: true },
  explore: Boolean,
  replay: { type: Number, default: 0 }
})

const backdrop = ref(null)
const category = computed(() => props.phone.showcase || props.phone.model.motion)
const scene = computed(() => {
  // 三折屏以年度机皇身份开场，机身仍按原来的三折动画展开。
  if (props.phone.form?.panels === 3) return 'foil'
  switch (category.value) {
    case 'fold': return 'fold'
    case 'camera':
    case 'gimbal':
    case 'cinema': return 'iris'
    case 'speed':
    case 'gaming': return 'speed'
    case 'battery': return 'pulse'
    case 'ai': return 'particles'
    default: return 'foil'
  }
})

// 过渡期间前后两款会短暂共存，渐变引用必须指向各自的 SVG。
const ink = computed(() => 'award-ink-' + props.phone.slug)
const wave = computed(() => {
  const lines = []
  for (let i = 0; i < 54; i++) {
    const t = i / 53
    if (scene.value === 'foil') {
      lines.push(`M-40 ${960 - 90 * t} C425 ${680 + 480 * t} 740 ${1050 - 830 * t} 1050 ${230 - 530 * t}`)
    } else {
      lines.push(`M-60 ${790 + t * 130} C365 ${910 - t * 300} 640 ${300 + t * 760} 1080 ${350 - t * 240}`)
    }
  }
  return lines
})

let motion

function play() {
  motion?.revert()
  motion = gsap.matchMedia()
  motion.add('(prefers-reduced-motion: no-preference)', () => {
    // 入场和重播交给时间轴，材质的慢速光影由样式层独立控制。
    const timeline = gsap.timeline({ defaults: { ease: 'power3.out', clearProps: 'transform,opacity' } })
    const duration = props.explore ? 0.85 : 1.65
    timeline.from('.glow', { scale: 0.7, opacity: 0.35, duration }, 0)
    switch (scene.value) {
      case 'foil':
        timeline.from('.ribbons', {
          yPercent: 9, rotation: category.value === 'design' ? -8 : 5, duration
        }, 0)
        break
      case 'fold':
        timeline.from('.facet', {
          [props.phone.form.axis === 'y' ? 'scaleY' : 'scaleX']: 0.12,
          opacity: 0.25, transformOrigin: 'left top',
          duration: props.explore ? 0.65 : props.phone.model.openDuration || 1.4,
          stagger: 0.075
        }, 0)
        break
      case 'iris':
        timeline.from('.lens', {
          rotation: category.value === 'gimbal' ? 42 : -32,
          scale: 1.24, duration: duration * 1.35, ease: 'power2.inOut'
        }, 0)
        break
      case 'speed':
        timeline.from('.streaks', {
          xPercent: -22, yPercent: category.value === 'gaming' ? 20 : 0,
          opacity: 0.1, duration: duration * 0.7
        }, 0)
        break
      case 'pulse':
        timeline.from('.ribbons', { scaleY: 0.35, yPercent: 12, duration }, 0)
          .fromTo('.charge', { xPercent: -100, opacity: 1 }, { xPercent: 110, duration, ease: 'power1.inOut' }, 0)
        break
      case 'particles':
        timeline.from('.dust', { rotation: '-=20', scale: 0.5, opacity: 0, duration, stagger: 0.16 }, 0)
    }
  }, backdrop.value)
}

onMounted(play)
watch(() => props.replay, play)
onBeforeUnmount(() => motion?.revert())
</script>

<template>
  <div
    ref="backdrop"
    class="award-backdrop"
    :class="[scene, { explore, vertical: phone.form?.axis === 'y', gaming: category === 'gaming', gimbal: category === 'gimbal' }]"
    :style="{ '--accent': phone.palette.accent }"
    aria-hidden="true"
  >
    <div class="glow"></div>
    <div class="explore-shade"></div>
    <svg v-if="scene === 'foil' || scene === 'pulse'" class="ribbons" viewBox="0 0 1000 1000" preserveAspectRatio="none" fill="none">
      <defs>
        <linearGradient :id="ink" x1="0" y1=".75" x2="1" y2=".25">
          <stop stop-color="var(--metal)" stop-opacity=".3" />
          <stop offset=".35" stop-color="var(--shine)" />
          <stop offset=".5" stop-color="var(--metal)" stop-opacity=".6" />
          <stop offset=".7" stop-color="var(--shine)" />
          <stop offset="1" stop-color="var(--metal)" />
        </linearGradient>
      </defs>
      <g :stroke="`url(#${ink})`">
        <path v-for="(line, i) in wave" :key="i" :d="line" :opacity=".2 + .58 * (1 - i / wave.length) ** 3" />
        <template v-if="scene === 'foil'">
          <path v-for="i in 30" :key="i" :d="`M-60 ${270 - i * 10} Q${310 + i * 10} ${i * 11 - 30} 720 -120`" opacity=".36" />
        </template>
      </g>
    </svg>
    <div v-if="scene === 'pulse'" class="charge"></div>
    <div v-else-if="scene === 'fold'" class="facets">
      <div v-for="i in 4" :key="i" class="facet"></div>
    </div>
    <div v-else-if="scene === 'iris'" class="field">
      <svg class="lens" viewBox="-500 -500 1000 1000" fill="none" stroke="currentColor">
        <circle v-for="r in [180, 200, 256, 265, 276, 304, 360, 420, 486, 560, 660, 766]" :key="r" :r="r" :opacity="r > 305 ? .16 : .34" />
        <circle r="280" pathLength="240" stroke-dasharray=".1 .9" stroke-width="6" opacity=".4" />
        <circle r="286" pathLength="24" stroke-dasharray=".022 .978" stroke-width="18" opacity=".78" />
      </svg>
    </div>
    <div v-else-if="scene === 'speed'" class="streaks">
      <span v-for="i in 14" :key="i" :style="{ '--length': 18 + (i * 31) % 58 + '%', '--start': (i * 17) % 62 + '%' }"></span>
    </div>
    <div v-else-if="scene === 'particles'" class="field">
      <div v-for="i in 3" :key="i" class="dust"></div>
    </div>
  </div>
</template>

<style scoped>
.award-backdrop {
  --travel: cubic-bezier(.76, 0, .24, 1);
  --x: 71%;
  --y: 48%;
  --base: light-dark(#f5f3ef, #0e0f14);
  /* 在底栏下保留部分奖项纹理，玻璃边缘才能折射出线条和光影。 */
  --bottom-shade: color-mix(in srgb, var(--base) 62%, transparent);
  --metal: var(--accent);
  --shine: color-mix(in srgb, var(--metal) 55%, white);
  --ink: light-dark(color-mix(in srgb, var(--metal) 62%, #403021), var(--metal));
  --lit: color-mix(in srgb, var(--metal) 36%, transparent);
  position: absolute;
  inset: 0;
  z-index: -1;
  overflow: hidden;
  pointer-events: none;
  color: var(--ink);
  background: linear-gradient(120deg, light-dark(#e9e6e1, #1d1b1d), light-dark(#fffefb, #0e0f14) 43%, light-dark(#dedbd8, #201f22));
}

.foil {
  --metal: color-mix(in srgb, #d9a65e 70%, var(--accent));
  --shine: light-dark(#bf8b41, #ffe2a2);
}

.award-backdrop::before,
.award-backdrop::after,
.glow, .charge, .ribbons, .dust, .explore-shade {
  position: absolute;
  inset: 0;
}

.glow {
  inset: var(--y) auto auto var(--x);
  width: 92vw;
  height: 134dvh;
  margin: -67dvh -46vw;
  background: radial-gradient(ellipse closest-side, var(--lit), transparent 88%);
}

/* 纹理铺到页眉和页脚，文字背后保留较为平静的底色。 */
.award-backdrop::before {
  content: '';
  z-index: 1;
  background:
    linear-gradient(var(--base), transparent 18% 77%, var(--bottom-shade) 94%),
    radial-gradient(ellipse 58% 48% at 18% 50%, var(--base) 12%, color-mix(in srgb, var(--base) 86%, transparent) 48%, transparent 86%);
}

.award-backdrop::after {
  content: '';
  z-index: 2;
  background: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='160' height='160'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='.78' numOctaves='3' stitchTiles='stitch'/%3E%3C/filter%3E%3Cpath fill='%23888' filter='url(%23n)' d='M0 0H160V160H0Z'/%3E%3C/svg%3E");
  opacity: 0.055;
}

.ribbons {
  width: 100%;
  height: 100%;
}

.ribbons path {
  vector-effect: non-scaling-stroke;
  stroke-width: 0.75;
}

.ribbons path:first-child {
  stroke-width: 1.65;
}

.charge {
  background: linear-gradient(115deg, transparent 34%, var(--lit), transparent 66%);
  opacity: 0;
}

.facets {
  position: absolute;
  inset: -15% -10% -15% 23%;
  display: flex;
  transform: skewX(-16deg);
}

.facet {
  flex: 1;
  border-left: 1px solid color-mix(in srgb, var(--ink) 26%, transparent);
  background: linear-gradient(95deg, color-mix(in srgb, var(--metal) 24%, transparent), transparent 50%, light-dark(#ffffffed, #04060bcf));
}

.vertical .facets {
  transform: skewY(-12deg);
  flex-direction: column;
}

.vertical .facet {
  background: linear-gradient(transparent, var(--lit) 68%, light-dark(#fffc, #05060caa));
}

/* 外层负责定位，GSAP 只旋转内层，重播或中断时不会重复叠加居中位移。 */
.field {
  position: absolute;
  left: var(--x);
  top: var(--y);
  translate: -50% -50%;
  width: min(100vw, 170dvh);
  aspect-ratio: 1;
}

.lens {
  display: block;
  width: 100%;
  overflow: visible;
}

.lens circle:not([stroke-width]) {
  vector-effect: non-scaling-stroke;
}


.streaks {
  position: absolute;
  inset: 10% -15%;
  display: flex;
  flex-direction: column;
  justify-content: space-evenly;
  transform: skewY(-17deg);
}

.streaks span {
  height: 1px;
  width: var(--length);
  margin-left: var(--start);
  background: linear-gradient(90deg, transparent, currentColor 63%, transparent);
  box-shadow: 0 0 16px var(--lit);
}

.streaks span:nth-child(3n) {
  height: 0.65rem;
  opacity: 0.36;
}

.gaming .streaks {
  transform: skewY(-31deg);
}

.dust {
  opacity: 0.52;
  transform: rotate(-32deg);
}

/* 点阵的持续漂移放在内层，重播入场时不会把旋转角度叠加进 GSAP 的起点。 */
.dust::before {
  content: '';
  position: absolute;
  inset: 0;
  background: radial-gradient(circle, currentColor 1.25px, transparent 1.6px) 0 0 / var(--step, 14px) var(--step, 14px);
  mask-image: radial-gradient(ellipse 46% 26%, transparent 28%, black 68%, transparent 100%);
}

.dust:nth-child(2) {
  transform: rotate(30deg);
  --step: 20px;
}

.dust:last-child {
  transform: rotate(85deg);
  --step: 11px;
  opacity: 0.25;
}

@media (max-width: 64rem) and (orientation: portrait), (max-width: 39rem) {
  .award-backdrop {
    --x: 50%;
    --y: 31%;
  }

  .award-backdrop::before {
    background: linear-gradient(var(--base), transparent 14% 40%, var(--base) 68%, var(--base));
  }

  .glow {
    width: 170vw;
    height: 64dvh;
    margin: -32dvh -85vw;
  }

  .ribbons {
    width: 155%;
    left: -52%;
    height: 65%;
  }

  .facets {
    left: -12%;
    transform: skewX(-8deg);
  }

  .field {
    width: min(152vw, 98dvh);
  }

  .streaks {
    inset: 0 -42% 39%;
  }
}

.explore {
  --x: 50%;
  --y: 43%;
}


.explore .facets {
  left: -10%;
}

.explore .ribbons {
  width: 100%;
  height: 100%;
  left: 0;
}

.explore .streaks {
  inset-block: 7% 17%;
}

/* 材质随展台移动。循环只合成局部光层，保持 3D 模型独占 WebGL。 */
.glow::before, .glow::after, .iris .field::before, .streaks span::after {
  content: '';
  position: absolute;
  inset: 0;
  opacity: 0;
}

.explore-shade {
  z-index: 1;
  opacity: 0;
  background: linear-gradient(var(--base), transparent 26% 56%, var(--bottom-shade) 92%);
}

.explore .explore-shade { opacity: 1; }
.explore::before { opacity: 0; }

.foil .glow {
  mask-image: radial-gradient(ellipse closest-side, black 48%, transparent);
}

.foil .glow::before {
  background: linear-gradient(126deg, transparent 38%, var(--lit) 46%, var(--shine) 50%, var(--lit) 51%, transparent 62%);
}

.fold .glow::before, .fold .glow::after {
  inset: 15% 10%;
  background:
    radial-gradient(ellipse at 38% 40%, var(--metal), transparent 47%),
    radial-gradient(ellipse at 68% 65%, var(--shine), transparent 39%);
}

.fold .glow::after {
  background: radial-gradient(ellipse at 59% 37%, light-dark(#85a0c3, #655099), transparent 46%);
}

.iris .field::before {
  background: conic-gradient(transparent 72%, var(--lit) 94%, var(--shine), transparent 100%);
  mask-image: radial-gradient(circle closest-side, transparent 24%, black 55%, transparent 74%);
}

.streaks span { position: relative; overflow: hidden; }

.streaks span::after {
  background: linear-gradient(90deg, transparent 26%, var(--shine) 51%, transparent 54%);
}

.pulse .glow::before {
  border-radius: 50%;
  background: radial-gradient(ellipse closest-side, transparent 39%, var(--lit) 57%, var(--metal) 58%, transparent 59%, var(--lit) 65%, transparent 75%);
}

@media (prefers-reduced-motion: no-preference) {
  .field, .glow, .ribbons, .facets, .streaks {
    transition: left 620ms var(--travel), top 620ms var(--travel), bottom 620ms var(--travel),
      width 620ms var(--travel), height 620ms var(--travel);
  }

  .award-backdrop::before, .explore-shade { transition: opacity 480ms ease; }
  .foil .glow::before { animation: polish 8s ease-in-out infinite; }
  .fold .glow::before { animation: flow 9s ease-in-out infinite alternate; }
  .fold .glow::after { animation: flow 12s ease-in-out infinite alternate-reverse; }
  .iris .field::before { animation: scan 12s linear infinite; opacity: 0.46; }
  .gimbal .field::before { animation-play-state: var(--gimbal-scan, running); }
  .speed .streaks span:nth-child(odd)::after { animation: streak 3.4s ease-in-out infinite; }
  .speed .streaks span:nth-child(4n + 1)::after { animation-delay: -1.7s; }
  .pulse .glow::before { animation: radiate 4.2s ease-out infinite; }
  .particles .dust::before { animation: drift 17s ease-in-out infinite alternate; }
  .particles .dust:nth-child(2)::before { animation-direction: alternate-reverse; animation-duration: 11s; }
}

@keyframes polish {
  0% { transform: translateX(-62%); opacity: 0; }
  25% { opacity: 0.34; }
  58%, 100% { transform: translateX(62%); opacity: 0; }
}

@keyframes flow {
  from { transform: rotate(-26deg) translateX(-8%); opacity: 0.28; }
  to { transform: rotate(38deg) translateX(8%); opacity: 0.66; }
}

@keyframes scan {
  to { transform: rotate(1turn); }
}

@keyframes streak {
  0% { transform: translateX(-60%); opacity: 0; }
  24% { opacity: 1; }
  54%, 100% { transform: translateX(60%); opacity: 0; }
}

@keyframes radiate {
  0% { transform: scale(0.3, 0.23); opacity: 0; }
  38% { opacity: 0.32; }
  100% { transform: scale(1.24, 0.91); opacity: 0; }
}

@keyframes drift {
  from { transform: rotate(-9deg) scale(0.96); }
  to { transform: rotate(12deg) scale(1.09); }
}
</style>
