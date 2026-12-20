<script setup>
import { computed, onMounted, ref } from 'vue'
import { EditPen, Plus } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { flushCache, getCacheStats, getDashboard } from '../../api/admin.js'
import {
  CATEGORY_LIST,
  formatDateTime,
  formatRelativeTime,
  normalizeAssetUrl
} from '../../utils/format.js'

const loading = ref(true)
const loadFailed = ref(false)
const cacheLoading = ref(false)
const flushing = ref(false)
const failedDeviceThumbs = ref(new Set())
const dashboard = ref({
  totalDevices: 0,
  totalBrands: 0,
  totalUsers: 0,
  totalArticles: 0,
  categoryStats: [],
  recentDevices: [],
  recentArticles: [],
  cacheStats: {
    totalKeys: 0,
    deviceKeys: 0,
    brandKeys: 0,
    statsKeys: 0,
    hotKeys: 0
  }
})

const cards = computed(() => [
  { label: '设备总数', value: dashboard.value.totalDevices, to: '/admin/devices' },
  { label: '品牌总数', value: dashboard.value.totalBrands, to: '/admin/brands' },
  { label: '用户总数', value: dashboard.value.totalUsers, to: '/admin/users' },
  { label: '评测总数', value: dashboard.value.totalArticles, to: '/admin/articles' }
])

const categories = computed(() => CATEGORY_LIST.map((category) => {
  const stat = dashboard.value.categoryStats?.find((item) => item.category === category.value)
  return {
    ...category,
    count: Number(stat?.count) || 0
  }
}))

const maxCategoryCount = computed(() => Math.max(
  ...categories.value.map((item) => item.count),
  1
))

const recentDevices = computed(() => dashboard.value.recentDevices || [])
const recentArticles = computed(() => dashboard.value.recentArticles || [])

const cacheItems = computed(() => [
  { label: '全部业务键', value: dashboard.value.cacheStats?.totalKeys },
  { label: '设备缓存', value: dashboard.value.cacheStats?.deviceKeys },
  { label: '品牌缓存', value: dashboard.value.cacheStats?.brandKeys },
  { label: '统计缓存', value: dashboard.value.cacheStats?.statsKeys },
  { label: '热门榜缓存', value: dashboard.value.cacheStats?.hotKeys }
])

function percentage(count) {
  return Math.round((count / maxCategoryCount.value) * 100)
}

function onThumbError(id) {
  const next = new Set(failedDeviceThumbs.value)
  next.add(id)
  failedDeviceThumbs.value = next
}

