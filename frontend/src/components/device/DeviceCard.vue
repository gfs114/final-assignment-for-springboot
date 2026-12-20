<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { Star, StarFilled } from '@element-plus/icons-vue'
import { addFavorite, removeFavorite } from '../../api/favorite.js'
import { getToken, isLoggedIn } from '../../utils/auth.js'
import { addToCompare, isInCompare, removeFromCompare } from '../../utils/compare.js'
import { resolveFavorited, setCachedFavorite } from '../../utils/favorite.js'
import { formatPrice, normalizeAssetUrl } from '../../utils/format.js'

const props = defineProps({
  device: { type: Object, required: true },
  rank: { type: Number, default: 0 },
  layout: {
    type: String,
    default: 'grid',
    validator: (value) => ['grid', 'list'].includes(value)
  }
})

const route = useRoute()
const router = useRouter()

const imageFailed = ref(false)
const favoriteBusy = ref(false)
const imageUrl = computed(() => normalizeAssetUrl(props.device.image))
const priceText = computed(() => formatPrice(props.device.price, props.device.priceValue))
const inCompare = computed(() => isInCompare(props.device.id))
const detailPath = computed(() => `/device/${encodeURIComponent(props.device.slug || '')}`)
const isList = computed(() => props.layout === 'list')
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
  } finally {
    favoriteBusy.value = false
  }
}
</script>

<template>
  <li class="device-card" :class="{ 'is-ranked': rank > 0, 'is-list': isList }">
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
          <el-icon aria-hidden="true">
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
        <p class="card-price">{{ priceText }}</p>
        <p v-if="!isList" class="card-summary">{{ device.summary || '' }}</p>
        <div class="card-actions">
          <button
            type="button"
            class="compare-toggle"
            :class="{ active: inCompare }"
            :aria-pressed="inCompare"
            @click="toggleCompare"
          >
            {{ inCompare ? '已加入对比' : (isList ? '加入对比' : '对比') }}
          </button>
        </div>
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
</style>
