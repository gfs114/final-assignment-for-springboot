<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import {
  deleteCreatorArticle,
  getCreatorStats,
  listCreatorArticles,
  submitCreatorArticle,
  unpublishCreatorArticle,
  withdrawCreatorArticle
} from '../../api/creator.js'
import { authState, formatRoleLabel } from '../../utils/auth.js'
import { theme } from '../../utils/theme.js'
import {
  ARTICLE_CATEGORY_MAP,
  ARTICLE_STATUS_MAP,
  formatDateTime,
  normalizeAssetUrl
} from '../../utils/format.js'

const route = useRoute()
const router = useRouter()

const STATUS_TABS = [
  { value: '', label: '全部' },
  { value: '0', label: '草稿' },
  { value: '2', label: '待审核' },
  { value: '3', label: '已退回' },
  { value: '1', label: '已发布' }
]

const stats = reactive({
  totalCount: 0,
  draftCount: 0,
  pendingCount: 0,
  rejectedCount: 0,
  publishedCount: 0,
  totalViews: 0,
  authorRole: authState.value.userInfo?.role || 'USER',
  authorNickname: authState.value.userInfo?.nickname || authState.value.userInfo?.username || ''
})

const query = reactive({
  pageNum: 1,
  pageSize: 15,
  status: '',
  category: '',
  keyword: ''
})

const loading = ref(false)
const loadFailed = ref(false)
const busyKey = ref('')
const records = ref([])
const total = ref(0)
const narrow = ref(false)
const narrowQuery = window.matchMedia('(max-width: 48rem)')

let listSeq = 0

const roleLabel = computed(() => {
  const role = stats.authorRole || authState.value.userInfo?.role || 'USER'
  return role === 'USER' ? '创作者' : formatRoleLabel(role)
})

const isCertifiedReviewer = computed(() => (
  (stats.authorRole || authState.value.userInfo?.role) === 'REVIEWER'
))

function readQueryFromRoute() {
  const rawStatus = typeof route.query.status === 'string' ? route.query.status : ''
  query.status = ['0', '1', '2', '3'].includes(rawStatus) ? rawStatus : ''
  const rawCategory = typeof route.query.category === 'string' ? route.query.category : ''
  query.category = ['review', 'news', 'guide'].includes(rawCategory) ? rawCategory : ''
  query.keyword = typeof route.query.keyword === 'string' ? route.query.keyword.slice(0, 50) : ''
  const parsedPage = Number(route.query.page)
  query.pageNum = Number.isInteger(parsedPage) && parsedPage > 0 ? parsedPage : 1
}

let syncingRoute = false

function syncRouteQuery() {
  const next = {}
  if (query.status !== '') next.status = query.status
  if (query.category) next.category = query.category
  if (query.keyword.trim()) next.keyword = query.keyword.trim()
  if (query.pageNum > 1) next.page = String(query.pageNum)
  const curr = route.query
  const same = Object.keys(next).length === Object.keys(curr).length
    && Object.keys(next).every((k) => String(curr[k] ?? '') === next[k])
  if (same) return
  syncingRoute = true
  router.replace({ path: '/creator', query: next }).finally(() => {
    syncingRoute = false
  })
}

async function loadStats() {
  try {
    const data = await getCreatorStats()
    if (!data) return
    stats.totalCount = Number(data.totalCount) || 0
    stats.draftCount = Number(data.draftCount) || 0
    stats.pendingCount = Number(data.pendingCount) || 0
    stats.rejectedCount = Number(data.rejectedCount) || 0
    stats.publishedCount = Number(data.publishedCount) || 0
    stats.totalViews = Number(data.totalViews) || 0
    if (data.authorRole) stats.authorRole = data.authorRole
    if (data.authorNickname) stats.authorNickname = data.authorNickname
  } catch {
    // 顶部统计加载失败不阻断稿件列表展示
  }
}

