<script setup>
import { computed, defineAsyncComponent, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowRight, Cpu, Link, Plus, Remove, Star, StarFilled, Switch } from '@element-plus/icons-vue'
import GlassSurface from '../../components/layout/GlassSurface.vue'
import { theme } from '../../utils/core/theme.js'
import { getDeviceBySlug } from '../../api/device.js'
import { addFavorite, checkFavorite, removeFavorite } from '../../api/favorite.js'
import { isLoggedIn } from '../../utils/core/auth.js'
import { addToCompare, compareCategoryLabel, isCompareCategoryLocked, isInCompare, removeFromCompare } from '../../utils/compare/compare.js'
import { favoriteMutationSeq, resolveFavorited, setCachedFavorite } from '../../utils/user/favorite.js'
import { addRecentView, clearRecentViews, recentViews } from '../../utils/user/recentViews.js'
import {
  ARTICLE_CATEGORY_MAP,
  formatPrice,
  formatSkuLabel,
  formatSkuPrimary,
  normalizeAssetUrl
} from '../../utils/core/format.js'
import ContentRail from '../../components/layout/ContentRail.vue'
import DeviceCard from '../../components/device/DeviceCard.vue'
import SpecsTable from '../../components/device/SpecsTable.vue'
import DetailSpecsPanel from '../../components/device/DetailSpecsPanel.vue'
import CorrectionForm from '../../components/device/CorrectionForm.vue'

// 懒加载实验室实测面板，避免未命中实测数据的普通设备页提前拉取 ECharts。
const DeviceLabPanel = defineAsyncComponent(() => import('../../components/benchmark/DeviceLabPanel.vue'))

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
const correctionFormRef = ref(null)
const detailSpecsToolbarTarget = ref(null)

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
const isChipDevice = computed(() => ['mobile-socs', 'cpus', 'gpus'].includes(device.value?.category))

function openUpgradeCheck() {
  if (!device.value?.slug) return
  router.push({ path: '/compare', query: { mode: 'upgrade', to: device.value.slug } })
}

function chipMapRouteFor(chip) {
  if (!chip?.slug) return '/chip-map'
  return { path: '/chip-map', query: { category: chip.category || 'mobile-socs', focus: chip.slug } }
}
const relatedDevices = computed(() => device.value?.relatedDevices || [])
const relatedArticles = computed(() => device.value?.relatedArticles || [])
const similarDevices = computed(() => device.value?.similarDevices || [])
const visibleRecentViews = computed(() => recentViews.value.filter((item) => item.id !== device.value?.id))
const imageUrl = computed(() => normalizeAssetUrl(device.value?.image))
const hasDetailSpecs = computed(() => Boolean(device.value?.detailSpecs?.sections?.length))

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
    setCachedFavorite(deviceId, favorited.value, { notify: false })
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

// 切换机型时需等新表单挂载，不能由旧机型的表单消费跳转标记。
watch([correctionFormRef, () => route.query.openCorrection], ([form, flag]) => {
  if (form && flag === '1' && device.value?.slug === route.params.slug) form.show()
}, { flush: 'post' })

function onCorrectionOpened(deviceId) {
  if (route.query.openCorrection !== '1' || device.value?.id !== deviceId || device.value.slug !== route.params.slug) return
  const query = { ...route.query }
  delete query.openCorrection
  router.replace({ path: route.path, query, hash: route.hash })
}

watch(isLoggedIn, (logged) => {
  if (!device.value) return
  if (logged) {
    refreshFavorite()
  } else {
    favoriteSeq += 1
    favorited.value = false
  }
})

// AI 操作卡片或设备列表卡片修改收藏后，即时同步当前详情页星标状态。
watch(favoriteMutationSeq, () => {
  if (!device.value || !isLoggedIn.value) return
  favorited.value = resolveFavorited(device.value)
})

onBeforeUnmount(() => {
  requestSeq += 1
  favoriteSeq += 1
})

