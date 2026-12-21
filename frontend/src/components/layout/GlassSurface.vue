<script setup>
import { computed } from 'vue'
import { Liqvued } from 'liqvued'
import 'liqvued/style.css'

const props = defineProps({
  wide: Boolean,
  panel: Boolean,
  radius: Number
})

const optics = computed(() => {
  if (props.panel) return { radius: props.radius ?? 10, bezel: 6, thickness: 32, blur: 5 }
  if (props.wide) return { radius: props.radius ?? 26, bezel: 14, thickness: 70, blur: 2.4 }
  return { radius: props.radius ?? 22, bezel: 11, thickness: 48, blur: 1.1 }
})
</script>

<template>
  <!-- 滤镜只放在装饰层，菜单、焦点框和文字都在玻璃外，避免被圆角裁切。 -->
  <Liqvued
    class="glass-surface"
    :class="{ 'glass-panel': panel }"
    aria-hidden="true"
    v-bind="optics"
    surface="bevel"
    :refraction="1.65"
    :specular-opacity="0.8"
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
  /* 中部保留文字对比度，边缘让背景纹理透过折射带。 */
  background-image:
    linear-gradient(to bottom, transparent, var(--glass-core) 28% 72%, transparent),
    linear-gradient(118deg, rgb(255 255 255 / 24%), transparent 23% 78%, rgb(255 255 255 / 13%));
  /* 覆盖组件为大卡片设置的内联投影，避免相邻按钮间积聚暗边。 */
  box-shadow:
    inset 0 2px 5px rgb(255 255 255 / 26%),
    inset 0 -3px 6px light-dark(rgb(67 81 105 / 19%), rgb(207 231 255 / 16%)),
    0 0 0 1px light-dark(rgb(54 64 80 / 15%), rgb(0 0 0 / 24%)),
    0 5px 16px rgb(12 15 26 / 14%) !important;
  transition: background-color 220ms ease;
}

.glass-surface::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: inherit;
  padding: 1.5px;
  background: linear-gradient(145deg, #fff 4%, #ffffff38 30%, #ffffff12 57%, #d7ecff99 83%, #fff 97%);
  mask: linear-gradient(#fff 0 0) content-box, linear-gradient(#fff 0 0);
  mask-composite: exclude;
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
