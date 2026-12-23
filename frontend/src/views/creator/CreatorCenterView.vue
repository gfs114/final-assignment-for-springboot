<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus } from '@element-plus/icons-vue'
import DotMatrixNumber from '../../components/auth/DotMatrixNumber.vue'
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
import '../../assets/technical-theme.css'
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

const pageCode = computed(() => String(query.pageNum).padStart(2, '0'))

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

// 筛选与分页同步到地址栏，刷新或分享链接后仍能恢复当前列表状态。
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
    // 顶部统计加载失败不阻断稿件列表展示。
  }
}

// 使用请求序号避免快速切换筛选条件时，旧响应覆盖最新列表。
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

// 草稿提交审核后刷新统计和列表，使状态标签与数量保持一致。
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

// 审核中的稿件撤回后回到草稿箱，可继续编辑并重新提交。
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

// 已发布稿件下架后回到草稿箱，修改完成后需要重新提交审核。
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

// 删除最后一页的最后一条记录时回退一页，避免删除后停留在空页。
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
  <div class="technical-page creator-shell page-enter" :class="{ 'is-dark': theme === 'dark' }">
    <div class="creator-container">
      <header class="creator-head" data-enter>
        <div class="creator-heading">
          <p class="tech-kicker">CREATOR / 01</p>
          <div class="creator-title-row">
            <h1>创作中心</h1>
            <span class="role-badge" :class="{ 'is-certified': isCertifiedReviewer }">
              {{ roleLabel }}
            </span>
          </div>
        </div>
        <div class="creator-head-actions">
          <div class="tech-dot-tile" aria-hidden="true">
            <DotMatrixNumber :dot-size="3" :gap="2" />
            <span>5 × 7</span>
          </div>
          <button type="button" class="tech-primary" @click="openCreate">
            <el-icon aria-hidden="true"><Plus /></el-icon>
            <span>新建评测稿件</span>
          </button>
        </div>
      </header>

      <section class="kpi-strip" aria-label="稿件统计概览" data-enter>
        <div class="kpi-cell">
          <span class="kpi-code">01</span>
          <span class="kpi-label">全部稿件</span>
          <strong class="kpi-value">{{ stats.totalCount }}</strong>
        </div>
        <div class="kpi-cell">
          <span class="kpi-code">02</span>
          <span class="kpi-label">草稿箱</span>
          <strong class="kpi-value">{{ stats.draftCount }}</strong>
        </div>
        <div class="kpi-cell">
          <span class="kpi-code">03</span>
          <span class="kpi-label">审核中</span>
          <strong class="kpi-value" :class="{ 'is-warn': stats.pendingCount > 0 }">
            {{ stats.pendingCount }}
          </strong>
        </div>
        <div class="kpi-cell">
          <span class="kpi-code">04</span>
          <span class="kpi-label">已发布</span>
          <div class="kpi-value-row">
            <strong class="kpi-value" :class="{ 'is-ok': stats.publishedCount > 0 }">
              {{ stats.publishedCount }}
            </strong>
            <span class="kpi-aux">阅读 {{ stats.totalViews.toLocaleString() }}</span>
          </div>
        </div>
      </section>

      <section class="creator-sheet" aria-label="我的稿件列表" data-enter>
        <div class="sheet-heading">
          <div>
            <p class="tech-kicker">ARCHIVE / 02</p>
            <h2>稿件列表</h2>
          </div>
          <span class="sheet-page-code">PAGE {{ pageCode }}</span>
        </div>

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
              popper-class="tech-select-popper"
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
          <button type="button" class="tech-secondary" @click="refreshAll">重新加载</button>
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
                      <span class="article-id">#{{ row.id }}</span>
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
                  class="tech-primary is-sm"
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
.creator-shell {
  min-block-size: calc(100dvh - var(--header-height));
  padding: 1.75rem clamp(1rem, 3vw, 2rem) 3.5rem;
}

.creator-container {
  display: grid;
  gap: 1.25rem;
  max-inline-size: 76rem;
  margin-inline: auto;
}

.creator-head,
.creator-title-row,
.creator-head-actions,
.kpi-value-row,
.sheet-heading,
.sheet-toolbar,
.toolbar-filters,
.sheet-footer {
  display: flex;
  align-items: center;
}

