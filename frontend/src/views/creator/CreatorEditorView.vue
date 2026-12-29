<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowLeft, Moon, Picture, Sunny, Upload } from '@element-plus/icons-vue'
import {
  createCreatorArticle,
  getCreatorArticle,
  unpublishCreatorArticle,
  updateCreatorArticle,
  uploadCreatorImage,
  withdrawCreatorArticle
} from '../../api/creator.js'
import { pageDevices } from '../../api/device.js'
import ArticleContent from '../../components/article/ArticleContent.vue'
import { authState, formatRoleLabel } from '../../utils/core/auth.js'
import {
  ARTICLE_CATEGORY_MAP,
  ARTICLE_STATUS_MAP,
  DEVICE_KEYWORD_LIMIT,
  formatPrice,
  normalizeAssetUrl,
  validateCreatorImageFile
} from '../../utils/core/format.js'
import { theme, toggleTheme } from '../../utils/core/theme.js'

const route = useRoute()
const router = useRouter()

const formRef = ref()
const coverInputRef = ref()
const bodyImageInputRef = ref()
const contentInputRef = ref()

const loading = ref(false)
const saving = ref(false)
const submitting = ref(false)
const busyAction = ref('')
const uploadingCover = ref(false)
const uploadingBodyImage = ref(false)
const coverPreviewFailed = ref(false)
const loadError = ref('')
const mobilePane = ref('write')

const articleId = ref(null)
const articleStatus = ref(0)
const reviewReason = ref('')
const authorRole = ref(authState.value.userInfo?.role || 'USER')
const authorNickname = ref(authState.value.userInfo?.nickname || authState.value.userInfo?.username || '创作者')

const deviceOptions = ref([])
const deviceSearching = ref(false)
let deviceSearchSeq = 0
let articleRequest = 0
const lastSavedSnapshot = ref('')

const form = reactive({
  title: '',
  category: 'review',
  relatedDeviceId: null,
  coverImage: '',
  summary: '',
  content: ''
})

const isEditable = computed(() => !articleId.value || articleStatus.value === 0 || articleStatus.value === 3)
const canWrite = computed(() => isEditable.value && !submitting.value && !loading.value && !loadError.value)
const writing = computed(() => saving.value || !!busyAction.value || uploadingCover.value || uploadingBodyImage.value)

const statusBadgeText = computed(() => {
  if (!articleId.value) return '新稿件'
  return ARTICLE_STATUS_MAP[articleStatus.value]?.label || '草稿'
})

const statusBadgeClass = computed(() => {
  if (!articleId.value || articleStatus.value === 0) return 'is-draft'
  if (articleStatus.value === 1) return 'is-pub'
  if (articleStatus.value === 2) return 'is-wait'
  return 'is-rej'
})

const contentBytes = computed(() => new TextEncoder().encode(form.content || '').length)
const contentChars = computed(() => (form.content || '').trim().length)
const readMinutes = computed(() => Math.max(1, Math.ceil(contentChars.value / 400)))
const bytesWarning = computed(() => contentBytes.value > 58000)

const selectedDevice = computed(() => (
  deviceOptions.value.find((item) => item.id === form.relatedDeviceId) || null
))

const previewSpecs = computed(() => {
  const dev = selectedDevice.value
  if (!dev) return []
  const items = []
  if (dev.brand) items.push({ label: '品牌', value: dev.brand })
  if (dev.released) items.push({ label: '发布时间', value: dev.released })
  items.push({ label: '参考价', value: formatPrice(dev.price, dev.priceValue) })
  return items
})

function snapshotForm() {
  return JSON.stringify({
    title: form.title,
    category: form.category,
    relatedDeviceId: form.relatedDeviceId,
    coverImage: form.coverImage,
    summary: form.summary,
    content: form.content
  })
}

const isDirty = computed(() => !loading.value && !loadError.value && isEditable.value
  && snapshotForm() !== lastSavedSnapshot.value)

function validateTitle(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请输入文章标题'))
  else callback()
}

function validateContent(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请输入文章正文'))
  else if (new TextEncoder().encode(value).length > 65535) {
    callback(new Error('正文超过 65535 字节，请适当精简'))
  } else {
    callback()
  }
}

const rules = {
  title: [
    { required: true, validator: validateTitle, trigger: 'blur' },
    { max: 200, message: '标题不能超过 200 个字符', trigger: 'blur' }
  ],
  category: [{ required: true, message: '请选择文章分类', trigger: 'change' }],
  summary: [{ max: 500, message: '摘要不能超过 500 个字符', trigger: 'blur' }],
  coverImage: [{ max: 255, message: '封面路径不能超过 255 个字符', trigger: 'blur' }],
  content: [{ required: true, validator: validateContent, trigger: 'blur' }]
}

