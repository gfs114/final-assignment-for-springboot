<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { UploadFilled } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  deleteKnowledgeDoc,
  getKnowledgeDoc,
  getKnowledgeSummary,
  importKnowledgeDoc,
  listKnowledgeDocs,
  rebuildKnowledgeIndex,
  testKnowledgeSearch,
  toggleKnowledgeDocStatus,
  updateKnowledgeDoc
} from '../../api/admin.js'
import { formatDateTime } from '../../utils/core/format.js'
import ArticleContent from '../article/ArticleContent.vue'

const emit = defineEmits(['changed'])

const CATEGORY_META_MAP = {
  BUYING_GUIDE: { label: '选购指南', type: 'primary' },
  HARDWARE_GLOSSARY: { label: '硬件术语', type: 'success' },
  FAQ: { label: '常见问题', type: 'warning' },
  BRAND_POLICY: { label: '品牌与售后', type: 'info' },
  CUSTOM: { label: '自定义资料', type: 'info' }
}

const SOURCE_META_MAP = {
  knowledge: { label: '自定义知识库', type: 'primary' },
  article: { label: '已发布文章', type: 'success' },
  guide: { label: '站内说明', type: 'info' }
}

const MATCH_META_MAP = {
  HYBRID: { label: '双路命中', type: 'success' },
  VECTOR: { label: '向量语义', type: 'primary' },
  KEYWORD: { label: '关键词命中', type: 'warning' }
}

const QUICK_TEST_QUERIES = [
  '高频 PWM 调光和 LTPO',
  '2000 至 4000 元手机怎么选',
  '显卡显存容量和 TGP 功耗',
  '参数纠错如何提交与审核'
]

const MAX_IMPORT_BYTES = 512 * 1024

const summaryLoading = ref(false)
const listLoading = ref(false)
const rebuilding = ref(false)
const records = ref([])
const total = ref(0)
const togglingIds = reactive({})

const summary = ref({
  totalDocs: 0,
  enabledDocs: 0,
  disabledDocs: 0,
  publishedArticleCount: 0,
  indexedChunkCount: 0,
  ragMode: 'keyword_fallback',
  activeProvider: 'openai',
  indexInitialized: false,
  indexUpdatedAt: null,
  categoryCounts: []
})

const query = reactive({
  pageNum: 1,
  pageSize: 20,
  category: '',
  enabled: '',
  keyword: ''
})

// 召回测试状态
const searchTesting = ref(false)
const searchQuery = ref('')
const searchTopK = ref(5)
const searchResult = ref(null)

// 预览抽屉状态
const previewVisible = ref(false)
const previewDoc = ref(null)

// 编辑弹窗状态
const editorVisible = ref(false)
const editorSubmitting = ref(false)
const editorFormRef = ref(null)
const editingId = ref(null)
const editorForm = reactive({
  title: '',
  category: 'BUYING_GUIDE',
  tags: '',
  content: '',
  enabled: true
})

const editorRules = {
  title: [
    { required: true, message: '请填写文档标题', trigger: 'blur' },
    { max: 150, message: '标题不能超过 150 个字符', trigger: 'blur' }
  ],
  category: [{ required: true, message: '请选择知识分类', trigger: 'change' }],
  tags: [{ max: 255, message: '标签总长度不能超过 255 个字符', trigger: 'blur' }],
  content: [
    { required: true, message: '请填写知识正文内容', trigger: 'blur' },
    { max: 60000, message: '单篇正文不能超过 60000 字', trigger: 'blur' }
  ]
}

// 文件导入弹窗状态
const importVisible = ref(false)
const importSubmitting = ref(false)
const importFormRef = ref(null)
const importFile = ref(null)
const importFileList = ref([])
const importForm = reactive({
  title: '',
  category: 'CUSTOM',
  tags: '',
  enabled: true
})

const importRules = {
  category: [{ required: true, message: '请选择知识分类', trigger: 'change' }],
  title: [{ max: 150, message: '标题不能超过 150 个字符', trigger: 'blur' }],
  tags: [{ max: 255, message: '标签总长度不能超过 255 个字符', trigger: 'blur' }]
}

const narrow = ref(false)
const narrowQuery = window.matchMedia('(max-width: 48rem)')

