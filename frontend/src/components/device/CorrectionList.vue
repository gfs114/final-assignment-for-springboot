<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Refresh } from '@element-plus/icons-vue'
import {
  pageCorrections, pageReviewLogs, pageReviewQueue, reviewCorrection, withdrawCorrection
} from '../../api/correction.js'
import { correctionLabel } from '../../utils/content/correction.js'
import { formatDateTime } from '../../utils/core/format.js'
import { getToken, getUserInfo } from '../../utils/core/auth.js'

const props = defineProps({ mode: { type: String, default: 'mine' } })
const mine = computed(() => props.mode === 'mine')
const audit = computed(() => props.mode === 'audit')
const labels = { PENDING: '待审核', APPROVED: '已通过', REJECTED: '已驳回', WITHDRAWN: '已撤回' }
const filters = computed(() => audit.value ? ['APPROVED', 'REJECTED'] : Object.keys(labels))
const status = ref(props.mode === 'review' ? 'PENDING' : '')
const rows = ref([])
const page = ref(1)
const total = ref(0)
const size = 10
const loading = ref(false)
const failed = ref(false)
const busy = ref(false)
const session = getToken()
let sequence = 0

// 切换状态或翻页时，旧请求不能覆盖当前筛选结果。
async function load(number = page.value) {
  const seq = ++sequence
  page.value = number
  loading.value = true
  failed.value = false
  try {
    const fetchPage = mine.value ? pageCorrections : audit.value ? pageReviewLogs : pageReviewQueue
    const result = await fetchPage({ pageNum: number, pageSize: size, status: status.value || undefined })
    if (seq !== sequence) return
    if (number > 1 && !result.records.length) return load(Math.max(1, result.pages))
    rows.value = result.records
    total.value = result.total
  } catch {
    if (seq === sequence) failed.value = true
  } finally {
    if (seq === sequence) loading.value = false
  }
}

async function act(ticket, action) {
  if (busy.value) return
  busy.value = true
  try {
    const field = correctionLabel(ticket.fieldKey)
    const target = ticket.deviceName + ' · ' + field
    if (action === 'withdraw') {
      await ElMessageBox.confirm(target, '撤回纠错', { confirmButtonText: '撤回', cancelButtonText: '取消' })
      if (session !== getToken()) return
      await withdrawCorrection(ticket.id)
      ElMessage.success('已撤回')
    } else {
      const approved = action === 'approve'
      const { value } = await ElMessageBox.prompt(target, approved ? '通过纠错' : '驳回纠错', {
        inputType: 'textarea',
        inputPlaceholder: approved ? '审核意见（选填）' : '填写驳回理由',
        inputValidator: (text) => {
          if (!approved && !text?.trim()) return '请填写驳回理由'
          return (text?.length || 0) <= 512 || '审核意见不能超过 512 字'
        },
        confirmButtonText: approved ? '通过并更新设备' : '确认驳回',
        cancelButtonText: '取消'
      })
      if (session !== getToken()) return
      await reviewCorrection(ticket.id, { approved, reason: value?.trim() || '' })
      ElMessage.success(approved ? '已通过并更新设备' : '已驳回')
    }
    await load()
  } catch (error) {
    if (error?.response?.status === 409) await load()
  } finally {
    busy.value = false
  }
}

onMounted(() => load())
</script>

<template>
  <div class="corrections">
    <div class="toolbar">
      <el-select v-model="status" :empty-values="[null, undefined]" aria-label="工单状态"
        :disabled="busy" @change="load(1)">
        <el-option label="全部状态" value="" />
        <el-option v-for="key in filters" :key="key" :label="labels[key]" :value="key" />
      </el-select>
      <span v-if="!failed && !loading" role="status">共 {{ total }} 条</span>
      <el-button :icon="Refresh" :disabled="loading || busy" circle aria-label="刷新工单" @click="load()" />
    </div>
    <div v-loading="loading" class="records">
      <div v-if="failed" class="empty" role="alert">
        加载失败
        <el-button @click="load()">重新加载</el-button>
      </div>
      <p v-else-if="!rows.length && !loading" class="empty">{{ audit ? '暂无审核记录' : '暂无纠错工单' }}</p>
      <article v-for="row in failed ? [] : rows" :key="row.id" class="ticket">
        <div class="line">
          <h3>{{ row.deviceName }}</h3>
          <el-tag :type="({ APPROVED: 'success', REJECTED: 'danger', WITHDRAWN: 'info' })[row.status] || 'warning'">
            {{ labels[row.status] }}
          </el-tag>
        </div>
        <div class="meta">
          <span v-if="audit">日志 #{{ row.logId }}</span>
          <span>工单 #{{ row.id }}</span>
          <span v-if="!mine">提交人 #{{ row.userId }}</span>
          <time>{{ formatDateTime(row.createdAt) }}</time>
        </div>
        <strong>{{ correctionLabel(row.fieldKey) }}</strong>
        <div class="diff">
          <div><span>原值</span><p>{{ row.oldValue || '未填写' }}</p></div>
          <div class="proposal"><span>建议值</span><p>{{ row.newValue }}</p></div>
        </div>
        <p class="note"><b>纠错依据</b>{{ row.evidence }}</p>
        <p v-if="row.reason" class="note"><b>{{ row.status === 'REJECTED' ? '驳回理由' : '审核意见' }}</b>{{ row.reason }}</p>
        <div v-if="row.status !== 'PENDING'" class="meta">
          <span v-if="row.operatorId">审核人 #{{ row.operatorId }}</span>
          <span>{{ row.status === 'WITHDRAWN' ? '撤回时间' : '审核时间' }} {{ formatDateTime(row.updatedAt) }}</span>
        </div>
        <div v-else-if="!audit" class="actions">
          <el-button v-if="mine" :disabled="busy || loading" @click="act(row, 'withdraw')">撤回</el-button>
          <span v-else-if="row.userId === getUserInfo()?.userId">本人提交，需其他管理员审核</span>
          <template v-else>
            <el-button :disabled="busy || loading" @click="act(row, 'reject')">驳回</el-button>
            <el-button type="primary" :disabled="busy || loading" @click="act(row, 'approve')">通过</el-button>
          </template>
        </div>
      </article>
    </div>
    <el-pagination v-if="!failed && total > size" :current-page="page" :page-size="size" :total="total"
      :disabled="busy" :pager-count="5" layout="prev, pager, next" @current-change="load" />
  </div>
