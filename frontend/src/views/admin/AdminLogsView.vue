<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { cleanupAdminLogs, getAdminLogSummary, listAdminLogs } from '../../api/admin.js'
import { formatDateTime } from '../../utils/core/format.js'

const MODULE_META_MAP = {
  AI_CONFIG: { label: 'AI 配置', type: 'primary' },
  KNOWLEDGE_DOC: { label: '知识库文档', type: 'primary' },
  ARTICLE_SUBMISSION: { label: '测评投稿', type: 'success' },
  DEVICE_CORRECTION: { label: '参数纠错', type: 'warning' },
  SYSTEM_LOG: { label: '日志运维', type: 'info' }
}

const ACTION_META_MAP = {
  SWITCH_PROVIDER: { label: '切换引擎', type: 'primary' },
  SWITCH_PROVIDER_CONFLICT: { label: '切换冲突回同步', type: 'warning' },
  UPDATE_CONFIG: { label: '更新参数', type: 'info' },
  REBUILD_RAG: { label: '重建知识库', type: 'success' },
  REBUILD_RAG_SUPERSEDED: { label: '旧重建跳过', type: 'warning' },
  CREATE_KNOWLEDGE_DOC: { label: '新增知识文档', type: 'success' },
  UPDATE_KNOWLEDGE_DOC: { label: '更新知识文档', type: 'primary' },
  IMPORT_KNOWLEDGE_DOC: { label: '导入知识文件', type: 'success' },
  TOGGLE_KNOWLEDGE_DOC: { label: '切换索引状态', type: 'info' },
  DELETE_KNOWLEDGE_DOC: { label: '删除知识文档', type: 'danger' },
  APPROVE: { label: '审核通过', type: 'success' },
  APPROVED: { label: '审核通过', type: 'success' },
  REJECT: { label: '审核退回', type: 'danger' },
  REJECTED: { label: '审核驳回', type: 'danger' },
  CLEANUP_LOGS: { label: '清理历史日志', type: 'warning' }
}

const KEEP_DAY_PRESETS = [30, 90, 180, 365]

const loading = ref(false)
const summaryLoading = ref(false)
const records = ref([])
const total = ref(0)
const summary = ref({
  totalCount: 0,
  todayCount: 0,
  activeOperatorCount: 0,
  moduleCounts: [],
  actions: []
})

const detailVisible = ref(false)
const activeLog = ref(null)

const cleanupVisible = ref(false)
const cleanupSubmitting = ref(false)
const cleanupFormRef = ref(null)
const cleanupForm = reactive({ keepDays: 90 })
const cleanupRules = {
  keepDays: [
    { required: true, type: 'number', min: 7, max: 3650, message: '保留天数须在 7 ~ 3650 天之间', trigger: 'change' }
  ]
}

const narrow = ref(false)
const narrowQuery = window.matchMedia('(max-width: 48rem)')

const query = reactive({
  pageNum: 1,
  pageSize: 20,
  targetType: '',
  action: '',
  keyword: '',
  dateRange: []
})

let listRequest = 0

function formatModuleMeta(targetType) {
  return MODULE_META_MAP[targetType] || { label: targetType || '未知模块', type: 'info' }
}

function formatActionMeta(action) {
  return ACTION_META_MAP[action] || { label: action || '未知动作', type: 'info' }
}

const summaryMetrics = computed(() => [
  { label: '累计日志', value: Number(summary.value.totalCount || 0).toLocaleString() },
  { label: '今日操作', value: Number(summary.value.todayCount || 0).toLocaleString() },
  { label: '近 7 日活跃管理员', value: Number(summary.value.activeOperatorCount || 0).toLocaleString() },
  { label: '已记录模块', value: String(summary.value.moduleCounts?.length || 0) }
])

// 合并预置模块与后端实时统计模块，保证空库时筛选项可用且有数据时附带条数。
const moduleOptions = computed(() => {
  const countMap = new Map(
    (summary.value.moduleCounts || []).map((item) => [item.targetType, Number(item.count || 0)])
  )
  const keys = new Set([...Object.keys(MODULE_META_MAP), ...countMap.keys()])
  return Array.from(keys).map((key) => {
    const count = countMap.get(key)
    const base = formatModuleMeta(key).label
    return {
      value: key,
      label: count != null ? `${base}（${count}）` : base
    }
  })
})

