<script setup>
import { computed } from 'vue'
import { Liqvued } from 'liqvued'
import 'liqvued/style.css'

const props = defineProps({
  wide: Boolean,
  panel: Boolean,
  dark: Boolean,
  radius: Number
})

const optics = computed(() => {
  if (props.panel) return { radius: props.radius ?? 10, bezel: 6, thickness: 32, blur: 5 }
  if (props.wide) return { radius: props.radius ?? 26, bezel: 14, thickness: 70, blur: 2.4 }
  return { radius: props.radius ?? 22, bezel: 11, thickness: 48, blur: 1.1 }
})

// 暗色背景上收低倒角镜面反光强度，避免玻璃上下边缘（尤其是底边）泛出刺眼的灰白雾边。
const specular = computed(() => (props.dark ? 0.22 : 0.72))
</script>

<template>
  <!-- 滤镜只放在装饰层，菜单、焦点框和文字都在玻璃外，避免被圆角裁切。 -->
  <Liqvued
    class="glass-surface"
    :class="{ 'glass-panel': panel, 'is-dark-glass': dark }"
    aria-hidden="true"
    v-bind="optics"
    surface="bevel"
    :refraction="1.65"
    :specular-opacity="specular"
    :glare-angle="-125"
    glass-background="var(--glass-fill)"
  />
</template>

<style scoped>
.glass-surface.liquid-glass {
  --glass-fill: var(--glass-tint, light-dark(rgb(255 255 255 / 28%), rgb(45 47 55 / 30%)));
  --glass-core: light-dark(rgb(255 255 255 / 44%), rgb(25 27 34 / 48%));
  position: absolute;
  inset: 0;
  z-index: -1;
  pointer-events: none;
  /* 中部保留文字对比度，边缘让背景纹理透过折射带；暗面上下缘适度压暗以承托背景而非泛白。 */
  background-image:
    linear-gradient(
      to bottom,
      light-dark(transparent, rgb(12 15 22 / 30%)),
      var(--glass-core) 24% 76%,
      light-dark(transparent, rgb(8 10 16 / 54%))
    ),
    linear-gradient(
      118deg,
      light-dark(rgb(255 255 255 / 24%), rgb(255 255 255 / 8%)),
      transparent 23% 78%,
      light-dark(rgb(255 255 255 / 13%), rgb(255 255 255 / 3%))
    );
  /* 覆盖组件为大卡片设置的内联投影；暗面底缘改为深色吸光层次 + 10% 半透明融合外描边。 */
  box-shadow:
    inset 0 1px 2px light-dark(rgb(255 255 255 / 32%), rgb(255 255 255 / 12%)),
    inset 0 -3px 6px light-dark(rgb(67 81 105 / 18%), rgb(0 0 0 / 38%)),
    0 0 0 1px light-dark(rgb(15 23 42 / 11%), rgb(255 255 255 / 10%)),
    0 6px 18px light-dark(rgb(12 15 26 / 13%), rgb(0 0 0 / 42%)) !important;
  transition: background-color 220ms ease;
}

.glass-surface::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: inherit;
  padding: 1px;
  background: linear-gradient(
    160deg,
    light-dark(rgb(255 255 255 / 92%), rgb(255 255 255 / 22%)) 0%,
    light-dark(rgb(255 255 255 / 26%), rgb(255 255 255 / 8%)) 34%,
    light-dark(rgb(255 255 255 / 10%), rgb(255 255 255 / 4%)) 68%,
    light-dark(rgb(215 236 255 / 56%), rgb(255 255 255 / 7%)) 100%
  );
  mask: linear-gradient(#fff 0 0) content-box, linear-gradient(#fff 0 0);
  mask-composite: exclude;
}

/* 显式暗色态同步收柔高光边与底缘阴影，确保不依赖系统 color-scheme 时也保持一致质感。 */
.glass-surface.is-dark-glass.liquid-glass {
  background-image:
    linear-gradient(to bottom, rgb(12 15 22 / 28%), var(--glass-core) 24% 76%, rgb(8 10 16 / 54%)),
    linear-gradient(118deg, rgb(255 255 255 / 7%), transparent 24% 78%, rgb(255 255 255 / 3%));
  box-shadow:
    inset 0 1px 1px rgb(255 255 255 / 12%),
    inset 0 -3px 7px rgb(0 0 0 / 42%),
    0 0 0 1px rgb(255 255 255 / 10%),
    0 8px 22px rgb(0 0 0 / 44%) !important;
}

.glass-surface.is-dark-glass::after {
  background: linear-gradient(
    180deg,
    rgb(255 255 255 / 20%) 0%,
    rgb(255 255 255 / 8%) 48%,
    rgb(255 255 255 / 4%) 100%
  );
}

/* 大面板只按三分之一边长生成折射贴图。缩放仅作用于背景，文字和封面仍按原尺寸绘制。 */
.glass-surface.glass-panel {
  inset: 0 auto auto 0;
  width: calc(100% / 3);
  height: calc(100% / 3);
  transform-origin: top left;
  transform: scale(3);
  --glass-core: light-dark(rgb(255 255 255 / 24%), rgb(16 17 24 / 36%));
  box-shadow:
    inset 0 1px 3px rgb(255 255 255 / 15%),
    inset 0 -1px 2px light-dark(rgb(54 66 91 / 14%), rgb(218 237 255 / 12%)),
    0 5px 18px rgb(8 10 16 / 18%) !important;
}

.glass-panel::after {
  padding: 0.55px;
  opacity: 0.76;
}

@media (prefers-reduced-transparency: reduce), (forced-colors: active) {
  .glass-surface::after { display: none; }

  .glass-surface.liquid-glass {
    --glass-fill: light-dark(#fff, #24252b);
    background-image: none;
    -webkit-backdrop-filter: none !important;
    backdrop-filter: none !important;
  }
}

@media (prefers-reduced-motion: reduce) {
  .glass-surface.liquid-glass { transition: none; }
}
</style>