let listRequest = 0

function formatCategoryMeta(category) {
  return CATEGORY_META_MAP[category] || { label: category || '自定义资料', type: 'info' }
}

function formatSourceMeta(sourceType) {
  return SOURCE_META_MAP[sourceType] || { label: sourceType || '站内资料', type: 'info' }
}

function formatMatchMeta(matchType) {
  return MATCH_META_MAP[matchType] || { label: matchType || '关键词命中', type: 'info' }
}

function formatRagMode(mode) {
  return mode === 'hybrid' ? '混合检索' : '关键词降级'
}

function formatProvider(provider) {
  return provider === 'ollama' ? '本地 Ollama' : '在线 API'
}

const summaryMetrics = computed(() => {
  const totalDocs = Number(summary.value.totalDocs || 0)
  const enabledDocs = Number(summary.value.enabledDocs || 0)
  const chunks = summary.value.indexInitialized
    ? `${Number(summary.value.indexedChunkCount || 0)} 切片`
    : '待构建'
  return [
    { label: '知识文档', value: `${totalDocs} 篇（启用 ${enabledDocs}）` },
    { label: '当前生效索引', value: chunks }
  ]
})

const categoryOptions = computed(() => {
  const countMap = new Map(
    (summary.value.categoryCounts || []).map((item) => [item.category, Number(item.count || 0)])
  )
  return Object.entries(CATEGORY_META_MAP).map(([value, meta]) => {
    const count = countMap.get(value)
    return {
      value,
      label: count != null ? `${meta.label}（${count}）` : meta.label
    }
  })
})

const editorCategoryOptions = Object.entries(CATEGORY_META_MAP).map(([value, meta]) => ({
  value,
  label: meta.label
}))

const editorCharCount = computed(() => (editorForm.content || '').trim().length)

async function loadSummary() {
  summaryLoading.value = true
  try {
    const data = await getKnowledgeSummary()
    if (data) {
      summary.value = {
        totalDocs: Number(data.totalDocs || 0),
        enabledDocs: Number(data.enabledDocs || 0),
        disabledDocs: Number(data.disabledDocs || 0),
        publishedArticleCount: Number(data.publishedArticleCount || 0),
        indexedChunkCount: Number(data.indexedChunkCount || 0),
        ragMode: data.ragMode || 'keyword_fallback',
        activeProvider: data.activeProvider || 'openai',
        indexInitialized: Boolean(data.indexInitialized),
        indexUpdatedAt: data.indexUpdatedAt || null,
        categoryCounts: Array.isArray(data.categoryCounts) ? data.categoryCounts : []
      }
    }
  } finally {
    summaryLoading.value = false
  }
}

async function loadDocs() {
  const reqId = ++listRequest
  listLoading.value = true
  try {
    const enabledParam = query.enabled === '' ? undefined : query.enabled === '1'
    const data = await listKnowledgeDocs({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      category: query.category || undefined,
      enabled: enabledParam,
      keyword: query.keyword.trim() || undefined
    })
    if (reqId !== listRequest) return
    records.value = data?.records || []
    total.value = Number(data?.total) || 0
    query.pageNum = Number(data?.pageNum) || query.pageNum
  } catch {
    if (reqId === listRequest) {
      records.value = []
      total.value = 0
    }
  }
  if (reqId === listRequest) listLoading.value = false
}

function refreshAll() {
  loadSummary()
  loadDocs()
}

function searchDocs() {
  query.pageNum = 1
  loadDocs()
}

function resetFilters() {
  query.category = ''
  query.enabled = ''
  query.keyword = ''
  searchDocs()
}

function changePage(page) {
  if (page === query.pageNum) return
  query.pageNum = page
  loadDocs()
}

function changePageSize(size) {
  query.pageSize = size
  query.pageNum = 1
  loadDocs()
}