.creator-head,
.sheet-heading,
.sheet-toolbar {
  justify-content: space-between;
  gap: 1rem;
}

.creator-head {
  flex-wrap: wrap;
}

.creator-heading {
  min-inline-size: 0;
}

.tech-kicker {
  margin: 0 0 0.5rem;
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.625rem;
  letter-spacing: 0.12em;
  line-height: 1.4;
  text-transform: uppercase;
}

.creator-title-row {
  gap: 0.75rem;
  flex-wrap: wrap;
}

.creator-title-row h1,
.sheet-heading h2 {
  margin: 0;
  color: var(--tech-ink);
  font-weight: 300;
  letter-spacing: 0;
}

.creator-title-row h1 {
  font-size: clamp(1.75rem, 3vw, 2.125rem);
  line-height: 1.15;
}

.sheet-heading h2 {
  font-size: 1rem;
  font-weight: 500;
  line-height: 1.4;
}

.role-badge {
  display: inline-flex;
  align-items: center;
  min-block-size: 1.75rem;
  padding: 0 0.625rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  font-size: 0.75rem;
  line-height: 1;
}

.role-badge.is-certified {
  border-color: var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.creator-head-actions {
  gap: 0.75rem;
}

.tech-dot-tile {
  display: grid;
  place-items: center;
  gap: 0.375rem;
  inline-size: 4.5rem;
  block-size: 4.5rem;
  padding: 0.625rem;
  border-radius: 1.125rem;
  background: var(--tech-tile);
}

.tech-dot-tile > span {
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.5rem;
  letter-spacing: 0.08em;
  line-height: 1;
}

.tech-primary,
.tech-secondary,
.sheet-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.375rem;
  min-block-size: 2.5rem;
  padding: 0 1rem;
  border-radius: 999px;
  font-family: var(--tech-font-cn);
  font-size: 0.8125rem;
  font-weight: 400;
  line-height: 1;
  cursor: pointer;
  transition: background-color 160ms ease, color 160ms ease, border-color 160ms ease, transform 140ms var(--ease-out);
}

.tech-primary {
  border: 1px solid var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.tech-primary:hover {
  opacity: 0.88;
}

.tech-primary:active,
.tech-secondary:active,
.sheet-btn:active {
  transform: scale(0.98);
}

.tech-primary.is-sm {
  min-block-size: 2.25rem;
  padding-inline: 0.875rem;
  font-size: 0.75rem;
}

.tech-secondary,
.sheet-btn {
  border: 1px solid var(--tech-rule);
  background: var(--tech-surface);
  color: var(--tech-ink);
}

.tech-secondary:hover,
.sheet-btn:hover {
  border-color: var(--tech-rule-strong);
  background: var(--tech-tile);
}

.tech-primary:focus-visible,
.tech-secondary:focus-visible,
.sheet-btn:focus-visible,
.seg-btn:focus-visible,
.article-title-btn:focus-visible,
.op-link:focus-visible {
  outline: 2px solid var(--tech-ink);
  outline-offset: 2px;
}

.kpi-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  overflow: hidden;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
}

.kpi-cell {
  display: grid;
  gap: 0.375rem;
  padding: 1rem 1.125rem;
  border-inline-end: 1px solid var(--tech-rule);
}

.kpi-cell:last-child {
  border-inline-end: 0;
}

.kpi-code {
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.5625rem;
  letter-spacing: 0.08em;
}

.kpi-label {
  color: var(--tech-ink-2);
  font-size: 0.75rem;
  line-height: 1.4;
}

.kpi-value-row {
  justify-content: space-between;
  gap: 0.5rem;
  flex-wrap: wrap;
}

.kpi-value {
  color: var(--tech-ink);
  font-size: 1.75rem;
  font-weight: 300;
  line-height: 1.1;
  font-variant-numeric: tabular-nums;
}

.kpi-value.is-warn {
  color: var(--tech-warn);
}

.kpi-value.is-ok {
  color: var(--tech-ok);
}

.kpi-aux {
  color: var(--tech-ink-3);
  font-size: 0.6875rem;
  font-variant-numeric: tabular-nums;
}

.creator-sheet {
  overflow: hidden;
  border: 1px solid var(--tech-rule);
  border-radius: 1.125rem;
  background: var(--tech-surface);
}