const categoryLockedOut = computed(() => (
  Boolean(device.value && !inCompare.value && isCompareCategoryLocked(device.value.category))
))
const compareButtonTitle = computed(() => (
  categoryLockedOut.value
    ? `当前对比栏已锁定【${compareCategoryLabel.value}】，参数对比仅支持同品类设备`
    : undefined
))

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
  <div class="catalog-shell product-page detail-page" :class="{ 'is-dark': theme === 'dark' }">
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
        <div class="spotlight-inner">
          <nav class="brand-path" aria-label="品牌归属">
            <router-link to="/devices">全部机型</router-link>
            <template v-for="name in brandPath" :key="name">
              <el-icon aria-hidden="true"><ArrowRight /></el-icon>
              <router-link :to="brandLink(name)">{{ name }}</router-link>
            </template>
            <span v-if="device.released" class="hero-released">{{ device.released }} 发布</span>
          </nav>
          <div class="detail-hero">
            <div class="hero-media">
              <img
                v-if="imageUrl && !imageFailed"
                class="product-stage-img"
                fetchpriority="high"
                :src="imageUrl"
                :alt="device.name"
                @error="imageFailed = true"
              >
              <span v-else class="media-fallback">暂无图片</span>
              <button
                type="button"
                class="hero-favorite"
                :disabled="favoriteBusy"
                :aria-pressed="favorited"
                @click="toggleFavorite"
              >
                <GlassSurface />
                <el-icon aria-hidden="true"><StarFilled v-if="favorited" /><Star v-else /></el-icon>
                {{ favorited ? '已收藏' : '收藏' }}
              </button>
            </div>
            <div class="hero-info">
              <h1 class="hero-name">{{ device.name }}</h1>
              <div class="hero-price-row">
                <p class="hero-price" aria-live="polite">{{ priceText }}</p>
                <span v-if="activeSkuLabel" class="hero-sku-tag">{{ activeSkuLabel }}</span>
                <span v-if="basePriceHint" class="hero-base-price">全系 {{ basePriceHint }}</span>
              </div>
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
                  :class="{ 'is-category-locked': categoryLockedOut }"
                  :aria-pressed="inCompare"
                  :title="compareButtonTitle"
                  @click="toggleCompare"
                >
                  <el-icon aria-hidden="true"><Remove v-if="inCompare" /><Plus v-else /></el-icon>
                  {{ inCompare ? '移出对比' : '加入对比' }}
                </button>
                <button
                  type="button"
                  class="secondary-action"
                  @click="openUpgradeCheck"
                >
                  <el-icon aria-hidden="true"><Switch /></el-icon>
                  <span>测换机提升</span>
                </button>
                <router-link
                  v-if="isChipDevice"
                  class="secondary-action chip-map-action"
                  :to="chipMapRouteFor(device)"
                >
                  <el-icon aria-hidden="true"><Cpu /></el-icon>
                  <span>芯片图谱</span>
                </router-link>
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
        <section
          class="detail-section"
          :class="{ 'specs-with-detail': hasDetailSpecs }"
          aria-labelledby="detail-specs"
        >
          <div class="specs-heading" :class="{ 'has-detail-specs': hasDetailSpecs }">
            <h2 id="detail-specs">规格参数</h2>
            <div v-if="hasDetailSpecs" ref="detailSpecsToolbarTarget" class="specs-heading-tools"></div>
            <CorrectionForm ref="correctionFormRef" :key="device.id" :device-id="device.id" @opened="onCorrectionOpened" />
          </div>
          <SpecsTable :specs="device.specs" :caption="`${device.name} 规格参数`" />
        </section>

        <section
          v-if="hasDetailSpecs"
          class="detail-section detail-full-specs"
          aria-label="完整技术规格"
        >
          <DetailSpecsPanel
            :key="device.id"
            :detail-specs="device.detailSpecs"
            :device-name="device.name"
            :toolbar-target="detailSpecsToolbarTarget"
          />
        </section>

        <DeviceLabPanel
          v-if="device?.id"
          :key="`lab-${device.id}`"
          :device-id="device.id"
          :device-name="device.name"
          :device-category="device.category"
          :dark-mode="theme === 'dark'"
        />

        <section v-if="relatedChips.length" class="detail-section" aria-labelledby="detail-chips">
          <div class="section-head-with-link">
            <h2 id="detail-chips">关联芯片</h2>
            <router-link class="chip-map-link" :to="chipMapRouteFor(relatedChips[0])">
              <span>在芯片图谱中查看</span>
              <el-icon aria-hidden="true"><ArrowRight /></el-icon>
            </router-link>
          </div>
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
            <DeviceCard v-for="item in relatedDevices" :key="item.id" :device="item" variant="catalog" />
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
            <DeviceCard v-for="item in similarDevices" :key="item.id" :device="item" variant="catalog" />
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
            <DeviceCard v-for="item in visibleRecentViews" :key="item.id" :device="item" variant="catalog" />
          </ul>
        </ContentRail>
      </div>
    </template>
  </div>
