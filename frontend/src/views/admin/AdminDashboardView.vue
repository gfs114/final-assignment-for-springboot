<script setup>
import { computed, onMounted, ref } from 'vue'
import { EditPen, Plus } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  flushCache,
  getCacheStats,
  getDashboard,
  getDashboardHot,
  getPriceDistribution
} from '../../api/admin.js'
import {
  getAdminAiConfig,
  rebuildAdminAiKnowledge,
  switchAdminAiProvider
} from '../../api/ai.js'
import {
  CATEGORY_LIST,
  CATEGORY_MAP,
  formatDateTime,
  formatPrice,
  formatRelativeTime,
  normalizeAssetUrl
} from '../../utils/format.js'

const loading = ref(true)
const loadFailed = ref(false)
const cacheLoading = ref(false)
const flushing = ref(false)
const hotLoading = ref(false)
const hotLoadFailed = ref(false)
const priceLoading = ref(false)
const priceLoadFailed = ref(false)
const aiConfigLoading = ref(false)
const aiSwitching = ref(false)
const aiRebuilding = ref(false)
const aiConfig = ref(null)
const aiBusy = computed(() => aiConfigLoading.value || aiSwitching.value || aiRebuilding.value)
const selectedHotCategory = ref('all')
const selectedPriceCategory = ref('phones')
const failedDeviceThumbs = ref(new Set())
const failedHotThumbs = ref(new Set())
let hotRequestSeq = 0
let priceRequestSeq = 0
let aiConfigSeq = 0

const dashboard = ref({
  totalDevices: 0,
  totalBrands: 0,
  totalUsers: 0,
  totalArticles: 0,
  categoryStats: [],
  recentDevices: [],
  recentArticles: [],
  hotRanking: {
    category: 'all',
    available: true,
    items: []
  },
  priceDistribution: {
    category: 'phones',
    categoryLabel: '手机',
    totalCount: 0,
    pricedCount: 0,
    unpricedCount: 0,
    buckets: []
  },
  cacheStats: {
    totalKeys: 0,
    deviceKeys: 0,
    brandKeys: 0,
    statsKeys: 0,
    hotKeys: 0
  }
})

const hotCategoryOptions = [
  { value: 'all', label: '全站' },
  ...CATEGORY_LIST
]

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

const hotRanking = computed(() => dashboard.value.hotRanking || {
  category: selectedHotCategory.value,
  available: false,
  items: []
})

const hotItems = computed(() => hotRanking.value.items || [])

const maxHotScore = computed(() => Math.max(
  ...hotItems.value.map((item) => Number(item.heatScore) || 0),
  1
))

const priceDistribution = computed(() => dashboard.value.priceDistribution || {
  category: selectedPriceCategory.value,
  categoryLabel: CATEGORY_MAP[selectedPriceCategory.value] || '',
  totalCount: 0,
  pricedCount: 0,
  unpricedCount: 0,
  buckets: []
})

const priceBuckets = computed(() => priceDistribution.value.buckets || [])