.sheet-heading {
  padding: 1rem 1.125rem;
  border-block-end: 1px solid var(--tech-rule);
}

.sheet-page-code {
  color: var(--tech-ink-3);
  font-family: var(--tech-font-mono);
  font-size: 0.5625rem;
  letter-spacing: 0.1em;
}

.sheet-toolbar {
  flex-wrap: wrap;
  padding: 0.75rem 1rem;
  border-block-end: 1px solid var(--tech-rule);
}

.segmented-control {
  display: inline-flex;
  align-items: center;
  gap: 0.125rem;
  padding: 0.1875rem;
  border-radius: 999px;
  background: var(--tech-tile);
  flex-wrap: wrap;
}

.seg-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  min-block-size: 2.125rem;
  padding: 0 0.75rem;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--tech-ink-2);
  font-size: 0.75rem;
  line-height: 1;
  cursor: pointer;
  transition: background-color 160ms ease, color 160ms ease;
}

.seg-btn:hover {
  color: var(--tech-ink);
}

.seg-btn.active {
  background: var(--tech-ink);
  color: var(--tech-page);
}

.seg-count {
  font-family: var(--tech-font-mono);
  font-size: 0.5625rem;
  font-variant-numeric: tabular-nums;
  opacity: 0.72;
}

.toolbar-filters {
  gap: 0.5rem;
  flex-wrap: wrap;
}

.category-select {
  inline-size: 7.25rem;
}

.keyword-input {
  inline-size: 13.5rem;
}

.category-select :deep(.el-select__wrapper),
.keyword-input :deep(.el-input__wrapper) {
  min-block-size: 2.5rem;
  padding: 0 0.75rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.5rem;
  background: var(--tech-tile);
  box-shadow: none;
}

.category-select :deep(.el-select__wrapper.is-focused),
.keyword-input :deep(.el-input__wrapper.is-focus) {
  border-color: var(--tech-ink);
  box-shadow: 0 0 0 1px var(--tech-ink);
}

.category-select :deep(.el-select__placeholder),
.category-select :deep(.el-select__selected-item),
.keyword-input :deep(.el-input__inner) {
  color: var(--tech-ink);
  font-size: 0.8125rem;
}

.keyword-input :deep(.el-input__inner::placeholder) {
  color: var(--tech-ink-3);
}

.sheet-table-wrap :deep(.el-table) {
  --el-table-bg-color: var(--tech-surface);
  --el-table-tr-bg-color: var(--tech-surface);
  --el-table-header-bg-color: var(--tech-tile);
  --el-table-row-hover-bg-color: var(--tech-tile);
  --el-table-border-color: var(--tech-rule);
  --el-table-text-color: var(--tech-ink);
  --el-table-header-text-color: var(--tech-ink-2);
  --el-table-current-row-bg-color: var(--tech-tile);
}

.sheet-table-wrap :deep(.el-table th.el-table__cell) {
  padding-block: 0.75rem;
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  font-family: var(--tech-font-cn);
  font-size: 0.75rem;
  font-weight: 400;
}

.sheet-table-wrap :deep(.el-table td.el-table__cell) {
  padding-block: 0.875rem;
  border-block-end-color: var(--tech-rule);
}

.sheet-table-wrap :deep(.el-table__cell) {
  padding-inline: 1rem;
}

.sheet-table-wrap :deep(.el-table__inner-wrapper::before),
.sheet-table-wrap :deep(.el-table__border-left-patch) {
  background-color: var(--tech-rule);
}

.article-cell {
  display: flex;
  align-items: flex-start;
  gap: 0.75rem;
}

.article-thumb {
  inline-size: 4.5rem;
  block-size: 3rem;
  flex: none;
  overflow: hidden;
  border: 1px solid var(--tech-rule);
  border-radius: 0.5rem;
  background: var(--tech-tile);
}

.article-thumb img {
  display: block;
  inline-size: 100%;
  block-size: 100%;
  object-fit: cover;
}

.article-info {
  display: grid;
  gap: 0.375rem;
  min-inline-size: 0;
}

.article-title-btn {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--tech-ink);
  font-size: 0.875rem;
  font-weight: 500;
  line-height: 1.45;
  text-align: start;
  cursor: pointer;
  overflow-wrap: anywhere;
}

.article-title-btn:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}

