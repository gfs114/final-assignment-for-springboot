<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Link } from '@element-plus/icons-vue'
import { getDeviceBySlug } from '../../api/device.js'
import { addFavorite, checkFavorite, removeFavorite } from '../../api/favorite.js'
import { isLoggedIn } from '../../utils/auth.js'
import { addToCompare, isInCompare, removeFromCompare } from '../../utils/compare.js'
import { resolveFavorited, setCachedFavorite } from '../../utils/favorite.js'
import { addRecentView, clearRecentViews, recentViews } from '../../utils/recentViews.js'
import {
  ARTICLE_CATEGORY_MAP,
  formatPrice,
  formatSkuLabel,
  formatSkuPrimary,
  normalizeAssetUrl
} from '../../utils/format.js'
import ContentRail from '../../components/layout/ContentRail.vue'
import DeviceCard from '../../components/device/DeviceCard.vue'
import SpecsTable from '../../components/device/SpecsTable.vue'

const route = useRoute()
const router = useRouter()

const device = ref(null)
const loading = ref(true)
const loadFailed = ref(false)
const notFound = ref(false)
const imageFailed = ref(false)
const favorited = ref(false)
const favoriteBusy = ref(false)
const failedChipImages = ref(new Set())
const selectedSkuIndex = ref(0)

let requestSeq = 0
let favoriteSeq = 0

const skus = computed(() => device.value?.skus || [])
const activeSku = computed(() => skus.value[selectedSkuIndex.value] || null)
const priceText = computed(() => (
  activeSku.value
    ? formatPrice(activeSku.value.price, activeSku.value.priceValue)
    : formatPrice(device.value?.price, device.value?.priceValue)
))
const activeSkuLabel = computed(() => (activeSku.value ? formatSkuLabel(activeSku.value) : ''))
const basePriceHint = computed(() => (
  skus.value.length > 1 ? formatPrice(device.value?.price, device.value?.priceValue) : ''
))
const inCompare = computed(() => (device.value ? isInCompare(device.value.id) : false))
const brandPath = computed(() => {
  if (!device.value) return []
  const names = [device.value.rootBrand, device.value.parentBrand, device.value.brand]
  return [...new Set(names.filter(Boolean))]
})
const brandNote = computed(() => device.value?.brandInfo?.relationNote?.trim() || '')
const relatedChips = computed(() => device.value?.relatedChips || [])
const relatedDevices = computed(() => device.value?.relatedDevices || [])
const relatedArticles = computed(() => device.value?.relatedArticles || [])
const similarDevices = computed(() => device.value?.similarDevices || [])
const visibleRecentViews = computed(() => recentViews.value.filter((item) => item.id !== device.value?.id))
const imageUrl = computed(() => normalizeAssetUrl(device.value?.image))

function brandLink(name) {
  const base = device.value?.category ? `/category/${encodeURIComponent(device.value.category)}` : '/devices'
  return `${base}?brand=${encodeURIComponent(name)}`
}

// 通过递增请求序号丢弃慢响应，防止快速切换机型时旧详情的收藏查询结果覆盖当前机型
async function refreshFavorite() {
  const current = device.value
  if (!current || !isLoggedIn.value) return
  const deviceId = current.id
  const seq = ++favoriteSeq
  try {
    const result = await checkFavorite(deviceId)
    if (seq !== favoriteSeq) return
    if (!isLoggedIn.value || device.value?.id !== deviceId) return
    favorited.value = Boolean(result?.favorited)
    setCachedFavorite(deviceId, favorited.value)
  } catch {
    if (seq !== favoriteSeq) return
    if (device.value?.id === deviceId) favorited.value = false
  }
}