const maxPriceBucketCount = computed(() => Math.max(
  ...priceBuckets.value.map((item) => Number(item.count) || 0),
  Number(priceDistribution.value.unpricedCount) || 0,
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

const aiMetrics = computed(() => {
  if (!aiConfig.value) return []
  const isOllama = aiConfig.value.activeProvider === 'ollama'
  return [
    { label: '当前引擎', value: isOllama ? '本地 Ollama' : '在线 API' },
    { label: '当前模型', value: isOllama ? aiConfig.value.ollamaModel : aiConfig.value.openaiModel },
    { label: '知识片段', value: Number(aiConfig.value.ragDocumentCount || 0).toLocaleString() }
  ]
})

function percentage(count, maxValue = maxCategoryCount.value) {
  return Math.round(((Number(count) || 0) / Math.max(maxValue, 1)) * 100)
}

function shareText(count, total) {
  const denominator = Number(total) || 0
  if (denominator <= 0) return '0%'
  const pct = ((Number(count) || 0) / denominator) * 100
  return pct > 0 && pct < 1 ? '<1%' : `${Math.round(pct)}%`
}

function onThumbError(id) {
  const next = new Set(failedDeviceThumbs.value)
  next.add(id)
  failedDeviceThumbs.value = next
}

function onHotThumbError(id) {
  const next = new Set(failedHotThumbs.value)
  next.add(id)
  failedHotThumbs.value = next
}

async function loadDashboard() {
  loading.value = true
  try {
    const data = await getDashboard()
    dashboard.value = data
    selectedHotCategory.value = data?.hotRanking?.category || 'all'
    selectedPriceCategory.value = data?.priceDistribution?.category || 'phones'
    loadFailed.value = false
    hotLoadFailed.value = false
    priceLoadFailed.value = false
    failedDeviceThumbs.value = new Set()
    failedHotThumbs.value = new Set()
  } catch {
    loadFailed.value = true
  } finally {
    loading.value = false
  }
}

// 递增请求序号，防止快速切换品类时旧响应覆盖最新选中的统计视图。
async function loadHotRanking(category = selectedHotCategory.value) {
  selectedHotCategory.value = category
  const seq = ++hotRequestSeq
  hotLoading.value = true
  hotLoadFailed.value = false
  try {
    const data = await getDashboardHot({
      category: category === 'all' ? undefined : category,
      limit: 10
    })
    if (seq !== hotRequestSeq) return
    dashboard.value.hotRanking = data
    failedHotThumbs.value = new Set()
  } catch {
    if (seq !== hotRequestSeq) return
    hotLoadFailed.value = true
  } finally {
    if (seq === hotRequestSeq) hotLoading.value = false
  }
}

async function loadPriceDistribution(category = selectedPriceCategory.value) {
  selectedPriceCategory.value = category
  const seq = ++priceRequestSeq
  priceLoading.value = true
  priceLoadFailed.value = false
  try {
    const data = await getPriceDistribution(category)
    if (seq !== priceRequestSeq) return
    dashboard.value.priceDistribution = data
  } catch {
    if (seq !== priceRequestSeq) return
    priceLoadFailed.value = true
  } finally {
    if (seq === priceRequestSeq) priceLoading.value = false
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

async function loadAiConfig() {
  const seq = ++aiConfigSeq
  aiConfigLoading.value = true
  try {
    const data = await getAdminAiConfig()
    if (seq === aiConfigSeq) aiConfig.value = data
  } catch {
    if (seq === aiConfigSeq) aiConfig.value = null
  } finally {
    if (seq === aiConfigSeq) aiConfigLoading.value = false
  }
}

async function handleSwitchAiProvider(provider) {
  if (aiBusy.value || aiConfig.value?.activeProvider === provider) return
  const seq = ++aiConfigSeq
  aiSwitching.value = true
  try {
    const updated = await switchAdminAiProvider(provider)
    if (seq === aiConfigSeq) {
      aiConfig.value = updated
      if (updated?.syncStatus === 'CONFLICT') {
        ElMessage.warning('检测到并发引擎切换，已同步当前生效引擎')
      } else if (updated?.syncStatus === 'PENDING_SYNC') {
        ElMessage.warning('引擎已在当前节点生效，待同步至 Redis')
      } else {
        ElMessage.success(updated?.activeProvider === 'ollama' ? '已切换至本地 Ollama 引擎' : '已切换至在线 API 引擎')
      }
    }
  } catch {
  } finally {
    aiSwitching.value = false
  }
}

async function handleRebuildRag() {
  if (aiBusy.value) return
  aiRebuilding.value = true
  try {
    const result = await rebuildAdminAiKnowledge()
    if (result?.published === false || result?.status === 'SUPERSEDED') {
      ElMessage.warning('已有更新的知识库索引生效，本次旧构建结果已跳过')
    } else {
      ElMessage.success(`知识库已重建（${result?.documentCount || 0} 条片段）`)
    }
    await loadAiConfig()
  } catch {
  } finally {
    aiRebuilding.value = false
  }
}

onMounted(() => {
  loadDashboard()
  loadAiConfig()
})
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
    <ul v-if="!loading && !loadFailed" class="kpi-strip surface-panel" aria-label="核心统计">
      <li v-for="card in cards" :key="card.label">
        <router-link :to="card.to" class="kpi-cell">
          <span>{{ card.label }}</span>
          <strong>{{ Number(card.value || 0).toLocaleString() }}</strong>
        </router-link>
      </li>
    </ul>

    <div v-if="!loading && !loadFailed" class="analytics-grid">
      <section
        class="dashboard-panel surface-panel"
        aria-labelledby="hot-ranking-title"
        v-loading="hotLoading"
      >
        <div class="panel-heading">
          <h2 id="hot-ranking-title">真实热门 Top 10</h2>
          <div class="panel-controls">
            <el-select
              :model-value="selectedHotCategory"
              size="small"
              class="category-select"
              aria-label="筛选热门榜品类"
              @change="loadHotRanking"
            >
              <el-option
                v-for="option in hotCategoryOptions"
                :key="option.value"
                :label="option.label"
                :value="option.value"
              />
            </el-select>
            <button
              type="button"
              class="secondary-action compact-action"
              :disabled="hotLoading"
              @click="loadHotRanking()"
            >刷新</button>
          </div>
        </div>

        <p v-if="hotLoadFailed" class="panel-empty" role="alert">
          热度榜加载失败
          <button type="button" class="panel-retry" @click="loadHotRanking()">重试</button>
        </p>
        <p v-else-if="!hotRanking.available" class="panel-empty" role="status">
          Redis 热度统计暂不可用
        </p>
        <ol v-else-if="hotItems.length" class="hot-list">
          <li v-for="(item, index) in hotItems" :key="item.id" class="hot-item">
            <span class="hot-rank" :class="{ 'is-top': index < 3 }">{{ index + 1 }}</span>
            <div class="recent-thumb">
              <img
                v-if="item.image && !failedHotThumbs.has(item.id)"
                class="product-stage-img"
                :src="normalizeAssetUrl(item.image)"
                :alt="item.name"
                loading="lazy"
                @error="onHotThumbError(item.id)"
              >
              <span v-else aria-hidden="true">无图</span>
            </div>
            <div class="hot-body">
              <div class="hot-title-row">
                <router-link :to="`/device/${item.slug}`" class="hot-name">{{ item.name }}</router-link>
                <strong class="hot-score" :aria-label="`热度 ${Number(item.heatScore || 0)}`">{{ Number(item.heatScore || 0).toLocaleString() }}</strong>
              </div>
              <div class="hot-meta-row">
                <span class="hot-meta">
                  {{ item.brand || '未知品牌' }} · {{ CATEGORY_MAP[item.category] || item.category }} · {{ formatPrice(item.price, null) }}
                </span>
              </div>
              <div class="bar-track" aria-hidden="true">
                <span
                  class="bar-fill"
                  :style="{ width: `${Math.max(percentage(item.heatScore, maxHotScore), 4)}%` }"
                ></span>
              </div>
            </div>
          </li>
        </ol>
        <p v-else class="panel-empty" role="status">暂无真实热度记录</p>
      </section>

      <section
        class="dashboard-panel surface-panel"
        aria-labelledby="price-dist-title"
        v-loading="priceLoading"
      >
        <div class="panel-heading">
          <h2 id="price-dist-title">分类价格分布</h2>
        </div>

        <div class="category-tabs segmented-control" role="tablist" aria-label="价格分布品类切换">
          <button
            v-for="category in CATEGORY_LIST"
            :key="category.value"
            type="button"
            role="tab"
            class="segmented-btn"
            :class="{ 'is-active': selectedPriceCategory === category.value }"
            :aria-selected="selectedPriceCategory === category.value"
            @click="loadPriceDistribution(category.value)"
          >{{ category.label }}</button>
        </div>

        <p v-if="priceLoadFailed" class="panel-empty" role="alert">
          价格分布加载失败
          <button type="button" class="panel-retry" @click="loadPriceDistribution()">重试</button>
        </p>
        <template v-else>
          <dl class="metric-strip is-three price-summary">
            <div>
              <dt>有效设备</dt>
              <dd>{{ Number(priceDistribution.totalCount || 0).toLocaleString() }}</dd>
            </div>
            <div>
              <dt>已有报价</dt>
              <dd>{{ Number(priceDistribution.pricedCount || 0).toLocaleString() }}</dd>
            </div>
            <div>
              <dt>暂无报价</dt>
              <dd>{{ Number(priceDistribution.unpricedCount || 0).toLocaleString() }}</dd>
            </div>
          </dl>

          <ul class="price-list" :aria-label="`${priceDistribution.categoryLabel || ''}价格区间分布`">
            <li v-for="bucket in priceBuckets" :key="bucket.label">
              <span class="price-label">{{ bucket.label }}</span>
              <div class="bar-track" aria-hidden="true">
                <span
                  class="bar-fill"
                  :style="{ width: bucket.count > 0 ? `${Math.max(percentage(bucket.count, maxPriceBucketCount), 2)}%` : '0%' }"
                ></span>
              </div>
              <strong class="price-count">
                {{ Number(bucket.count || 0).toLocaleString() }}
                <span class="price-share">{{ shareText(bucket.count, priceDistribution.totalCount) }}</span>
              </strong>
            </li>
            <li class="is-unpriced">
              <span class="price-label">暂无报价</span>
              <div class="bar-track" aria-hidden="true">
                <span
                  class="bar-fill is-muted"
                  :style="{ width: priceDistribution.unpricedCount > 0 ? `${Math.max(percentage(priceDistribution.unpricedCount, maxPriceBucketCount), 2)}%` : '0%' }"
                ></span>
              </div>
              <strong class="price-count">
                {{ Number(priceDistribution.unpricedCount || 0).toLocaleString() }}
                <span class="price-share">{{ shareText(priceDistribution.unpricedCount, priceDistribution.totalCount) }}</span>
              </strong>
            </li>
          </ul>
        </template>
      </section>
    </div>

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

    <section v-if="!loading && !loadFailed" class="dashboard-panel surface-panel" aria-labelledby="ai-engine-title" v-loading="aiConfigLoading">
      <div class="panel-heading">
        <h2 id="ai-engine-title">AI 助手引擎</h2>
        <div class="cache-actions">
          <router-link to="/admin/ai" class="panel-more-link">参数配置</router-link>
          <div class="segmented-control" role="group" aria-label="切换 AI 模型引擎">
            <button
              type="button"
              class="segmented-btn"
              :class="{ 'is-active': aiConfig?.activeProvider === 'openai' }"
              :disabled="aiBusy || !aiConfig"
              @click="handleSwitchAiProvider('openai')"
            >在线 API</button>
            <button
              type="button"
              class="segmented-btn"
              :class="{ 'is-active': aiConfig?.activeProvider === 'ollama' }"
              :disabled="aiBusy || !aiConfig"
              @click="handleSwitchAiProvider('ollama')"
            >本地 Ollama</button>
          </div>
          <button
            type="button"
            class="secondary-action"
            :disabled="aiBusy"
            @click="handleRebuildRag"
          >{{ aiRebuilding ? '重建中' : '重建知识库' }}</button>
        </div>
      </div>
      <p v-if="!aiConfig" class="panel-empty" role="status">AI 引擎状态暂不可用</p>
      <dl v-else class="metric-strip is-three panel-metrics">
        <div v-for="item in aiMetrics" :key="item.label">
          <dt>{{ item.label }}</dt>
          <dd class="ai-metric-val">{{ item.value }}</dd>
        </div>
      </dl>
    </section>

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
            class="secondary-action is-danger-outline"
            :disabled="flushing || cacheLoading"
            @click="clearBusinessCache"
          >
            {{ flushing ? '清理中' : '清理业务缓存' }}
          </button>
        </div>
      </div>
      <p v-if="!dashboard.cacheStats" class="panel-empty" role="status">Redis 缓存统计暂不可用</p>
      <dl v-else class="metric-strip is-five panel-metrics">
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
  gap: 1rem;
  min-inline-size: 0;
}

.quick-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.quick-link {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.375rem;
  text-decoration: none;
}

.quick-link:focus-visible,
.kpi-cell:focus-visible,
.panel-more-link:focus-visible,
.recent-edit-link:focus-visible,
.hot-name:focus-visible,
.panel-retry:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.panel-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem 1rem;
}

.panel-controls {
  display: flex;
  align-items: center;
  gap: 0.5rem;
}

.category-select {
  inline-size: 7.5rem;
}

.compact-action {
  min-block-size: 2rem;
  padding: 0.25rem 0.7rem;
  font-size: var(--text-xs);
}

.panel-more-link {
  border-radius: var(--radius-xs);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
  text-decoration: none;
  transition: color var(--dur-fast) ease;
}

/* 四列核心统计收拢为一条细线分隔横带，取代 4 张大留白悬浮白卡，同时杜绝卡片悬停上浮。 */
.kpi-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  list-style: none;
  overflow: clip;
}

.kpi-strip li + li {
  border-inline-start: 1px solid var(--border-subtle);
}

.kpi-cell {
  display: grid;
  gap: 0.35rem;
  min-inline-size: 0;
  padding: 0.95rem 1.25rem;
  text-decoration: none;
  transition: background-color var(--dur-fast) ease;
}

.kpi-cell span {
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-weight: 500;
}

.kpi-cell strong {
  overflow-wrap: break-word;
  color: var(--text-primary);
  font-size: clamp(1.375rem, 1.25rem + 0.55vw, 1.75rem);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  line-height: 1.2;
  transition: color var(--dur-fast) ease;
}

.dashboard-panel {
  min-inline-size: 0;
  padding: 1.25rem;
}

.dashboard-panel h2 {
  margin-block-end: 1rem;
  font-size: 1rem;
  font-weight: 700;
  letter-spacing: 0;
}

.analytics-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 1rem;
}