async function loadArticles() {
  const seq = ++listSeq
  loading.value = true
  loadFailed.value = false
  try {
    const data = await listCreatorArticles({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      status: query.status === '' ? undefined : Number(query.status),
      category: query.category || undefined,
      keyword: query.keyword.trim() || undefined
    })
    if (seq !== listSeq) return
    records.value = data?.records || []
    total.value = Number(data?.total) || 0
    query.pageNum = Number(data?.pageNum) || query.pageNum
  } catch {
    if (seq === listSeq) {
      records.value = []
      total.value = 0
      loadFailed.value = true
    }
  } finally {
    if (seq === listSeq) loading.value = false
  }
}

function refreshAll() {
  return Promise.all([loadStats(), loadArticles()])
}

function selectStatus(val) {
  if (query.status === val) return
  query.status = val
  query.pageNum = 1
  syncRouteQuery()
  loadArticles()
}

function search() {
  query.pageNum = 1
  syncRouteQuery()
  loadArticles()
}

function resetFilters() {
  query.status = ''
  query.category = ''
  query.keyword = ''
  query.pageNum = 1
  syncRouteQuery()
  loadArticles()
}

function changePage(page) {
  if (page === query.pageNum) return
  query.pageNum = page
  syncRouteQuery()
  loadArticles()
}

function tabCount(val) {
  if (val === '') return stats.totalCount
  if (val === '0') return stats.draftCount
  if (val === '2') return stats.pendingCount
  if (val === '3') return stats.rejectedCount
  if (val === '1') return stats.publishedCount
  return 0
}

function statusDotClass(status) {
  if (status === 1) return 'is-pub'
  if (status === 2) return 'is-wait'
  if (status === 3) return 'is-rej'
  return 'is-draft'
}

function statusText(status) {
  if (status === 2) return '待管理员审核'
  return ARTICLE_STATUS_MAP[status]?.label || '草稿'
}

function openCreate() {
  router.push('/creator/editor')
}

function openEditor(row) {
  router.push(`/creator/editor/${row.id}`)
}

async function handleSubmit(row) {
  if (busyKey.value) return
  try {
    await ElMessageBox.confirm(`确定将《${row.title}》提交管理员审核吗？`, '提交审核', {
      confirmButtonText: '提交审核',
      cancelButtonText: '取消',
      type: 'info'
    })
  } catch {
    return
  }
  busyKey.value = `submit-${row.id}`
  try {
    await submitCreatorArticle(row.id)
    ElMessage.success('已提交管理员审核')
    await refreshAll()
  } catch {
  } finally {
    busyKey.value = ''
  }
}