async function loadDashboard() {
  loading.value = true
  try {
    dashboard.value = await getDashboard()
    loadFailed.value = false
    failedDeviceThumbs.value = new Set()
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

async function refreshCache() {
  cacheLoading.value = true
  try {
    const cacheStats = await getCacheStats()
    dashboard.value.cacheStats = cacheStats
  } catch {
    dashboard.value.cacheStats = null
  } finally {
    cacheLoading.value = false
  }
}

async function clearBusinessCache() {
  try {
    await ElMessageBox.confirm('确定清理设备与品牌业务缓存吗？', '清理业务缓存', {
      confirmButtonText: '清理',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  flushing.value = true
  try {
    const result = await flushCache()
    ElMessage.success(`已清理 ${Number(result?.deletedKeys) || 0} 个缓存键`)
    await refreshCache()
  } catch {
  } finally {
    flushing.value = false
  }
}

onMounted(loadDashboard)
</script>

<template>
  <div class="admin-page" v-loading="loading">
    <div class="quick-actions" role="region" aria-label="快捷操作">
      <router-link to="/admin/devices?action=create" class="primary-action quick-link">
        <el-icon aria-hidden="true"><Plus /></el-icon>
        <span>新增设备</span>
      </router-link>
      <router-link to="/admin/articles?action=create" class="secondary-action quick-link">
        <el-icon aria-hidden="true"><EditPen /></el-icon>
        <span>写文章</span>
      </router-link>
      <router-link to="/admin/brands?action=create" class="secondary-action quick-link">
        <span>新增品牌</span>
      </router-link>
    </div>

    <p v-if="loadFailed" role="alert">
      概览加载失败
      <button type="button" class="secondary-action" @click="loadDashboard">重新加载</button>
    </p>
    <ul v-if="!loading && !loadFailed" class="stats-grid" aria-label="核心统计">
      <li v-for="card in cards" :key="card.label">
        <router-link :to="card.to" class="stat-card surface-panel">
          <span>{{ card.label }}</span>
          <strong>{{ Number(card.value || 0).toLocaleString() }}</strong>
        </router-link>
      </li>
    </ul>

    <section v-if="!loading && !loadFailed" class="dashboard-panel surface-panel" aria-labelledby="category-title">
      <h2 id="category-title">品类分布</h2>
      <ul class="category-list">
        <li v-for="category in categories" :key="category.value">
          <span class="category-label">{{ category.label }}</span>
          <el-progress
            :percentage="percentage(category.count)"
            :show-text="false"
            :stroke-width="12"
            color="var(--color-primary)"
            :aria-label="`${category.label} ${category.count} 台`"
          />
          <strong>{{ category.count.toLocaleString() }}</strong>
        </li>
      </ul>
    </section>

    <div v-if="!loading && !loadFailed" class="recent-grid">
      <section class="dashboard-panel surface-panel" aria-labelledby="recent-devices-title">
        <div class="panel-heading">
          <h2 id="recent-devices-title">最近更新的设备</h2>
          <router-link to="/admin/devices" class="panel-more-link">查看全部</router-link>
        </div>
        <ul v-if="recentDevices.length" class="recent-list">
          <li v-for="item in recentDevices" :key="item.id" class="recent-item">
            <div class="recent-thumb">
              <img
                v-if="item.image && !failedDeviceThumbs.has(item.id)"
                class="product-stage-img"
                :src="normalizeAssetUrl(item.image)"
                :alt="item.name"
                loading="lazy"
                @error="onThumbError(item.id)"
              >
              <span v-else aria-hidden="true">无图</span>
            </div>
            <div class="recent-info">
              <strong class="recent-title">{{ item.name }}</strong>
              <p class="recent-meta">
                <span>{{ item.brand || '未知品牌' }}</span>
                <time :datetime="item.updatedAt || undefined" :title="formatDateTime(item.updatedAt)">
                  {{ formatRelativeTime(item.updatedAt) }}
                </time>
              </p>
            </div>
            <router-link
              :to="{ path: '/admin/devices', query: { action: 'edit', id: String(item.id) } }"
              class="recent-edit-link"
            >编辑</router-link>
          </li>
        </ul>
        <p v-else class="recent-empty">暂无最近更新的设备</p>
      </section>

      <section class="dashboard-panel surface-panel" aria-labelledby="recent-articles-title">
        <div class="panel-heading">
          <h2 id="recent-articles-title">最近更新的文章</h2>
          <router-link to="/admin/articles" class="panel-more-link">查看全部</router-link>
        </div>
        <ul v-if="recentArticles.length" class="recent-list">
          <li v-for="item in recentArticles" :key="item.id" class="recent-item">
            <div class="recent-info">
              <strong class="recent-title">{{ item.title }}</strong>
              <p class="recent-meta">
                <el-tag :type="item.status === 1 ? 'success' : 'info'" size="small" effect="plain">
                  {{ item.status === 1 ? '已发布' : '草稿' }}
                </el-tag>
                <time :datetime="item.updatedAt || undefined" :title="formatDateTime(item.updatedAt)">
                  {{ formatRelativeTime(item.updatedAt) }}
                </time>
              </p>
            </div>
            <router-link
              :to="{ path: '/admin/articles', query: { action: 'edit', id: String(item.id) } }"
              class="recent-edit-link"
            >编辑</router-link>
          </li>
        </ul>
        <p v-else class="recent-empty">暂无最近更新的文章</p>
      </section>
    </div>

    <section v-if="!loading && !loadFailed" class="dashboard-panel surface-panel" aria-labelledby="cache-title">
      <div class="panel-heading">
        <h2 id="cache-title">Redis 缓存</h2>
        <div class="cache-actions">
          <button
            type="button"
            class="secondary-action"
            :disabled="cacheLoading || flushing"
            @click="refreshCache"
          >
            {{ cacheLoading ? '刷新中' : '刷新状态' }}
          </button>
          <button
            type="button"
            class="secondary-action danger-button"
            :disabled="flushing || cacheLoading"
            @click="clearBusinessCache"
          >
            {{ flushing ? '清理中' : '清理业务缓存' }}
          </button>
        </div>
      </div>
      <p v-if="!dashboard.cacheStats" role="status">Redis 缓存统计暂不可用</p>
      <dl v-else class="cache-grid">
        <div v-for="item in cacheItems" :key="item.label">
          <dt>{{ item.label }}</dt>
          <dd>{{ Number(item.value || 0).toLocaleString() }}</dd>
        </div>
      </dl>
    </section>
  </div>
</template>

<style scoped>
.admin-page {
  display: grid;
  gap: 1.25rem;
  min-inline-size: 0;
}

.quick-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.625rem;
}

.quick-link {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.4rem;
  text-decoration: none;
}

.quick-link:focus-visible,
.stat-card:focus-visible,
.panel-more-link:focus-visible,
.recent-edit-link:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.panel-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
}

.panel-more-link {
  border-radius: var(--radius-sm);
  color: var(--text-secondary);
  font-size: var(--text-sm);
  font-weight: 600;
  text-decoration: none;
  transition: color var(--dur-fast) ease;
}

.stats-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 1rem;
  list-style: none;
}

.stat-card {
  display: grid;
  gap: 0.625rem;
  min-inline-size: 0;
  padding: 1.25rem;
  text-decoration: none;
  transition:
    transform var(--dur-fast) var(--ease-out),
    border-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease;
}

.stat-card:active {
  transform: scale(0.98);
}

.stat-card span {
  color: var(--text-secondary);
  font-size: var(--text-sm);
}

.stat-card strong {
  overflow-wrap: break-word;
  color: var(--text-primary);
  font-size: clamp(1.625rem, 1.4rem + 0.8vw, 2.125rem);
  font-variant-numeric: tabular-nums;
  line-height: 1.2;
}

.dashboard-panel {
  min-inline-size: 0;
  padding: 1.25rem;
}

.dashboard-panel h2 {
  margin-block-end: 1.25rem;
  letter-spacing: 0;
}

.category-list {
  display: grid;
  gap: 1rem;
  list-style: none;
}

.category-list li {
  display: grid;
  grid-template-columns: 7rem minmax(6rem, 1fr) 4rem;
  align-items: center;
  gap: 1rem;
}

.category-label {
  color: var(--text-secondary);
  font-size: 0.875rem;
}

.category-list strong {
  font-variant-numeric: tabular-nums;
  text-align: end;
}

:deep(.el-progress-bar__inner) {
  transition: none;
}

.panel-heading h2 {
  margin-block-end: 0;
}

.recent-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 1rem;
}

.recent-list {
  display: grid;
  margin-block-start: 1rem;
  list-style: none;
}

.recent-item {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  min-inline-size: 0;
  padding-block: 0.75rem;
  border-block-end: 1px solid var(--border-subtle);
}

.recent-item:last-child {
  padding-block-end: 0;
  border-block-end: 0;
}

.recent-thumb {
  display: grid;
  place-items: center;
  flex: none;
  inline-size: 2.75rem;
  block-size: 2.75rem;
  padding: 0.2rem;
  border-radius: var(--radius-sm);
  background: var(--bg-image-stage);
  color: var(--text-muted);
  font-size: var(--text-xs);
  overflow: hidden;
  box-sizing: border-box;
}

.recent-thumb img {
  inline-size: 100%;
  block-size: 100%;
  object-fit: contain;
}

.recent-info {
  display: grid;
  gap: 0.25rem;
  flex: 1;
  min-inline-size: 0;
}

.recent-title {
  overflow: hidden;
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 600;
  line-height: 1.35;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.recent-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.375rem 0.625rem;
  margin: 0;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.recent-edit-link {
  flex: none;
  padding: 0.25rem 0.5rem;
  border-radius: var(--radius-sm);
  color: var(--color-primary-ink);
  font-size: var(--text-sm);
  font-weight: 600;
  text-decoration: none;
  transition: color var(--dur-fast) ease, background-color var(--dur-fast) ease;
}

.recent-empty {
  margin-block: 1rem 0;
  color: var(--text-muted);
  font-size: var(--text-sm);
}

.cache-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 0.625rem;
}

.danger-button {
  border-color: var(--color-danger);
  color: var(--color-primary-ink);
}

.cache-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 1rem;
  margin: 1.25rem 0 0;
}