</template>

<style scoped src="../../assets/catalog-theme.css"></style>
<style scoped>
.spotlight-inner, .detail-body {
  width: var(--product-width);
  margin-inline: auto;
  padding-inline: var(--page-gutter);
}

.spotlight-inner {
  padding-block: 1.625rem var(--section-space);
}

.brand-path, .brand-path a {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  color: var(--alg-text-2);
  font-size: 0.875rem;
}

.brand-path {
  flex-wrap: wrap;
  margin-block-end: 1.625rem;
}

.brand-path a {
  text-decoration: none;
  overflow-wrap: anywhere;
}

.brand-path .el-icon {
  font-size: 0.75rem;
}

.hero-released {
  margin-inline-start: auto;
}

.detail-hero {
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 1fr);
  gap: clamp(2rem, 5vw, 5rem);
  align-items: center;
}

.hero-media {
  position: relative;
  isolation: isolate;
  display: grid;
  place-items: center;
  aspect-ratio: 1.12;
  border-radius: clamp(1.5rem, 2.5vw, 2rem);
  background: var(--alg-stage);
}

.hero-media img {
  position: absolute;
  filter: none;
  width: 84%;
  height: 81%;
  object-fit: contain;
  mix-blend-mode: multiply;
}

.media-fallback {
  display: grid;
  position: absolute;
  inset: 0;
  place-items: center;
  color: #5c5c61;
  font-size: 0.9375rem;
}

/* 玻璃只覆盖悬浮收藏操作，产品图保持原始比例。 */
.hero-favorite {
  position: absolute;
  isolation: isolate;
  top: 1rem;
  right: 1rem;
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  height: 2.75rem;
  padding: 0 1rem;
  border: 0;
  background: transparent;
  color: var(--alg-text);
  border-radius: 99px;
  font-size: 0.875rem;
  font-weight: 600;
  transition: transform 120ms var(--alg-ease-out);
  --glass-tint: var(--alg-glass-btn);
}

.hero-favorite .el-icon { font-size: 1.25rem; }
.hero-favorite[aria-pressed="true"] { color: var(--alg-accent-ink); }
.hero-favorite:disabled { opacity: 0.65; }

.hero-info {
  min-width: 0;
  overflow-wrap: anywhere;
}

.hero-name {
  font-size: clamp(2.25rem, 3.7vw, 3.625rem);
  font-weight: 700;
  line-height: 1.1;
  letter-spacing: 0;
}

.hero-price-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem 0.875rem;
  margin-block: 1rem 1.25rem;
}

.hero-price {
  color: var(--alg-text);
  font-size: clamp(1.5rem, 2vw, 1.875rem);
  font-weight: 600;
}

.hero-sku-tag, .hero-base-price, .brand-note {
  font-size: 0.875rem;
  color: var(--alg-text-2);
}

.hero-sku-tag {
  padding: 0.25rem 0.625rem;
  border-radius: 99px;
  background: var(--alg-band-alt);
  color: var(--alg-text-body);
}

.brand-note { margin-block-end: 0.625rem; }

.hero-summary {
  color: var(--alg-text-body);
  font-size: 1rem;
  line-height: 1.75;
  text-wrap: pretty;
}

.sku-picker {
  margin-block-start: 1.75rem;
}

.sku-picker-label {
  margin-block-end: 0.625rem;
  font-weight: 600;
}

.sku-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.625rem;
  margin: -0.25rem;
  padding: 0.25rem;
  max-height: 16.5rem;
  overflow-y: auto;
  scrollbar-width: thin;
}

.sku-option {
  display: flex;
  flex-direction: column;
  gap: 0.25rem;
  padding: 0.75rem 0.875rem;
  min-width: 0;
  border: 1px solid var(--alg-control-border);
  background: transparent;
  border-radius: 0.9375rem;
  color: var(--alg-text);
  text-align: start;
  transition: transform 120ms var(--alg-ease-out), border-color 160ms, background-color 160ms;
}

.sku-option.active {
  border-color: var(--alg-accent);
  background: var(--alg-accent-soft);
  box-shadow: inset 0 0 0 1px var(--alg-accent);
}

