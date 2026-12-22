<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { pageArticles } from '../../api/article.js'
import { ARTICLE_CATEGORY_MAP, normalizeAssetUrl } from '../../utils/format.js'

const TABS = [
  { value: '', label: '全部' },
  { value: 'review', label: '评测' },
  { value: 'news', label: '资讯' },
  { value: 'guide', label: '导购' }
]
const SORTS = [
  { value: 'latest', label: '最新', orderBy: 'createdAt' },
  { value: 'hot', label: '最热', orderBy: 'viewCount' }
]
const PAGE_SIZE = 12

const route = useRoute()
const router = useRouter()

const category = ref('')
const sort = ref('latest')
const page = ref(1)
const keywordDraft = ref('')
const articles = ref([])
const total = ref(0)
const loading = ref(true)
const loadFailed = ref(false)
const failedCovers = ref(new Set())

let requestSeq = 0

function applyRoute() {
  const query = route.query
  const pageNumber = Number.parseInt(query.page, 10)
  category.value = TABS.some((tab) => tab.value === query.category) ? query.category : ''
  sort.value = SORTS.some((item) => item.value === query.sort) ? query.sort : 'latest'
  page.value = Number.isInteger(pageNumber) && pageNumber > 0 ? pageNumber : 1
  keywordDraft.value = typeof query.keyword === 'string' ? query.keyword.slice(0, 50) : ''
}

function navigate(patch = {}) {
  const next = {
    category: category.value,
    sort: sort.value,
    keyword: keywordDraft.value.trim().slice(0, 50),
    page: 1,
    ...patch
  }
  const query = {}
  if (next.category) query.category = next.category
  if (next.sort && next.sort !== 'latest') query.sort = next.sort
  if (next.keyword) query.keyword = next.keyword
  if (next.page > 1) query.page = String(next.page)
  const target = { path: '/articles', query }
  if (router.resolve(target).fullPath === route.fullPath) {
    applyRoute()
    return
  }
  router.push(target)
}

async function fetchArticles() {
  const seq = ++requestSeq
  loading.value = true
  loadFailed.value = false
  const sortOption = SORTS.find((item) => item.value === sort.value) || SORTS[0]
  const params = { pageNum: page.value, pageSize: PAGE_SIZE, orderBy: sortOption.orderBy }
  if (category.value) params.category = category.value
  const keyword = keywordDraft.value.trim()
  if (keyword) params.keyword = keyword
  try {
    const data = await pageArticles(params)
    if (seq !== requestSeq) return
    const current = Number(data?.pageNum)
    if (current > 0 && current !== page.value) {
      page.value = current
      router.replace({ query: { ...route.query, page: current === 1 ? undefined : String(current) } })
    }
    articles.value = data?.records || []
    total.value = data?.total || 0
  } catch {
    if (seq !== requestSeq) return
    articles.value = []
    total.value = 0
    loadFailed.value = true
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

watch(() => route.fullPath, () => {
  applyRoute()
  fetchArticles()
}, { immediate: true })

function selectCategory(value) {
  navigate({ category: value })
}

function selectSort(value) {
  navigate({ sort: value, page: 1 })
}

function onKeywordChange() {
  navigate({})
}

function onPageChange(value) {
  navigate({ page: value })
}

function formatDate(value) {
  return value ? String(value).slice(0, 10) : ''
}

function onCoverError(id) {
  const next = new Set(failedCovers.value)
  next.add(id)
  failedCovers.value = next
}
</script>

<template>
  <div class="page-container article-list-page">
    <div class="section-header">
      <h1>评测资讯</h1>
    </div>
    <div class="list-toolbar">
      <div class="category-tabs" role="group" aria-label="文章分类">
        <button
          v-for="tab in TABS"
          :key="tab.value"
          type="button"
          class="tab-button"
          :class="{ selected: category === tab.value }"
          :aria-pressed="category === tab.value"
          @click="selectCategory(tab.value)"
        >{{ tab.label }}</button>
      </div>
      <div class="sort-tabs" role="group" aria-label="排序方式">
        <button
          v-for="item in SORTS"
          :key="item.value"
          type="button"
          class="tab-button"
          :class="{ selected: sort === item.value }"
          :aria-pressed="sort === item.value"
          @click="selectSort(item.value)"
        >{{ item.label }}</button>
      </div>
      <div class="keyword-field">
        <label class="visually-hidden" for="article-keyword">文章关键词</label>
        <el-input
          id="article-keyword"
          v-model="keywordDraft"
          clearable
          maxlength="50"
          placeholder="搜索文章标题"
          @change="onKeywordChange"
          @clear="onKeywordChange"
          @keydown.enter.prevent="onKeywordChange"
        />
      </div>
    </div>

    <div v-if="loading" class="article-grid" aria-hidden="true">
      <div v-for="n in 6" :key="n" class="skeleton-card"></div>
    </div>
    <template v-else>
      <ul v-if="articles.length" class="article-grid">
        <li v-for="article in articles" :key="article.id">
          <article class="article-card">
            <router-link
              v-if="article.coverImage && !failedCovers.has(article.id)"
              class="card-cover"
              :to="`/article/${article.id}`"
              tabindex="-1"
              aria-hidden="true"
            >
              <img
                class="product-stage-img"
                :src="normalizeAssetUrl(article.coverImage)"
                :alt="article.title"
                loading="lazy"
                @error="onCoverError(article.id)"
              >
            </router-link>
            <div class="card-body">
              <h2 class="card-title">
                <router-link :to="`/article/${article.id}`">{{ article.title }}</router-link>
              </h2>
              <p class="card-meta">
                <span class="card-category">{{ ARTICLE_CATEGORY_MAP[article.category] || article.category }}</span>
                <span v-if="article.authorNickname" class="card-author">
                  {{ article.authorNickname }}
                  <span v-if="article.authorRole === 'REVIEWER'" class="reviewer-pill">认证测评人</span>
                </span>
                <span v-if="article.createdAt">{{ formatDate(article.createdAt) }}</span>
                <span v-if="article.viewCount != null">阅读 {{ article.viewCount }}</span>
              </p>
              <p v-if="article.summary" class="card-summary">{{ article.summary }}</p>
            </div>
          </article>
        </li>
      </ul>
      <div v-else class="empty-state">
        <p>{{ loadFailed ? '加载失败，请检查网络后重试' : '暂无文章' }}</p>
        <button v-if="loadFailed" type="button" class="secondary-action" @click="fetchArticles">重新加载</button>
      </div>
    </template>
    <el-pagination
      v-if="!loading && total > PAGE_SIZE"
      class="list-pagination"
      background
      layout="prev, pager, next"
      :total="total"
      :current-page="page"
      :page-size="PAGE_SIZE"
      :pager-count="5"
      @current-change="onPageChange"
    />
  </div>
</template>

<style scoped>
.list-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.75rem;
  margin-block-end: 1.5rem;
}

.category-tabs,
.sort-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 0.375rem;
}