.hot-list {
  display: grid;
  gap: 0.75rem;
  margin-block: 1rem 0;
  padding: 0;
  list-style: none;
}

.hot-item {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  min-inline-size: 0;
  padding-block-end: 0.75rem;
  border-block-end: 1px solid var(--border-subtle);
}

.hot-item:last-child {
  padding-block-end: 0;
  border-block-end: 0;
}

.hot-rank {
  display: grid;
  place-items: center;
  flex: none;
  inline-size: 1.625rem;
  block-size: 1.625rem;
  border-radius: 50%;
  background: var(--bg-surface-muted);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.hot-rank.is-top {
  background: var(--color-primary-soft);
  color: var(--color-primary-ink);
}

.hot-body {
  display: grid;
  gap: 0.3rem;
  flex: 1;
  min-inline-size: 0;
}

.hot-title-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.75rem;
  min-inline-size: 0;
}

.hot-name {
  overflow: hidden;
  border-radius: var(--radius-xs);
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 600;
  line-height: 1.35;
  text-decoration: none;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.hot-score {
  flex: none;
  color: var(--color-primary-ink);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.hot-meta-row {
  min-inline-size: 0;
}

.hot-meta {
  display: block;
  overflow: hidden;
  color: var(--text-muted);
  font-size: var(--text-xs);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.bar-track {
  position: relative;
  block-size: 0.5rem;
  border-radius: 999px;
  background: var(--bg-surface-muted);
  overflow: hidden;
}

.bar-fill {
  display: block;
  block-size: 100%;
  border-radius: inherit;
  background: var(--color-primary);
  transition: width 220ms var(--ease-out);
}

.bar-fill.is-muted {
  background: var(--text-muted);
  opacity: 0.55;
}

.category-tabs {
  margin-block: 0.875rem 1rem;
}

/* 细线指标条替代卡片内嵌圆角灰块，消除卡片套卡片嵌套。 */
.metric-strip {
  display: grid;
  margin: 0;
  padding-block: 0.75rem;
  border-block: 1px solid var(--border-subtle);
}

.metric-strip.is-three {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.metric-strip.is-five {
  grid-template-columns: repeat(5, minmax(0, 1fr));
}

.metric-strip div {
  min-inline-size: 0;
  padding-inline: 0.875rem;
}

.metric-strip div:first-child {
  padding-inline-start: 0;
}

.metric-strip div + div {
  border-inline-start: 1px solid var(--border-subtle);
}

.metric-strip dt {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.metric-strip dd {
  margin: 0.25rem 0 0;
  overflow-wrap: break-word;
  color: var(--text-primary);
  font-size: 1.125rem;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.price-summary {
  margin-block-end: 1rem;
}

.panel-metrics {
  margin-block-start: 1rem;
  border-block-end: 0;
  padding-block-end: 0.125rem;
}

.price-list {
  display: grid;
  gap: 0.9rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.price-list li {
  display: grid;
  grid-template-columns: 6.5rem minmax(5rem, 1fr) 5.75rem;
  align-items: center;
  gap: 0.875rem;
}

.price-list li.is-unpriced {
  padding-block-start: 0.75rem;
  border-block-start: 1px solid var(--border-subtle);
}

.price-label {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.price-count {
  display: inline-flex;
  align-items: baseline;
  justify-content: flex-end;
  gap: 0.375rem;
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.price-share {
  min-inline-size: 2.25rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-weight: 500;
  text-align: end;
}

.panel-empty {
  display: flex;
  align-items: center;
  gap: 0.625rem;
  margin-block: 1.25rem 0;
  color: var(--text-muted);
  font-size: var(--text-sm);
}

.panel-retry {
  padding: 0.2rem 0.5rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--color-primary-ink);
  font-size: var(--text-xs);
  font-weight: 600;
  cursor: pointer;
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
  align-items: center;
  gap: 0.5rem;
}

.ai-metric-val {
  font-size: 0.95rem !important;
}

@media (hover: hover) and (pointer: fine) {
  .quick-link.primary-action:hover {
    color: var(--color-on-primary);
  }

  .quick-link.secondary-action:hover {
    color: var(--text-primary);
  }

  .kpi-cell:hover {
    background: var(--bg-surface-muted);
  }

  .kpi-cell:hover strong {
    color: var(--color-primary-ink);
  }

  .panel-more-link:hover,
  .hot-name:hover {
    color: var(--color-primary-ink);
  }

  .recent-edit-link:hover {
    background: var(--color-primary-soft);
    color: var(--color-primary-ink);
  }
}

@media (prefers-reduced-motion: reduce) {
  .bar-fill {
    transition: none;
  }
}

@media (max-width: 64rem) {
  .kpi-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .kpi-strip li:nth-child(3) {
    border-inline-start: 0;
  }

  .kpi-strip li:nth-child(n + 3) {
    border-block-start: 1px solid var(--border-subtle);
  }

  .analytics-grid,
  .recent-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .metric-strip.is-five {
    grid-template-columns: repeat(3, minmax(0, 1fr));
    row-gap: 0.875rem;
  }

  .metric-strip.is-five div:nth-child(4) {
    border-inline-start: 0;
    padding-inline-start: 0;
  }
}

@media (max-width: 36rem) {
  .kpi-strip {
    grid-template-columns: minmax(0, 1fr);
  }

  .kpi-strip li + li {
    border-inline-start: 0;
    border-block-start: 1px solid var(--border-subtle);
  }

  .metric-strip.is-five,
  .metric-strip.is-three:not(.price-summary) {
    grid-template-columns: minmax(0, 1fr);
    row-gap: 0.75rem;
  }

  .metric-strip.is-five div,
  .metric-strip.is-three:not(.price-summary) div {
    padding-inline: 0;
    border-inline-start: 0;
  }

  .price-list li {
    grid-template-columns: 5.5rem minmax(4rem, 1fr) 4.75rem;
    gap: 0.5rem;
  }

  .category-list li {
    grid-template-columns: 5.5rem minmax(4rem, 1fr) 3rem;
    gap: 0.625rem;
  }
}
</style>