async function handleRebuildIndex() {
  if (rebuilding.value) return
  rebuilding.value = true
  try {
    const res = await rebuildKnowledgeIndex()
    const modeLabel = formatRagMode(res?.ragMode)
    const chunks = Number(res?.documentCount || 0)
    const docs = Number(res?.knowledgeDocCount || 0)
    const articles = Number(res?.articleCount || 0)
    const ms = Number(res?.durationMs || 0)
    ElMessage.success(`索引重建完成（${modeLabel}）：共 ${chunks} 个切片（自定义 ${docs} 篇 / 文章 ${articles} 篇），耗时 ${ms}ms`)
    await Promise.allSettled([loadSummary()])
    emit('changed')
  } finally {
    rebuilding.value = false
  }
}

async function runSearchTest(presetQuery) {
  if (typeof presetQuery === 'string') {
    searchQuery.value = presetQuery
  }
  const text = searchQuery.value.trim()
  if (!text) {
    ElMessage.warning('请输入要测试的检索问题或关键词')
    return
  }
  if (searchTesting.value) return
  searchTesting.value = true
  try {
    const data = await testKnowledgeSearch({
      query: text,
      topK: Number(searchTopK.value) || 5
    })
    searchResult.value = data || { hits: [] }
    // 召回测试会触发懒初始化索引，同步刷新概览与父页状态。
    loadSummary()
    emit('changed')
  } finally {
    searchTesting.value = false
  }
}

async function openEditDialog(row) {
  const detail = await getKnowledgeDoc(row.id)
  editingId.value = detail.id
  editorForm.title = detail.title || ''
  editorForm.category = detail.category || 'CUSTOM'
  editorForm.tags = detail.tags || ''
  editorForm.content = detail.content || ''
  editorForm.enabled = Boolean(detail.enabled)
  previewVisible.value = false
  editorVisible.value = true
}

async function submitEditor() {
  if (editorSubmitting.value || !editorFormRef.value || !editingId.value) return
  if (!await editorFormRef.value.validate().catch(() => false)) return
  editorSubmitting.value = true
  try {
    await updateKnowledgeDoc(editingId.value, {
      title: editorForm.title.trim(),
      category: editorForm.category,
      tags: editorForm.tags.trim(),
      content: editorForm.content.trim(),
      enabled: Boolean(editorForm.enabled)
    })
    ElMessage.success('知识文档已更新，索引已自动失效')
    editorVisible.value = false
    await Promise.allSettled([loadSummary(), loadDocs()])
    emit('changed')
  } finally {
    editorSubmitting.value = false
  }
}

function openImportDialog() {
  importFile.value = null
  importFileList.value = []
  importForm.title = ''
  importForm.category = 'CUSTOM'
  importForm.tags = ''
  importForm.enabled = true
  importVisible.value = true
}

function handleImportFileChange(uploadFile, uploadFiles) {
  const raw = uploadFile?.raw
  if (!raw) return
  const lower = (raw.name || '').toLowerCase()
  if (!lower.endsWith('.md') && !lower.endsWith('.markdown') && !lower.endsWith('.txt')) {
    ElMessage.warning('仅支持导入 .md、.markdown 或 .txt 文本文件')
    importFileList.value = []
    importFile.value = null
    return
  }
  if (raw.size > MAX_IMPORT_BYTES) {
    ElMessage.warning('导入文件不能超过 512 KB')
    importFileList.value = []
    importFile.value = null
    return
  }
  importFile.value = raw
  importFileList.value = uploadFiles.slice(-1)
  if (!importForm.title.trim()) {
    importForm.title = raw.name.replace(/\.(md|markdown|txt)$/i, '')
  }
}

function handleImportFileRemove() {
  importFile.value = null
  importFileList.value = []
}

async function submitImport() {
  if (importSubmitting.value || !importFormRef.value) return
  if (!importFile.value) {
    ElMessage.warning('请先选择要导入的 .md 或 .txt 文件')
    return
  }
  if (!await importFormRef.value.validate().catch(() => false)) return
  importSubmitting.value = true
  try {
    await importKnowledgeDoc({
      file: importFile.value,
      category: importForm.category,
      title: importForm.title.trim(),
      tags: importForm.tags.trim(),
      enabled: Boolean(importForm.enabled)
    })
    ElMessage.success('文档已导入知识库，下次检索或重建索引后即生效')
    importVisible.value = false
    query.pageNum = 1
    await Promise.allSettled([loadSummary(), loadDocs()])
    emit('changed')
  } finally {
    importSubmitting.value = false
  }
}