.article-meta {
  display: flex;
  align-items: center;
  gap: 0.375rem 0.625rem;
  flex-wrap: wrap;
  color: var(--tech-ink-3);
  font-size: 0.6875rem;
  line-height: 1.5;
  font-variant-numeric: tabular-nums;
}

.article-id {
  font-family: var(--tech-font-mono);
  font-size: 0.625rem;
}

.cat-chip {
  padding: 0.05rem 0.45rem;
  border-radius: 999px;
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  font-size: 0.625rem;
}

.status-cell {
  display: grid;
  gap: 0.25rem;
}

.status-line {
  display: inline-flex;
  align-items: center;
  gap: 0.4375rem;
  color: var(--tech-ink);
  font-size: 0.75rem;
  font-weight: 500;
}

.status-dot {
  inline-size: 0.4375rem;
  block-size: 0.4375rem;
  flex: none;
  border-radius: 50%;
}

.status-dot.is-pub { background: var(--tech-ok); }
.status-dot.is-wait { background: var(--tech-warn); }
.status-dot.is-rej { background: var(--tech-danger); }
.status-dot.is-draft { background: var(--tech-ink-3); }

.reject-reason {
  color: var(--tech-danger);
  font-size: 0.6875rem;
  line-height: 1.5;
  overflow-wrap: anywhere;
}

.num-cell {
  color: var(--tech-ink-2);
  font-variant-numeric: tabular-nums;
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
  color: var(--tech-ink);
  font-size: 0.75rem;
  font-weight: 400;
  text-decoration: none;
  cursor: pointer;
}

.op-link:hover:not(:disabled) {
  text-decoration: underline;
  text-underline-offset: 3px;
}

.op-link:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.op-link.is-muted {
  color: var(--tech-ink-2);
}

.op-link.is-danger {
  color: var(--tech-danger);
}

.sheet-state,
.empty-box {
  display: grid;
  place-items: center;
  gap: 0.75rem;
  padding: 3rem 1.25rem;
  color: var(--tech-ink-2);
  font-size: 0.8125rem;
  text-align: center;
}

.sheet-state p,
.empty-box p {
  margin: 0;
}

.sheet-footer {
  justify-content: flex-end;
  padding: 0.75rem 1rem;
  border-block-start: 1px solid var(--tech-rule);
}

.sheet-footer :deep(.el-pagination) {
  --el-pagination-bg-color: var(--tech-surface);
  --el-pagination-text-color: var(--tech-ink-2);
  --el-pagination-button-color: var(--tech-ink);
  --el-pagination-button-bg-color: var(--tech-surface);
  --el-pagination-active-color: var(--tech-page);
  --el-pagination-active-bg-color: var(--tech-ink);
  --el-pagination-hover-color: var(--tech-ink);
  font-family: var(--tech-font-mono);
  font-size: 0.75rem;
}

.sheet-footer :deep(.el-pager li.is-active) {
  border-radius: 999px;
}

@media (max-width: 56rem) {
  .kpi-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .kpi-cell:nth-child(2n) {
    border-inline-end: 0;
  }

  .kpi-cell:nth-child(-n + 2) {
    border-block-end: 1px solid var(--tech-rule);
  }
}

@media (max-width: 40rem) {
  .creator-shell {
    padding: 1.25rem 0.75rem 2.5rem;
  }

  .creator-head-actions {
    inline-size: 100%;
    justify-content: space-between;
  }

  .tech-dot-tile {
    inline-size: 4rem;
    block-size: 4rem;
  }

  .toolbar-filters,
  .category-select,
  .keyword-input {
    inline-size: 100%;
  }

  .segmented-control {
    inline-size: 100%;
  }

  .seg-btn {
    flex: 1;
    justify-content: center;
    padding-inline: 0.5rem;
  }

  .sheet-heading,
  .sheet-toolbar {
    padding-inline: 0.75rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .tech-primary,
  .tech-secondary,
  .sheet-btn,
  .seg-btn {
    transition: none;
  }

  .tech-primary:active,
  .tech-secondary:active,
  .sheet-btn:active {
    transform: none;
  }
}

@media (forced-colors: active) {
  .creator-sheet,
  .kpi-strip,
  .tech-primary,
  .tech-secondary,
  .sheet-btn {
    border: 1px solid ButtonText;
  }
}
</style>
