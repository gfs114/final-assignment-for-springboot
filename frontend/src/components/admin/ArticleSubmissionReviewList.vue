<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import {
  getAdminArticle,
  listArticleReviewLogs,
  listArticles,
  reviewArticle
} from '../../api/admin.js'
import ArticleContent from '../article/ArticleContent.vue'
import { formatRoleLabel, getUserInfo } from '../../utils/core/auth.js'
import {
  ARTICLE_CATEGORY_MAP,
  formatDateTime,
  normalizeAssetUrl
} from '../../utils/core/format.js'

const props = defineProps({
  // review：待审核投稿队列；audit：投稿审核日志
  mode: { type: String, default: 'review' }
})

const loading = ref(false)
const records = ref([])
const total = ref(0)
const query = reactive({ pageNum: 1, pageSize: 15 })

const previewVisible = ref(false)
const previewLoading = ref(false)
const reviewing = ref(false)
const activeArticle = ref(null)
const reviewReason = ref('')
let previewRequest = 0

const isAudit = computed(() => props.mode === 'audit')
const currentUserId = computed(() => getUserInfo()?.userId)

const isOwnSubmission = computed(() => (
  activeArticle.value?.authorId != null && String(activeArticle.value.authorId) === String(currentUserId.value)
))

async function loadData() {
  loading.value = true
  try {
    const data = isAudit.value
      ? await listArticleReviewLogs({ pageNum: query.pageNum, pageSize: query.pageSize })
      : await listArticles({ pageNum: query.pageNum, pageSize: query.pageSize, status: 2 })
    records.value = data?.records || []
    total.value = Number(data?.total) || 0
  } catch {
    records.value = []
    total.value = 0
  }
  loading.value = false
}

async function openReviewDialog(row) {
  if (reviewing.value) return
  const request = ++previewRequest
  previewVisible.value = true
  previewLoading.value = true
  reviewReason.value = ''
  activeArticle.value = null
  try {
    const article = await getAdminArticle(row.id)
    if (request !== previewRequest) return
    if (article?.status !== 2 || !Number.isSafeInteger(article.submissionVersion) || article.submissionVersion < 0) {
      ElMessage.warning('稿件状态或版本已变化，请重新选择')
      previewVisible.value = false
      await loadData()
      return
    }
    activeArticle.value = article
  } catch {
    if (request === previewRequest) previewVisible.value = false
  } finally {
    if (request === previewRequest) previewLoading.value = false
  }
}

async function submitReview(approved) {
  if (!activeArticle.value || reviewing.value) return
  const reason = reviewReason.value.trim()
  if (!approved && !reason) {
    ElMessage.warning('退回稿件时请填写修改意见')
    return
  }
  reviewing.value = true
  try {
    // 只提交本次审阅时看到的版本，避免重新送审后误发未读正文。
    const { id, submissionVersion } = activeArticle.value
    await reviewArticle(id, { approved, reason, submissionVersion })
    ElMessage.success(approved ? '已审核通过并公开上架' : '已退回创作者修改')
    previewVisible.value = false
    if (records.value.length === 1 && query.pageNum > 1) query.pageNum -= 1
    await loadData()
  } catch (error) {
    if (error.response?.status === 409) {
      previewVisible.value = false
      activeArticle.value = null
      await loadData()
    }
  }
  reviewing.value = false
}

function changePage(page) {
  query.pageNum = page
  loadData()
}

onMounted(loadData)
</script>