async function handleToggleEnabled(row, nextEnabled) {
  if (togglingIds[row.id]) return
  togglingIds[row.id] = true
  const prev = Boolean(row.enabled)
  row.enabled = nextEnabled
  try {
    await toggleKnowledgeDocStatus(row.id, nextEnabled)
    ElMessage.success(nextEnabled ? '已启用参与 RAG 检索' : '已停用该文档')
    loadSummary()
    emit('changed')
  } catch {
    row.enabled = prev
  }
  togglingIds[row.id] = false
}

async function handleDelete(row) {
  const confirmed = await ElMessageBox.confirm(
    `确认删除知识文档「${row.title}」？删除后将自动移出 RAG 检索范围并记录审计日志。`,
    '确认删除知识文档',
    { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' }
  ).then(() => true, () => false)
  if (!confirmed) return
  await deleteKnowledgeDoc(row.id)
  ElMessage.success('知识文档已删除')
  if (previewDoc.value?.id === row.id) {
    previewVisible.value = false
    previewDoc.value = null
  }
  await Promise.allSettled([loadSummary(), loadDocs()])
  emit('changed')
}

async function openPreview(row) {
  previewDoc.value = await getKnowledgeDoc(row.id)
  previewVisible.value = true
}

function splitTags(rawTags) {
  if (!rawTags) return []
  return rawTags.split(',').map((item) => item.trim()).filter(Boolean)
}

function onNarrowChange(event) {
  narrow.value = event.matches
}

defineExpose({
  refreshAll,
  loadSummary
})

onMounted(() => {
  narrow.value = narrowQuery.matches
  narrowQuery.addEventListener('change', onNarrowChange)
  refreshAll()
})

onBeforeUnmount(() => {
  narrowQuery.removeEventListener('change', onNarrowChange)
})
</script>

<template>
  <div class="admin-knowledge-panel">
    <section class="panel surface-panel" aria-labelledby="kb-summary-title">
      <div class="panel-heading">
        <h2 id="kb-summary-title">知识库概览</h2>
        <div class="panel-actions">
          <button type="button" class="secondary-action compact-action" :disabled="listLoading" @click="refreshAll">
            刷新
          </button>
          <button type="button" class="secondary-action compact-action" @click="openImportDialog">
            导入文档
          </button>
          <button
            type="button"
            class="primary-action compact-action"
            :disabled="rebuilding"
            @click="handleRebuildIndex"
          >
            {{ rebuilding ? '重建中' : '重建索引' }}
          </button>
        </div>
      </div>

      <dl class="metric-strip" v-loading="summaryLoading">
        <div v-for="item in summaryMetrics" :key="item.label">
          <dt>{{ item.label }}</dt>
          <dd>{{ item.value }}</dd>
        </div>
      </dl>
    </section>

    <section class="panel surface-panel" aria-labelledby="kb-search-title">
      <div class="panel-heading">
        <h2 id="kb-search-title">召回测试</h2>
        <div v-if="searchResult" class="search-meta">
          <el-tag size="small" effect="plain" :type="searchResult.ragMode === 'hybrid' ? 'success' : 'warning'">
            {{ formatRagMode(searchResult.ragMode) }}
          </el-tag>
          <span>引擎：{{ formatProvider(searchResult.activeProvider) }}</span>
          <span>索引切片：{{ searchResult.indexedChunkCount }}</span>
          <span>耗时：{{ searchResult.durationMs }} ms</span>
        </div>
      </div>

      <form class="search-test-bar" @submit.prevent="runSearchTest()">
        <el-input
          v-model="searchQuery"
          class="search-test-input"
          clearable
          autocomplete="off"
          aria-label="召回测试检索词"
          @keydown.enter.prevent="runSearchTest()"
        />
        <el-select v-model="searchTopK" class="topk-select" aria-label="返回条数">
          <el-option :value="3" label="Top 3" />
          <el-option :value="5" label="Top 5" />
          <el-option :value="8" label="Top 8" />
        </el-select>
        <button type="submit" class="primary-action" :disabled="searchTesting">
          {{ searchTesting ? '检索中' : '执行召回' }}
        </button>
      </form>

      <div class="quick-queries" role="group" aria-label="示例检索词">
        <button
          v-for="sample in QUICK_TEST_QUERIES"
          :key="sample"
          type="button"
          class="preset-chip"
          @click="runSearchTest(sample)"
        >
          {{ sample }}
        </button>
      </div>

      <div v-if="searchResult" class="hit-results" v-loading="searchTesting">
        <p v-if="!searchResult.hits?.length" class="empty-text">未命中任何知识片段，可调整关键词或检查对应文档是否已启用。</p>
        <ol v-else class="hit-list">
          <li v-for="(hit, idx) in searchResult.hits" :key="`${hit.title}-${idx}`" class="hit-card">
            <div class="hit-head">
              <div class="hit-title-group">
                <span class="hit-rank">#{{ idx + 1 }}</span>
                <strong class="hit-title">{{ hit.title }}</strong>
                <el-tag size="small" effect="plain" :type="formatSourceMeta(hit.sourceType).type">
                  {{ formatSourceMeta(hit.sourceType).label }}
                </el-tag>
                <el-tag size="small" effect="plain" :type="formatMatchMeta(hit.matchType).type">
                  {{ formatMatchMeta(hit.matchType).label }}
                </el-tag>
              </div>
              <span class="hit-score mono-cell">相关性 {{ hit.score }}</span>
            </div>
            <div class="hit-content">
              <ArticleContent :content="hit.content" />
            </div>
          </li>
        </ol>
      </div>
    </section>

    <section class="workbench-sheet" aria-label="知识库文档列表">
      <form class="workbench-toolbar" @submit.prevent="searchDocs">
        <div class="filter-field">
          <label for="kb-filter-category">知识分类</label>
          <el-select
            id="kb-filter-category"
            v-model="query.category"
            :empty-values="[null, undefined]"
            @change="searchDocs"
          >
            <el-option value="" label="全部分类" />
            <el-option v-for="opt in categoryOptions" :key="opt.value" :value="opt.value" :label="opt.label" />
          </el-select>
        </div>

        <div class="filter-field status-field">
          <label for="kb-filter-enabled">索引状态</label>
          <el-select
            id="kb-filter-enabled"
            v-model="query.enabled"
            :empty-values="[null, undefined]"
            @change="searchDocs"
          >
            <el-option value="" label="全部状态" />
            <el-option value="1" label="已启用" />
            <el-option value="0" label="已停用" />
          </el-select>
        </div>

        <div class="filter-field keyword-field">
          <label for="kb-filter-keyword">关键词</label>
          <el-input
            id="kb-filter-keyword"
            v-model="query.keyword"
            clearable
            autocomplete="off"
            @clear="searchDocs"
            @keydown.enter.prevent="searchDocs"
          />
        </div>

        <div class="filter-actions workbench-toolbar-end">
          <button type="submit" class="primary-action">查询</button>
          <button type="button" class="secondary-action" @click="resetFilters">重置</button>
        </div>
      </form>

      <div class="workbench-table-wrap">
        <el-table :data="records" v-loading="listLoading" row-key="id">
          <el-table-column prop="id" label="ID" width="72" />
          <el-table-column label="文档标题" min-width="220">
            <template #default="{ row }">
              <div class="doc-title-cell">
                <button type="button" class="title-link" @click="openPreview(row)">{{ row.title }}</button>
                <span v-if="row.sourceFilename" class="source-file-tag">{{ row.sourceFilename }}</span>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="知识分类" width="116">
            <template #default="{ row }">
              <el-tag :type="formatCategoryMeta(row.category).type" size="small" effect="plain">
                {{ formatCategoryMeta(row.category).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="关键词标签" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">
              <div v-if="splitTags(row.tags).length" class="tag-list">
                <el-tag v-for="tag in splitTags(row.tags).slice(0, 3)" :key="tag" size="small" type="info" effect="plain">
                  {{ tag }}
                </el-tag>
                <span v-if="splitTags(row.tags).length > 3" class="more-tags">+{{ splitTags(row.tags).length - 3 }}</span>
              </div>
              <span v-else class="muted-cell">未设置</span>
            </template>
          </el-table-column>
          <el-table-column label="字数 / 切片" width="128">
            <template #default="{ row }">
              <span class="mono-cell">{{ row.charCount || 0 }} 字 · {{ row.chunkCount || 0 }} 片</span>
            </template>
          </el-table-column>
          <el-table-column label="参与索引" width="96">
            <template #default="{ row }">
              <el-switch
                :model-value="Boolean(row.enabled)"
                :loading="Boolean(togglingIds[row.id])"
                :aria-label="`切换 ${row.title} 索引状态`"
                @change="(val) => handleToggleEnabled(row, Boolean(val))"
              />
            </template>
          </el-table-column>
          <el-table-column label="更新时间" width="166">
            <template #default="{ row }">
              <span class="mono-cell">{{ formatDateTime(row.updatedAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" :fixed="narrow ? false : 'right'">
            <template #default="{ row }">
              <el-button type="primary" link @click="openPreview(row)">预览</el-button>
              <el-button type="primary" link @click="openEditDialog(row)">编辑</el-button>
              <el-button type="danger" link @click="handleDelete(row)">删除</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <span class="empty-text">暂无符合条件的知识文档</span>
          </template>
        </el-table>
      </div>

      <div class="workbench-footer">
        <el-pagination
          :current-page="query.pageNum"
          :page-size="query.pageSize"
          :total="total"
          :page-sizes="[20, 40, 60]"
          :pager-count="5"
          :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
          @current-change="changePage"
          @size-change="changePageSize"
        />
      </div>
    </section>

    <el-drawer v-model="previewVisible" title="知识文档详情" :size="narrow ? '92%' : '36rem'">
      <template v-if="previewDoc">
        <dl class="detail-list">
          <div class="detail-row">
            <dt>文档标题</dt>
            <dd>{{ previewDoc.title }}</dd>
          </div>
          <div class="detail-row">
            <dt>知识分类</dt>
            <dd>{{ formatCategoryMeta(previewDoc.category).label }}</dd>
          </div>
          <div class="detail-row">
            <dt>索引状态</dt>
            <dd>{{ previewDoc.enabled ? '已启用（参与 RAG 检索）' : '已停用' }}</dd>
          </div>
          <div class="detail-row">
            <dt>文档规模</dt>
            <dd class="mono-cell">{{ previewDoc.charCount || 0 }} 字 / 预计 {{ previewDoc.chunkCount || 0 }} 个检索切片</dd>
          </div>
          <div class="detail-row">
            <dt>来源文件</dt>
            <dd>{{ previewDoc.sourceFilename || '后台在线编写' }}</dd>
          </div>
          <div class="detail-row">
            <dt>关键词标签</dt>
            <dd>{{ previewDoc.tags || '未设置' }}</dd>
          </div>
          <div class="detail-row">
            <dt>最后更新</dt>
            <dd>{{ previewDoc.updatedByNickname }} · {{ formatDateTime(previewDoc.updatedAt) }}</dd>
          </div>
          <div class="detail-row is-block">
            <div class="detail-block-head">
              <dt>正文内容</dt>
              <button type="button" class="secondary-action compact-action" @click="openEditDialog(previewDoc)">
                编辑文档
              </button>
            </div>
            <dd class="detail-content-box">
              <ArticleContent :content="previewDoc.content" />
            </dd>
          </div>
        </dl>
      </template>
    </el-drawer>

    <el-dialog
      v-model="editorVisible"
      title="编辑知识文档"
      width="min(46rem, 94vw)"
      destroy-on-close
    >
      <el-form
        ref="editorFormRef"
        :model="editorForm"
        :rules="editorRules"
        label-position="top"
        @submit.prevent="submitEditor"
      >
        <div class="dialog-grid">
          <el-form-item label="文档标题" prop="title" class="span-full">
            <el-input v-model="editorForm.title" maxlength="150" show-word-limit />
          </el-form-item>

          <el-form-item label="知识分类" prop="category">
            <el-select v-model="editorForm.category" style="inline-size: 100%">
              <el-option v-for="opt in editorCategoryOptions" :key="opt.value" :value="opt.value" :label="opt.label" />
            </el-select>
          </el-form-item>

          <el-form-item label="关键词标签（逗号分隔）" prop="tags">
            <el-input v-model="editorForm.tags" maxlength="255" />
          </el-form-item>
        </div>

        <el-form-item prop="content">
          <template #label>
            <div class="content-label-row">
              <span>正文内容（支持 Markdown 二级标题 ## 分节切块）</span>
              <span class="mono-cell muted-cell">{{ editorCharCount }} / 60000 字</span>
            </div>
          </template>
          <el-input
            v-model="editorForm.content"
            type="textarea"
            :rows="12"
          />
        </el-form-item>

        <el-form-item label="参与 RAG 检索索引" prop="enabled">
          <el-switch v-model="editorForm.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>

      <template #footer>
        <div class="dialog-footer">
          <button type="button" class="secondary-action" :disabled="editorSubmitting" @click="editorVisible = false">
            取消
          </button>
          <button type="button" class="primary-action" :disabled="editorSubmitting" @click="submitEditor">
            {{ editorSubmitting ? '保存中' : '保存文档' }}
          </button>
        </div>
      </template>
    </el-dialog>

    <el-dialog v-model="importVisible" title="导入文档" width="min(34rem, 94vw)" destroy-on-close>
      <el-form
        ref="importFormRef"
        :model="importForm"
        :rules="importRules"
        label-position="top"
        @submit.prevent="submitImport"
      >
        <el-form-item label="选择文件（支持 .md / .markdown / .txt，不超过 512 KB）" required>
          <el-upload
            drag
            class="kb-upload"
            accept=".md,.markdown,.txt"
            :auto-upload="false"
            :limit="1"
            :file-list="importFileList"
            :on-change="handleImportFileChange"
            :on-remove="handleImportFileRemove"
          >
            <el-icon class="el-icon--upload"><UploadFilled /></el-icon>
            <div class="el-upload__text">将文件拖到此处，或 <em>点击选择文件</em></div>
          </el-upload>
        </el-form-item>

        <el-form-item label="文档标题（留空时自动提取首行 # 标题或文件名）" prop="title">
          <el-input v-model="importForm.title" maxlength="150" />
        </el-form-item>

        <div class="dialog-grid">
          <el-form-item label="知识分类" prop="category">
            <el-select v-model="importForm.category" style="inline-size: 100%">
              <el-option v-for="opt in editorCategoryOptions" :key="opt.value" :value="opt.value" :label="opt.label" />
            </el-select>
          </el-form-item>

          <el-form-item label="关键词标签（逗号分隔）" prop="tags">
            <el-input v-model="importForm.tags" maxlength="255" />
          </el-form-item>
        </div>

        <el-form-item label="导入后立即参与检索" prop="enabled">
          <el-switch v-model="importForm.enabled" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>

      <template #footer>
        <div class="dialog-footer">
          <button type="button" class="secondary-action" :disabled="importSubmitting" @click="importVisible = false">
            取消
          </button>
          <button type="button" class="primary-action" :disabled="importSubmitting" @click="submitImport">
            {{ importSubmitting ? '导入中' : '确认导入' }}
          </button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-knowledge-panel {
  display: grid;
  gap: 1rem;
  min-inline-size: 0;
}

.panel {
  padding: 1.25rem;
}

.panel-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
}

.panel-heading h2 {
  margin: 0;
  color: var(--text-primary);
  font-size: 1rem;
  font-weight: 700;
  letter-spacing: 0;
}

.panel-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.compact-action {
  min-block-size: 2rem;
  padding: 0 0.75rem;
  font-size: var(--text-xs);
}

.metric-strip {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  margin: 1rem 0 0;
  padding-block: 0.875rem 0.25rem;
  border-block-start: 1px solid var(--border-subtle);
}

.metric-strip div {
  min-inline-size: 0;
  padding-inline: 1rem;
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
  margin: 0.3rem 0 0;
  color: var(--text-primary);
  font-size: 1.0625rem;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  overflow-wrap: anywhere;
}

.search-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.65rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.search-test-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
  margin-block-start: 0.9rem;
}

.search-test-input {
  flex: 1 1 18rem;
}

.topk-select {
  inline-size: 6.25rem;
}

.quick-queries {
  display: flex;
  flex-wrap: wrap;
  gap: 0.45rem;
  margin-block-start: 0.65rem;
}

.preset-chip {
  min-block-size: 1.75rem;
  padding: 0 0.68rem;
  border: 1px solid var(--border-color);
  border-radius: 999px;
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  cursor: pointer;
  transition: border-color 150ms ease, background-color 150ms ease, color 150ms ease;
}

.preset-chip:hover {
  border-color: var(--color-primary);
  background: var(--color-primary-soft);
  color: var(--color-primary);
}

.hit-results {
  margin-block-start: 0.9rem;
  padding-block-start: 0.9rem;
  border-block-start: 1px solid var(--border-subtle);
}

.hit-list {
  display: grid;
  gap: 0.65rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.hit-card {
  padding: 0.8rem 0.9rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface-muted);
}

.hit-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  margin-block-end: 0.5rem;
}

.hit-title-group {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.45rem;
}

.hit-rank {
  color: var(--color-primary);
  font-size: var(--text-xs);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.hit-title {
  color: var(--text-primary);
  font-size: var(--text-sm);
}

.hit-score {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.hit-content {
  margin: 0;
  color: var(--text-secondary);
  font-family: inherit;
  font-size: var(--text-xs);
  line-height: 1.65;
  white-space: pre-wrap;
  word-break: break-word;
}

.filter-field {
  display: grid;
  gap: 0.3rem;
  min-inline-size: 9.5rem;
}

.status-field {
  min-inline-size: 8.5rem;
}

.keyword-field {
  flex: 1 1 14rem;
  max-inline-size: 22rem;
}

.filter-field label {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
}

.filter-field :deep(.el-input__wrapper),
.filter-field :deep(.el-select__wrapper) {
  min-block-size: 2.25rem;
}

.filter-actions {
  display: flex;
  gap: 0.5rem;
}

.doc-title-cell {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 0.15rem;
}

.title-link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 600;
  text-align: start;
  cursor: pointer;
}

.title-link:hover {
  color: var(--color-primary);
}

.source-file-tag {
  color: var(--text-muted);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 0.72rem;
}

.tag-list {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.3rem;
}

.more-tags,
.muted-cell {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.mono-cell {
  font-variant-numeric: tabular-nums;
}

.empty-text {
  margin: 0;
  color: var(--text-muted);
  font-size: var(--text-sm);
}

.detail-list {
  display: grid;
  gap: 0;
  margin: 0;
  border-block-start: 1px solid var(--border-subtle);
}

.detail-row {
  display: grid;
  grid-template-columns: 5.5rem minmax(0, 1fr);
  gap: 0.75rem;
  padding-block: 0.75rem;
  border-block-end: 1px solid var(--border-subtle);
}

.detail-row.is-block {
  grid-template-columns: minmax(0, 1fr);
  gap: 0.6rem;
}

.detail-block-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
}

.detail-row dt {
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-weight: 600;
}

.detail-row dd {
  margin: 0;
  color: var(--text-primary);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.detail-content-box {
  padding: 0.85rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface-muted);
  font-size: var(--text-xs);
  line-height: 1.75;
  white-space: pre-wrap;
}

.dialog-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0 0.85rem;
}

.span-full {
  grid-column: 1 / -1;
}

.content-label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  inline-size: 100%;
  gap: 0.75rem;
}

.kb-upload {
  inline-size: 100%;
}

.kb-upload :deep(.el-upload-dragger) {
  padding: 1.35rem 1rem;
}

.dialog-footer {
  display: flex;
  justify-content: flex-end;
  gap: 0.5rem;
}

@media (max-width: 64rem) {
  .metric-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    row-gap: 0.875rem;
  }

  .metric-strip div:nth-child(odd) {
    padding-inline-start: 0;
    border-inline-start: 0;
  }
}

@media (max-width: 36rem) {
  .metric-strip {
    grid-template-columns: minmax(0, 1fr);
    row-gap: 0.75rem;
  }

  .metric-strip div {
    padding-inline: 0;
    border-inline-start: 0;
  }

  .dialog-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .filter-field,
  .status-field,
  .keyword-field {
    flex: 1 1 100%;
    min-inline-size: 0;
  }
}
</style>