async function handleWithdraw(row) {
  if (busyKey.value) return
  try {
    await ElMessageBox.confirm(`撤回后《${row.title}》将退回草稿箱，确认撤回吗？`, '撤回修改', {
      confirmButtonText: '撤回草稿',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  busyKey.value = `withdraw-${row.id}`
  try {
    await withdrawCreatorArticle(row.id)
    ElMessage.success('已撤回至草稿箱')
    await refreshAll()
  } catch {
  } finally {
    busyKey.value = ''
  }
}

async function handleUnpublish(row) {
  if (busyKey.value) return
  try {
    await ElMessageBox.confirm(
      `下架后《${row.title}》将从前台资讯页撤下并退回草稿箱，修改完成后须重新提交审核。确定继续吗？`,
      '下架重编',
      {
        confirmButtonText: '确认下架',
        cancelButtonText: '取消',
        type: 'warning'
      }
    )
  } catch {
    return
  }
  busyKey.value = `unpublish-${row.id}`
  try {
    await unpublishCreatorArticle(row.id)
    ElMessage.success('已下架并退回草稿箱')
    await refreshAll()
  } catch {
  } finally {
    busyKey.value = ''
  }
}

async function handleDelete(row) {
  if (busyKey.value) return
  try {
    await ElMessageBox.confirm(`确定删除草稿《${row.title}》吗？删除后无法恢复。`, '删除稿件', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  busyKey.value = `delete-${row.id}`
  try {
    await deleteCreatorArticle(row.id)
    ElMessage.success('稿件已删除')
    if (records.value.length === 1 && query.pageNum > 1) {
      query.pageNum -= 1
      syncRouteQuery()
    }
    await refreshAll()
  } catch {
  } finally {
    busyKey.value = ''
  }
}

function onNarrowChange(event) {
  narrow.value = event.matches
}

watch(() => route.query, () => {
  if (route.path !== '/creator' || syncingRoute) return
  readQueryFromRoute()
  loadArticles()
})

onMounted(() => {
  narrow.value = narrowQuery.matches
  narrowQuery.addEventListener('change', onNarrowChange)
  readQueryFromRoute()
  refreshAll()
})

onBeforeUnmount(() => {
  narrowQuery.removeEventListener('change', onNarrowChange)
})
</script>

<template>
  <div class="creator-shell" :class="{ 'is-dark': theme === 'dark' }">
    <div class="creator-container">
      <header class="creator-head">
        <div class="creator-title-group">
          <h1>创作中心</h1>
          <span class="role-badge" :class="{ 'is-certified': isCertifiedReviewer }">
            {{ roleLabel }}
          </span>
        </div>
        <button type="button" class="creator-primary-btn" @click="openCreate">
          <el-icon aria-hidden="true"><Plus /></el-icon>
          <span>新建评测稿件</span>
        </button>
      </header>

      <section class="kpi-strip" aria-label="稿件统计概览">
        <div class="kpi-cell">
          <span class="kpi-label">全部稿件</span>
          <strong class="kpi-value">{{ stats.totalCount }}</strong>
        </div>
        <div class="kpi-cell">
          <span class="kpi-label">草稿箱</span>
          <strong class="kpi-value">{{ stats.draftCount }}</strong>
        </div>
        <div class="kpi-cell">
          <span class="kpi-label">审核中</span>
          <strong class="kpi-value" :class="{ 'is-amber': stats.pendingCount > 0 }">
            {{ stats.pendingCount }}
          </strong>
        </div>
        <div class="kpi-cell">
          <span class="kpi-label">已发布</span>
          <div class="kpi-value-row">
            <strong class="kpi-value" :class="{ 'is-green': stats.publishedCount > 0 }">
              {{ stats.publishedCount }}
            </strong>
            <span class="kpi-aux">累计阅读 {{ stats.totalViews.toLocaleString() }}</span>
          </div>
        </div>
      </section>

      <section class="creator-sheet" aria-label="我的稿件列表">
        <form class="sheet-toolbar" @submit.prevent="search">
          <div class="segmented-control" role="tablist" aria-label="按审核状态筛选">
            <button
              v-for="tab in STATUS_TABS"
              :key="tab.value || 'all'"
              type="button"
              role="tab"
              :aria-selected="query.status === tab.value"
              class="seg-btn"
              :class="{ active: query.status === tab.value }"
              @click="selectStatus(tab.value)"
            >
              <span>{{ tab.label }}</span>
              <span class="seg-count">{{ tabCount(tab.value) }}</span>
            </button>
          </div>

          <div class="toolbar-filters">
            <el-select
              v-model="query.category"
              :empty-values="[null, undefined]"
              placeholder="全部分类"
              class="category-select"
              aria-label="按分类筛选"
              @change="search"
            >
              <el-option value="" label="全部分类" />
              <el-option value="review" label="评测" />
              <el-option value="news" label="资讯" />
              <el-option value="guide" label="导购" />
            </el-select>

            <el-input
              v-model="query.keyword"
              clearable
              maxlength="50"
              placeholder="搜索标题或摘要"
              class="keyword-input"
              aria-label="搜索稿件关键词"
              @clear="search"
              @keydown.enter.prevent="search"
            />

            <button type="submit" class="sheet-btn">查询</button>
            <button
              v-if="query.status || query.category || query.keyword"
              type="button"
              class="sheet-btn"
              @click="resetFilters"
            >重置</button>
          </div>
        </form>

        <div v-if="loadFailed" class="sheet-state" role="status">
          <p>稿件列表加载失败，请检查网络后重试</p>
          <button type="button" class="sheet-btn" @click="refreshAll">重新加载</button>
        </div>

        <div v-else class="sheet-table-wrap">
          <el-table :data="records" v-loading="loading" row-key="id">
            <el-table-column label="稿件与关联机型" min-width="320">
              <template #default="{ row }">
                <div class="article-cell">
                  <div v-if="row.coverImage" class="article-thumb">
                    <img
                      :src="normalizeAssetUrl(row.coverImage)"
                      :alt="row.title"
                      loading="lazy"
                      @error="row.coverImage = ''"
                    >
                  </div>
                  <div class="article-info">
                    <button
                      type="button"
                      class="article-title-btn"
                      @click="row.status === 1 ? router.push(`/article/${row.id}`) : openEditor(row)"
                    >
                      {{ row.title }}
                    </button>
                    <div class="article-meta">
                      <span class="cat-chip">{{ ARTICLE_CATEGORY_MAP[row.category] || row.category }}</span>
                      <span v-if="row.relatedDeviceName">关联设备：{{ row.relatedDeviceName }}</span>
                      <span>更新于 {{ formatDateTime(row.updatedAt || row.createdAt) }}</span>
                    </div>
                  </div>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="审核状态" min-width="190">
              <template #default="{ row }">
                <div class="status-cell">
                  <span class="status-line">
                    <span class="status-dot" :class="statusDotClass(row.status)" aria-hidden="true"></span>
                    <span>{{ statusText(row.status) }}</span>
                  </span>
                  <span v-if="row.status === 3 && row.reviewReason" class="reject-reason">
                    退回意见：{{ row.reviewReason }}
                  </span>
                </div>
              </template>
            </el-table-column>

            <el-table-column label="阅读量" width="96" align="right">
              <template #default="{ row }">
                <span class="num-cell">{{ row.status === 1 ? (row.viewCount ?? 0).toLocaleString() : '—' }}</span>
              </template>
            </el-table-column>

            <el-table-column label="操作" width="236" :fixed="narrow ? false : 'right'">
              <template #default="{ row }">
                <div class="row-actions">
                  <template v-if="row.status === 0">
                    <button type="button" class="op-link" @click="openEditor(row)">继续编辑</button>
                    <button
                      type="button"
                      class="op-link"
                      :disabled="Boolean(busyKey)"
                      @click="handleSubmit(row)"
                    >{{ busyKey === `submit-${row.id}` ? '提交中' : '提交审核' }}</button>
                    <button
                      type="button"
                      class="op-link is-danger"
                      :disabled="Boolean(busyKey)"
                      @click="handleDelete(row)"
                    >删除</button>
                  </template>

                  <template v-else-if="row.status === 2">
                    <button type="button" class="op-link is-muted" @click="openEditor(row)">预览</button>
                    <button
                      type="button"
                      class="op-link"
                      :disabled="Boolean(busyKey)"
                      @click="handleWithdraw(row)"
                    >{{ busyKey === `withdraw-${row.id}` ? '撤回中' : '撤回修改' }}</button>
                  </template>

                  <template v-else-if="row.status === 3">
                    <button type="button" class="op-link" @click="openEditor(row)">修改重提</button>
                    <button
                      type="button"
                      class="op-link is-danger"
                      :disabled="Boolean(busyKey)"
                      @click="handleDelete(row)"
                    >删除</button>
                  </template>

                  <template v-else-if="row.status === 1">
                    <router-link :to="`/article/${row.id}`" class="op-link">查看正文</router-link>
                    <button
                      type="button"
                      class="op-link is-muted"
                      :disabled="Boolean(busyKey)"
                      @click="handleUnpublish(row)"
                    >{{ busyKey === `unpublish-${row.id}` ? '处理中' : '下架重编' }}</button>
                  </template>
                </div>
              </template>
            </el-table-column>

            <template #empty>
              <div class="empty-box">
                <p>{{ query.status || query.category || query.keyword ? '没有符合筛选条件的稿件' : '还没有评测稿件' }}</p>
                <button
                  v-if="!query.status && !query.category && !query.keyword"
                  type="button"
                  class="creator-primary-btn is-sm"
                  @click="openCreate"
                >新建第一篇稿件</button>
              </div>
            </template>
          </el-table>
        </div>

        <div v-if="total > query.pageSize" class="sheet-footer">
          <el-pagination
            :current-page="query.pageNum"
            :page-size="query.pageSize"
            :total="total"
            :pager-count="5"
            :layout="narrow ? 'prev, pager, next' : 'total, prev, pager, next'"
            @current-change="changePage"
          />
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
/* 方向 A（精密稿件编目台）：与全站浅冷灰/石墨暗色与 Apple 蓝单点强调保持一致 */
.creator-shell {
  --cr-ground: #f6f7f9;
  --cr-surface: #ffffff;
  --cr-subtle: #f1f3f7;
  --cr-ink: #141518;
  --cr-ink-secondary: #4b5058;
  --cr-muted: #5d636e;
  --cr-hairline: #e4e7ec;
  --cr-border: #d0d5dd;
  --cr-signal: #0071e3;
  --cr-signal-hover: #0062c4;
  --cr-signal-soft: #edf4fe;
  --cr-signal-ink: #005bb5;
  --cr-ok: #16794a;
  --cr-warn: #a15c07;
  --cr-danger: #c62828;
  --el-bg-color: var(--cr-surface);
  --el-fill-color-blank: var(--cr-surface);
  --el-text-color-regular: var(--cr-ink);
  --el-text-color-primary: var(--cr-ink);
  --el-text-color-secondary: var(--cr-ink-secondary);
  --el-text-color-placeholder: var(--cr-muted);
  --el-border-color: var(--cr-border);
  --el-border-color-light: var(--cr-hairline);
  min-block-size: calc(100dvh - var(--header-height));
  background: var(--cr-ground);
  color: var(--cr-ink);
  padding: 1.75rem clamp(1rem, 3vw, 2rem) 3.5rem;
}

.creator-shell.is-dark {
  --cr-ground: #0d0e11;
  --cr-surface: #15161a;
  --cr-subtle: #1d1f25;
  --cr-ink: #f3f4f6;
  --cr-ink-secondary: #c2c7d0;
  --cr-muted: #939aa6;
  --cr-hairline: #252831;
  --cr-border: #323642;
  --cr-signal: #2997ff;
  --cr-signal-hover: #47a6ff;
  --cr-signal-soft: rgb(41 151 255 / 14%);
  --cr-signal-ink: #64b5ff;
  --cr-ok: #3dd68c;
  --cr-warn: #f5b942;
  --cr-danger: #ff5b66;
}

.creator-container {
  max-inline-size: 76rem;
  margin-inline: auto;
  display: grid;
  gap: 1.25rem;
}

.creator-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
  flex-wrap: wrap;
}

.creator-title-group {
  display: inline-flex;
  align-items: center;
  gap: 0.75rem;
}

.creator-title-group h1 {
  margin: 0;
  font-size: clamp(1.375rem, 2.2vw, 1.625rem);
  font-weight: 700;
  line-height: 1.25;
  letter-spacing: 0;
  color: var(--cr-ink);
}

.role-badge {
  display: inline-flex;
  align-items: center;
  padding: 0.2rem 0.625rem;
  border-radius: 6px;
  border: 1px solid var(--cr-hairline);
  background: var(--cr-surface);
  color: var(--cr-ink-secondary);
  font-size: 0.75rem;
  font-weight: 600;
}

.role-badge.is-certified {
  border-color: color-mix(in srgb, var(--cr-signal) 28%, transparent);
  background: var(--cr-signal-soft);
  color: var(--cr-signal-ink);
}

.creator-primary-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.4rem;
  min-block-size: 2.375rem;
  padding: 0 1.05rem;
  border: 1px solid var(--cr-signal);
  border-radius: 6px;
  background: var(--cr-signal);
  color: #ffffff;
  font-size: 0.875rem;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 140ms ease, transform 120ms cubic-bezier(0.23, 1, 0.32, 1);
}

.creator-primary-btn.is-sm {
  min-block-size: 2.125rem;
  padding: 0 0.9rem;
  font-size: 0.8125rem;
}

.creator-primary-btn:hover {
  background: var(--cr-signal-hover);
}

.creator-primary-btn:active {
  transform: scale(0.98);
}

.creator-primary-btn:focus-visible,
.seg-btn:focus-visible,
.sheet-btn:focus-visible,
.article-title-btn:focus-visible,
.op-link:focus-visible {
  outline: 2px solid var(--cr-signal);
  outline-offset: 2px;
}

/* 4 列细线统计横带（无阴影无悬停上浮） */
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  background: var(--cr-surface);
  border: 1px solid var(--cr-hairline);
  border-radius: 10px;
  overflow: hidden;
}

.kpi-cell {
  padding: 1rem 1.25rem;
  display: grid;
  gap: 0.35rem;
  border-inline-end: 1px solid var(--cr-hairline);
}

.kpi-cell:last-child {
  border-inline-end: none;
}

.kpi-label {
  font-size: 0.8125rem;
  color: var(--cr-muted);
}

.kpi-value-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.5rem;
  flex-wrap: wrap;
}

.kpi-value {
  font-size: 1.625rem;
  font-weight: 700;
  line-height: 1.15;
  font-variant-numeric: tabular-nums;
  color: var(--cr-ink);
}

.kpi-value.is-amber {
  color: var(--cr-warn);
}

.kpi-value.is-green {
  color: var(--cr-ok);
}

.kpi-aux {
  font-size: 0.75rem;
  color: var(--cr-muted);
  font-variant-numeric: tabular-nums;
}

/* 单层工作区面板 */
.creator-sheet {
  background: var(--cr-surface);
  border: 1px solid var(--cr-hairline);
  border-radius: 10px;
  overflow: hidden;
}

.sheet-toolbar {
  padding: 0.875rem 1.125rem;
  border-bottom: 1px solid var(--cr-hairline);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  flex-wrap: wrap;
}

.segmented-control {
  display: inline-flex;
  align-items: center;
  gap: 0.125rem;
  padding: 0.2rem;
  border-radius: 8px;
  background: var(--cr-subtle);
  flex-wrap: wrap;
}

.seg-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  min-block-size: 1.95rem;
  padding: 0 0.725rem;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--cr-ink-secondary);
  font-size: 0.8125rem;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 140ms ease, color 140ms ease;
}