watch(() => form.coverImage, () => {
  coverPreviewFailed.value = false
})

function mergeDeviceOption(device) {
  if (!device?.id) return
  if (deviceOptions.value.some((item) => item.id === device.id)) return
  deviceOptions.value = [device, ...deviceOptions.value]
}

async function searchDevices(keyword = '') {
  const seq = ++deviceSearchSeq
  const term = keyword.trim()
  if (term.length > DEVICE_KEYWORD_LIMIT) {
    deviceSearching.value = false
    ElMessage.warning(`搜索关键词不能超过 ${DEVICE_KEYWORD_LIMIT} 个字符`)
    return
  }
  deviceSearching.value = true
  try {
    const data = await pageDevices({
      pageNum: 1,
      pageSize: 20,
      keyword: term || undefined,
      orderBy: 'released',
      isAsc: false
    })
    if (seq !== deviceSearchSeq) return
    const list = data?.records || []
    const current = selectedDevice.value
    deviceOptions.value = current && !list.some((item) => item.id === current.id)
      ? [current, ...list]
      : list
  } finally {
    if (seq === deviceSearchSeq) deviceSearching.value = false
  }
}

async function loadArticleIfNeeded() {
  const request = ++articleRequest
  const rawId = route.params.id
  loading.value = false
  loadError.value = ''
  formRef.value?.clearValidate()
  if (!rawId) {
    articleId.value = null
    articleStatus.value = 0
    reviewReason.value = ''
    form.title = ''
    form.category = 'review'
    form.relatedDeviceId = null
    form.coverImage = ''
    form.summary = ''
    form.content = ''
    lastSavedSnapshot.value = snapshotForm()
    return
  }
  const id = Number(rawId)
  if (!Number.isInteger(id) || id <= 0) {
    loadError.value = '无效的稿件编号'
    return
  }
  loading.value = true
  try {
    const detail = await getCreatorArticle(id)
    if (request !== articleRequest) return
    articleId.value = detail.id
    articleStatus.value = Number(detail.status ?? 0)
    reviewReason.value = detail.reviewReason || ''
    if (detail.authorRole) authorRole.value = detail.authorRole
    if (detail.authorNickname) authorNickname.value = detail.authorNickname
    form.title = detail.title || ''
    form.category = detail.category || 'review'
    form.relatedDeviceId = detail.relatedDeviceId ?? null
    form.coverImage = detail.coverImage || ''
    form.summary = detail.summary || ''
    form.content = detail.content || ''
    if (detail.relatedDevice) {
      mergeDeviceOption(detail.relatedDevice)
    }
    lastSavedSnapshot.value = snapshotForm()
  } catch {
    if (request !== articleRequest) return
    loadError.value = '无法加载该稿件，可能不存在或无访问权限'
  }
  if (request === articleRequest) loading.value = false
}

async function saveArticle(submitNow) {
  if (!canWrite.value || writing.value) return
  saving.value = true
  submitting.value = submitNow
  let destination
  try {
    destination = await persistArticle(submitNow)
  } finally {
    saving.value = false
    submitting.value = false
  }
  if (destination) await router.replace(destination)
}

async function persistArticle(submitNow) {
  const valid = await formRef.value?.validate().catch(() => false)
  if (!valid) {
    mobilePane.value = 'write'
    return
  }
  if (submitNow) {
    const confirmed = await ElMessageBox.confirm('提交审核后将进入管理员审校队列，审核期间不可直接编辑。确认提交吗？', '提交审核', {
      confirmButtonText: '确认提交',
      cancelButtonText: '再检查一下',
      type: 'info'
    }).then(() => true, () => false)
    if (!confirmed) return
  }
  // 草稿请求期间允许继续输入，保存基线只对应这次实际发出的内容。
  const sentSnapshot = snapshotForm()
  const request = articleRequest
  const payload = {
    title: form.title.trim(),
    category: form.category,
    summary: form.summary.trim() || null,
    coverImage: form.coverImage.trim() || null,
    content: form.content,
    relatedDeviceId: form.relatedDeviceId || null,
    submit: submitNow
  }
  const saved = articleId.value
    ? await updateCreatorArticle(articleId.value, payload)
    : await createCreatorArticle(payload)
  if (request !== articleRequest) return
  articleId.value = saved.id
  articleStatus.value = Number(saved.status ?? (submitNow ? 2 : 0))
  reviewReason.value = saved.reviewReason || ''
  lastSavedSnapshot.value = sentSnapshot
  if (isDirty.value) {
    ElMessage.info('已保存提交时的草稿，后续修改尚未保存')
    return
  }
  ElMessage.success(submitNow ? '稿件已提交管理员审核' : '草稿已保存')
  if (submitNow) {
    return '/creator'
  } else if (!route.params.id && saved?.id) {
    return `/creator/editor/${saved.id}`
  }
}