async function load(slug) {
  const seq = ++requestSeq
  favoriteSeq += 1
  loading.value = true
  loadFailed.value = false
  notFound.value = false
  device.value = null
  favorited.value = false
  favoriteBusy.value = false
  imageFailed.value = false
  failedChipImages.value = new Set()
  selectedSkuIndex.value = 0
  try {
    const data = await getDeviceBySlug(slug)
    if (seq !== requestSeq) return
    device.value = data
    document.title = data.name
    addRecentView(data)
    if (isLoggedIn.value) {
      favorited.value = resolveFavorited(data)
      refreshFavorite()
    }
  } catch (error) {
    if (seq !== requestSeq) return
    const status = error?.response?.status ?? error?.code
    if (status === 404) {
      notFound.value = true
    } else {
      loadFailed.value = true
    }
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function retry() {
  const slug = route.params.slug
  if (typeof slug === 'string' && slug) load(slug)
}

watch(() => route.params.slug, (slug) => {
  if (typeof slug === 'string' && slug) load(slug)
}, { immediate: true })

watch(isLoggedIn, (logged) => {
  if (!device.value) return
  if (logged) {
    refreshFavorite()
  } else {
    favoriteSeq += 1
    favorited.value = false
  }
})

onBeforeUnmount(() => {
  requestSeq += 1
  favoriteSeq += 1
})

function toggleCompare() {
  if (!device.value) return
  if (inCompare.value) {
    removeFromCompare(device.value.id)
  } else {
    addToCompare(device.value)
  }
}

async function toggleFavorite() {
  const current = device.value
  if (!current || favoriteBusy.value) return
  if (!isLoggedIn.value) {
    ElMessage.info('登录后即可收藏设备')
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  const deviceId = current.id
  const seq = ++favoriteSeq
  const target = !favorited.value
  favoriteBusy.value = true
  try {
    const result = target ? await addFavorite(deviceId) : await removeFavorite(deviceId)
    if (seq !== favoriteSeq) return
    if (!isLoggedIn.value || device.value?.id !== deviceId) return
    favorited.value = Boolean(result?.favorited)
    setCachedFavorite(deviceId, favorited.value)
    ElMessage.success(favorited.value ? '已收藏' : '已取消收藏')
  } catch {
  } finally {
    if (seq === favoriteSeq) favoriteBusy.value = false
  }
}

async function copyDeviceLink() {
  const url = window.location.href
  try {
    if (!navigator.clipboard?.writeText) {
      throw new Error('clipboard-unavailable')
    }
    await navigator.clipboard.writeText(url)
    ElMessage.success('链接已复制')
  } catch {
    ElMessageBox.alert(url, '请手动复制链接', {
      confirmButtonText: '知道了'
    })
  }
}

function onChipImageError(id) {
  const next = new Set(failedChipImages.value)
  next.add(id)
  failedChipImages.value = next
}
</script>

<template>
  <div class="detail-page">
    <div v-if="loading" class="page-container">
      <div class="detail-skeleton" aria-hidden="true">
        <div class="skeleton-hero"></div>
        <div class="skeleton-info"></div>
      </div>
    </div>
    <div v-else-if="notFound" class="page-container empty-state">
      <h1>设备不存在</h1>
      <router-link class="secondary-action back-link" to="/devices">返回全部机型</router-link>
    </div>
    <div v-else-if="loadFailed" class="page-container empty-state">
      <h1>加载失败</h1>
      <div class="empty-actions">
        <button type="button" class="primary-action" @click="retry">重新加载</button>
        <router-link class="secondary-action back-link" to="/devices">返回全部机型</router-link>
      </div>
    </div>
    <template v-else-if="device">
      <section class="detail-spotlight">
        <div class="spotlight-backdrop" aria-hidden="true"></div>
        <div class="spotlight-inner">
          <nav class="brand-path" aria-label="品牌归属">
            <template v-for="(name, index) in brandPath" :key="name">
              <span v-if="index > 0" class="path-sep" aria-hidden="true">/</span>
              <router-link :to="brandLink(name)">{{ name }}</router-link>
            </template>
          </nav>
          <div class="detail-hero">
            <div class="hero-media">
              <img
                v-if="imageUrl && !imageFailed"
                class="product-stage-img"
                :src="imageUrl"
                :alt="device.name"
                @error="imageFailed = true"
              >
              <span v-else class="media-fallback">暂无图片</span>
            </div>
            <div class="hero-info">
              <h1 class="hero-name">{{ device.name }}</h1>
              <div class="hero-price-row">
                <p class="hero-price">{{ priceText }}</p>
                <span v-if="activeSkuLabel" class="hero-sku-tag">{{ activeSkuLabel }}</span>
                <span v-if="basePriceHint" class="hero-base-price">全系 {{ basePriceHint }}</span>
              </div>
              <p v-if="device.released" class="hero-released">{{ device.released }} 发布</p>
              <p v-if="brandNote" class="brand-note">{{ brandNote }}</p>
              <p v-if="device.summary" class="hero-summary">{{ device.summary }}</p>
              <div v-if="skus.length" class="sku-picker" role="group" aria-label="选择配置版本与对应价格">
                <p class="sku-picker-label">配置版本（{{ skus.length }} 档）</p>
                <div class="sku-grid">
                  <button
                    v-for="(sku, index) in skus"
                    :key="sku.id ?? `${sku.label}-${index}`"
                    type="button"
                    class="sku-option"
                    :class="{ active: index === selectedSkuIndex }"
                    :aria-pressed="index === selectedSkuIndex"
                    @click="selectedSkuIndex = index"
                  >
                    <span class="sku-mem">{{ formatSkuPrimary(sku) }}</span>
                    <span v-if="sku.edition" class="sku-edition">{{ sku.edition }}</span>
                    <span class="sku-price">{{ formatPrice(sku.price, sku.priceValue) }}</span>
                  </button>
                </div>
              </div>
              <div class="hero-actions">
                <button
                  type="button"
                  class="primary-action"
                  :aria-pressed="inCompare"
                  @click="toggleCompare"
                >{{ inCompare ? '移出对比' : '加入对比' }}</button>
                <button
                  type="button"
                  class="secondary-action"
                  :disabled="favoriteBusy"
                  :aria-pressed="favorited"
                  @click="toggleFavorite"
                >{{ favorited ? '已收藏' : '收藏' }}</button>
                <button
                  type="button"
                  class="secondary-action copy-link-action"
                  @click="copyDeviceLink"
                >
                  <el-icon aria-hidden="true"><Link /></el-icon>
                  <span>复制链接</span>
                </button>
              </div>
            </div>
          </div>
        </div>
      </section>

      <div class="page-container detail-body">
        <section class="detail-section" aria-labelledby="detail-specs">
          <h2 id="detail-specs">规格参数</h2>
          <SpecsTable :specs="device.specs" :caption="`${device.name} 规格参数`" />
        </section>

        <section v-if="relatedChips.length" class="detail-section" aria-labelledby="detail-chips">
          <h2 id="detail-chips">关联芯片</h2>
          <ul class="chip-grid">
            <li v-for="chip in relatedChips" :key="chip.id">
              <router-link class="chip-card" :to="`/device/${encodeURIComponent(chip.slug)}`">
                <span class="chip-media">
                  <img
                    v-if="chip.image && !failedChipImages.has(chip.id)"
                    class="product-stage-img"
                    :src="normalizeAssetUrl(chip.image)"
                    :alt="chip.name"
                    loading="lazy"
                    @error="onChipImageError(chip.id)"
                  >
                  <span v-else class="media-fallback">暂无图片</span>
                </span>
                <span class="chip-name">{{ chip.name }}</span>
                <span class="chip-brand">{{ chip.brand }}</span>
              </router-link>
            </li>
          </ul>
        </section>

        <ContentRail
          v-if="relatedDevices.length"
          class="detail-rail"
          title="关联机型"
          heading-id="detail-related"
          aria-label="关联机型横向列表"
        >
          <ul class="rail-list">
            <DeviceCard v-for="item in relatedDevices" :key="item.id" :device="item" />
          </ul>
        </ContentRail>

        <section v-if="relatedArticles.length" class="detail-section" aria-labelledby="detail-articles">
          <h2 id="detail-articles">相关文章</h2>
          <ul class="article-list">
            <li v-for="article in relatedArticles" :key="article.id">
              <router-link class="article-item" :to="`/article/${article.id}`">
                <span class="article-title">{{ article.title }}</span>
                <span class="article-meta">{{ ARTICLE_CATEGORY_MAP[article.category] || article.category }}</span>
                <span v-if="article.viewCount != null" class="article-meta">阅读 {{ article.viewCount }}</span>
              </router-link>
            </li>
          </ul>
        </section>

        <ContentRail
          v-if="similarDevices.length"
          class="detail-rail"
          title="同类推荐"
          heading-id="detail-similar"
          aria-label="同类推荐横向列表"
        >
          <ul class="rail-list">
            <DeviceCard v-for="item in similarDevices" :key="item.id" :device="item" />
          </ul>
        </ContentRail>

        <ContentRail
          v-if="visibleRecentViews.length"
          class="detail-rail"
          title="最近浏览"
          heading-id="detail-recent"
          aria-label="最近浏览横向列表"
        >
          <template #header-extra>
            <button type="button" class="clear-recent-btn" @click="clearRecentViews">清空</button>
          </template>
          <ul class="rail-list">
            <DeviceCard v-for="item in visibleRecentViews" :key="item.id" :device="item" />
          </ul>
        </ContentRail>
      </div>
    </template>
  </div>
</template>

<style scoped>
.detail-spotlight {
  position: relative;
  overflow: clip;
  border-block-end: 1px solid var(--border-subtle);
  background: var(--bg-surface);
}

.spotlight-backdrop {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(
      ellipse 55% 90% at 24% 50%,
      color-mix(in srgb, var(--color-primary) 16%, transparent),
      transparent 70%
    ),
    linear-gradient(
      to top,
      var(--bg-page) 0%,
      transparent 32%
    );
  pointer-events: none;
}

.spotlight-inner {
  position: relative;
  z-index: 1;
  width: min(100%, var(--container-max));
  margin-inline: auto;
  padding: 1.5rem 1.75rem 2.25rem;
}

.detail-body {
  padding-block-start: 1.5rem;
}

.brand-path {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.375rem;
  margin-block-end: 1.25rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.brand-path a {
  min-inline-size: 0;
  color: var(--text-secondary);
  text-decoration: none;
  overflow-wrap: break-word;
  transition: color var(--dur-fast) ease;
}

.path-sep {
  color: var(--text-muted);
}

.detail-hero {
  display: grid;
  grid-template-columns: minmax(0, 26rem) minmax(0, 1fr);
  gap: 2.25rem;
  align-items: center;
}

.hero-media {
  position: relative;
  display: block;
  inline-size: 100%;
  min-inline-size: 0;
  min-block-size: 0;
  aspect-ratio: 4 / 3;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-image-stage);
  box-shadow: var(--shadow-md);
  overflow: clip;
}

.hero-media img {
  position: absolute;
  inset: 1rem;
  inline-size: calc(100% - 2rem);
  block-size: calc(100% - 2rem);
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
  font-size: var(--text-sm);
}

.hero-info {
  display: grid;
  gap: 0.75rem;
  align-content: start;
  min-inline-size: 0;
}

.hero-name {
  font-size: clamp(1.75rem, 1.35rem + 1.8vw, 2.75rem);
  font-weight: 800;
  line-height: 1.16;
  overflow-wrap: break-word;
}

.hero-price-row {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 0.375rem 0.75rem;
}

.hero-price {
  color: var(--color-primary-ink);
  font-size: 1.625rem;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
  overflow-wrap: break-word;
}

.hero-sku-tag {
  padding: 0.15rem 0.5rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
  color: var(--text-primary);
  font-size: var(--text-xs);
  font-weight: 600;
}

.hero-base-price {
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.sku-picker {
  display: grid;
  gap: 0.5rem;
  margin-block-start: 0.25rem;
}

.sku-picker-label {
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.sku-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 10.5rem), 1fr));
  gap: 0.5rem;
  max-block-size: 15.5rem;
  padding-inline-end: 0.125rem;
  overflow-y: auto;
  overscroll-behavior: contain;
}

.sku-option {
  display: grid;
  align-content: space-between;
  gap: 0.25rem;
  min-inline-size: 0;
  padding: 0.625rem 0.75rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  color: var(--text-primary);
  text-align: start;
  transition: transform var(--dur-press) var(--ease-out);
}

.sku-option.active {
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
}

.sku-option:active {
  transform: scale(0.98);
}

.sku-mem {
  font-size: var(--text-sm);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  overflow-wrap: break-word;
}

.sku-edition {
  color: var(--text-muted);
  font-size: var(--text-xs);
  line-height: 1.35;
  overflow-wrap: break-word;
}

.sku-option.active .sku-edition {
  color: var(--text-secondary);
}

.sku-price {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.sku-option.active .sku-price {
  color: var(--color-selection-strong);
}

.hero-released {
  color: var(--text-muted);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.brand-note {
  max-inline-size: 65ch;
  padding: 0.625rem 0.875rem;
  border-inline-start: 3px solid var(--color-primary);
  border-radius: 0 var(--radius-sm) var(--radius-sm) 0;
  background: color-mix(in srgb, var(--bg-surface-muted) 80%, transparent);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  line-height: 1.6;
}

.hero-summary {
  max-inline-size: 65ch;
  color: var(--text-secondary);
  font-size: var(--text-base);
  line-height: 1.7;
  overflow-wrap: break-word;
  text-wrap: pretty;
}

.hero-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 0.75rem;
  margin-block-start: 0.5rem;
}

.copy-link-action {
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
}

.clear-recent-btn {
  padding: 0.25rem 0.5rem;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: var(--text-sm);
  font-weight: 600;
  cursor: pointer;
  transition: color var(--dur-fast) ease;
}

.clear-recent-btn:focus-visible,
.copy-link-action:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.detail-section {
  margin-block-start: 2.25rem;
}

.detail-section:first-child {
  margin-block-start: 0.5rem;
}

.detail-section h2 {
  margin-block-end: 1rem;
}

.detail-rail {
  margin-block-start: 2.25rem;
  margin-block-end: 0;
}

.rail-list {
  display: flex;
  align-items: stretch;
  gap: 1rem;
  list-style: none;
}

.rail-list > * {
  flex: 0 0 clamp(14.5rem, 22vw, 17rem);
  scroll-snap-align: start;
}

.chip-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 10rem), 1fr));
  gap: 0.75rem;
  list-style: none;
}

