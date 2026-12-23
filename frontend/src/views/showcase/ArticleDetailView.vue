<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getArticleDetail, pageArticles } from '../../api/article.js'
import ArticleContent from '../../components/article/ArticleContent.vue'
import ArticleCard from '../../components/article/ArticleCard.vue'
import DeviceCard from '../../components/device/DeviceCard.vue'
import { ARTICLE_CATEGORY_MAP, normalizeAssetUrl } from '../../utils/format.js'
import { theme } from '../../utils/theme.js'
import '../../assets/technical-theme.css'

const route = useRoute()

const article = ref(null)
const articleBodyRef = ref(null)
const loading = ref(true)
const loadFailed = ref(false)
const notFound = ref(false)
const coverFailed = ref(false)
const readingProgress = ref(0)
const relatedArticles = ref([])

let requestSeq = 0
let relatedSeq = 0
let progressRaf = 0

const relatedDevice = computed(() => article.value?.relatedDevice || null)
const coverUrl = computed(() => normalizeAssetUrl(article.value?.coverImage))
const progressValue = computed(() => Math.round(readingProgress.value))
const articleCode = computed(() => String(article.value?.id || 0).padStart(2, '0'))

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
  // 以正文实际高度计算阅读比例，短文章不会出现除零或负进度。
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
  if (!category) return
  try {
    const data = await pageArticles(
      { category, pageNum: 1, pageSize: 4 },
      { silentError: true }
    )
    // 切换到另一篇文章后，迟到推荐请求不能覆盖当前文章的相关阅读。
    if (seq !== relatedSeq) return
    const records = data?.records || []
    relatedArticles.value = records.filter((item) => item.id !== currentId).slice(0, 3)
  } catch {
    if (seq !== relatedSeq) return
    relatedArticles.value = []
  }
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
  <div class="technical-page article-page" :class="{ 'is-dark': theme === 'dark' }">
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

    <div class="article-container">
      <div v-if="loading" class="article-skeleton" aria-hidden="true"></div>
      <div v-else-if="notFound" class="empty-state">
        <h1>文章不存在</h1>
        <router-link class="tech-secondary back-link" to="/articles">返回文章列表</router-link>
      </div>
      <div v-else-if="loadFailed" class="empty-state">
        <h1>加载失败</h1>
        <div class="empty-actions">
          <button type="button" class="tech-primary" @click="retry">重新加载</button>
          <router-link class="tech-secondary back-link" to="/articles">返回文章列表</router-link>
        </div>
      </div>

      <template v-else-if="article">
        <article ref="articleBodyRef" class="article-body">
          <header class="article-header">
            <div class="article-header-top">
              <p class="tech-kicker">ARTICLE / {{ articleCode }}</p>
              <span class="reading-code">READ / {{ String(progressValue).padStart(3, '0') }}%</span>
            </div>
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
            class="adjacent-card adjacent-prev"
          >
            <span class="adjacent-label">上一篇</span>
            <span class="adjacent-title">{{ article.prev.title }}</span>
          </router-link>
          <div v-else class="adjacent-spacer" aria-hidden="true"></div>
          <router-link
            v-if="article.next"
            :to="`/article/${article.next.id}`"
            class="adjacent-card adjacent-next"
          >
            <span class="adjacent-label">下一篇</span>
            <span class="adjacent-title">{{ article.next.title }}</span>
          </router-link>
        </nav>

        <section v-if="relatedDevice" class="related-section" aria-labelledby="related-device">
          <div class="section-heading">
            <h2 id="related-device">关联设备</h2>
            <span>DEVICE / 01</span>
          </div>
          <ul class="related-card">
            <DeviceCard :device="relatedDevice" />
          </ul>
        </section>

        <section v-if="relatedArticles.length" class="related-section" aria-labelledby="related-articles">
          <div class="section-heading">
            <h2 id="related-articles">相关文章</h2>
            <span>RELATED / {{ String(relatedArticles.length).padStart(2, '0') }}</span>
          </div>
          <ul class="article-grid">
            <li v-for="item in relatedArticles" :key="item.id">
              <ArticleCard :article="item" heading-tag="h3" />
            </li>
          </ul>
        </section>

        <router-link class="tech-secondary back-link" to="/articles">返回文章列表</router-link>
      </template>
    </div>
  </div>
</template>

<style scoped>
.article-page {
  min-block-size: calc(100dvh - var(--header-height));
  padding: 2rem clamp(1rem, 3vw, 2rem) 4rem;
}

.article-container {
  inline-size: min(100%, 58rem);
  margin-inline: auto;
}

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
  background: var(--tech-ink);
  transform-origin: left center;
}

.article-body {
  min-inline-size: 0;
}

.article-header {
  margin-block-end: 2rem;
}

.article-header-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  margin-block-end: 0.75rem;
}

.tech-kicker,
.reading-code,
.section-heading > span,
.article-category,
.article-meta,
.reviewer-pill,
.adjacent-label {
  font-family: var(--tech-font-mono);
  font-variant-numeric: tabular-nums;
}

.tech-kicker {
  margin: 0;
  color: var(--tech-ink-3);
  font-size: 0.625rem;
  letter-spacing: 0.12em;
  line-height: 1.4;
  text-transform: uppercase;
}

.reading-code,
.section-heading > span {
  color: var(--tech-ink-3);
  font-size: 0.5625rem;
  letter-spacing: 0.08em;
}