async function handleWithdraw() {
  if (!articleId.value || writing.value || loading.value || loadError.value) return
  const request = articleRequest
  const confirmed = await ElMessageBox.confirm('撤回后稿件将恢复为可编辑草稿，确定撤回吗？', '撤回为草稿', {
    confirmButtonText: '确认撤回',
    cancelButtonText: '取消',
    type: 'warning'
  }).then(() => true, () => false)
  if (!confirmed || request !== articleRequest) return
  busyAction.value = 'withdraw'
  try {
    await withdrawCreatorArticle(articleId.value)
    articleStatus.value = 0
    ElMessage.success('已撤回至草稿箱，现在可继续编辑')
  } finally {
    busyAction.value = ''
  }
}

async function handleUnpublish() {
  if (!articleId.value || writing.value || loading.value || loadError.value) return
  const request = articleRequest
  const confirmed = await ElMessageBox.confirm(
    '已发布稿件不可直接覆盖修改。确认下架并退回草稿箱后，修改完成需重新提交审核。',
    '下架退回草稿',
    {
      confirmButtonText: '确认下架',
      cancelButtonText: '取消',
      type: 'warning'
    }
  ).then(() => true, () => false)
  if (!confirmed || request !== articleRequest) return
  busyAction.value = 'unpublish'
  try {
    await unpublishCreatorArticle(articleId.value)
    articleStatus.value = 0
    ElMessage.success('已下架并退回草稿箱，现在可重新编辑')
  } finally {
    busyAction.value = ''
  }
}

function triggerCoverUpload() {
  if (!canWrite.value || writing.value) return
  coverInputRef.value?.click()
}

async function onCoverFileChange(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file || !canWrite.value || writing.value || !validateCreatorImageFile(file)) return
  uploadingCover.value = true
  try {
    const res = await uploadCreatorImage(file)
    if (res?.url) {
      form.coverImage = res.url
      ElMessage.success('封面上传成功')
    }
  } finally {
    uploadingCover.value = false
  }
}

function triggerBodyImageUpload() {
  if (!canWrite.value || writing.value) return
  bodyImageInputRef.value?.click()
}

async function onBodyImageChange(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file || !canWrite.value || writing.value || !validateCreatorImageFile(file)) return
  uploadingBodyImage.value = true
  try {
    const res = await uploadCreatorImage(file)
    if (res?.url) {
      insertSnippet(`\n![配图说明](${res.url})\n`)
      ElMessage.success('配图已插入正文')
    }
  } finally {
    uploadingBodyImage.value = false
  }
}

// 在光标位置插入轻量 Markdown 结构标记，提升长篇硬件评测排版效率
function insertSnippet(snippet) {
  if (!canWrite.value) return
  const el = contentInputRef.value?.textarea || contentInputRef.value?.$el?.querySelector('textarea')
  if (!el) {
    form.content = `${form.content}${form.content ? '\n' : ''}${snippet}`
    return
  }
  const start = el.selectionStart ?? form.content.length
  const end = el.selectionEnd ?? form.content.length
  form.content = form.content.slice(0, start) + snippet + form.content.slice(end)
  nextTick(() => {
    el.focus()
    const pos = start + snippet.length
    el.setSelectionRange(pos, pos)
  })
}

function goBack() {
  if (window.history.state?.back) {
    router.back()
  } else {
    router.push('/')
  }
}

function onBeforeUnload(event) {
  if (!isDirty.value && !writing.value) return
  event.preventDefault()
  event.returnValue = ''
}

async function confirmLeave() {
  if (writing.value) {
    ElMessage.warning('请等待当前操作完成')
    return false
  }
  if (!isDirty.value) return true
  return ElMessageBox.confirm('当前稿件有尚未保存的修改，确定离开编稿室吗？', '离开提示', {
    confirmButtonText: '放弃修改并离开',
    cancelButtonText: '留在本页',
    type: 'warning'
  }).then(() => true, () => false)
}

onBeforeRouteLeave(confirmLeave)
onBeforeRouteUpdate((to, from) => to.params.id === from.params.id || confirmLeave())

