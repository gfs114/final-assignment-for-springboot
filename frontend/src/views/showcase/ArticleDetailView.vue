<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getArticleDetail, pageArticles } from '../../api/article.js'
import ArticleContent from '../../components/article/ArticleContent.vue'
import DeviceCard from '../../components/device/DeviceCard.vue'
import { ARTICLE_CATEGORY_MAP, normalizeAssetUrl } from '../../utils/format.js'

const route = useRoute()

const article = ref(null)
const articleBodyRef = ref(null)
const loading = ref(true)
const loadFailed = ref(false)
const notFound = ref(false)
const coverFailed = ref(false)
const readingProgress = ref(0)
const relatedArticles = ref([])
const failedRelatedCovers = ref(new Set())

let requestSeq = 0
let relatedSeq = 0
let progressRaf = 0

const relatedDevice = computed(() => article.value?.relatedDevice || null)
const coverUrl = computed(() => normalizeAssetUrl(article.value?.coverImage))
const progressValue = computed(() => Math.round(readingProgress.value))

function formatDate(value) {
  return value ? String(value).slice(0, 10) : ''
}

function updateReadingProgress() {
  progressRaf = 0
  const el = articleBodyRef.value
  if (!el) {
    readingProgress.value = 0
    return
  }
  const rect = el.getBoundingClientRect()
  const headerHeight = Number.parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--header-height')) * 16 || 64
  const bodyTop = rect.top + window.scrollY
  const startY = Math.max(0, bodyTop - headerHeight)
  const endY = bodyTop + el.offsetHeight - window.innerHeight
  if (endY <= startY) {
    readingProgress.value = window.scrollY >= startY ? 100 : 0
    return
  }
  const ratio = (window.scrollY - startY) / (endY - startY)
  readingProgress.value = Math.min(100, Math.max(0, ratio * 100))
}

function scheduleProgressUpdate() {
  if (progressRaf) return
  progressRaf = window.requestAnimationFrame(updateReadingProgress)
}

async function loadRelatedArticles(category, currentId) {
  const seq = ++relatedSeq
  relatedArticles.value = []
  failedRelatedCovers.value = new Set()
  if (!category) return
  try {
    const data = await pageArticles(
      { category, pageNum: 1, pageSize: 4 },
      { silentError: true }
    )
    if (seq !== relatedSeq) return
    const records = data?.records || []
    relatedArticles.value = records.filter((item) => item.id !== currentId).slice(0, 3)
  } catch {
    if (seq !== relatedSeq) return
    relatedArticles.value = []
  }
}

function onRelatedCoverError(id) {
  const next = new Set(failedRelatedCovers.value)
  next.add(id)
  failedRelatedCovers.value = next
}

