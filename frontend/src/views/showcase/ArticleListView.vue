<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight, Search } from '@element-plus/icons-vue'
import { pageArticles } from '../../api/article.js'
import { theme } from '../../utils/core/theme.js'
import ArticleCard from '../../components/article/ArticleCard.vue'
import '../../assets/technical-theme.css'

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

let requestSeq = 0

// 地址栏参数是列表状态的唯一来源，刷新和浏览器前进后退后才能恢复同一组筛选条件。
function applyRoute() {
  const query = route.query
  const pageNumber = Number.parseInt(query.page, 10)
  category.value = TABS.some((tab) => tab.value === query.category) ? query.category : ''
  sort.value = SORTS.some((item) => item.value === query.sort) ? query.sort : 'latest'
  page.value = Number.isInteger(pageNumber) && pageNumber > 0 ? pageNumber : 1
  keywordDraft.value = typeof query.keyword === 'string' ? query.keyword.slice(0, 50) : ''
}

function navigate(patch = {}) {
  // 切换分类、排序或关键词时统一回到第一页，避免旧页码造成空结果。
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
    // 快速切换筛选时只接受最后一次请求，避免旧结果覆盖新列表。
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
  }
  if (seq === requestSeq) loading.value = false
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
</script>

<template>
  <div class="technical-page article-list-page page-enter" :class="{ 'is-dark': theme === 'dark' }">
    <div class="article-container">
      <header class="article-head" data-enter>
        <h1>评测资讯</h1>
      </header>

      <router-link to="/lab-2026" class="lab-feature-banner" data-enter>
        <strong class="lab-banner-title">2026 手机实测实验室</strong>
        <div class="lab-banner-chips">
          <span>四款重载游戏帧率功耗</span>
          <span>触控与音频延迟</span>
          <span>27 款国标 0.2C 锁容</span>
          <span>RAW 解析力与果冻读出</span>
        </div>
        <span class="lab-banner-cta">
          <span>进入实验室</span>
          <el-icon aria-hidden="true"><ArrowRight /></el-icon>
        </span>
      </router-link>

      <section class="article-toolbar" aria-label="文章筛选" data-enter>
        <div class="toolbar-main">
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
          <span class="result-count">共 {{ total }} 篇</span>
        </div>
        <div class="toolbar-secondary">
          <div class="sort-tabs" role="group" aria-label="排序方式">
            <button
              v-for="item in SORTS"
              :key="item.value"
              type="button"
              class="sort-button"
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
              :prefix-icon="Search"
              clearable
              maxlength="50"
              placeholder="搜索文章标题"
              @change="onKeywordChange"
              @clear="onKeywordChange"
              @keydown.enter.prevent="onKeywordChange"
            />
          </div>
        </div>
      </section>

      <div v-if="loading" class="article-grid" aria-hidden="true" data-enter>
        <div v-for="n in 6" :key="n" class="skeleton-card"></div>
      </div>
      <template v-else>
        <ul v-if="articles.length" class="article-grid" data-enter>
          <li v-for="article in articles" :key="article.id">
            <ArticleCard :article="article" />
          </li>
        </ul>
        <div v-else class="empty-state" data-enter>
          <p>{{ loadFailed ? '加载失败，请检查网络后重试' : '暂无文章' }}</p>
          <button v-if="loadFailed" type="button" class="tech-secondary" @click="fetchArticles">重新加载</button>
        </div>
      </template>

      <el-pagination
        v-if="!loading && total > PAGE_SIZE"
        class="list-pagination"
        layout="prev, pager, next"
        :total="total"
        :current-page="page"
        :page-size="PAGE_SIZE"
        :pager-count="5"
        @current-change="onPageChange"
      />
    </div>
  </div>
</template>

<style scoped>
.article-list-page {
  min-block-size: calc(100dvh - var(--header-height));
  padding: 1.75rem clamp(1rem, 3vw, 2rem) 4rem;
}

.article-container {
  inline-size: min(100%, 76rem);
  margin-inline: auto;
}