watch(() => route.params.id, (id) => {
  // 新建草稿保存后只补全地址，避免二次回填覆盖刚输入的文字。
  if (id && String(articleId.value) === String(id) && !loading.value && !loadError.value) return
  loadArticleIfNeeded()
})

onMounted(() => {
  window.addEventListener('beforeunload', onBeforeUnload)
  searchDevices('')
  loadArticleIfNeeded()
})

onBeforeUnmount(() => {
  articleRequest++
  window.removeEventListener('beforeunload', onBeforeUnload)
})
</script>

<template>
  <div class="studio-shell" :class="{ 'is-dark': theme === 'dark' }">
    <header class="studio-topbar">
      <div class="topbar-left">
        <button type="button" class="studio-ghost-btn" @click="goBack">
          <el-icon aria-hidden="true"><ArrowLeft /></el-icon>
          <span>创作中心</span>
        </button>
        <span class="studio-status" :class="statusBadgeClass">{{ statusBadgeText }}</span>
        <span class="studio-counter" :class="{ 'is-warn': bytesWarning }">
          {{ contentChars.toLocaleString() }} 字 · {{ (contentBytes / 1024).toFixed(1) }} KB
        </span>
      </div>

      <div class="mobile-switch" role="tablist" aria-label="切换写作或预览">
        <button
          type="button"
          role="tab"
          :aria-selected="mobilePane === 'write'"
          :class="{ active: mobilePane === 'write' }"
          @click="mobilePane = 'write'"
        >写作</button>
        <button
          type="button"
          role="tab"
          :aria-selected="mobilePane === 'preview'"
          :class="{ active: mobilePane === 'preview' }"
          @click="mobilePane = 'preview'"
        >预览</button>
      </div>

      <div class="topbar-right">
        <button
          type="button"
          class="studio-icon-btn"
          :aria-label="theme === 'dark' ? '切换浅色纸面' : '切换深色纸面'"
          @click="toggleTheme"
        >
          <el-icon aria-hidden="true"><Moon v-if="theme === 'light'" /><Sunny v-else /></el-icon>
        </button>

        <template v-if="!loading && !loadError && isEditable">
          <button
            type="button"
            class="studio-secondary-btn"
            :disabled="writing"
            @click="saveArticle(false)"
          >{{ saving ? '保存中' : '保存草稿' }}</button>
          <button
            type="button"
            class="studio-primary-btn"
            :disabled="writing"
            @click="saveArticle(true)"
          >{{ articleStatus === 3 ? '重新提交审核' : '提交审核' }}</button>
        </template>

        <template v-else-if="!loading && !loadError && articleStatus === 2">
          <button
            type="button"
            class="studio-primary-btn"
            :disabled="Boolean(busyAction)"
            @click="handleWithdraw"
          >{{ busyAction === 'withdraw' ? '撤回中' : '撤回为草稿' }}</button>
        </template>

        <template v-else-if="!loading && !loadError && articleStatus === 1">
          <router-link :to="`/article/${articleId}`" class="studio-secondary-btn">查看公开页</router-link>
          <button
            type="button"
            class="studio-primary-btn"
            :disabled="Boolean(busyAction)"
            @click="handleUnpublish"
          >{{ busyAction === 'unpublish' ? '处理中' : '下架退回草稿' }}</button>
        </template>
      </div>
    </header>

    <div v-if="reviewReason && (articleStatus === 3 || articleStatus === 0)" class="studio-banner is-reject" role="status">
      <strong>管理员退回意见：</strong>
      <span>{{ reviewReason }}</span>
    </div>
    <div v-else-if="articleStatus === 2" class="studio-banner is-info" role="status">
      <strong>审核中只读视图：</strong>
      <span>稿件正在等待管理员审校，如需调整内容请先点击右上角「撤回为草稿」。</span>
    </div>
    <div v-else-if="articleStatus === 1" class="studio-banner is-info" role="status">
      <strong>已发布保护：</strong>
      <span>公开文章不可直接覆写，请先点击「下架退回草稿」完成修改后再重新送审。</span>
    </div>

    <div v-if="loadError" class="studio-error">
      <p>{{ loadError }}</p>
      <button type="button" class="studio-secondary-btn" @click="router.push('/creator')">返回创作中心</button>
    </div>

    <div v-else v-loading="loading" class="studio-workspace">
      <section class="write-pane" :class="{ 'mobile-hidden': mobilePane !== 'write' }" aria-label="稿件编辑区">
        <el-form
          ref="formRef"
          :model="form"
          :rules="rules"
          label-position="top"
          :disabled="!canWrite"
          class="studio-form"
        >
          <el-form-item prop="title" class="title-item">
            <el-input
              v-model="form.title"
              maxlength="200"
              placeholder="输入评测或资讯标题"
              class="title-input"
              aria-label="文章标题"
            />
          </el-form-item>

          <div class="meta-grid">
            <el-form-item label="分类" prop="category">
              <el-select v-model="form.category" placeholder="选择分类">
                <el-option value="review" label="评测" />
                <el-option value="news" label="资讯" />
                <el-option value="guide" label="导购" />
              </el-select>
            </el-form-item>

            <el-form-item label="关联设备" prop="relatedDeviceId">
              <el-select
                v-model="form.relatedDeviceId"
                clearable
                filterable
                remote
                reserve-keyword
                :remote-method="searchDevices"
                :loading="deviceSearching"
                placeholder="搜索并绑定硬件机型"
              >
                <el-option
                  v-for="item in deviceOptions"
                  :key="item.id"
                  :value="item.id"
                  :label="`${item.name}${item.released ? ` (${item.released})` : ''}`"
                />
              </el-select>
            </el-form-item>
          </div>

          <el-form-item label="封面图" prop="coverImage">
            <div class="cover-row">
              <el-input
                v-model="form.coverImage"
                clearable
                maxlength="255"
                placeholder="上传封面或填写站内图片路径"
              />
              <input
                ref="coverInputRef"
                type="file"
                accept=".jpg,.jpeg,.png,.webp,image/jpeg,image/png,image/webp"
                class="visually-hidden"
                @change="onCoverFileChange"
              >
              <button
                type="button"
                class="studio-secondary-btn"
                :disabled="!canWrite || writing"
                @click="triggerCoverUpload"
              >
                <el-icon aria-hidden="true"><Upload /></el-icon>
                <span>{{ uploadingCover ? '上传中' : '上传封面' }}</span>
              </button>
            </div>
          </el-form-item>

          <el-form-item label="摘要" prop="summary">
            <el-input
              v-model="form.summary"
              type="textarea"
              :rows="2"
              maxlength="500"
              show-word-limit
              placeholder="简要概括核心测试结论与亮点"
            />
          </el-form-item>

          <el-form-item label="正文" prop="content" class="content-item">
            <div v-if="canWrite" class="md-toolbar" role="toolbar" aria-label="快捷排版工具">
              <button type="button" class="md-btn" @click="insertSnippet('\n## 小节标题\n')">小标题</button>
              <button type="button" class="md-btn" @click="insertSnippet('\n- 核心要点\n')">列表</button>
              <button type="button" class="md-btn" @click="insertSnippet('\n> 实测结论或参数来源\n')">引用</button>
              <input
                ref="bodyImageInputRef"
                type="file"
                accept=".jpg,.jpeg,.png,.webp,image/jpeg,image/png,image/webp"
                class="visually-hidden"
                @change="onBodyImageChange"
              >
              <button
                type="button"
                class="md-btn"
                :disabled="writing"
                @click="triggerBodyImageUpload"
              >
                <el-icon aria-hidden="true"><Picture /></el-icon>
                <span>{{ uploadingBodyImage ? '上传中' : '插入配图' }}</span>
              </button>
            </div>
            <el-input
              ref="contentInputRef"
              v-model="form.content"
              type="textarea"
              :autosize="{ minRows: 16, maxRows: 34 }"
              placeholder="使用空行分段，支持 ## 小标题、- 列表、> 引用与 ![说明](地址) 配图"
              class="content-textarea"
            />
          </el-form-item>
        </el-form>
      </section>

      <section class="preview-pane" :class="{ 'mobile-hidden': mobilePane !== 'preview' }" aria-label="纸面实时预览">
        <article class="paper-sheet">
          <div class="paper-meta">
            <span class="paper-cat">{{ ARTICLE_CATEGORY_MAP[form.category] || '评测' }}</span>
            <span v-if="selectedDevice" class="paper-device-chip">{{ selectedDevice.name }}</span>
            <span class="paper-author">
              {{ authorNickname }}
              <span v-if="authorRole === 'REVIEWER'" class="paper-cert-badge">认证测评人</span>
            </span>
            <span class="paper-time">预计阅读 {{ readMinutes }} 分钟</span>
          </div>

          <h1 class="paper-title">{{ form.title.trim() || '未命名评测稿件' }}</h1>

          <p v-if="form.summary.trim()" class="paper-summary">{{ form.summary.trim() }}</p>

          <div v-if="form.coverImage && !coverPreviewFailed" class="paper-cover">
            <img
              :src="normalizeAssetUrl(form.coverImage)"
              :alt="form.title || '封面预览'"
              @error="coverPreviewFailed = true"
            >
          </div>

          <div v-if="previewSpecs.length" class="paper-spec-strip">
            <div v-for="spec in previewSpecs" :key="spec.label" class="paper-spec-item">
              <span>{{ spec.label }}</span>
              <strong>{{ spec.value }}</strong>
            </div>
          </div>

          <div class="paper-body">
            <ArticleContent v-if="form.content.trim()" :content="form.content" />
            <p v-else class="paper-placeholder">正文实时排版预览将显示在这里。</p>
          </div>
        </article>
      </section>
    </div>
  </div>