.chip-card {
  display: grid;
  gap: 0.375rem;
  min-inline-size: 0;
  padding: 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-primary);
  text-decoration: none;
  transition:
    transform var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
}

.chip-card:active {
  transform: scale(0.97);
}

.chip-media {
  position: relative;
  display: block;
  inline-size: 100%;
  aspect-ratio: 4 / 3;
  border-radius: var(--radius-sm);
  background: var(--bg-image-stage);
  overflow: clip;
}

.chip-media img {
  position: absolute;
  inset: 0.375rem;
  inline-size: calc(100% - 0.75rem);
  block-size: calc(100% - 0.75rem);
  border-radius: var(--radius-sm);
  object-fit: contain;
}

.chip-name {
  font-size: var(--text-sm);
  font-weight: 600;
  overflow-wrap: break-word;
}

.chip-brand {
  color: var(--text-muted);
  font-size: var(--text-xs);
  overflow-wrap: break-word;
}

.article-list {
  display: grid;
  list-style: none;
}

.article-item {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 0.375rem 1rem;
  padding: 0.875rem 0;
  border-block-end: 1px solid var(--border-subtle);
  color: var(--text-primary);
  text-decoration: none;
  transition: color var(--dur-fast) ease;
}

.article-title {
  flex: 1 1 16rem;
  min-inline-size: 0;
  font-size: var(--text-base);
  font-weight: 600;
  overflow-wrap: break-word;
}