.lab-feature-banner {
  container-type: inline-size;
  margin-block-start: 1.5rem;
  padding: 1rem 1.5rem;
  border-radius: 1rem;
  border: 1px solid color-mix(in srgb, var(--accent-blue, #2563eb) 28%, var(--tech-rule));
  background: linear-gradient(
    135deg,
    color-mix(in srgb, var(--accent-blue, #2563eb) 9%, var(--tech-surface)) 0%,
    var(--tech-surface) 62%,
    color-mix(in srgb, #10b981 7%, var(--tech-surface)) 100%
  );
  display: grid;
  grid-template-columns: auto 1fr auto;
  align-items: center;
  gap: 0.75rem 1.5rem;
  text-decoration: none;
  color: inherit;
  transition: transform 160ms ease, border-color 160ms ease;
}

.lab-feature-banner:hover {
  transform: translateY(-1px);
  border-color: var(--accent-blue, #2563eb);
}

.lab-banner-title {
  font-size: 1.15rem;
  font-weight: 600;
  line-height: 1.35;
  letter-spacing: 0;
  color: var(--tech-ink);
}

.lab-banner-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.lab-banner-chips span {
  font-size: 0.75rem;
  line-height: 1.4;
  padding: 0.3rem 0.625rem;
  border-radius: 999px;
  border: 1px solid var(--tech-rule);
  background: var(--tech-tile);
  color: var(--tech-ink-2);
}

.lab-banner-cta {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  padding: 0.48rem 0.95rem;
  border-radius: 999px;
  background: var(--accent-blue, #2563eb);
  color: #fff;
  font-size: 0.82rem;
  font-weight: 600;
  white-space: nowrap;
}

@container (min-width: 66rem) {
  .lab-banner-chips {
    gap: 0.75rem;
  }

  .lab-banner-chips span {
    padding-inline: 0.875rem;
    font-size: 0.8125rem;
  }
}

@container (max-width: 58rem) {
  .lab-banner-chips {
    grid-area: 2 / 1 / 3 / -1;
  }

  .lab-banner-cta {
    grid-column: 3;
  }
}

@container (max-width: 36rem) {
  .lab-banner-chips {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    text-align: center;
  }

  .lab-banner-chips span {
    display: grid;
    place-items: center;
    padding-inline: 0.25rem;
    text-wrap: balance;
  }
}

@container (max-width: 18rem) {
  .lab-banner-title,
  .lab-banner-cta {
    grid-column: 1 / -1;
    justify-content: center;
  }

  .lab-banner-chips span {
    padding-inline: 0.125rem;
    font-size: 0.7rem;
  }
}

.article-head,
.article-toolbar,
.toolbar-main,
.toolbar-secondary,
.sort-tabs,
.keyword-field {
  display: flex;
  align-items: center;
}

.article-head,
.article-toolbar,
.toolbar-main,
.toolbar-secondary {
  justify-content: space-between;
  gap: 1rem;
}

.article-head {
  flex-wrap: wrap;
}

.article-head h1 {
  margin: 0;
  color: var(--tech-ink);
  font-size: clamp(1.875rem, 3vw, 2.5rem);
  font-weight: 300;
  letter-spacing: 0;
  line-height: 1.15;
}

.article-toolbar {
  position: sticky;
  top: calc(var(--header-height) + 0.375rem);
  z-index: 5;
  flex-wrap: wrap;
  margin-block: 1.5rem 1.25rem;
  padding: 0.75rem;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
}

.toolbar-main {
  min-inline-size: 0;
}

.category-tabs,
.sort-tabs {
  flex-wrap: wrap;
  gap: 0.375rem;
}

.tab-button,
.sort-button {
  min-block-size: 2.5rem;
  padding: 0 0.875rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-surface);
  color: var(--tech-ink-2);
  font-family: var(--tech-font-cn);
  font-size: 0.8125rem;
  line-height: 1;
  cursor: pointer;
  transition:
    background-color 160ms ease,
    border-color 160ms ease,
    color 160ms ease,
    transform 140ms var(--ease-out);
}

.tab-button.selected,
.sort-button.selected {
  border-color: var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.tab-button:active,
.sort-button:active {
  transform: scale(0.97);
}

.tab-button:focus-visible,
.sort-button:focus-visible,
.tech-secondary:focus-visible {
  outline: 2px solid var(--tech-ink);
  outline-offset: 2px;
}

.result-count {
  color: var(--tech-ink-3);
  font-size: 0.8125rem;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.toolbar-secondary {
  flex: 1 1 24rem;
  min-inline-size: 0;
}

.sort-tabs {
  flex: none;
}

.sort-button {
  min-block-size: 2.25rem;
  padding-inline: 0.625rem;
  border-color: transparent;
  background: transparent;
}

.sort-button.selected {
  border-color: var(--tech-rule);
  background: var(--tech-tile);
  color: var(--tech-ink);
}

.keyword-field {
  flex: 1 1 12rem;
  min-inline-size: 0;
  max-inline-size: 20rem;
}

.keyword-field :deep(.el-input) {
  --el-input-bg-color: var(--tech-tile);
  --el-input-border-color: var(--tech-rule);
  --el-input-text-color: var(--tech-ink);
  --el-input-placeholder-color: var(--tech-ink-3);
  --el-input-icon-color: var(--tech-ink-3);
  --el-input-focus-border-color: var(--tech-ink);
  inline-size: 100%;
}

.keyword-field :deep(.el-input__wrapper) {
  min-block-size: 2.5rem;
  padding-inline: 0.75rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.625rem;
  background: var(--tech-tile);
  box-shadow: none;
}

.keyword-field :deep(.el-input__wrapper.is-focus) {
  border-color: var(--tech-ink);
  box-shadow: 0 0 0 1px var(--tech-ink);
}

.keyword-field :deep(.el-input__inner) {
  color: var(--tech-ink);
  font-size: 0.8125rem;
}

.keyword-field :deep(.el-input__inner::placeholder) {
  color: var(--tech-ink-3);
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

.skeleton-card {
  aspect-ratio: 4 / 3;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-tile);
}

.empty-state {
  display: grid;
  justify-items: center;
  gap: 1rem;
  padding: 4rem 1rem;
  border: 1px dashed var(--tech-rule-strong);
  border-radius: 1.125rem;
  color: var(--tech-ink-2);
  text-align: center;
}

.tech-secondary {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-block-size: 2.5rem;
  padding: 0 1rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-surface);
  color: var(--tech-ink);
  font-size: 0.8125rem;
  line-height: 1;
  cursor: pointer;
  transition: background-color 160ms ease, border-color 160ms ease, transform 140ms var(--ease-out);
}

.tech-secondary:hover {
  border-color: var(--tech-rule-strong);
  background: var(--tech-tile);
}

.tech-secondary:active {
  transform: scale(0.98);
}

.list-pagination {
  margin-block-start: 1.75rem;
  max-inline-size: 100%;
  overflow-x: auto;
  overscroll-behavior: contain;
  --el-pagination-bg-color: var(--tech-surface);
  --el-pagination-text-color: var(--tech-ink-2);
  --el-pagination-button-color: var(--tech-ink-2);
  --el-pagination-hover-color: var(--tech-ink);
  --el-pagination-active-color: var(--tech-page);
  --el-pagination-active-bg-color: var(--tech-ink);
  --el-pagination-border-color: var(--tech-rule);
  --el-pagination-border-radius: 999px;
}

.list-pagination :deep(.el-pager li) {
  min-inline-size: 2.25rem;
  block-size: 2.25rem;
  border-radius: 999px;
}

.list-pagination :deep(.el-pager li.is-active) {
  background: var(--tech-ink);
  color: var(--tech-page);
}

.list-pagination :deep(.btn-prev),
.list-pagination :deep(.btn-next) {
  min-inline-size: 2.25rem;
  block-size: 2.25rem;
  border-radius: 999px;
}

@media (max-width: 58rem) {
  .article-toolbar {
    position: relative;
    top: auto;
  }

  .toolbar-secondary {
    flex-basis: 100%;
  }
}

@media (max-width: 40rem) {
  .article-list-page {
    padding: 1.25rem 0.75rem 2.5rem;
  }

  .lab-feature-banner {
    margin-block-start: 1rem;
    padding: 1rem;
    column-gap: 0.375rem;
  }

  .lab-banner-title {
    font-size: 1.05rem;
  }

  .lab-banner-cta {
    padding-inline: 0.75rem;
  }

  .article-toolbar {
    margin-block: 1rem;
    padding: 0.625rem;
  }

  .toolbar-main,
  .toolbar-secondary {
    flex-wrap: wrap;
  }

  .result-count {
    margin-inline-start: auto;
  }

  .keyword-field {
    flex-basis: 100%;
    max-inline-size: none;
  }

  .tab-button,
  .sort-button,
  .keyword-field :deep(.el-input__wrapper) {
    min-block-size: 2.75rem;
  }
}

@media (hover: hover) and (pointer: fine) {
  .tab-button:hover:not(.selected),
  .sort-button:hover:not(.selected) {
    border-color: var(--tech-rule-strong);
    background: var(--tech-tile);
    color: var(--tech-ink);
  }
}

@media (prefers-reduced-motion: reduce) {
  .tab-button,
  .sort-button,
  .tech-secondary {
    transition-property: background-color, border-color, color;
  }

  .tab-button:active,
  .sort-button:active,
  .tech-secondary:active {
    transform: none;
  }
}

@media (forced-colors: active) {
  .article-toolbar,
  .empty-state,
  .skeleton-card {
    border-color: ButtonText;
  }
}
</style>