async function load(id) {
  const seq = ++requestSeq
  relatedSeq += 1
  loading.value = true
  loadFailed.value = false
  notFound.value = false
  article.value = null
  coverFailed.value = false
  readingProgress.value = 0
  relatedArticles.value = []
  try {
    const data = await getArticleDetail(id, { silent404: true })
    if (seq !== requestSeq) return
    article.value = data
    document.title = data.title
    loadRelatedArticles(data.category, data.id)
    await nextTick()
    if (seq === requestSeq) scheduleProgressUpdate()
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
  const id = route.params.id
  if (typeof id === 'string' && /^[1-9]\d*$/.test(id)) load(id)
}

watch(() => route.params.id, (id) => {
  const text = typeof id === 'string' ? id : ''
  if (!/^[1-9]\d*$/.test(text)) {
    requestSeq += 1
    relatedSeq += 1
    article.value = null
    relatedArticles.value = []
    readingProgress.value = 0
    loading.value = false
    loadFailed.value = false
    notFound.value = true
    return
  }
  load(text)
}, { immediate: true })

onMounted(() => {
  window.addEventListener('scroll', scheduleProgressUpdate, { passive: true })
  window.addEventListener('resize', scheduleProgressUpdate, { passive: true })
  scheduleProgressUpdate()
})

onBeforeUnmount(() => {
  requestSeq += 1
  relatedSeq += 1
  if (progressRaf) {
    window.cancelAnimationFrame(progressRaf)
    progressRaf = 0
  }
  window.removeEventListener('scroll', scheduleProgressUpdate)
  window.removeEventListener('resize', scheduleProgressUpdate)
})
</script>

<template>
  <div class="page-container article-page">
    <div
      v-if="article"
      class="reading-progress"
      role="progressbar"
      aria-label="阅读进度"
      aria-valuemin="0"
      aria-valuemax="100"
      :aria-valuenow="progressValue"
    >
      <div
        class="reading-progress-fill"
        :style="{ transform: `scaleX(${readingProgress / 100})` }"
      ></div>
    </div>
    <div v-if="loading" class="article-skeleton" aria-hidden="true"></div>
    <div v-else-if="notFound" class="empty-state">
      <h1>文章不存在</h1>
      <router-link class="secondary-action back-link" to="/articles">返回文章列表</router-link>
    </div>
    <div v-else-if="loadFailed" class="empty-state">
      <h1>加载失败</h1>
      <div class="empty-actions">
        <button type="button" class="primary-action" @click="retry">重新加载</button>
        <router-link class="secondary-action back-link" to="/articles">返回文章列表</router-link>
      </div>
    </div>
    <template v-else-if="article">
      <article ref="articleBodyRef" class="article-body">
        <header class="article-header">
          <h1 class="article-title">{{ article.title }}</h1>
          <p class="article-meta">
            <span class="article-category">{{ ARTICLE_CATEGORY_MAP[article.category] || article.category }}</span>
            <span v-if="article.authorNickname" class="article-author">
              {{ article.authorNickname }}
              <span v-if="article.authorRole === 'REVIEWER'" class="reviewer-pill">认证测评人</span>
            </span>
            <span v-if="article.createdAt">{{ formatDate(article.createdAt) }}</span>
            <span v-if="article.viewCount != null">阅读 {{ article.viewCount }}</span>
          </p>
        </header>
        <div v-if="coverUrl && !coverFailed" class="article-cover">
          <img class="product-stage-img" :src="coverUrl" :alt="article.title" @error="coverFailed = true">
        </div>
        <ArticleContent :content="article.content" />
      </article>

      <nav v-if="article.prev || article.next" class="adjacent-nav" aria-label="文章导航">
        <router-link
          v-if="article.prev"
          :to="`/article/${article.prev.id}`"
          class="adjacent-card adjacent-prev surface-panel"
        >
          <span class="adjacent-label">上一篇</span>
          <span class="adjacent-title">{{ article.prev.title }}</span>
        </router-link>
        <div v-else class="adjacent-spacer" aria-hidden="true"></div>
        <router-link
          v-if="article.next"
          :to="`/article/${article.next.id}`"
          class="adjacent-card adjacent-next surface-panel"
        >
          <span class="adjacent-label">下一篇</span>
          <span class="adjacent-title">{{ article.next.title }}</span>
        </router-link>
      </nav>

      <section v-if="relatedDevice" class="related-section" aria-labelledby="related-device">
        <h2 id="related-device">关联设备</h2>
        <ul class="related-card">
          <DeviceCard :device="relatedDevice" />
        </ul>
      </section>

      <section v-if="relatedArticles.length" class="related-section" aria-labelledby="related-articles">
        <h2 id="related-articles">相关文章</h2>
        <ul class="article-grid">
          <li v-for="item in relatedArticles" :key="item.id">
            <article class="article-card">
              <router-link
                v-if="item.coverImage && !failedRelatedCovers.has(item.id)"
                class="card-cover"
                :to="`/article/${item.id}`"
                tabindex="-1"
                aria-hidden="true"
              >
                <img
                  class="product-stage-img"
                  :src="normalizeAssetUrl(item.coverImage)"
                  :alt="item.title"
                  loading="lazy"
                  @error="onRelatedCoverError(item.id)"
                >
              </router-link>
              <div class="card-body">
                <h3 class="card-title">
                  <router-link :to="`/article/${item.id}`">{{ item.title }}</router-link>
                </h3>
                <p class="card-meta">
                  <span class="card-category">{{ ARTICLE_CATEGORY_MAP[item.category] || item.category }}</span>
                  <span v-if="item.createdAt">{{ formatDate(item.createdAt) }}</span>
                  <span v-if="item.viewCount != null">阅读 {{ item.viewCount }}</span>
                </p>
                <p v-if="item.summary" class="card-summary">{{ item.summary }}</p>
              </div>
            </article>
          </li>
        </ul>
      </section>

      <router-link class="secondary-action back-link" to="/articles">返回文章列表</router-link>
    </template>
  </div>
</template>

<style scoped>
.reading-progress {
  position: fixed;
  inset-block-start: var(--header-height);
  inset-inline: 0;
  z-index: 95;
  block-size: 3px;
  pointer-events: none;
}

.reading-progress-fill {
  inline-size: 100%;
  block-size: 100%;
  background: var(--color-primary);
  transform-origin: left center;
}

.article-body {
  min-inline-size: 0;
}

.article-header {
  margin-block-end: 1.5rem;
}

.article-title {
  letter-spacing: 0;
  overflow-wrap: break-word;
}

.article-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0.375rem 1rem;
  margin-block-start: 0.75rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.article-category {
  color: var(--color-primary-ink);
  font-weight: 600;
}

.article-author {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
}

.reviewer-pill {
  padding: 0.06rem 0.42rem;
  border-radius: 4px;
  background: var(--color-primary-soft, #edf4fe);
  color: var(--color-primary-ink, #005bb5);
  font-size: 0.7rem;
  font-weight: 600;
}

.article-cover {
  position: relative;
  max-inline-size: 42rem;
  block-size: clamp(13rem, 32vw, 21rem);
  margin-block-end: 1.5rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-image-stage);
  overflow: clip;
}

.article-cover img {
  position: absolute;
  inset: 1rem;
  inline-size: calc(100% - 2rem);
  block-size: calc(100% - 2rem);
  border-radius: var(--radius-sm);
  object-fit: contain;
}

.adjacent-nav {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 1rem;
  margin-block: 2.5rem;
}

.adjacent-card {
  display: grid;
  align-content: start;
  gap: 0.375rem;
  min-inline-size: 0;
  padding: 1rem 1.125rem;
  color: inherit;
  text-decoration: none;
  transition:
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    transform var(--dur-press) var(--ease-out);
}

.adjacent-next {
  text-align: end;
}

.adjacent-label {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.adjacent-title {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 600;
  line-height: 1.45;
  overflow-wrap: break-word;
  transition: color var(--dur-fast) ease;
}

.adjacent-card:focus-visible,
.card-title a:focus-visible,
.back-link:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.adjacent-card:active {
  transform: scale(0.99);
}

.related-section {
  margin-block: 2.5rem;
}

.related-section h2 {
  margin-block-end: 1rem;
  letter-spacing: 0;
}

.related-card {
  display: grid;
  grid-template-columns: minmax(0, 18rem);
  list-style: none;
}

.article-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 18rem), 1fr));
  gap: 1rem;
  list-style: none;
}