</template>

<style scoped>
/* 方向 B（静谧编稿室）：温石白纸面 + 深靛青点缀，深色模式自动切换低反光深石炭纸面 */
.studio-shell {
  --st-ground: #f7f6f2;
  --st-rail: #f1efe8;
  --st-paper: #ffffff;
  --st-border: #e2dfd6;
  --st-border-strong: #cfc9bc;
  --st-ink: #182226;
  --st-ink-secondary: #3a4246;
  --st-muted: #5b6468;
  --st-accent: #1f4e5f;
  --st-accent-hover: #183d4b;
  --st-accent-soft: #eaf2f5;
  --st-warn: #92400e;
  --st-warn-bg: #fef7e0;
  --st-ok: #166534;
  --st-ok-bg: #e6f4ee;
  --st-danger: #a61c1c;
  --st-danger-bg: #fdf1f1;
  --st-danger-border: #f2c6c6;
  --text-primary: var(--st-ink);
  --text-secondary: var(--st-ink-secondary);
  --text-muted: var(--st-muted);
  --color-primary: var(--st-accent);
  --bg-surface-muted: var(--st-rail);
  --el-bg-color: var(--st-paper);
  --el-fill-color-blank: var(--st-paper);
  --el-text-color-regular: var(--st-ink);
  --el-text-color-primary: var(--st-ink);
  --el-text-color-secondary: var(--st-ink-secondary);
  --el-text-color-placeholder: var(--st-muted);
  --el-border-color: var(--st-border);
  --el-border-color-light: var(--st-border);
  block-size: 100dvh;
  overflow: hidden;
  background: var(--st-ground);
  color: var(--st-ink);
  display: flex;
  flex-direction: column;
}