.cache-grid div {
  min-inline-size: 0;
  padding: 1rem;
  border-radius: var(--radius-md);
  background: var(--bg-surface-muted);
}

.cache-grid dt {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.cache-grid dd {
  margin: 0.4rem 0 0;
  overflow-wrap: break-word;
  font-size: 1.25rem;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

@media (hover: hover) and (pointer: fine) {
  .quick-link.primary-action:hover {
    color: var(--color-on-primary);
  }

  .quick-link.secondary-action:hover {
    color: var(--text-primary);
  }

  .stat-card:hover {
    transform: translateY(-3px);
    border-color: var(--color-primary);
    box-shadow: var(--shadow-sm);
  }

  .panel-more-link:hover {
    color: var(--color-primary-ink);
  }

  .recent-edit-link:hover {
    background: var(--color-primary-soft);
    color: var(--color-primary-hover);
  }

  .danger-button:hover:not(:disabled) {
    border-color: var(--color-danger);
    color: var(--color-primary-hover);
  }
}

@media (prefers-reduced-motion: reduce) {
  .stat-card {
    transition-property: border-color;
  }

  .stat-card:hover,
  .stat-card:active {
    transform: none;
  }
}

@media (max-width: 64rem) {
  .stats-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .recent-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .cache-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 36rem) {
  .stats-grid,
  .cache-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .category-list li {
    grid-template-columns: 5.5rem minmax(4rem, 1fr) 3rem;
    gap: 0.625rem;
  }
}
</style>