const actionOptions = computed(() => {
  const keys = new Set([...(summary.value.actions || []), ...Object.keys(ACTION_META_MAP)])
  return Array.from(keys).map((key) => ({
    value: key,
    label: formatActionMeta(key).label === key ? key : `${formatActionMeta(key).label}（${key}）`
  }))
})

async function loadSummary() {
  summaryLoading.value = true
  try {
    const data = await getAdminLogSummary()
    if (data) {
      summary.value = {
        totalCount: Number(data.totalCount || 0),
        todayCount: Number(data.todayCount || 0),
        activeOperatorCount: Number(data.activeOperatorCount || 0),
        moduleCounts: Array.isArray(data.moduleCounts) ? data.moduleCounts : [],
        actions: Array.isArray(data.actions) ? data.actions : []
      }
    }
  } finally {
    summaryLoading.value = false
  }
}

async function loadLogs() {
  const reqId = ++listRequest
  loading.value = true
  try {
    const [startDate, endDate] = Array.isArray(query.dateRange) ? query.dateRange : []
    const data = await listAdminLogs({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      targetType: query.targetType || undefined,
      action: query.action || undefined,
      keyword: query.keyword.trim() || undefined,
      startDate: startDate || undefined,
      endDate: endDate || undefined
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
  if (reqId === listRequest) loading.value = false
}

function search() {
  query.pageNum = 1
  loadLogs()
}

function resetFilters() {
  query.targetType = ''
  query.action = ''
  query.keyword = ''
  query.dateRange = []
  search()
}

function refreshAll() {
  loadSummary()
  loadLogs()
}

function changePage(page) {
  if (page === query.pageNum) return
  query.pageNum = page
  loadLogs()
}

function changePageSize(size) {
  query.pageSize = size
  query.pageNum = 1
  loadLogs()
}

function openDetail(row) {
  activeLog.value = row
  detailVisible.value = true
}

async function copyReason(text) {
  if (!text) return
  try {
    await navigator.clipboard.writeText(text)
    ElMessage.success('已复制变更详情')
  } catch {
    ElMessage.warning('当前环境不支持自动复制，请手动选择文本')
  }
}

function escapeCsvCell(value) {
  const text = String(value ?? '').replaceAll('"', '""')
  return `"${text}"`
}

// 导出当前筛选页为带 UTF-8 BOM 的 CSV，确保在 Excel 中打开中文不乱码。
function exportCurrentCsv() {
  if (!records.value.length) {
    ElMessage.warning('当前页暂无可导出的日志记录')
    return
  }
  const headers = ['日志 ID', '操作时间', '所属模块', '操作动作', '目标对象', '变更详情', '操作人', '账号']
  const lines = [
    headers.map(escapeCsvCell).join(','),
    ...records.value.map((row) => [
      row.id,
      formatDateTime(row.createdAt),
      formatModuleMeta(row.targetType).label,
      formatActionMeta(row.action).label,
      row.targetSummary || '',
      row.reason || '',
      row.operatorNickname || '管理员',
      row.operatorUsername || ''
    ].map(escapeCsvCell).join(','))
  ]
  const blob = new Blob([`\uFEFF${lines.join('\r\n')}`], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `admin-logs-page${query.pageNum}.csv`
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(url)
}

function openCleanupDialog() {
  cleanupForm.keepDays = 90
  cleanupVisible.value = true
}

async function submitCleanup() {
  if (cleanupSubmitting.value || !cleanupFormRef.value) return
  if (!await cleanupFormRef.value.validate().catch(() => false)) return
  const confirmed = await ElMessageBox.confirm(
    `确认永久清理 ${cleanupForm.keepDays} 天前的历史日志？清理操作本身将被写入审计日志。`,
    '确认清理历史日志',
    { confirmButtonText: '确认清理', cancelButtonText: '取消', type: 'warning' }
  ).then(() => true, () => false)
  if (!confirmed) return

  cleanupSubmitting.value = true
  try {
    const res = await cleanupAdminLogs(Number(cleanupForm.keepDays))
    const count = Number(res?.deletedCount || 0)
    ElMessage.success(count > 0 ? `已清理 ${count} 条历史日志` : '没有早于保留期限的历史日志')
    cleanupVisible.value = false
    query.pageNum = 1
    await Promise.allSettled([loadSummary(), loadLogs()])
  } finally {
    cleanupSubmitting.value = false
  }
}

function onNarrowChange(event) {
  narrow.value = event.matches
}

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
  <div class="admin-logs-page">
    <section class="panel surface-panel" aria-labelledby="logs-summary-title">
      <div class="panel-heading">
        <h2 id="logs-summary-title">日志概览</h2>
        <div class="panel-actions">
          <button type="button" class="secondary-action compact-action" :disabled="loading" @click="refreshAll">
            刷新
          </button>
          <button
            type="button"
            class="secondary-action compact-action"
            :disabled="!records.length"
            @click="exportCurrentCsv"
          >
            导出当前页 CSV
          </button>
          <button type="button" class="secondary-action compact-action" @click="openCleanupDialog">
            清理历史日志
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

    <section class="workbench-sheet" aria-label="操作日志列表">
      <form class="workbench-toolbar" @submit.prevent="search">
        <div class="filter-field">
          <label for="log-filter-module">所属模块</label>
          <el-select
            id="log-filter-module"
            v-model="query.targetType"
            :empty-values="[null, undefined]"
            placeholder="全部模块"
            @change="search"
          >
            <el-option value="" label="全部模块" />
            <el-option v-for="opt in moduleOptions" :key="opt.value" :value="opt.value" :label="opt.label" />
          </el-select>
        </div>

        <div class="filter-field action-field">
          <label for="log-filter-action">操作动作</label>
          <el-select
            id="log-filter-action"
            v-model="query.action"
            :empty-values="[null, undefined]"
            filterable
            placeholder="全部动作"
            @change="search"
          >
            <el-option value="" label="全部动作" />
            <el-option v-for="opt in actionOptions" :key="opt.value" :value="opt.value" :label="opt.label" />
          </el-select>
        </div>

        <div class="filter-field keyword-field">
          <label for="log-filter-keyword">关键词</label>
          <el-input
            id="log-filter-keyword"
            v-model="query.keyword"
            clearable
            autocomplete="off"
            placeholder="操作人、目标对象或变更详情"
            @clear="search"
            @keydown.enter.prevent="search"
          />
        </div>

        <div class="filter-field date-field">
          <label for="log-filter-date">操作日期</label>
          <el-date-picker
            id="log-filter-date"
            v-model="query.dateRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            clearable
            @change="search"
          />
        </div>

        <div class="filter-actions workbench-toolbar-end">
          <button type="submit" class="primary-action">查询</button>
          <button type="button" class="secondary-action" @click="resetFilters">重置</button>
        </div>
      </form>

      <div class="workbench-table-wrap">
        <el-table :data="records" v-loading="loading" row-key="id">
          <el-table-column prop="id" label="ID" width="76" />
          <el-table-column label="操作时间" width="168">
            <template #default="{ row }">
              <span class="mono-cell">{{ formatDateTime(row.createdAt) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="所属模块" width="112">
            <template #default="{ row }">
              <el-tag :type="formatModuleMeta(row.targetType).type" size="small" effect="plain">
                {{ formatModuleMeta(row.targetType).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作动作" width="136">
            <template #default="{ row }">
              <el-tag :type="formatActionMeta(row.action).type" size="small" effect="plain">
                {{ formatActionMeta(row.action).label }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="targetSummary" label="目标对象" min-width="170" show-overflow-tooltip />
          <el-table-column prop="reason" label="变更详情" min-width="240" show-overflow-tooltip>
            <template #default="{ row }">
              {{ row.reason || '无变更备注' }}
            </template>
          </el-table-column>
          <el-table-column label="操作人" min-width="120" show-overflow-tooltip>
            <template #default="{ row }">
              {{ row.operatorNickname || row.operatorUsername || '管理员' }}
            </template>
          </el-table-column>
          <el-table-column label="操作" width="84" :fixed="narrow ? false : 'right'">
            <template #default="{ row }">
              <el-button type="primary" link @click="openDetail(row)">详情</el-button>
            </template>
          </el-table-column>
          <template #empty>
            <span class="empty-text">暂无符合条件的操作日志</span>
          </template>
        </el-table>
      </div>

      <div class="workbench-footer">
        <el-pagination
          :current-page="query.pageNum"
          :page-size="query.pageSize"
          :total="total"
          :page-sizes="[20, 40, 60, 100]"
          :pager-count="5"
          :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
          @current-change="changePage"
          @size-change="changePageSize"
        />
      </div>
    </section>

    <el-drawer v-model="detailVisible" title="日志详情" :size="narrow ? '92%' : '30rem'">
      <dl v-if="activeLog" class="detail-list">
        <div class="detail-row">
          <dt>日志 ID</dt>
          <dd class="mono-cell">#{{ activeLog.id }}</dd>
        </div>
        <div class="detail-row">
          <dt>操作时间</dt>
          <dd class="mono-cell">{{ formatDateTime(activeLog.createdAt) }}</dd>
        </div>
        <div class="detail-row">
          <dt>操作人</dt>
          <dd>{{ activeLog.operatorNickname }}（{{ activeLog.operatorUsername }}，ID: {{ activeLog.operatorId }}）</dd>
        </div>
        <div class="detail-row">
          <dt>所属模块</dt>
          <dd>{{ formatModuleMeta(activeLog.targetType).label }}（{{ activeLog.targetType }}）</dd>
        </div>
        <div class="detail-row">
          <dt>操作动作</dt>
          <dd>{{ formatActionMeta(activeLog.action).label }}（{{ activeLog.action }}）</dd>
        </div>
        <div class="detail-row">
          <dt>目标对象</dt>
          <dd>{{ activeLog.targetSummary }}（目标 ID: {{ activeLog.targetId }}）</dd>
        </div>
        <div class="detail-row is-block">
          <div class="detail-block-head">
            <dt>变更详情</dt>
            <button
              v-if="activeLog.reason"
              type="button"
              class="secondary-action compact-action"
              @click="copyReason(activeLog.reason)"
            >
              复制内容
            </button>
          </div>
          <dd class="detail-reason-box">{{ activeLog.reason || '无变更备注' }}</dd>
        </div>
      </dl>
    </el-drawer>

    <el-dialog v-model="cleanupVisible" title="清理历史日志" width="min(26rem, 92vw)" destroy-on-close>
      <el-form
        ref="cleanupFormRef"
        :model="cleanupForm"
        :rules="cleanupRules"
        label-position="top"
        @submit.prevent="submitCleanup"
      >
        <el-form-item label="保留最近天数（7 ~ 3650 天）" prop="keepDays">
          <el-input-number
            v-model="cleanupForm.keepDays"
            :min="7"
            :max="3650"
            :step="1"
            controls-position="right"
            style="inline-size: 100%"
          />
        </el-form-item>
        <div class="preset-days" role="group" aria-label="快捷保留天数">
          <button
            v-for="days in KEEP_DAY_PRESETS"
            :key="days"
            type="button"
            class="preset-chip"
            :class="{ 'is-selected': cleanupForm.keepDays === days }"
            @click="cleanupForm.keepDays = days"
          >
            保留 {{ days }} 天
          </button>
        </div>
      </el-form>
      <template #footer>
        <div class="dialog-footer">
          <button type="button" class="secondary-action" :disabled="cleanupSubmitting" @click="cleanupVisible = false">
            取消
          </button>
          <button type="button" class="primary-action" :disabled="cleanupSubmitting" @click="submitCleanup">
            {{ cleanupSubmitting ? '清理中' : '执行清理' }}
          </button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-logs-page {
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
  padding: 0 0.7rem;
  font-size: var(--text-xs);
}

.metric-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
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
  font-size: 1.125rem;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.filter-field {
  display: grid;
  gap: 0.3rem;
  min-inline-size: 9.5rem;
}

.action-field {
  min-inline-size: 11.5rem;
}

.keyword-field {
  flex: 1 1 13rem;
  max-inline-size: 20rem;
}

.date-field {
  min-inline-size: 15.5rem;
}

.filter-field label {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
}

.filter-field :deep(.el-input__wrapper),
.filter-field :deep(.el-select__wrapper),
.filter-field :deep(.el-date-editor) {
  min-block-size: 2.25rem;
}

.filter-actions {
  display: flex;
  gap: 0.5rem;
}

.mono-cell {
  font-variant-numeric: tabular-nums;
}

.empty-text {
  color: var(--text-muted);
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

.detail-reason-box {
  padding: 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface-muted);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: var(--text-xs);
  line-height: 1.65;
  white-space: pre-wrap;
}

.preset-days {
  display: flex;
  flex-wrap: wrap;
  gap: 0.45rem;
}

.preset-chip {
  min-block-size: 1.85rem;
  padding: 0 0.7rem;
  border: 1px solid var(--border-color);
  border-radius: 999px;
  background: var(--bg-surface);
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 500;
  transition: border-color 150ms ease, background-color 150ms ease, color 150ms ease;
}

.preset-chip.is-selected {
  border-color: var(--color-primary);
  background: var(--color-primary-soft);
  color: var(--color-primary);
  font-weight: 600;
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

  .filter-field,
  .action-field,
  .keyword-field,
  .date-field {
    flex: 1 1 100%;
    min-inline-size: 0;
  }
}
</style>