.article-meta {
  flex: none;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.detail-skeleton {
  display: grid;
  grid-template-columns: minmax(0, 26rem) minmax(0, 1fr);
  gap: 2rem;
}

.skeleton-hero {
  aspect-ratio: 4 / 3;
  border-radius: var(--radius-lg);
  background: var(--bg-surface-muted);
}

.skeleton-info {
  min-block-size: 14rem;
  border-radius: var(--radius-lg);
  background: var(--bg-surface-muted);
}

.empty-state {
  display: grid;
  justify-items: center;
  gap: 1.5rem;
  padding: 4rem 1rem;
}

.empty-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 0.75rem;
}

.back-link {
  display: inline-flex;
  align-items: center;
  text-decoration: none;
}

@media (max-width: 50rem) {
  .spotlight-inner {
    padding: 1rem 0.875rem 1.75rem;
  }

  .detail-hero,
  .detail-skeleton {
    grid-template-columns: minmax(0, 1fr);
    gap: 1.25rem;
  }
}

@media (hover: hover) and (pointer: fine) {
  .brand-path a:hover {
    color: var(--color-primary-ink);
  }

  .sku-option:hover:not(.active) {
    border-color: var(--text-muted);
    background: var(--bg-surface-muted);
  }

  .chip-card:hover {
    transform: translateY(-3px);
    border-color: var(--color-primary);
    box-shadow: var(--shadow-sm);
  }

  .article-item:hover,
  .clear-recent-btn:hover {
    color: var(--color-primary-ink);
  }
}

@media (prefers-reduced-motion: reduce) {
  .chip-card,
  .sku-option {
    transition-property: opacity;
  }

  .chip-card:hover,
  .chip-card:active,
  .sku-option:active {
    transform: none;
  }
}
</style>