.tab-button {
  min-block-size: 2.25rem;
  padding: 0.375rem 0.875rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: 0.875rem;
  cursor: pointer;
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.tab-button:focus-visible,
.card-title a:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.card-author {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
}

.reviewer-pill {
  padding: 0.05rem 0.38rem;
  border-radius: 4px;
  background: var(--color-primary-soft, #edf4fe);
  color: var(--color-primary-ink, #005bb5);
  font-size: 0.7rem;
  font-weight: 600;
}

.tab-button.selected {
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-selection-strong);
  font-weight: 700;
}

.tab-button:active {
  transform: scale(0.97);
}

.keyword-field {
  flex: 1 1 12rem;
  max-inline-size: 20rem;
  min-inline-size: 0;
  margin-inline-start: auto;
}

.keyword-field :deep(.el-input__wrapper) {
  min-block-size: 2.375rem;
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

.skeleton-card {
  aspect-ratio: 4 / 3;
  border-radius: var(--radius-lg);
  background: var(--bg-surface-muted);
}

.empty-state {
  display: grid;
  justify-items: center;
  gap: 1rem;
  padding: 4rem 1rem;
  color: var(--text-muted);
}

.list-pagination {
  margin-block-start: 1.5rem;
  max-inline-size: 100%;
  overflow-x: auto;
  overscroll-behavior: contain;
}

@media (max-width: 40rem) {
  .sort-tabs {
    inline-size: 100%;
  }

  .keyword-field {
    flex-basis: 100%;
    max-inline-size: none;
    margin-inline-start: 0;
  }
}

@media (hover: hover) and (pointer: fine) {
  .tab-button:hover:not(.selected) {
    border-color: var(--color-primary);
    color: var(--color-primary-ink);
  }

  .article-card:hover {
    border-color: var(--color-primary);
  }

  .card-title a:hover {
    color: var(--color-primary-ink);
  }
}

@media (pointer: coarse) {
  .tab-button,
  .keyword-field :deep(.el-input__wrapper),
  .empty-state button {
    min-block-size: 2.75rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .tab-button {
    transition-property: background-color, border-color, color;
  }

  .tab-button:active {
    transform: none;
  }
}
</style>