.article-grid li {
  min-inline-size: 0;
}

.article-card {
  display: grid;
  block-size: 100%;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  box-shadow: var(--shadow-sm);
  overflow: clip;
  transition: border-color var(--dur-fast) ease;
}

.card-cover {
  position: relative;
  display: block;
  aspect-ratio: 16 / 10;
  background: var(--bg-image-stage);
  overflow: clip;
}

.card-cover img {
  position: absolute;
  inset: 0.75rem;
  inline-size: calc(100% - 1.5rem);
  block-size: calc(100% - 1.5rem);
  border-radius: var(--radius-sm);
  object-fit: contain;
}

.card-body {
  display: grid;
  gap: 0.5rem;
  align-content: start;
  padding: 1rem;
}

.card-title {
  min-inline-size: 0;
  font-size: 1rem;
  line-height: 1.4;
}

.card-title a {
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

.card-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 0.875rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.card-category {
  color: var(--color-primary-ink);
  font-weight: 600;
}

.card-summary {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  min-inline-size: 0;
  color: var(--text-secondary);
  font-size: var(--text-sm);
  overflow-wrap: break-word;
}

.back-link {
  display: inline-flex;
  align-items: center;
  margin-block-start: 1.5rem;
  text-decoration: none;
}

.article-skeleton {
  aspect-ratio: 16 / 7;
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

@media (hover: hover) and (pointer: fine) {
  .adjacent-card:hover {
    border-color: var(--color-primary);
    background: var(--bg-surface-muted);
  }

  .adjacent-card:hover .adjacent-title {
    color: var(--color-primary-ink);
  }

  .article-card:hover {
    border-color: var(--color-primary);
  }

  .card-title a:hover {
    color: var(--color-primary-ink);
  }
}

@media (max-width: 40rem) {
  .adjacent-nav {
    grid-template-columns: minmax(0, 1fr);
  }

  .adjacent-spacer {
    display: none;
  }

  .adjacent-next {
    text-align: start;
  }
}

@media (pointer: coarse) {
  .back-link {
    min-block-size: 2.75rem;
  }

  .empty-actions button {
    min-block-size: 2.75rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .adjacent-card {
    transition-property: opacity, color, background-color, border-color;
  }

  .adjacent-card:active {
    transform: none;
  }
}
</style>