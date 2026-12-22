<script setup>
import xiaoginIdle from '../../assets/ai/xiaogin-idle.webp'
import xiaoginHover from '../../assets/ai/xiaogin-hover.webp'

// 小gin 双态互动头像：未悬浮时轻呼吸漂浮，指针悬浮时切换眨眼挥手表情并伴随弹性微抬与流光扫过。
defineProps({
  size: {
    type: String,
    default: 'md',
    validator: (value) => ['sm', 'md', 'lg'].includes(value)
  },
  active: {
    type: Boolean,
    default: false
  },
  hovered: {
    type: Boolean,
    default: false
  }
})
</script>

<template>
  <span
    class="xiaogin-avatar"
    :class="[
      `is-${size}`,
      { 'is-active': active, 'is-hovered': hovered }
    ]"
    aria-hidden="true"
  >
    <span class="xiaogin-halo" />
    <span class="xiaogin-float">
      <span class="xiaogin-stage">
        <span class="xiaogin-greet">
          <img
            :src="xiaoginIdle"
            class="xiaogin-img xiaogin-img-idle"
            alt=""
            decoding="async"
            draggable="false"
          >
          <img
            :src="xiaoginHover"
            class="xiaogin-img xiaogin-img-hover"
            alt=""
            decoding="async"
            draggable="false"
          >
        </span>
        <span class="xiaogin-sheen" />
      </span>
    </span>
  </span>
</template>

<style scoped>
.xiaogin-avatar {
  position: relative;
  display: inline-grid;
  place-items: center;
  flex-shrink: 0;
  border-radius: 50%;
  user-select: none;
  -webkit-user-select: none;
  cursor: pointer;
}

.xiaogin-avatar.is-sm {
  inline-size: 1.875rem;
  block-size: 1.875rem;
}

.xiaogin-avatar.is-md {
  inline-size: 2.125rem;
  block-size: 2.125rem;
}

.xiaogin-avatar.is-lg {
  inline-size: 4.75rem;
  block-size: 4.75rem;
}

/* 背后克制蓝紫粉渐变光环：未悬浮轻呼吸，流式思考时脉冲提亮，悬浮时柔光聚焦。 */
.xiaogin-halo {
  position: absolute;
  inset: -2px;
  border-radius: 50%;
  background: conic-gradient(
    from 210deg,
    #719bff 0deg,
    #9870ea 125deg,
    #d2819b 235deg,
    #528aff 315deg,
    #719bff 360deg
  );
  filter: blur(4px);
  opacity: 0.2;
  transform: scale(0.96);
  pointer-events: none;
  animation: xiaogin-halo-breathe 3.6s ease-in-out infinite;
  transition:
    opacity var(--dur-normal) var(--ease-out),
    transform var(--dur-normal) var(--ease-out);
}

.xiaogin-avatar.is-lg .xiaogin-halo {
  inset: -3px;
  filter: blur(7px);
  opacity: 0.26;
}

.xiaogin-avatar.is-active .xiaogin-halo {
  animation: xiaogin-halo-active 1.6s ease-in-out infinite;
}

/* 外层承载未悬浮时的慢速轻浮动，与内层悬浮弹性位移动效解耦，确保任意时刻移入移出无跳帧。 */
.xiaogin-float {
  position: relative;
  z-index: 1;
  display: block;
  inline-size: 100%;
  block-size: 100%;
  animation: xiaogin-float-compact 3.6s ease-in-out infinite;
  will-change: transform;
}

.xiaogin-avatar.is-lg .xiaogin-float {
  animation-name: xiaogin-float-hero;
}

.xiaogin-stage {
  position: relative;
  display: block;
  inline-size: 100%;
  block-size: 100%;
  border-radius: 50%;
  overflow: hidden;
  box-shadow:
    inset 0 0 0 1px rgb(255 255 255 / 55%),
    0 4px 12px rgb(61 105 255 / 18%),
    0 2px 5px rgb(152 112 234 / 14%);
  transform: translateY(0) scale(1) rotate(0deg);
  transition:
    transform var(--dur-normal) var(--ease-out),
    box-shadow var(--dur-normal) var(--ease-out);
}

.xiaogin-avatar.is-sm .xiaogin-stage {
  box-shadow:
    inset 0 0 0 1px rgb(255 255 255 / 55%),
    0 3px 8px rgb(61 105 255 / 16%),
    0 1px 4px rgb(152 112 234 / 12%);
}

.xiaogin-avatar.is-lg .xiaogin-stage {
  box-shadow:
    inset 0 0 0 1.5px rgb(255 255 255 / 68%),
    0 12px 26px rgb(61 105 255 / 22%),
    0 4px 12px rgb(210 129 155 / 18%);
}

.xiaogin-greet {
  position: relative;
  display: block;
  inline-size: 100%;
  block-size: 100%;
}

.xiaogin-img {
  position: absolute;
  inset: 0;
  inline-size: 100%;
  block-size: 100%;
  object-fit: cover;
  pointer-events: none;
  transition:
    opacity var(--dur-fast) var(--ease-out),
    transform var(--dur-fast) var(--ease-out);
}

.xiaogin-img-idle {
  opacity: 1;
  transform: scale(1);
}