.seg-btn:hover {
  color: var(--cr-ink);
}

.seg-btn.active {
  background: var(--cr-surface);
  color: var(--cr-ink);
  font-weight: 600;
}

.seg-count {
  font-size: 0.75rem;
  color: var(--cr-muted);
  font-variant-numeric: tabular-nums;
}

.toolbar-filters {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  flex-wrap: wrap;
}

.category-select {
  inline-size: 7.25rem;
}

.keyword-input {
  inline-size: 13.5rem;
}

.sheet-btn {
  min-block-size: 2rem;
  padding: 0 0.8rem;
  border: 1px solid var(--cr-border);
  border-radius: 6px;
  background: var(--cr-surface);
  color: var(--cr-ink);
  font-size: 0.8125rem;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 140ms ease, border-color 140ms ease;
}

.sheet-btn:hover {
  background: var(--cr-subtle);
}

.sheet-table-wrap :deep(.el-table) {
  --el-table-bg-color: var(--cr-surface);
  --el-table-tr-bg-color: var(--cr-surface);
  --el-table-header-bg-color: var(--cr-subtle);
  --el-table-row-hover-bg-color: var(--cr-subtle);
  --el-table-border-color: var(--cr-hairline);
  --el-table-text-color: var(--cr-ink);
  --el-table-header-text-color: var(--cr-ink-secondary);
}