.studio-shell.is-dark {
  --st-ground: #111316;
  --st-rail: #16191e;
  --st-paper: #1b1f25;
  --st-border: #282e37;
  --st-border-strong: #373f4b;
  --st-ink: #eceff4;
  --st-ink-secondary: #c5ccd6;
  --st-muted: #8f98a6;
  --st-accent: #58b8ce;
  --st-accent-hover: #70c6da;
  --st-accent-soft: rgb(88 184 206 / 14%);
  --st-warn: #f5b942;
  --st-warn-bg: rgb(245 185 66 / 14%);
  --st-ok: #4ade80;
  --st-ok-bg: rgb(74 222 128 / 14%);
  --st-danger: #f87171;
  --st-danger-bg: rgb(248 113 113 / 12%);
  --st-danger-border: rgb(248 113 113 / 30%);
}

.studio-topbar {
  position: sticky;
  inset-block-start: 0;
  z-index: 40;
  min-block-size: 3.625rem;
  padding: 0.5rem clamp(0.875rem, 2.5vw, 1.75rem);
  background: var(--st-paper);
  border-bottom: 1px solid var(--st-border);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  flex-wrap: wrap;
}

.topbar-left,
.topbar-right {
  display: inline-flex;
  align-items: center;
  gap: 0.625rem;
  flex-wrap: wrap;
}

.studio-ghost-btn,
.studio-secondary-btn,
.studio-primary-btn,
.studio-icon-btn,
.md-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.35rem;
  border-radius: 7px;
  font-size: 0.8125rem;
  font-weight: 600;
  cursor: pointer;
  text-decoration: none;
  transition: background-color 140ms ease, border-color 140ms ease, transform 120ms cubic-bezier(0.23, 1, 0.32, 1);
}

.studio-ghost-btn {
  min-block-size: 2.125rem;
  padding: 0 0.7rem;
  border: 1px solid transparent;
  background: transparent;
  color: var(--st-ink);
}

.studio-ghost-btn:hover {
  background: var(--st-rail);
}

.studio-icon-btn {
  inline-size: 2.125rem;
  block-size: 2.125rem;
  border: 1px solid var(--st-border);
  background: var(--st-paper);
  color: var(--st-ink-secondary);
}

.studio-icon-btn:hover {
  background: var(--st-rail);
  color: var(--st-ink);
}