</template>

<style scoped>
.corrections {
  color: var(--tech-ink, var(--el-text-color-primary));
  container-type: inline-size;
}
.toolbar, .line, .meta, .actions, .empty {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  flex-wrap: wrap;
}
.toolbar {
  padding-block: 1rem;
  color: var(--tech-ink-2, var(--el-text-color-regular));
  font-size: 0.875rem;
}
.toolbar .el-select {
  width: min(8rem, 50%);
}
.toolbar .el-button {
  margin-inline-start: auto;
}
.records {
  min-height: 8rem;
}
.empty {
  min-height: 8rem;
  justify-content: center;
}
.ticket {
  display: grid;
  gap: 0.875rem;
  padding: clamp(0.875rem, 3cqi, 1.25rem) 0;
  border-top: 1px solid var(--tech-rule, var(--border-subtle));
  background: var(--tech-surface, var(--bg-surface));
  overflow-wrap: anywhere;
  line-height: 1.6;
}
.line {
  justify-content: space-between;
}
.line h3 {
  flex: 1 1 10rem;
  margin: 0;
  color: var(--tech-ink, inherit);
  font-size: 1.0625rem;
  font-weight: 500;
}
.meta, .diff span, .actions span {
  color: var(--tech-ink-2, var(--el-text-color-regular));
  font-size: 0.8125rem;
  font-variant-numeric: tabular-nums;
}
.meta {
  gap: 0.25rem 1rem;
}
.diff {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.625rem;
}
.diff > div {
  border: 1px solid var(--tech-rule, var(--border-subtle));
  background: var(--tech-tile, var(--bg-surface-muted));
  border-radius: 0.625rem;
  padding: 0.65rem 0.875rem;
}
.diff .proposal {
  border-color: var(--tech-rule-strong, var(--border-color));
  background: var(--tech-tile-strong, var(--bg-surface-muted));
  color: var(--tech-ink, var(--text-primary));
}
.ticket p {
  margin: 0;
  white-space: pre-wrap;
}
.note {
  font-size: 0.9375rem;
}
.note b {
  margin-inline-end: 0.75rem;
}
.actions, .el-pagination {
  justify-content: flex-end;
}
.actions :deep(.el-button + .el-button) {
  margin: 0;
}
.el-pagination {
  margin-block: 1rem;
  overflow-x: auto;
}
.toolbar :deep(.el-select__wrapper) {
  min-block-size: 2.5rem;
  border: 1px solid var(--tech-rule, var(--border-subtle));
  border-radius: 0.625rem;
  background: var(--tech-tile, var(--bg-surface-muted));
  box-shadow: none;
}
.toolbar :deep(.el-select__selected-item),
.toolbar :deep(.el-select__placeholder) {
  color: var(--tech-ink, var(--text-primary));
  font-size: 0.8125rem;
}
.toolbar :deep(.el-button) {
  border-color: var(--tech-rule, var(--border-subtle));
  background: var(--tech-surface, var(--bg-surface));
  color: var(--tech-ink, var(--text-primary));
}
.actions :deep(.el-button) {
  border-color: var(--tech-rule, var(--border-subtle));
  border-radius: 999px;
  background: var(--tech-surface, var(--bg-surface));
  color: var(--tech-ink, var(--text-primary));
}
.actions :deep(.el-button--primary) {
  border-color: var(--tech-ink, var(--text-primary));
  background: var(--tech-ink, var(--text-primary));
  color: var(--tech-page, var(--bg-page));
}
@container (width < 34rem) {
  .diff {
    grid-template-columns: 1fr;
  }
}
</style>
