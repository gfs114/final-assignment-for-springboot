<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Star, StarFilled } from '@element-plus/icons-vue'
import { addFavorite, removeFavorite } from '../../api/favorite.js'
import { getToken, isLoggedIn } from '../../utils/core/auth.js'
import { addToCompare, compareCategoryLabel, isCompareCategoryLocked, isInCompare, removeFromCompare } from '../../utils/compare/compare.js'
import { resolveFavorited, setCachedFavorite } from '../../utils/user/favorite.js'
import { formatPrice, normalizeAssetUrl } from '../../utils/core/format.js'
import { theme } from '../../utils/core/theme.js'

const props = defineProps({
  device: { type: Object, required: true },
  rank: { type: Number, default: 0 },
  layout: {
    type: String,
    default: 'grid',
    validator: (value) => ['grid', 'list'].includes(value)
  },
  // 目录页与详情页的推荐区共用 catalog 样式，技术风页面使用独立扁平变体。
  variant: {
    type: String,
    default: 'default',
    validator: (value) => ['default', 'catalog', 'technical'].includes(value)
  }
})

const route = useRoute()
const router = useRouter()

const imageFailed = ref(false)
const favoriteBusy = ref(false)
const imageUrl = computed(() => normalizeAssetUrl(props.device.image))
const priceText = computed(() => formatPrice(props.device.price, props.device.priceValue))
const inCompare = computed(() => isInCompare(props.device.id))
const categoryLockedOut = computed(() => !inCompare.value && isCompareCategoryLocked(props.device.category))
const compareLockTitle = computed(() => (
  categoryLockedOut.value
    ? `当前对比栏已锁定【${compareCategoryLabel.value}】，参数对比仅支持同品类设备`
    : undefined
))
const detailPath = computed(() => `/device/${encodeURIComponent(props.device.slug || '')}`)
const isList = computed(() => props.layout === 'list')
const isCatalog = computed(() => props.variant === 'catalog')
const isTechnical = computed(() => props.variant === 'technical')
const favorited = computed(() => (isLoggedIn.value ? resolveFavorited(props.device) : false))
const listSpecs = computed(() => {
  if (!isList.value || !props.device?.specs || typeof props.device.specs !== 'object') return []
  return Object.entries(props.device.specs).slice(0, 4)
})

watch(() => props.device.id, () => {
  imageFailed.value = false
})

function toggleCompare() {
  if (inCompare.value) {
    removeFromCompare(props.device.id)
  } else {
    addToCompare(props.device)
  }
}