.sku-option:active, .hero-favorite:active {
  transform: scale(0.97);
}

.sku-mem {
  font-size: 0.9375rem;
  font-weight: 600;
}

.sku-edition, .sku-price {
  color: var(--alg-text-2);
  font-size: 0.8125rem;
}

.sku-price { margin-block-start: auto; }
.sku-option.active .sku-price { color: var(--alg-accent-ink); }

.hero-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 0.75rem;
  margin-block-start: 1.875rem;
}

.hero-actions .primary-action {
  flex: 1;
  max-width: 18rem;
}

.hero-actions button,
.hero-actions .chip-map-action {
  min-height: 3rem;
  text-decoration: none;
}

.section-head-with-link {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 1rem;
  margin-block-end: 1rem;
}

.section-head-with-link h2 {
  margin: 0;
}

.chip-map-link {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  font-size: 0.875rem;
  font-weight: 500;
  color: var(--alg-accent-ink, #c8102e);
  text-decoration: none;
}

.chip-map-link:hover {
  text-decoration: underline;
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

.detail-body {
  padding-block-start: 0;
}

.detail-section, .detail-rail {
  margin-block: var(--section-space) 0;
}

.detail-section:first-child,
.detail-section.detail-full-specs {
  background: var(--alg-band-alt);
  box-shadow: 0 0 0 100vmax var(--alg-band-alt);
  clip-path: inset(0 -100vmax);
  margin-block-start: 0;
  padding-block: clamp(2rem, 4.5vw, 3.75rem);
}

/* 完整技术规格与核心规格共用同一浅灰画布，仅保留上一区块的底部留白作为标题间距。 */
.detail-section.detail-full-specs {
  padding-block-start: 0;
}

/* 详细规格直接续接核心规格的参数行，去掉上一区块的底部留白。 */
.detail-section.specs-with-detail {
  padding-block-end: 0;
}

.detail-section h2, .detail-rail :deep(h2) {
  font-size: clamp(1.5rem, 2.4vw, 2rem);
  font-weight: 700;
  letter-spacing: 0;
}

.detail-section h2, .specs-heading {
  margin-block-end: 1.25rem;
}

.specs-heading {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  grid-template-areas: 'title correction';
  align-items: center;
  gap: 0.75rem 1rem;
}

.specs-heading.has-detail-specs {
  grid-template-columns: auto minmax(0, 1fr) auto;
  grid-template-areas: 'title tools correction';
}

.specs-heading > h2 {
  grid-area: title;
  margin: 0;
}

.specs-heading-tools {
  grid-area: tools;
  min-inline-size: 0;
}

.specs-heading :deep(.correction-button) {
  grid-area: correction;
  justify-self: end;
  background: var(--alg-canvas);
  border-color: var(--alg-hairline);
  font-weight: 500;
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
  padding: 0.25rem;
  color: var(--text-primary);
  text-decoration: none;
  transition: transform var(--dur-fast) var(--alg-ease-out);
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
  mix-blend-mode: multiply;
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
  .spotlight-inner { padding-block-start: 1rem; }
  .brand-path { margin-block-end: 1rem; }
  .detail-hero, .detail-skeleton {
    grid-template-columns: minmax(0, 1fr);
    gap: 1.625rem;
  }
  .hero-media {
    aspect-ratio: auto;
    height: clamp(15rem, 70vw, 23rem);
  }
  .hero-favorite {
    top: 0.75rem;
    right: 0.75rem;
    padding-inline: 0.75rem;
  }
  .hero-name { font-size: clamp(2rem, 6vw, 2.625rem); }
  .hero-actions .primary-action { max-width: none; }
  .hero-actions button { padding-inline: 0.875rem; }
  .specs-heading.has-detail-specs {
    grid-template-columns: minmax(0, 1fr) auto;
    grid-template-areas:
      'title correction'
      'tools tools';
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
    color: var(--alg-accent-ink);
  }

  .article-item:hover,
  .clear-recent-btn:hover {
    color: var(--color-primary-ink);
  }
}

.primary-action.is-category-locked {
  opacity: 0.72;
}

@media (prefers-reduced-motion: reduce) {
  .hero-favorite,
  .chip-card,
  .sku-option {
    transition-property: opacity;
  }

  .hero-favorite:active,
  .chip-card:hover,
  .chip-card:active,
  .sku-option:active {
    transform: none;
  }
}
</style>