.xiaogin-img-hover {
  opacity: 0;
  transform: scale(0.95);
}

.xiaogin-sheen {
  position: absolute;
  inset: -30%;
  background: linear-gradient(
    115deg,
    transparent 38%,
    rgb(255 255 255 / 46%) 50%,
    transparent 62%
  );
  opacity: 0;
  transform: translateX(-140%) rotate(18deg);
  pointer-events: none;
}

/* 仅对支持精准指针悬停的设备启用悬浮双态动效，避免触屏点按残留悬停状态。 */
@media (hover: hover) and (pointer: fine) {
  .xiaogin-avatar:hover .xiaogin-stage,
  .xiaogin-avatar.is-hovered .xiaogin-stage {
    /* 使用 easings.co 标准 easeOutBack 曲线，仅在悬浮进入时带轻微弹性俏皮感，移出按 --ease-out 干脆回落。 */
    transition-timing-function: cubic-bezier(0.34, 1.56, 0.64, 1), var(--ease-out);
    transform: translateY(-2px) scale(1.09) rotate(4deg);
    box-shadow:
      inset 0 0 0 1.5px rgb(255 255 255 / 78%),
      0 8px 18px rgb(61 105 255 / 28%),
      0 3px 8px rgb(210 129 155 / 24%);
  }

  .xiaogin-avatar.is-sm:hover .xiaogin-stage,
  .xiaogin-avatar.is-sm.is-hovered .xiaogin-stage {
    box-shadow:
      inset 0 0 0 1.5px rgb(255 255 255 / 78%),
      0 5px 12px rgb(61 105 255 / 24%),
      0 2px 6px rgb(210 129 155 / 20%);
  }

  .xiaogin-avatar.is-lg:hover .xiaogin-stage,
  .xiaogin-avatar.is-lg.is-hovered .xiaogin-stage {
    transform: translateY(-4px) scale(1.07) rotate(4deg);
    box-shadow:
      inset 0 0 0 2px rgb(255 255 255 / 84%),
      0 16px 34px rgb(61 105 255 / 32%),
      0 6px 16px rgb(210 129 155 / 26%);
  }

  .xiaogin-avatar:hover .xiaogin-halo,
  .xiaogin-avatar.is-hovered .xiaogin-halo {
    animation: none;
    opacity: 0.56;
    transform: scale(1.06);
  }

  .xiaogin-avatar:hover .xiaogin-greet,
  .xiaogin-avatar.is-hovered .xiaogin-greet {
    animation: xiaogin-hover-greet 1.6s ease-in-out infinite;
  }

  .xiaogin-avatar:hover .xiaogin-img-idle,
  .xiaogin-avatar.is-hovered .xiaogin-img-idle {
    opacity: 0;
    transform: scale(1.04);
  }

  .xiaogin-avatar:hover .xiaogin-img-hover,
  .xiaogin-avatar.is-hovered .xiaogin-img-hover {
    opacity: 1;
    transform: scale(1);
  }

  .xiaogin-avatar:hover .xiaogin-sheen,
  .xiaogin-avatar.is-hovered .xiaogin-sheen {
    animation: xiaogin-sheen-sweep 520ms var(--ease-out) 1 both;
  }

  .xiaogin-avatar:active .xiaogin-stage {
    transition-duration: var(--dur-press);
    transition-timing-function: var(--ease-out);
    transform: translateY(-1px) scale(0.96) rotate(2deg);
  }
}

@keyframes xiaogin-float-compact {
  0%, 100% {
    transform: translateY(0);
  }

  50% {
    transform: translateY(-1.5px);
  }
}

@keyframes xiaogin-float-hero {
  0%, 100% {
    transform: translateY(0) scale(1);
  }

  50% {
    transform: translateY(-4px) scale(1.015);
  }
}

@keyframes xiaogin-halo-breathe {
  0%, 100% {
    opacity: 0.16;
    transform: scale(0.95);
  }

  50% {
    opacity: 0.34;
    transform: scale(1.03);
  }
}

@keyframes xiaogin-halo-active {
  0%, 100% {
    opacity: 0.34;
    transform: scale(0.98);
  }

  50% {
    opacity: 0.68;
    transform: scale(1.06);
  }
}

@keyframes xiaogin-hover-greet {
  0%, 100% {
    transform: translateY(0) rotate(0deg);
  }

  30% {
    transform: translateY(-1.5px) rotate(-5deg);
  }

  68% {
    transform: translateY(-0.5px) rotate(3deg);
  }
}

@keyframes xiaogin-sheen-sweep {
  0% {
    opacity: 0;
    transform: translateX(-140%) rotate(18deg);
  }

  25% {
    opacity: 0.9;
  }

  100% {
    opacity: 0;
    transform: translateX(140%) rotate(18deg);
  }
}

/* 遵循系统减少动态偏好：去除位移动效与扫光，仅保留清晰的双表情淡入淡出切换。 */
@media (prefers-reduced-motion: reduce) {
  .xiaogin-halo,
  .xiaogin-float,
  .xiaogin-greet,
  .xiaogin-sheen {
    animation: none !important;
  }

  .xiaogin-stage,
  .xiaogin-halo,
  .xiaogin-img {
    transform: none !important;
  }

  .xiaogin-sheen {
    display: none;
  }
}
</style>