// 乐观更新卡片收藏状态并同步写入会话缓存，接口失败时自动回滚到先前状态
async function toggleFavorite() {
  if (favoriteBusy.value) return
  if (!isLoggedIn.value) {
    ElMessage.info('登录后即可收藏')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  const deviceId = props.device.id
  const token = getToken()
  const previous = favorited.value
  const target = !previous
  favoriteBusy.value = true
  setCachedFavorite(deviceId, target)
  try {
    const result = target ? await addFavorite(deviceId) : await removeFavorite(deviceId)
    const nextState = typeof result?.favorited === 'boolean' ? result.favorited : target
    setCachedFavorite(deviceId, nextState)
    ElMessage.success(nextState ? '已收藏' : '已取消收藏')
  } catch {
    if (token === getToken()) setCachedFavorite(deviceId, previous)
  }
  favoriteBusy.value = false
}
</script>

<template>
  <li class="device-card" :class="{ 'is-ranked': rank > 0, 'is-list': isList, 'is-catalog': isCatalog, 'is-technical': isTechnical, 'is-dark': theme === 'dark' }">
    <span v-if="rank > 0" class="visually-hidden">热门第 {{ rank }} 名</span>
    <svg
      v-if="rank > 0"
      class="rank-numeral"
      viewBox="0 0 88 140"
      aria-hidden="true"
    >
      <text x="50" y="128" text-anchor="middle">{{ rank }}</text>
    </svg>
    <article class="card-surface" :class="{ 'layout-list': isList }">
      <div class="card-media-box">
        <router-link class="card-media" :to="detailPath" tabindex="-1" aria-hidden="true">
          <img
            v-if="imageUrl && !imageFailed"
            class="product-stage-img"
            :src="imageUrl"
            :alt="device.name"
            loading="lazy"
            @error="imageFailed = true"
          >
          <span v-else class="media-fallback">暂无图片</span>
        </router-link>
        <button
          type="button"
          class="favorite-toggle"
          :class="{ active: favorited }"
          :disabled="favoriteBusy"
          :aria-pressed="favorited"
          :aria-label="favorited ? `取消收藏 ${device.name}` : `收藏 ${device.name}`"
          @click="toggleFavorite"
        >
          <span v-if="isCatalog" class="fav-glyphs" aria-hidden="true">
            <el-icon class="fav-glyph" :data-current="String(!favorited)"><Star /></el-icon>
            <el-icon class="fav-glyph fav-glyph-filled" :data-current="String(favorited)"><StarFilled /></el-icon>
          </span>
          <el-icon v-else aria-hidden="true">
            <StarFilled v-if="favorited" />
            <Star v-else />
          </el-icon>
        </button>
      </div>
      <div class="card-body">
        <div class="card-meta">
          <span class="card-brand">{{ device.brand || '未知品牌' }}</span>
          <span v-if="device.released" class="card-released">{{ device.released }}</span>
        </div>
        <h3 class="card-name">
          <router-link :to="detailPath">{{ device.name }}</router-link>
        </h3>
        <ul v-if="isList && listSpecs.length" class="list-specs">
          <li v-for="[specKey, specVal] in listSpecs" :key="specKey">
            <span class="list-spec-key">{{ specKey }}</span>
            <span class="list-spec-val">{{ specVal }}</span>
          </li>
        </ul>
      </div>
      <div class="card-footer">
        <template v-if="(isCatalog || isTechnical) && !isList">
          <p class="card-summary">{{ device.summary || '' }}</p>
          <div class="card-bottom-row">
            <p class="card-price">{{ priceText }}</p>
            <div class="card-actions">
              <button
                type="button"
                class="compare-toggle"
                :class="{ active: inCompare, 'is-category-locked': categoryLockedOut }"
                :aria-pressed="inCompare"
                :title="compareLockTitle"
                @click="toggleCompare"
              >
                <span class="compare-labels">
                  <span class="compare-label" :data-current="String(!inCompare)" :aria-hidden="inCompare">对比</span>
                  <span class="compare-label" :data-current="String(inCompare)" :aria-hidden="!inCompare">已对比</span>
                </span>
              </button>
            </div>
          </div>
        </template>
        <template v-else>
          <p class="card-price">{{ priceText }}</p>
          <p v-if="!isList" class="card-summary">{{ device.summary || '' }}</p>
          <div class="card-actions">
            <button
              type="button"
              class="compare-toggle"
              :class="{ active: inCompare, 'is-category-locked': categoryLockedOut }"
              :aria-pressed="inCompare"
              :title="compareLockTitle"
              @click="toggleCompare"
            >
              <span v-if="isCatalog" class="compare-labels">
                <span class="compare-label" :data-current="String(!inCompare)" :aria-hidden="inCompare">加入对比</span>
                <span class="compare-label" :data-current="String(inCompare)" :aria-hidden="!inCompare">已加入对比</span>
              </span>
              <template v-else>
                {{ inCompare ? '已加入对比' : (isList ? '加入对比' : '对比') }}
              </template>
            </button>
          </div>
        </template>
      </div>
    </article>
  </li>
</template>

<style scoped>
.device-card {
  position: relative;
  display: grid;
  min-inline-size: 0;
  block-size: 100%;
}

.device-card.is-ranked {
  grid-template-columns: 3.5rem minmax(0, 1fr);
  align-items: end;
}

.rank-numeral {
  inline-size: 4.5rem;
  block-size: 7.25rem;
  margin-inline-end: -1rem;
  margin-block-end: 0.25rem;
  overflow: visible;
  user-select: none;
  pointer-events: none;
}

.rank-numeral text {
  fill: var(--bg-page);
  stroke: var(--text-muted);
  stroke-width: 3.2;
  font-size: 132px;
  font-weight: 900;
  font-variant-numeric: tabular-nums;
  letter-spacing: -0.06em;
  transition: stroke var(--dur-fast) ease, fill var(--dur-fast) ease;
}

.card-surface {
  container-type: inline-size;
  position: relative;
  z-index: 1;
  display: grid;
  grid-template-rows: auto auto auto auto 1fr auto;
  row-gap: 0.5rem;
  min-inline-size: 0;
  block-size: 100%;
  padding: 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  box-shadow: var(--shadow-sm);
  overflow: hidden;
  transition:
    transform var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.card-body,
.card-footer {
  display: contents;
}

.card-media-box {
  position: relative;
  min-inline-size: 0;
}

.card-media {
  position: relative;
  display: block;
  inline-size: 100%;
  min-inline-size: 0;
  aspect-ratio: 4 / 3;
  border-radius: var(--radius-md);
  background: var(--bg-image-stage);
  overflow: clip;
  text-decoration: none;
  transition: transform var(--dur-press) var(--ease-out);
}

.card-media:active {
  transform: scale(0.97);
}

.card-media img {
  position: absolute;
  inset: 0.5rem;
  inline-size: calc(100% - 1rem);
  block-size: calc(100% - 1rem);
  border-radius: var(--radius-sm);
  object-fit: contain;
}

.media-fallback {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  padding: 0.5rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  text-align: center;
}

.favorite-toggle {
  position: absolute;
  inset-block-start: 0.5rem;
  inset-inline-end: 0.5rem;
  z-index: 2;
  display: inline-grid;
  place-items: center;
  inline-size: 2.25rem;
  block-size: 2.25rem;
  padding: 0;
  border: 1px solid var(--border-color);
  border-radius: 50%;
  background: color-mix(in srgb, var(--bg-elevated) 88%, transparent);
  color: var(--text-secondary);
  box-shadow: var(--shadow-sm);
  cursor: pointer;
  opacity: 0;
  transition:
    opacity var(--dur-fast) ease,
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.favorite-toggle.active,
.device-card:focus-within .favorite-toggle {
  opacity: 1;
}

.favorite-toggle.active {
  border-color: var(--color-selection);
  background: var(--color-selection-soft);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-selection-strong);
}

.favorite-toggle:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.favorite-toggle:active:not(:disabled) {
  transform: scale(0.94);
}

.favorite-toggle:focus-visible,
.card-name a:focus-visible,
.compare-toggle:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.card-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.25rem 0.5rem;
  min-inline-size: 0;
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.card-brand {
  min-inline-size: 0;
  overflow-wrap: break-word;
}

.card-released {
  flex: none;
  font-variant-numeric: tabular-nums;
}

.card-name {
  min-inline-size: 0;
  min-block-size: 2.7em;
  font-size: var(--text-base);
  line-height: 1.35;
}

.card-name a {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  border-radius: var(--radius-sm);
  color: var(--text-primary);
  text-decoration: none;
  overflow-wrap: break-word;
  transition: color var(--dur-fast) ease;
}

.card-name a:active {
  color: var(--color-primary-ink);
}

.card-price {
  min-inline-size: 0;
  color: var(--color-primary-ink);
  font-size: var(--text-base);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  overflow-wrap: break-word;
}

.card-summary {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 1;
  line-clamp: 1;
  overflow: hidden;
  min-inline-size: 0;
  color: var(--text-muted);
  font-size: var(--text-xs);
  overflow-wrap: break-word;
}

.card-actions {
  display: flex;
  justify-content: flex-end;
}

.compare-toggle {
  min-inline-size: 3.25rem;
  min-block-size: 2rem;
  padding: 0.25rem 0.75rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
  cursor: pointer;
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.compare-toggle.active {
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-selection-strong);
}

.compare-toggle.is-category-locked {
  border-style: dashed;
  opacity: 0.56;
}

.compare-toggle:active {
  transform: scale(0.97);
}

.card-surface.layout-list {
  grid-template-columns: 7rem minmax(0, 1fr) auto;
  grid-template-rows: auto;
  align-items: center;
  gap: 0.75rem 1.25rem;
  padding: 0.875rem 1rem;
}

.card-surface.layout-list .card-media-box {
  inline-size: 7rem;
}

.card-surface.layout-list .card-body {
  display: grid;
  gap: 0.375rem;
  min-inline-size: 0;
}

.card-surface.layout-list .card-meta {
  justify-content: flex-start;
  gap: 0.25rem 0.75rem;
}

.card-surface.layout-list .card-name {
  min-block-size: auto;
}

.card-surface.layout-list .card-footer {
  display: grid;
  justify-items: end;
  align-content: center;
  gap: 0.625rem;
  min-inline-size: 7rem;
}

.list-specs {
  display: flex;
  flex-wrap: wrap;
  gap: 0.375rem 0.875rem;
  margin-block-start: 0.125rem;
  list-style: none;
  font-size: var(--text-xs);
}

.list-specs li {
  display: inline-flex;
  gap: 0.25rem;
  min-inline-size: 0;
}

.list-spec-key {
  color: var(--text-muted);
}

.list-spec-val {
  color: var(--text-secondary);
}

@container (max-width: 13rem) {
  .card-meta {
    flex-direction: column;
    gap: 0.125rem;
  }

  .card-summary {
    display: none;
  }
}

@media (hover: hover) and (pointer: fine) {
  .device-card:hover .card-surface {
    transform: translateY(-4px);
    border-color: var(--border-color);
    box-shadow: var(--shadow-md);
  }

  .device-card.is-list:hover .card-surface {
    transform: translateY(-2px);
  }

  .device-card:hover .favorite-toggle {
    opacity: 1;
  }

  .favorite-toggle:hover:not(:disabled) {
    border-color: var(--color-selection);
    color: var(--color-selection-strong);
  }

  .device-card.is-ranked:hover .rank-numeral text {
    stroke: var(--color-primary);
  }

  .card-name a:hover {
    color: var(--color-primary-ink);
  }

  .compare-toggle:hover:not(.active) {
    border-color: var(--color-selection);
    color: var(--color-selection-strong);
  }
}

@media (pointer: coarse) {
  .favorite-toggle {
    opacity: 1;
  }

  .compare-toggle {
    min-block-size: 2.5rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .card-surface,
  .card-media,
  .favorite-toggle,
  .compare-toggle {
    transition-property: opacity, color, background-color, border-color;
  }

  .device-card:hover .card-surface,
  .device-card.is-list:hover .card-surface,
  .card-media:active,
  .favorite-toggle:active:not(:disabled),
  .compare-toggle:active {
    transform: none;
  }
}

/* ==========================================================================
   /devices 目录页专用变体：Apple Liquid Glass 开放展台 + Refactoring UI 层级
   ========================================================================== */
.device-card.is-catalog .card-surface {
  grid-template-rows: auto auto auto 1fr auto;
  row-gap: 0;
  padding: 0.5rem 0.5rem 0.875rem;
  border: 0;
  border-radius: 20px;
  background: var(--alg-card-bg, #ffffff);
  box-shadow: none;
  transition:
    transform 220ms var(--alg-ease-out, cubic-bezier(0.23, 1, 0.32, 1)),
    box-shadow 220ms var(--alg-ease-out, cubic-bezier(0.23, 1, 0.32, 1)),
    background-color 180ms ease;
}

.device-card.is-catalog.is-dark .card-surface {
  border: 1px solid var(--alg-hairline, rgb(255 255 255 / 11%));
}

/* 同心圆角：外层 20px、内边距 8px -> 展台圆角 12px */
.device-card.is-catalog .card-media {
  aspect-ratio: 4 / 3;
  border-radius: 12px;
  background: var(--alg-stage, #f5f5f7);
}

/* 通过 multiply 融掉数码产品白底图的白框边缘，暗黑模式下配合柔和浅灰棚拍台保持统一无白块 */
.device-card.is-catalog .card-media img {
  inset: 0.875rem;
  inline-size: calc(100% - 1.75rem);
  block-size: calc(100% - 1.75rem);
  border-radius: 0;
  mix-blend-mode: multiply;
  transition: transform 280ms var(--alg-ease-out, cubic-bezier(0.23, 1, 0.32, 1));
}

.device-card.is-catalog.is-dark .card-media img {
  filter: brightness(0.96) contrast(1.02);
}

/* 暗黑模式下悬浮在浅灰棚拍台上的收藏钮改为亮雾玻璃以保证对比度 */
.device-card.is-catalog.is-dark .favorite-toggle:not(.active) {
  background: rgb(255 255 255 / 78%);
  color: #424245;
  box-shadow: inset 0 1px 0 rgb(255 255 255 / 80%), 0 2px 8px rgb(0 0 0 / 16%);
}

/* 收藏按钮覆盖在产品图上方属于真实层叠，采用克制液态玻璃圆钮与双图标同槽轻模糊过渡 */
.device-card.is-catalog .favorite-toggle {
  inset-block-start: 0.625rem;
  inset-inline-end: 0.625rem;
  inline-size: 2.125rem;
  block-size: 2.125rem;
  border: 0;
  background: var(--alg-glass-btn, rgb(255 255 255 / 82%));
  backdrop-filter: saturate(180%) blur(16px);
  -webkit-backdrop-filter: saturate(180%) blur(16px);
  color: var(--alg-text-2, #6e6e73);
  box-shadow: var(--alg-sh-glass-edge, inset 0 1px 0 rgb(255 255 255 / 72%)), 0 2px 8px rgb(0 0 0 / 8%);
  -webkit-tap-highlight-color: transparent;
}

.device-card.is-catalog .favorite-toggle.active {
  background: var(--alg-accent, #0071e3);
  color: #ffffff;
  box-shadow: 0 2px 10px rgb(0 113 227 / 28%);
}

.device-card.is-catalog .fav-glyphs {
  display: inline-grid;
  place-items: center;
  inline-size: 1em;
  block-size: 1em;
}

.device-card.is-catalog .fav-glyph {
  grid-area: 1 / 1;
  transition:
    opacity 240ms cubic-bezier(0.2, 0, 0, 1),
    transform 240ms cubic-bezier(0.2, 0, 0, 1),
    filter 240ms cubic-bezier(0.2, 0, 0, 1);
}

.device-card.is-catalog .fav-glyph[data-current="false"] {
  opacity: 0;
  transform: scale(0.35);
  filter: blur(3px);
}

.device-card.is-catalog .fav-glyph[data-current="true"] {
  opacity: 1;
  transform: scale(1);
  filter: blur(0);
}

.device-card.is-catalog .card-meta {
  margin-block-start: 0.75rem;
  padding-inline: 0.5rem;
  color: var(--alg-text-3, #86868b);
  font-size: 0.75rem;
  font-weight: 500;
}

.device-card.is-catalog .card-name {
  margin-block-start: 0.25rem;
  padding-inline: 0.5rem;
  min-block-size: 2.8em;
  font-size: 0.9375rem;
  font-weight: 600;
  line-height: 1.4;
  letter-spacing: 0;
}

.device-card.is-catalog .card-name a {
  color: var(--alg-text, #1d1d1f);
}

.device-card.is-catalog .card-summary {
  margin-block-start: 0.375rem;
  padding-inline: 0.5rem;
  min-block-size: 1.5em;
  color: var(--alg-text-2, #6e6e73);
  font-size: 0.8125rem;
  line-height: 1.5;
}

.device-card.is-catalog .card-bottom-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  margin-block-start: 0.75rem;
  margin-inline: 0.5rem;
  padding-block-start: 0.75rem;
  border-block-start: 1px solid var(--alg-hairline, rgb(0 0 0 / 8%));
}

.device-card.is-catalog .card-price {
  color: var(--alg-text, #1d1d1f);
  font-size: 1rem;
  font-weight: 700;
}

.device-card.is-catalog .compare-toggle {
  display: inline-grid;
  place-items: center;
  min-inline-size: 4rem;
  min-block-size: 1.875rem;
  padding: 0 0.875rem;
  border: 0;
  border-radius: 999px;
  background: var(--alg-accent-soft, rgb(0 113 227 / 9%));
  color: var(--alg-accent-ink, #0066cc);
  font-size: 0.8125rem;
  font-weight: 500;
  box-shadow: none;
  -webkit-tap-highlight-color: transparent;
  transition:
    transform 150ms var(--alg-ease-out, ease-out),
    background-color 180ms var(--alg-ease-out, ease),
    color 180ms var(--alg-ease-out, ease);
}

.device-card.is-catalog .compare-toggle:active {
  transform: scale(0.96);
}

.device-card.is-catalog .compare-toggle.active {
  background: var(--alg-accent, #0071e3);
  color: #ffffff;
  font-weight: 600;
  box-shadow: none;
}

/* 同槽叠放「对比 / 已对比」文案锁定按钮宽度，状态切换时消除水平位移跳动 */
.device-card.is-catalog .compare-labels {
  display: inline-grid;
  place-items: center;
}

.device-card.is-catalog .compare-label {
  grid-area: 1 / 1;
  white-space: nowrap;
  transition:
    opacity 180ms cubic-bezier(0.2, 0, 0, 1),
    transform 180ms cubic-bezier(0.2, 0, 0, 1),
    filter 180ms cubic-bezier(0.2, 0, 0, 1);
}

.device-card.is-catalog .compare-label[data-current="false"] {
  opacity: 0;
  transform: scale(0.9);
  filter: blur(2px);
  pointer-events: none;
}

.device-card.is-catalog .compare-label[data-current="true"] {
  opacity: 1;
  transform: scale(1);
  filter: blur(0);
}

/* 目录列表模式：开放无框细线行，去除多余圆角与阴影 */
.device-card.is-catalog .card-surface.layout-list {
  grid-template-columns: 7.5rem minmax(0, 1fr) auto;
  grid-template-rows: auto;
  align-items: center;
  gap: 0.75rem 1.5rem;
  padding: 1rem 0.5rem;
  border: 0;
  border-block-end: 1px solid var(--alg-hairline, rgb(0 0 0 / 8%));
  border-radius: 0;
  background: transparent;
  box-shadow: none;
}

.device-card.is-catalog .card-surface.layout-list .card-media-box {
  inline-size: 7.5rem;
}

.device-card.is-catalog .card-surface.layout-list .card-media img {
  inset: 0.5rem;
  inline-size: calc(100% - 1rem);
  block-size: calc(100% - 1rem);
}

.device-card.is-catalog .card-surface.layout-list .card-meta,
.device-card.is-catalog .card-surface.layout-list .card-name {
  margin-block-start: 0;
  padding-inline: 0;
}

.device-card.is-catalog .card-surface.layout-list .card-name {
  min-block-size: auto;
  font-size: 1rem;
}

.device-card.is-catalog .card-surface.layout-list .list-specs {
  gap: 0.375rem 0.5rem;
  margin-block-start: 0.25rem;
}

.device-card.is-catalog .card-surface.layout-list .list-specs li {
  padding: 0.1875rem 0.5rem;
  border-radius: 6px;
  background: var(--alg-band-alt, #f5f5f7);
}

.device-card.is-catalog .card-surface.layout-list .list-spec-key {
  color: var(--alg-text-3, #86868b);
}

.device-card.is-catalog .card-surface.layout-list .list-spec-val {
  color: var(--alg-text-body, #424245);
  font-weight: 500;
}

.device-card.is-catalog .card-surface.layout-list .card-footer {
  gap: 0.5rem;
  min-inline-size: 8rem;
}

@media (hover: hover) and (pointer: fine) {
  .device-card.is-catalog:not(.is-list):hover .card-surface {
    transform: translateY(-3px);
    box-shadow: var(--alg-sh-lift, 0 1px 2px rgb(0 0 0 / 4%), 0 12px 32px rgb(0 0 0 / 8%));
  }

  .device-card.is-catalog:hover .card-media img {
    transform: scale(1.035);
  }

  .device-card.is-catalog.is-list:hover .card-surface {
    transform: none;
    background: var(--alg-hover, #fbfbfd);
    box-shadow: none;
  }

  .device-card.is-catalog .card-name a:hover {
    color: var(--alg-accent-ink, #000);
  }

  .device-card.is-catalog .favorite-toggle:hover:not(:disabled):not(.active) {
    color: var(--alg-accent-ink, #000);
  }

  .device-card.is-catalog .compare-toggle:hover:not(.active) {
    background: var(--alg-accent-soft-hover, rgb(0 113 227 / 15%));
    color: var(--alg-accent-ink, #000);
  }

  .device-card.is-catalog .compare-toggle.active:hover {
    background: var(--alg-accent-hover, #0066cc);
  }
}

@media (prefers-reduced-transparency: reduce) {
  .device-card.is-catalog .favorite-toggle {
    background: var(--alg-card-bg, #ffffff);
    backdrop-filter: none;
    -webkit-backdrop-filter: none;
  }
}

@media (prefers-contrast: more) {
  .device-card.is-catalog .card-surface {
    border: 1px solid var(--alg-hairline-strong, rgb(0 0 0 / 45%));
  }
}

@media (prefers-reduced-motion: reduce) {
  .device-card.is-catalog:hover .card-media img {
    transform: none;
  }

  .device-card.is-catalog .fav-glyph,
  .device-card.is-catalog .compare-label {
    transition: opacity 150ms ease;
  }

  .device-card.is-catalog .fav-glyph[data-current="false"],
  .device-card.is-catalog .compare-label[data-current="false"] {
    transform: none;
    filter: none;
  }
}
/* ==========================================================================
   技术风页面变体：黑白点阵、发丝线与扁平展台，不引入玻璃或蓝色强调。
   ========================================================================== */
.device-card.is-technical .card-surface {
  grid-template-rows: auto auto auto 1fr auto;
  row-gap: 0;
  padding: 0.5rem 0.5rem 0.875rem;
  border: 1px solid var(--tech-rule, var(--border-subtle));
  border-radius: 1.125rem;
  background: var(--tech-surface, var(--bg-surface));
  box-shadow: none;
  transition:
    transform 180ms var(--ease-out),
    border-color 180ms ease,
    background-color 180ms ease;
}

.device-card.is-technical .card-media {
  aspect-ratio: 4 / 3;
  border-radius: 0.875rem;
  background: var(--tech-tile, var(--bg-image-stage));
}

.device-card.is-technical .card-media img {
  inset: 1rem;
  inline-size: calc(100% - 2rem);
  block-size: calc(100% - 2rem);
  border-radius: 0;
  mix-blend-mode: normal;
  transition: transform 220ms var(--ease-out);
}

.device-card.is-technical .favorite-toggle {
  inset-block-start: 0.625rem;
  inset-inline-end: 0.625rem;
  inline-size: 2.25rem;
  block-size: 2.25rem;
  border: 1px solid var(--tech-rule, var(--border-color));
  background: var(--tech-surface, var(--bg-surface));
  color: var(--tech-ink-2, var(--text-secondary));
  box-shadow: none;
  backdrop-filter: none;
  -webkit-backdrop-filter: none;
}

.device-card.is-technical .favorite-toggle.active {
  border-color: var(--tech-ink, var(--text-primary));
  background: var(--tech-ink, var(--text-primary));
  color: var(--tech-page, var(--bg-page));
  box-shadow: none;
}

.device-card.is-technical .card-meta {
  margin-block-start: 0.75rem;
  padding-inline: 0.5rem;
  color: var(--tech-ink-3, var(--text-muted));
  font-family: var(--tech-font-mono, inherit);
  font-size: 0.625rem;
  font-variant-numeric: tabular-nums;
}

.device-card.is-technical .card-name {
  margin-block-start: 0.25rem;
  padding-inline: 0.5rem;
  min-block-size: 2.8em;
  font-size: 0.9375rem;
  font-weight: 500;
  line-height: 1.4;
  letter-spacing: 0;
}

.device-card.is-technical .card-name a {
  color: var(--tech-ink, var(--text-primary));
}

.device-card.is-technical .card-summary {
  margin-block-start: 0.375rem;
  padding-inline: 0.5rem;
  min-block-size: 1.5em;
  color: var(--tech-ink-2, var(--text-secondary));
  font-size: 0.8125rem;
  line-height: 1.5;
}

.device-card.is-technical .card-bottom-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  margin-block-start: 0.75rem;
  margin-inline: 0.5rem;
  padding-block-start: 0.75rem;
  border-block-start: 1px solid var(--tech-rule, var(--border-subtle));
}

.device-card.is-technical .card-price {
  color: var(--tech-ink, var(--text-primary));
  font-size: 1rem;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}

.device-card.is-technical .compare-toggle {
  display: inline-grid;
  place-items: center;
  min-inline-size: 4rem;
  min-block-size: 2rem;
  padding: 0 0.875rem;
  border: 1px solid var(--tech-rule, var(--border-color));
  border-radius: 999px;
  background: var(--tech-surface, var(--bg-surface));
  color: var(--tech-ink-2, var(--text-secondary));
  font-size: 0.75rem;
  font-weight: 400;
  box-shadow: none;
  transition:
    transform 140ms var(--ease-out),
    background-color 160ms ease,
    border-color 160ms ease,
    color 160ms ease;
}

.device-card.is-technical .compare-toggle.active {
  border-color: var(--tech-ink, var(--text-primary));
  background: var(--tech-ink, var(--text-primary));
  color: var(--tech-page, var(--bg-page));
}

.device-card.is-technical .compare-labels {
  display: inline-grid;
  place-items: center;
}

.device-card.is-technical .compare-label {
  grid-area: 1 / 1;
  white-space: nowrap;
  transition: opacity 150ms ease;
}

.device-card.is-technical .compare-label[data-current="false"] {
  opacity: 0;
  pointer-events: none;
}

.device-card.is-technical .compare-label[data-current="true"] {
  opacity: 1;
}

.device-card.is-technical .card-surface.layout-list {
  grid-template-columns: 7.5rem minmax(0, 1fr) auto;
  grid-template-rows: auto;
  align-items: center;
  gap: 0.75rem 1.25rem;
  padding: 0.875rem 0.75rem;
  border: 0;
  border-block-end: 1px solid var(--tech-rule, var(--border-subtle));
  border-radius: 0;
  background: transparent;
}

.device-card.is-technical .card-surface.layout-list .card-media-box {
  inline-size: 7.5rem;
}

.device-card.is-technical .card-surface.layout-list .card-media img {
  inset: 0.5rem;
  inline-size: calc(100% - 1rem);
  block-size: calc(100% - 1rem);
}

.device-card.is-technical .card-surface.layout-list .card-meta,
.device-card.is-technical .card-surface.layout-list .card-name {
  margin-block-start: 0;
  padding-inline: 0;
}

.device-card.is-technical .card-surface.layout-list .card-name {
  min-block-size: auto;
  font-size: 1rem;
}

.device-card.is-technical .card-surface.layout-list .list-specs {
  gap: 0.375rem 0.5rem;
  margin-block-start: 0.25rem;
}

.device-card.is-technical .card-surface.layout-list .list-specs li {
  padding: 0.1875rem 0.5rem;
  border: 1px solid var(--tech-rule, var(--border-subtle));
  border-radius: 999px;
  background: var(--tech-tile, var(--bg-surface-muted));
}

.device-card.is-technical .card-surface.layout-list .list-spec-key {
  color: var(--tech-ink-3, var(--text-muted));
}

.device-card.is-technical .card-surface.layout-list .list-spec-val {
  color: var(--tech-ink, var(--text-primary));
  font-weight: 400;
}

.device-card.is-technical .card-surface.layout-list .card-footer {
  gap: 0.5rem;
  min-inline-size: 7rem;
}

@media (hover: hover) and (pointer: fine) {
  .device-card.is-technical:not(.is-list):hover .card-surface {
    border-color: var(--tech-ink-3, var(--text-muted));
    transform: translateY(-2px);
  }

  .device-card.is-technical:hover .card-media img {
    transform: scale(1.025);
  }

  .device-card.is-technical.is-list:hover .card-surface {
    background: var(--tech-tile, var(--bg-surface-muted));
    transform: none;
  }

  .device-card.is-technical .favorite-toggle:hover:not(:disabled):not(.active) {
    border-color: var(--tech-ink-3, var(--text-muted));
    color: var(--tech-ink, var(--text-primary));
  }

  .device-card.is-technical .compare-toggle:hover:not(.active) {
    border-color: var(--tech-ink-3, var(--text-muted));
    background: var(--tech-tile, var(--bg-surface-muted));
    color: var(--tech-ink, var(--text-primary));
  }
}

@media (pointer: coarse) {
  .device-card.is-technical .favorite-toggle {
    opacity: 1;
  }

  .device-card.is-technical .compare-toggle {
    min-block-size: 2.5rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .device-card.is-technical .card-surface,
  .device-card.is-technical .card-media img,
  .device-card.is-technical .favorite-toggle,
  .device-card.is-technical .compare-toggle,
  .device-card.is-technical .compare-label {
    transition-property: opacity, color, background-color, border-color;
  }

  .device-card.is-technical:not(.is-list):hover .card-surface,
  .device-card.is-technical:hover .card-media img,
  .device-card.is-technical.is-list:hover .card-surface {
    transform: none;
  }
}

@media (forced-colors: active) {
  .device-card.is-technical .card-surface,
  .device-card.is-technical .card-media,
  .device-card.is-technical .favorite-toggle,
  .device-card.is-technical .compare-toggle {
    border-color: ButtonText;
  }
}
</style>