.studio-secondary-btn {
  min-block-size: 2.125rem;
  padding: 0 0.9rem;
  border: 1px solid var(--st-border-strong);
  background: var(--st-paper);
  color: var(--st-ink);
}

.studio-secondary-btn:hover:not(:disabled) {
  background: var(--st-rail);
}

.studio-primary-btn {
  min-block-size: 2.125rem;
  padding: 0 1rem;
  border: 1px solid var(--st-accent);
  background: var(--st-accent);
  color: #ffffff;
}

.studio-shell.is-dark .studio-primary-btn {
  color: #09181d;
}

.studio-primary-btn:hover:not(:disabled) {
  background: var(--st-accent-hover);
}

.studio-primary-btn:active:not(:disabled),
.studio-secondary-btn:active:not(:disabled) {
  transform: scale(0.98);
}

.studio-primary-btn:disabled,
.studio-secondary-btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.studio-ghost-btn:focus-visible,
.studio-secondary-btn:focus-visible,
.studio-primary-btn:focus-visible,
.studio-icon-btn:focus-visible,
.md-btn:focus-visible,
.mobile-switch button:focus-visible {
  outline: 2px solid var(--st-accent);
  outline-offset: 2px;
}

.studio-status {
  padding: 0.2rem 0.6rem;
  border-radius: 6px;
  font-size: 0.75rem;
  font-weight: 600;
}

.studio-status.is-draft { background: var(--st-rail); color: var(--st-ink-secondary); }
.studio-status.is-wait { background: var(--st-warn-bg); color: var(--st-warn); }
.studio-status.is-pub { background: var(--st-ok-bg); color: var(--st-ok); }
.studio-status.is-rej { background: var(--st-danger-bg); color: var(--st-danger); }

.studio-counter {
  font-size: 0.75rem;
  color: var(--st-muted);
  font-variant-numeric: tabular-nums;
}

.studio-counter.is-warn {
  color: var(--st-danger);
  font-weight: 600;
}

.mobile-switch {
  display: none;
  padding: 0.18rem;
  border-radius: 8px;
  background: var(--st-rail);
  gap: 0.15rem;
}

.mobile-switch button {
  min-block-size: 1.85rem;
  padding: 0 0.85rem;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--st-muted);
  font-size: 0.8125rem;
  font-weight: 600;
  cursor: pointer;
}

.mobile-switch button.active {
  background: var(--st-paper);
  color: var(--st-ink);
}

.studio-banner {
  padding: 0.65rem clamp(1rem, 2.5vw, 1.75rem);
  font-size: 0.8125rem;
  line-height: 1.5;
  border-bottom: 1px solid var(--st-border);
}

.studio-banner.is-reject {
  background: var(--st-danger-bg);
  border-bottom-color: var(--st-danger-border);
  color: var(--st-danger);
}

.studio-banner.is-info {
  background: var(--st-accent-soft);
  color: var(--text-primary);
}

.studio-error {
  margin: auto;
  padding: 3rem 1.5rem;
  display: grid;
  place-items: center;
  gap: 1rem;
  color: var(--st-muted);
}

/* 双栏编稿室主体：桌面锁定满高且隔离左右滚动链，移动端收敛为单一主滚动区 */
.studio-workspace {
  flex: 1;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  min-block-size: 0;
  overflow: hidden;
}

.write-pane {
  padding: 1.5rem clamp(1rem, 2.5vw, 2rem) 2.5rem;
  background: var(--st-rail);
  border-inline-end: 1px solid var(--st-border);
  min-block-size: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}

.studio-form {
  max-inline-size: 42rem;
  margin-inline: auto;
}

.studio-form :deep(.el-form-item__label) {
  color: var(--st-ink-secondary);
  font-weight: 600;
}

.studio-form :deep(.el-input__count) {
  background: transparent;
  color: var(--st-muted);
}

.title-item :deep(.el-input__wrapper) {
  padding: 0.45rem 0.85rem;
  background: var(--st-paper);
  box-shadow: 0 0 0 1px var(--st-border) inset;
}

.title-item :deep(.el-input__inner) {
  font-size: 1.25rem;
  font-weight: 700;
  letter-spacing: 0;
  color: var(--st-ink);
}

.meta-grid {
  display: grid;
  grid-template-columns: 10rem minmax(0, 1fr);
  gap: 0.875rem;
}

.cover-row {
  inline-size: 100%;
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 0.5rem;
}

.md-toolbar {
  inline-size: 100%;
  display: flex;
  align-items: center;
  gap: 0.4rem;
  flex-wrap: wrap;
  margin-block-end: 0.5rem;
}