.article-cell {
  display: flex;
  align-items: flex-start;
  gap: 0.75rem;
  padding-block: 0.2rem;
}

.article-thumb {
  inline-size: 4.5rem;
  block-size: 2.85rem;
  border-radius: 6px;
  overflow: hidden;
  border: 1px solid var(--cr-hairline);
  background: var(--cr-subtle);
  flex-shrink: 0;
}

.article-thumb img {
  inline-size: 100%;
  block-size: 100%;
  object-fit: cover;
  display: block;
}

.article-info {
  min-inline-size: 0;
  display: grid;
  gap: 0.3rem;
}

.article-title-btn {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--cr-ink);
  font-size: 0.9rem;
  font-weight: 600;
  line-height: 1.4;
  text-align: left;
  cursor: pointer;
  overflow-wrap: break-word;
}

.article-title-btn:hover {
  color: var(--cr-signal-ink);
}

.article-meta {
  display: flex;
  align-items: center;
  gap: 0.5rem 0.75rem;
  flex-wrap: wrap;
  font-size: 0.75rem;
  color: var(--cr-muted);
  font-variant-numeric: tabular-nums;
}

.cat-chip {
  padding: 0.05rem 0.45rem;
  border-radius: 4px;
  background: var(--cr-subtle);
  color: var(--cr-ink-secondary);
  font-weight: 600;
}