<template>
  <div class="submission-review-wrap">
    <el-table v-if="!isAudit" :data="records" v-loading="loading" row-key="id">
      <el-table-column label="投稿标题" min-width="260">
        <template #default="{ row }">
          <div class="title-block">
            <strong>{{ row.title }}</strong>
            <span class="meta-line">
              {{ ARTICLE_CATEGORY_MAP[row.category] || row.category }}
              <template v-if="row.relatedDeviceName"> · 关联：{{ row.relatedDeviceName }}</template>
            </span>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="创作者" width="170">
        <template #default="{ row }">
          <div class="author-cell">
            <span>{{ row.authorNickname || `用户 #${row.authorId}` }}</span>
            <el-tag v-if="row.authorRole === 'REVIEWER'" size="small" effect="plain">认证测评人</el-tag>
          </div>
        </template>
      </el-table-column>

      <el-table-column label="提交时间" width="175">
        <template #default="{ row }">{{ formatDateTime(row.submittedAt || row.updatedAt) }}</template>
      </el-table-column>

      <el-table-column label="操作" width="120" fixed="right">
        <template #default="{ row }">
          <button type="button" class="text-action" @click="openReviewDialog(row)">审阅处理</button>
        </template>
      </el-table-column>

      <template #empty>
        <span class="empty-text">当前没有待审核的评测投稿</span>
      </template>
    </el-table>

    <el-table v-else :data="records" v-loading="loading" row-key="logId">
      <el-table-column prop="logId" label="日志 ID" width="90" />
      <el-table-column label="稿件标题" min-width="220" show-overflow-tooltip>
        <template #default="{ row }">{{ row.articleTitle }}</template>
      </el-table-column>
      <el-table-column label="作者" width="130">
        <template #default="{ row }">{{ row.authorNickname }}</template>
      </el-table-column>
      <el-table-column label="审核结论" width="110">
        <template #default="{ row }">
          <el-tag :type="row.action === 'APPROVE' ? 'success' : 'danger'" effect="plain">
            {{ row.action === 'APPROVE' ? '通过发布' : '退回修改' }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column label="审核意见" min-width="200" show-overflow-tooltip>
        <template #default="{ row }">{{ row.reason || '—' }}</template>
      </el-table-column>
      <el-table-column label="审核人" width="120">
        <template #default="{ row }">{{ row.operatorNickname }}</template>
      </el-table-column>
      <el-table-column label="审核时间" width="175">
        <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
      </el-table-column>

      <template #empty>
        <span class="empty-text">暂无投稿审核日志</span>
      </template>
    </el-table>

    <div v-if="total > query.pageSize" class="review-pager">
      <el-pagination
        :current-page="query.pageNum"
        :page-size="query.pageSize"
        :total="total"
        layout="total, prev, pager, next"
        @current-change="changePage"
      />
    </div>

    <el-dialog
      v-model="previewVisible"
      title="审阅创作者投稿"
      width="min(52rem, 94%)"
      destroy-on-close
    >
      <div v-loading="previewLoading" class="review-dialog-body">
        <template v-if="activeArticle">
          <header class="review-article-head">
            <h2>{{ activeArticle.title }}</h2>
            <div class="review-article-meta">
              <span>{{ ARTICLE_CATEGORY_MAP[activeArticle.category] || activeArticle.category }}</span>
              <span>作者：{{ activeArticle.authorNickname || `用户 #${activeArticle.authorId}` }}</span>
              <el-tag v-if="activeArticle.authorRole" size="small" effect="plain">
                {{ formatRoleLabel(activeArticle.authorRole) }}
              </el-tag>
              <span v-if="activeArticle.relatedDeviceName">关联设备：{{ activeArticle.relatedDeviceName }}</span>
            </div>
          </header>

          <p v-if="activeArticle.summary" class="review-summary">{{ activeArticle.summary }}</p>

          <div v-if="activeArticle.coverImage" class="review-cover">
            <img :src="normalizeAssetUrl(activeArticle.coverImage)" :alt="activeArticle.title">
          </div>

          <div class="review-content-box">
            <ArticleContent :content="activeArticle.content" />
          </div>

          <div class="review-decision">
            <label for="article-review-reason">审核意见（退回时必填，通过时选填）</label>
            <el-input
              id="article-review-reason"
              v-model="reviewReason"
              type="textarea"
              :rows="3"
              maxlength="500"
              show-word-limit
              placeholder="填写通过备注或具体的修改建议"
              :disabled="isOwnSubmission"
            />
            <p v-if="isOwnSubmission" class="self-warn">不能审核本人提交的稿件。</p>
          </div>
        </template>
      </div>

      <template #footer>
        <div class="review-footer">
          <button type="button" class="secondary-action" :disabled="reviewing" @click="previewVisible = false">关闭</button>
          <button
            type="button"
            class="secondary-action is-danger-outline"
            :disabled="!activeArticle || reviewing || previewLoading || isOwnSubmission"
            @click="submitReview(false)"
          >{{ reviewing ? '提交中' : '退回修改' }}</button>
          <button
            type="button"
            class="primary-action"
            :disabled="!activeArticle || reviewing || previewLoading || isOwnSubmission"
            @click="submitReview(true)"
          >{{ reviewing ? '处理中' : '通过并发布' }}</button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.submission-review-wrap {
  padding-top: 0.5rem;
}

.title-block {
  display: grid;
  gap: 0.25rem;
}

.title-block strong {
  color: var(--text-primary);
  font-weight: 600;
}

.meta-line {
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.author-cell {
  display: flex;
  align-items: center;
  gap: 0.4rem;
  flex-wrap: wrap;
}

.text-action {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--color-primary-ink);
  font-size: 0.8125rem;
  font-weight: 600;
  cursor: pointer;
}

.text-action:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
}

.text-action:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.empty-text {
  color: var(--text-muted);
}

.review-pager {
  padding-top: 0.875rem;
  display: flex;
  justify-content: flex-end;
}

.review-dialog-body {
  display: grid;
  gap: 1rem;
  min-block-size: 10rem;
}

.review-article-head h2 {
  margin: 0;
  font-size: 1.25rem;
  line-height: 1.35;
  letter-spacing: 0;
}

.review-article-meta {
  margin-top: 0.5rem;
  display: flex;
  align-items: center;
  gap: 0.5rem 0.85rem;
  flex-wrap: wrap;
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.review-summary {
  margin: 0;
  padding: 0.75rem 0.9rem;
  border-radius: 8px;
  background: var(--bg-surface-muted);
  color: var(--text-secondary);
  font-size: 0.875rem;
  line-height: 1.65;
}

.review-cover {
  max-block-size: 16rem;
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid var(--border-subtle);
}

.review-cover img {
  inline-size: 100%;
  max-block-size: 16rem;
  object-fit: cover;
  display: block;
}

.review-content-box {
  max-block-size: 22rem;
  overflow-y: auto;
  padding: 1rem 1.125rem;
  border: 1px solid var(--border-subtle);
  border-radius: 8px;
  background: var(--bg-surface);
}

.review-decision {
  display: grid;
  gap: 0.4rem;
}

.review-decision label {
  font-size: var(--text-xs);
  font-weight: 600;
  color: var(--text-secondary);
}

.self-warn {
  margin: 0;
  font-size: var(--text-xs);
  color: var(--color-danger);
}

.review-footer {
  display: flex;
  justify-content: flex-end;
  gap: 0.5rem;
}
</style>