.article-title {
  margin: 0;
  color: var(--tech-ink);
  font-size: clamp(2rem, 4vw, 3rem);
  font-weight: 300;
  letter-spacing: 0;
  line-height: 1.2;
  overflow-wrap: anywhere;
}

.article-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0.375rem 0.875rem;
  margin-block-start: 1rem;
  color: var(--tech-ink-3);
  font-size: 0.625rem;
  line-height: 1.6;
}

.article-category {
  color: var(--tech-ink);
  font-weight: 500;
}

.article-author {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 0.375rem;
}

.reviewer-pill {
  padding: 0.05rem 0.38rem;
  border: 1px solid var(--tech-rule-strong);
  border-radius: 999px;
  color: var(--tech-ink-2);
  font-size: 0.5rem;
  line-height: 1.4;
}

.article-cover {
  position: relative;
  block-size: clamp(13rem, 32vw, 21rem);
  margin-block-end: 2rem;
  overflow: hidden;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-tile);
}

.article-cover img {
  position: absolute;
  inset: 1rem;
  inline-size: calc(100% - 2rem);
  block-size: calc(100% - 2rem);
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
  gap: 0.5rem;
  min-inline-size: 0;
  padding: 1.125rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
  color: var(--tech-ink);
  text-decoration: none;
  transition:
    border-color 160ms ease,
    background-color 160ms ease,
    transform 140ms var(--ease-out);
}

.adjacent-next {
  text-align: end;
}

.adjacent-label {
  color: var(--tech-ink-3);
  font-size: 0.5625rem;
  letter-spacing: 0.08em;
}

.adjacent-title {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  color: var(--tech-ink);
  font-size: 0.875rem;
  font-weight: 500;
  line-height: 1.5;
  overflow-wrap: anywhere;
}

.adjacent-card:focus-visible,
.back-link:focus-visible,
.tech-primary:focus-visible,
.tech-secondary:focus-visible {
  outline: 2px solid var(--tech-ink);
  outline-offset: 2px;
}

.adjacent-card:active {
  transform: scale(0.99);
}

.related-section {
  margin-block: 2.5rem;
}

.section-heading {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 1rem;
  margin-block-end: 1rem;
  padding-block-end: 0.625rem;
  border-block-end: 1px solid var(--tech-ink);
}

.section-heading h2 {
  margin: 0;
  color: var(--tech-ink);
  font-size: 1.125rem;
  font-weight: 400;
  letter-spacing: 0;
  line-height: 1.3;
}

.related-card {
  display: grid;
  grid-template-columns: minmax(0, 20rem);
  margin: 0;
  padding: 0;
  list-style: none;
}

.article-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 18rem), 1fr));
  gap: 1rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.article-grid li {
  min-inline-size: 0;
}

.tech-primary,
.tech-secondary {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-block-size: 2.5rem;
  padding: 0 1rem;
  border-radius: 999px;
  font-size: 0.8125rem;
  line-height: 1;
  text-decoration: none;
  cursor: pointer;
  transition: background-color 160ms ease, border-color 160ms ease, transform 140ms var(--ease-out);
}

.tech-primary {
  border: 1px solid var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.tech-secondary {
  border: 1px solid var(--tech-rule);
  background: var(--tech-surface);
  color: var(--tech-ink);
}

.tech-primary:hover,
.tech-secondary:hover {
  opacity: 0.88;
}

.tech-primary:active,
.tech-secondary:active {
  transform: scale(0.98);
}

.back-link {
  margin-block-start: 2rem;
}

.article-skeleton {
  min-block-size: 28rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-tile);
}

.empty-state {
  display: grid;
  justify-items: center;
  gap: 1.25rem;
  padding: 4rem 1rem;
  border: 1px dashed var(--tech-rule-strong);
  border-radius: 1.125rem;
  color: var(--tech-ink-2);
  text-align: center;
}

.empty-state h1 {
  margin: 0;
  color: var(--tech-ink);
  font-size: 1.5rem;
  font-weight: 300;
  letter-spacing: 0;
}

.empty-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 0.75rem;
}

@media (hover: hover) and (pointer: fine) {
  .adjacent-card:hover {
    border-color: var(--tech-ink-3);
    background: var(--tech-tile);
  }
}

@media (max-width: 40rem) {
  .article-page {
    padding: 1.25rem 0.75rem 2.5rem;
  }

  .article-title {
    font-size: 1.875rem;
  }

  .article-cover {
    block-size: 12rem;
  }

  .article-cover img {
    inset: 0.75rem;
    inline-size: calc(100% - 1.5rem);
    block-size: calc(100% - 1.5rem);
  }

  .adjacent-nav {
    grid-template-columns: minmax(0, 1fr);
  }

  .adjacent-spacer {
    display: none;
  }

  .adjacent-next {
    text-align: start;
  }

  .related-card {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (pointer: coarse) {
  .tech-primary,
  .tech-secondary,
  .back-link {
    min-block-size: 2.75rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .adjacent-card,
  .tech-primary,
  .tech-secondary {
    transition-property: background-color, border-color, color;
  }

  .adjacent-card:active,
  .tech-primary:active,
  .tech-secondary:active {
    transform: none;
  }
}

@media (forced-colors: active) {
  .article-cover,
  .adjacent-card,
  .empty-state,
  .article-skeleton {
    border-color: ButtonText;
  }
}
</style>