.status-cell {
  display: grid;
  gap: 0.25rem;
}

.status-line {
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--cr-ink);
}

.status-dot {
  inline-size: 0.475rem;
  block-size: 0.475rem;
  border-radius: 999px;
  flex-shrink: 0;
}

.status-dot.is-pub { background: var(--cr-ok); }
.status-dot.is-wait { background: var(--cr-warn); }
.status-dot.is-rej { background: var(--cr-danger); }
.status-dot.is-draft { background: var(--cr-muted); }

.reject-reason {
  font-size: 0.75rem;
  line-height: 1.45;
  color: var(--cr-danger);
  overflow-wrap: break-word;
}

.num-cell {
  font-variant-numeric: tabular-nums;
  color: var(--cr-ink-secondary);
}

.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 0.75rem;
  flex-wrap: wrap;
}

.op-link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--cr-signal-ink);
  font-size: 0.8125rem;
  font-weight: 600;
  text-decoration: none;
  cursor: pointer;
}

.op-link:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}

.op-link:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.op-link.is-muted {
  color: var(--cr-ink-secondary);
}

.op-link.is-danger {
  color: var(--cr-danger);
}

.sheet-state,
.empty-box {
  padding: 3rem 1.25rem;
  display: grid;
  place-items: center;
  gap: 0.75rem;
  color: var(--cr-muted);
  font-size: 0.875rem;
}

.sheet-state p,
.empty-box p {
  margin: 0;
}

.sheet-footer {
  padding: 0.875rem 1.125rem;
  border-top: 1px solid var(--cr-hairline);
  display: flex;
  justify-content: flex-end;
}

@media (max-width: 56rem) {
  .kpi-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .kpi-cell:nth-child(2n) {
    border-inline-end: none;
  }

  .kpi-cell:nth-child(-n + 2) {
    border-bottom: 1px solid var(--cr-hairline);
  }
}

@media (max-width: 40rem) {
  .toolbar-filters,
  .keyword-input,
  .category-select {
    inline-size: 100%;
  }

  .segmented-control {
    inline-size: 100%;
  }
}

@media (prefers-reduced-motion: reduce) {
  .creator-primary-btn,
  .seg-btn,
  .sheet-btn {
    transition: none;
  }

  .creator-primary-btn:active {
    transform: none;
  }
}
</style>