.md-btn {
  min-block-size: 1.8rem;
  padding: 0 0.65rem;
  border: 1px solid var(--st-border);
  background: var(--st-paper);
  color: var(--st-ink-secondary);
  font-size: 0.75rem;
}

.md-btn:hover:not(:disabled) {
  border-color: var(--text-primary);
  color: var(--text-primary);
}

.content-textarea :deep(.el-textarea__inner) {
  padding: 0.875rem 1rem;
  background: var(--st-paper);
  color: var(--st-ink);
  font-size: 0.9375rem;
  line-height: 1.85;
  box-shadow: 0 0 0 1px var(--st-border) inset;
}

/* 右侧静谧纸面预览 */
.preview-pane {
  padding: 1.5rem clamp(1rem, 3vw, 2.5rem) 2.5rem;
  background: var(--st-ground);
  min-block-size: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
}

.paper-sheet {
  max-inline-size: 44rem;
  margin-inline: auto;
  padding: clamp(1.5rem, 3vw, 2.5rem);
  background: var(--st-paper);
  border: 1px solid var(--st-border);
  border-radius: 12px;
  display: grid;
  gap: 1.125rem;
}

.paper-meta {
  display: flex;
  align-items: center;
  gap: 0.5rem 0.85rem;
  flex-wrap: wrap;
  font-size: 0.78rem;
  color: var(--st-muted);
}

.paper-cat {
  color: var(--text-primary);
  font-weight: 700;
}

.paper-device-chip {
  padding: 0.15rem 0.55rem;
  border-radius: 5px;
  background: var(--st-accent-soft);
  color: var(--text-primary);
  font-weight: 600;
}

.paper-author {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  color: var(--st-ink-secondary);
  font-weight: 500;
}

.paper-cert-badge {
  padding: 0.08rem 0.42rem;
  border-radius: 4px;
  background: var(--st-accent);
  color: #ffffff;
  font-size: 0.7rem;
  font-weight: 600;
}

.studio-shell.is-dark .paper-cert-badge {
  color: #09181d;
}

.paper-time {
  font-variant-numeric: tabular-nums;
}

.paper-title {
  margin: 0;
  font-size: clamp(1.375rem, 2.3vw, 1.75rem);
  font-weight: 700;
  line-height: 1.38;
  letter-spacing: 0;
  color: var(--st-ink);
  overflow-wrap: break-word;
}

.paper-summary {
  margin: 0;
  padding: 0.85rem 1rem;
  border-radius: 8px;
  background: var(--st-rail);
  color: var(--st-ink-secondary);
  font-size: 0.875rem;
  line-height: 1.7;
}

.paper-cover {
  border-radius: 8px;
  overflow: hidden;
  border: 1px solid var(--st-border);
  background: var(--st-rail);
  aspect-ratio: 16 / 9;
}

.paper-cover img {
  inline-size: 100%;
  block-size: 100%;
  object-fit: cover;
  display: block;
}

.paper-spec-strip {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 0.75rem;
  padding: 0.85rem 1rem;
  border-radius: 8px;
  background: var(--st-rail);
  border: 1px solid var(--st-border);
}

.paper-spec-item {
  display: grid;
  gap: 0.2rem;
}

.paper-spec-item span {
  font-size: 0.75rem;
  color: var(--st-muted);
}

.paper-spec-item strong {
  font-size: 0.875rem;
  color: var(--st-ink);
  font-variant-numeric: tabular-nums;
}

.paper-body {
  padding-top: 0.5rem;
  border-top: 1px solid var(--st-border);
}

.paper-placeholder {
  margin: 0;
  color: var(--st-muted);
  font-size: 0.9rem;
  line-height: 1.8;
}

@media (max-width: 64rem) {
  .studio-shell {
    block-size: auto;
    min-block-size: 100dvh;
    overflow: visible;
  }

  .mobile-switch {
    display: inline-flex;
  }

  .studio-workspace {
    grid-template-columns: 1fr;
    overflow: visible;
  }

  .write-pane {
    border-inline-end: none;
    overflow-y: visible;
  }

  .preview-pane {
    overflow-y: visible;
  }

  .mobile-hidden {
    display: none;
  }
}

@media (max-width: 40rem) {
  .meta-grid {
    grid-template-columns: 1fr;
  }

  .paper-spec-strip {
    grid-template-columns: 1fr;
  }
}

@media (prefers-reduced-motion: reduce) {
  .studio-ghost-btn,
  .studio-secondary-btn,
  .studio-primary-btn,
  .studio-icon-btn,
  .md-btn {
    transition: none;
  }
}
</style>
