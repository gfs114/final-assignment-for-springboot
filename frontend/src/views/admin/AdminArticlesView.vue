<script setup>
import { onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  batchDeleteArticles,
  batchUpdateArticleStatus,
  createArticle,
  deleteArticle,
  getAdminArticle,
  listArticles,
  updateArticle,
  uploadFile
} from '../../api/admin.js'
import { pageDevices } from '../../api/device.js'
import BatchBar from '../../components/admin/BatchBar.vue'
import ArticleContent from '../../components/article/ArticleContent.vue'
import {
  ARTICLE_CATEGORY_MAP,
  ARTICLE_STATUS_MAP,
  DEVICE_KEYWORD_LIMIT,
  formatDateTime,
  normalizeAssetUrl,
  validateImageFile
} from '../../utils/format.js'

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const detailLoading = ref(false)
const saving = ref(false)
const deletingId = ref(null)
const statusChangingId = ref(null)
const batchBusy = ref(false)
const uploading = ref(false)
const dialogVisible = ref(false)
const contentMode = ref('edit')
const editingId = ref(null)
const previewFailed = ref(false)
const tableRef = ref()
const formRef = ref()
const coverFileInput = ref()
const records = ref([])
const selectedRows = ref([])
const total = ref(0)
const deviceOptions = ref([])
const deviceSearching = ref(false)
const narrow = ref(false)
const wide = ref(false)
const narrowQuery = window.matchMedia('(max-width: 48rem)')
const wideQuery = window.matchMedia('(min-width: 75.0625rem)')
const query = reactive({
  pageNum: 1,
  pageSize: 20,
  category: '',
  status: '',
  keyword: ''
})
let detailRequest = 0
let deviceSearchSeq = 0

function emptyArticle() {
  return {
    title: '',
    category: 'review',
    status: 1,
    relatedDeviceId: null,
    coverImage: '',
    summary: '',
    content: ''
  }
}

const form = reactive(emptyArticle())

function validateTitle(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请输入文章标题'))
  else callback()
}

function validateContent(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请输入文章内容'))
  else if (new TextEncoder().encode(value).length > 65535) {
    callback(new Error('正文超过 65535 字节，请缩短内容后再保存'))
  }
  else callback()
}

function validateDeviceId(rule, value, callback) {
  if (value === '' || value === null || value === undefined) callback()
  else if (!Number.isInteger(Number(value)) || Number(value) <= 0) {
    callback(new Error('关联设备 ID 必须为正整数'))
  } else callback()
}

const rules = {
  title: [
    { required: true, validator: validateTitle, trigger: 'blur' },
    { max: 200, message: '标题不能超过 200 个字符', trigger: 'blur' }
  ],
  category: [
    { required: true, message: '请选择分类', trigger: 'change' }
  ],
  relatedDeviceId: [
    { validator: validateDeviceId, trigger: ['blur', 'change'] }
  ],
  coverImage: [
    { max: 255, message: '封面路径不能超过 255 个字符', trigger: 'blur' }
  ],
  summary: [
    { max: 500, message: '摘要不能超过 500 个字符', trigger: 'blur' }
  ],
  content: [
    { required: true, validator: validateContent, trigger: 'blur' }
  ]
}

watch(() => form.coverImage, () => {
  previewFailed.value = false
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
    // 使上一次搜索失效，同时保留已关联设备的显示名称。
    deviceSearching.value = false
    deviceOptions.value = deviceOptions.value.filter(item => item.id === form.relatedDeviceId)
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
    const selected = deviceOptions.value.find((item) => item.id === form.relatedDeviceId)
    deviceOptions.value = selected && !list.some((item) => item.id === selected.id)
      ? [selected, ...list]
      : list
  } finally {
    if (seq === deviceSearchSeq) deviceSearching.value = false
  }
}

function articlePayload(source, status = Number(source.status)) {
  return {
    title: source.title.trim(),
    category: source.category,
    summary: source.summary?.trim() || null,
    coverImage: source.coverImage?.trim() || null,
    content: source.content,
    relatedDeviceId: source.relatedDeviceId === ''
      || source.relatedDeviceId === null
      || source.relatedDeviceId === undefined
      ? null
      : Number(source.relatedDeviceId),
    status
  }
}

let listRequest = 0

async function loadArticles() {
  const request = ++listRequest
  loading.value = true
  try {
    const data = await listArticles({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      category: query.category || undefined,
      status: query.status === '' ? undefined : query.status,
      keyword: query.keyword.trim() || undefined
    })
    if (request !== listRequest) return
    records.value = data?.records || []
    total.value = Number(data?.total) || 0
    query.pageNum = Number(data?.pageNum) || query.pageNum
  } catch {
    if (request === listRequest) {
      records.value = []
      total.value = 0
    }
  }
  if (request === listRequest) loading.value = false
}

function onSelectionChange(rows) {
  selectedRows.value = rows || []
}

function clearSelection() {
  selectedRows.value = []
  tableRef.value?.clearSelection()
}

function search() {
  clearSelection()
  query.pageNum = 1
  loadArticles()
}

function resetFilters() {
  query.category = ''
  query.status = ''
  query.keyword = ''
  search()
}

function changePage(page) {
  if (page === query.pageNum) return
  query.pageNum = page
  loadArticles()
}

function changePageSize(size) {
  query.pageSize = size
  query.pageNum = 1
  loadArticles()
}

function onNarrowChange(event) {
  narrow.value = event.matches
}

function onWideChange(event) {
  wide.value = event.matches
}

function handleContentTabKeydown(event) {
  if (['ArrowLeft', 'ArrowRight'].includes(event.key)) {
    event.preventDefault()
    contentMode.value = contentMode.value === 'edit' ? 'preview' : 'edit'
    document.getElementById(`article-tab-${contentMode.value}`)?.focus()
  } else if (event.key === 'Home') {
    event.preventDefault()
    contentMode.value = 'edit'
    document.getElementById('article-tab-edit')?.focus()
  } else if (event.key === 'End') {
    event.preventDefault()
    contentMode.value = 'preview'
    document.getElementById('article-tab-preview')?.focus()
  }
}

function resetForm() {
  detailRequest += 1
  editingId.value = null
  contentMode.value = 'edit'
  detailLoading.value = false
  uploading.value = false
  previewFailed.value = false
  Object.assign(form, emptyArticle())
  formRef.value?.clearValidate()
}

function openCreate() {
  resetForm()
  dialogVisible.value = true
  searchDevices('')
}

function fillArticleForm(detail) {
  Object.assign(form, {
    title: detail.title || '',
    category: detail.category || 'review',
    status: detail.status ?? 1,
    relatedDeviceId: detail.relatedDeviceId ?? null,
    coverImage: detail.coverImage || '',
    summary: detail.summary || '',
    content: detail.content ?? ''
  })
  if (detail.relatedDevice) {
    mergeDeviceOption(detail.relatedDevice)
  }
}

// 后台只直接管理自建稿。投稿即使暂存、撤回或下架，也不能在这里重新发布。
function canEditDirectly(row) {
  return row.creatorManaged === false && (row.status === 0 || row.status === 1)
}

function canChangeStatus(row, status) {
  return canEditDirectly(row) || (status === 0 && row.status === 1)
}

async function openEdit(row) {
  resetForm()
  editingId.value = row.id
  dialogVisible.value = true
  detailLoading.value = true
  const request = ++detailRequest
  searchDevices('')
  // 使用后台专用详情接口加载编辑数据，避免打开编辑弹窗时递增文章浏览量
  try {
    const detail = await getAdminArticle(row.id)
    if (request !== detailRequest) return
    if (!canEditDirectly(detail)) {
      dialogVisible.value = false
      if (detail.status === 2) router.push('/admin/corrections?section=submissions')
      else ElMessage.warning('创作中心稿件须由作者修改后送审')
      return
    }
    fillArticleForm(detail)
  } catch {
    if (request === detailRequest) dialogVisible.value = false
  } finally {
    if (request === detailRequest) detailLoading.value = false
  }
}

async function handleCoverUpload(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file || !validateImageFile(file) || uploading.value) return
  const session = detailRequest
  uploading.value = true
  try {
    const result = await uploadFile(file)
    if (session !== detailRequest) return
    form.coverImage = result.url
    ElMessage.success('封面图上传成功')
  } finally {
    if (session === detailRequest) uploading.value = false
  }
}

async function saveArticle() {
  if (saving.value || uploading.value) return
  const session = detailRequest
  if (detailLoading.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid || session !== detailRequest) return
  const editing = Boolean(editingId.value)
  saving.value = true
  try {
    const payload = articlePayload(form)
    if (editing) await updateArticle(editingId.value, payload)
    else await createArticle(payload)
    ElMessage.success(editing ? '文章已更新' : '文章已创建')
    // 慢请求只能关闭发起保存的弹窗，保留后来打开的草稿。
    if (session === detailRequest) dialogVisible.value = false
    await loadArticles()
  } finally {
    saving.value = false
  }
}

// 直接调用状态更新接口切换草稿/已发布，避免先拉取前台详情导致浏览量误增
async function toggleStatus(row) {
  const nextStatus = row.status === 1 ? 0 : 1
  if (!canChangeStatus(row, nextStatus) || batchBusy.value || statusChangingId.value !== null) return
  statusChangingId.value = row.id
  try {
    await batchUpdateArticleStatus([row.id], nextStatus)
    clearSelection()
    ElMessage.success(nextStatus === 1 ? '文章已上架' : '文章已下架')
    if (query.status !== '' && records.value.length === 1 && query.pageNum > 1) {
      query.pageNum -= 1
    }
    await loadArticles()
  } finally {
    statusChangingId.value = null
  }
}

async function removeArticle(row) {
  const confirmed = await ElMessageBox.confirm(`确定删除文章“${row.title}”吗？`, '删除文章', {
    confirmButtonText: '删除',
    cancelButtonText: '取消',
    type: 'warning'
  }).then(() => true, () => false)
  if (!confirmed) return
  deletingId.value = row.id
  try {
    await deleteArticle(row.id)
    ElMessage.success('文章已删除')
    clearSelection()
    if (records.value.length === 1 && query.pageNum > 1) query.pageNum -= 1
    await loadArticles()
  } finally {
    deletingId.value = null
  }
}

async function batchChangeStatus(status) {
  if (!selectedRows.value.length || batchBusy.value) return
  if (selectedRows.value.some(row => !canChangeStatus(row, status))) {
    ElMessage.warning('所选稿件须经审核中心发布')
    return
  }
  const ids = selectedRows.value.map((item) => item.id)
  batchBusy.value = true
  try {
    const result = await batchUpdateArticleStatus(ids, status)
    const updatedCount = Number(result?.updatedCount) || 0
    ElMessage.success(`已更新 ${updatedCount} 篇文章`)
    clearSelection()
    await loadArticles()
    if (records.value.length === 0 && query.pageNum > 1) {
      query.pageNum = Math.max(1, Math.min(query.pageNum - 1, Math.ceil(total.value / query.pageSize) || 1))
      await loadArticles()
    }
  } finally {
    batchBusy.value = false
  }
}

async function confirmBatchDelete() {
  if (!selectedRows.value.length || batchBusy.value) return
  const count = selectedRows.value.length
  const titles = selectedRows.value.slice(0, 5).map((item) => item.title).join('、')
  const summary = count > 5 ? `${titles} 等 ${count} 篇` : titles
  const confirmed = await ElMessageBox.confirm(`确定删除以下文章吗？${summary}`, '批量删除文章', {
    confirmButtonText: '删除',
    cancelButtonText: '取消',
    type: 'warning'
  }).then(() => true, () => false)
  if (!confirmed) return
  const ids = selectedRows.value.map((item) => item.id)
  batchBusy.value = true
  try {
    const result = await batchDeleteArticles(ids)
    const deletedCount = Number(result?.deletedCount) || 0
    ElMessage.success(`已删除 ${deletedCount} 篇文章`)
    clearSelection()
    await loadArticles()
    if (records.value.length === 0 && query.pageNum > 1) {
      query.pageNum = Math.max(1, Math.min(query.pageNum - 1, Math.ceil(total.value / query.pageSize) || 1))
      await loadArticles()
    }
  } finally {
    batchBusy.value = false
  }
}

function handleRouteAction() {
  const action = route.query.action
  if (action === 'create') {
    openCreate()
    router.replace({ path: route.path })
  } else if (action === 'edit' && route.query.id) {
    const id = Number(route.query.id)
    if (Number.isInteger(id) && id > 0) {
      openEdit({ id })
    }
    router.replace({ path: route.path })
  }
}

onMounted(() => {
  narrow.value = narrowQuery.matches
  wide.value = wideQuery.matches
  narrowQuery.addEventListener('change', onNarrowChange)
  wideQuery.addEventListener('change', onWideChange)
  loadArticles()
  handleRouteAction()
})

onBeforeUnmount(() => {
  narrowQuery.removeEventListener('change', onNarrowChange)
  wideQuery.removeEventListener('change', onWideChange)
})
</script>

<template>
  <div class="admin-page">
    <section class="workbench-sheet" aria-label="文章列表">
      <form class="workbench-toolbar" @submit.prevent="search">
        <div class="filter-field">
          <label for="article-filter-status">状态</label>
          <el-select
            id="article-filter-status"
            v-model="query.status"
            :empty-values="[null, undefined]"
            placeholder="全部状态"
            @change="search"
          >
            <el-option value="" label="全部状态" />
            <el-option :value="1" label="已发布" />
            <el-option :value="2" label="待审核" />
            <el-option :value="3" label="已退回" />
            <el-option :value="0" label="草稿" />
          </el-select>
        </div>
        <div class="filter-field">
          <label for="article-filter-category">分类</label>
          <el-select
            id="article-filter-category"
            v-model="query.category"
            :empty-values="[null, undefined]"
            placeholder="全部分类"
            @change="search"
          >
            <el-option value="" label="全部分类" />
            <el-option value="review" label="评测" />
            <el-option value="news" label="资讯" />
            <el-option value="guide" label="导购" />
          </el-select>
        </div>
        <div class="filter-field keyword-field">
          <label for="article-filter-keyword">关键词</label>
          <el-input
            id="article-filter-keyword"
            v-model="query.keyword"
            clearable
            autocomplete="off"
            placeholder="文章标题或摘要"
            @clear="search"
            @keydown.enter.prevent="search"
          />
        </div>
        <div class="filter-actions workbench-toolbar-end">
          <button type="submit" class="secondary-action">查询</button>
          <button type="button" class="secondary-action" @click="resetFilters">重置</button>
          <button type="button" class="primary-action" @click="openCreate">新建文章</button>
        </div>
      </form>

      <div v-if="selectedRows.length" class="workbench-batch">
        <BatchBar :count="selectedRows.length" :busy="batchBusy" @clear="clearSelection">
          <button
            type="button"
            class="secondary-action"
            :disabled="batchBusy || !selectedRows.every(canEditDirectly)"
            @click="batchChangeStatus(1)"
          >批量发布</button>
          <button
            type="button"
            class="secondary-action"
            :disabled="batchBusy"
            @click="batchChangeStatus(0)"
          >批量设为草稿</button>
          <button
            type="button"
            class="secondary-action is-danger-outline"
            :disabled="batchBusy"
            @click="confirmBatchDelete"
          >{{ batchBusy ? '处理中…' : '批量删除' }}</button>
        </BatchBar>
      </div>

      <div class="workbench-table-wrap">
      <el-table
        ref="tableRef"
        :data="records"
        v-loading="loading"
        row-key="id"
        @selection-change="onSelectionChange"
      >
        <el-table-column type="selection" width="48" :reserve-selection="true" :selectable="row => canChangeStatus(row, 0)" />
        <el-table-column label="封面" width="90">
          <template #default="{ row }">
            <div class="article-cover">
              <img
                v-if="row.coverImage"
                :src="normalizeAssetUrl(row.coverImage)"
                :alt="`${row.title} 封面`"
                loading="lazy"
                @error="row.coverImage = ''"
              >
              <span v-else>无图</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="标题" min-width="250">
          <template #default="{ row }">
            <div class="article-title">
              <strong>{{ row.title }}</strong>
              <span>ID {{ row.id }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="分类" width="85">
          <template #default="{ row }">
            {{ ARTICLE_CATEGORY_MAP[row.category] || row.category }}
          </template>
        </el-table-column>
        <el-table-column label="作者" min-width="135">
          <template #default="{ row }">
            <span>{{ row.authorNickname || `ID ${row.authorId}` }}</span>
            <el-tag v-if="row.authorRole === 'REVIEWER'" size="small" effect="plain" style="margin-inline-start: 0.35rem">
              认证测评人
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="105">
          <template #default="{ row }">
            <el-tag :type="ARTICLE_STATUS_MAP[row.status]?.tagType || 'info'" effect="plain">
              {{ ARTICLE_STATUS_MAP[row.status]?.label || '草稿' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="关联设备" min-width="140" show-overflow-tooltip>
          <template #default="{ row }">{{ row.relatedDeviceName || row.relatedDeviceId || '无' }}</template>
        </el-table-column>
        <el-table-column prop="viewCount" label="浏览量" width="90" />
        <el-table-column label="创建时间" min-width="170">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="245" :fixed="narrow ? false : 'right'">
          <template #default="{ row }">
            <div class="table-actions">
              <button v-if="canEditDirectly(row)" type="button" class="text-action" @click="openEdit(row)">编辑</button>
              <router-link v-if="row.status === 2" to="/admin/corrections?section=submissions" class="text-action">去审校</router-link>
              <button
                v-if="canChangeStatus(row, row.status === 1 ? 0 : 1)"
                type="button"
                class="text-action"
                :disabled="statusChangingId !== null || batchBusy"
                @click="toggleStatus(row)"
              >
                {{ statusChangingId === row.id ? '处理中' : row.status === 1 ? '下架' : '上架' }}
              </button>
              <router-link
                :to="`/article/${row.id}`"
                class="text-action front-link"
              >
                查看
              </router-link>
              <button
                type="button"
                class="text-action danger-action"
                :disabled="deletingId !== null"
                @click="removeArticle(row)"
              >
                {{ deletingId === row.id ? '删除中' : '删除' }}
              </button>
            </div>
          </template>
        </el-table-column>
        <template #empty>
          <span class="empty-text">暂无文章</span>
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

    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? '编辑文章' : '新建文章'"
      :width="wide ? 'min(72rem, 94%)' : 'min(54rem, 94%)'"
      destroy-on-close
      @closed="resetForm"
    >
      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        class="dialog-form"
        v-loading="detailLoading"
        @submit.prevent="saveArticle"
      >
        <div class="form-grid">
          <el-form-item prop="title" class="span-2">
            <label for="article-title">标题</label>
            <el-input id="article-title" v-model="form.title" autocomplete="off" maxlength="200" />
          </el-form-item>
          <el-form-item prop="category">
            <label for="article-category">分类</label>
            <el-select id="article-category" v-model="form.category">
              <el-option value="review" label="评测" />
              <el-option value="news" label="资讯" />
              <el-option value="guide" label="导购" />
            </el-select>
          </el-form-item>
          <el-form-item prop="status">
            <label for="article-status">状态</label>
            <el-select id="article-status" v-model="form.status">
              <el-option :value="1" label="发布" />
              <el-option :value="0" label="草稿" />
            </el-select>
          </el-form-item>
          <el-form-item prop="relatedDeviceId" class="span-2">
            <label for="article-device-id">关联设备</label>
            <el-select
              id="article-device-id"
              v-model="form.relatedDeviceId"
              filterable
              remote
              clearable
              reserve-keyword
              :loading="deviceSearching"
              :remote-method="searchDevices"
              placeholder="输入设备名称或品牌搜索并关联（可选）"
            >
              <el-option
                v-for="item in deviceOptions"
                :key="item.id"
                :label="`${item.name}（${item.brand}，ID ${item.id}）`"
                :value="item.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item prop="summary" class="span-2">
            <label for="article-summary">摘要</label>
            <el-input
              id="article-summary"
              v-model="form.summary"
              type="textarea"
              autocomplete="off"
              maxlength="500"
              :rows="3"
            />
          </el-form-item>
          <el-form-item prop="coverImage" class="span-2">
            <label for="article-cover-path">封面图路径</label>
            <el-input
              id="article-cover-path"
              v-model="form.coverImage"
              autocomplete="off"
              maxlength="255"
              placeholder="/uploads/yyyy/MM/dd/cover.jpg"
            />
            <div class="upload-row">
              <label class="visually-hidden" for="article-cover-file">上传文章封面图</label>
              <input
                id="article-cover-file"
                ref="coverFileInput"
                class="visually-hidden"
                type="file"
                accept=".jpg,.jpeg,.png,.webp,.svg,image/jpeg,image/png,image/webp,image/svg+xml"
                @change="handleCoverUpload"
              >
              <button
                type="button"
                class="secondary-action"
                :disabled="uploading"
                @click="coverFileInput.click()"
              >
                {{ uploading ? '上传中' : '上传封面图' }}
              </button>
            </div>
            <div v-if="form.coverImage && !previewFailed" class="cover-preview">
              <img
                :src="normalizeAssetUrl(form.coverImage)"
                alt="文章封面预览"
                @error="previewFailed = true"
              >
            </div>
          </el-form-item>
          <el-form-item prop="content" class="span-2">
            <div class="content-label-bar">
              <label for="article-content">正文</label>
              <div
                v-if="!wide"
                class="editor-tabs"
                role="tablist"
                aria-label="正文编辑模式"
                @keydown="handleContentTabKeydown"
              >
                <button
                  id="article-tab-edit"
                  type="button"
                  role="tab"
                  class="editor-tab"
                  :class="{ active: contentMode === 'edit' }"
                  :aria-selected="contentMode === 'edit'"
                  :tabindex="contentMode === 'edit' ? 0 : -1"
                  aria-controls="article-editor-panel"
                  @click="contentMode = 'edit'"
                >编辑</button>
                <button
                  id="article-tab-preview"
                  type="button"
                  role="tab"
                  class="editor-tab"
                  :class="{ active: contentMode === 'preview' }"
                  :aria-selected="contentMode === 'preview'"
                  :tabindex="contentMode === 'preview' ? 0 : -1"
                  aria-controls="article-preview-panel"
                  @click="contentMode = 'preview'"
                >预览</button>
              </div>
            </div>
            <div class="content-workspace" :class="{ split: wide }">
              <div
                v-show="wide || contentMode === 'edit'"
                id="article-editor-panel"
                class="editor-pane"
                :role="wide ? undefined : 'tabpanel'"
                :aria-labelledby="wide ? undefined : 'article-tab-edit'"
              >
                <el-input
                  id="article-content"
                  v-model="form.content"
                  type="textarea"
                  autocomplete="off"
                  :rows="14"
                />
                <p class="format-hint">## 小标题　- 列表　> 引用　![说明](图片地址)</p>
              </div>
              <div
                v-show="wide || contentMode === 'preview'"
                id="article-preview-panel"
                class="preview-pane surface-panel"
                :role="wide ? undefined : 'tabpanel'"
                :aria-labelledby="wide ? undefined : 'article-tab-preview'"
              >
                <ArticleContent v-if="form.content.trim()" :content="form.content" />
                <p v-else class="preview-empty">暂无正文内容</p>
              </div>
            </div>
          </el-form-item>
        </div>
        <div class="dialog-actions">
          <button type="button" class="secondary-action" @click="dialogVisible = false">取消</button>
          <button
            type="submit"
            class="primary-action"
            :disabled="saving || uploading || detailLoading"
          >
            {{ saving ? '保存中' : '保存' }}
          </button>
        </div>
      </el-form>
    </el-dialog>
  </div>
</template>

<style scoped>
.admin-page {
  display: grid;
  gap: 1.25rem;
  min-inline-size: 0;
}

.filter-actions,
.table-actions,
.upload-row,
.dialog-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.workbench-batch {
  padding: 0.75rem 1.25rem;
  border-block-end: 1px solid var(--border-subtle);
  background: var(--bg-surface-muted);
}

.filter-field {
  display: grid;
  flex: 0 1 9.5rem;
  gap: 0.3rem;
  min-inline-size: 7.5rem;
}

.keyword-field {
  flex: 1 1 15rem;
}

.filter-field label,
.dialog-form label {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
}

.filter-field :deep(.el-input__wrapper),
.filter-field :deep(.el-select__wrapper) {
  min-block-size: 2.25rem;
}

.article-cover {
  position: relative;
  display: block;
  inline-size: 4rem;
  aspect-ratio: 4 / 3;
  border-radius: var(--radius-sm);
  overflow: clip;
  background: var(--bg-image-stage);
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.article-cover img {
  position: absolute;
  inset: 0.2rem;
  inline-size: calc(100% - 0.4rem);
  block-size: calc(100% - 0.4rem);
  object-fit: contain;
}

.article-cover span {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
}

.article-title {
  display: grid;
  gap: 0.2rem;
  min-inline-size: 0;
}

.article-title strong {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.article-title span {
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.text-action {
  min-block-size: 2rem;
  padding: 0.25rem 0.35rem;
  border: 0;
  background: transparent;
  color: var(--text-primary);
  font-size: 0.875rem;
  font-weight: 500;
  text-decoration: none;
  transition: color var(--dur-fast) ease, transform var(--dur-press) var(--ease-out);
}

.front-link {
  display: inline-flex;
  align-items: center;
}

.text-action:active {
  transform: scale(0.97);
}

.text-action:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.danger-action {
  color: var(--color-danger);
}

.empty-text {
  color: var(--text-muted);
}

.dialog-form,
.form-grid {
  display: grid;
  gap: 1rem;
}

.form-grid {
  grid-template-columns: repeat(2, minmax(0, 1fr));
}

.span-2 {
  grid-column: 1 / -1;
}

:deep(.el-form-item) {
  margin-block-end: 0;
}

:deep(.el-form-item__content) {
  display: grid;
  gap: 0.4rem;
  min-inline-size: 0;
}

:deep(.el-form-item__error) {
  position: static;
  padding-block-start: 0.125rem;
  line-height: 1.4;
}

:deep(.el-dialog__body) {
  max-block-size: 72dvh;
  overflow: auto;
  scrollbar-gutter: stable;
  overscroll-behavior: contain;
}

.upload-row {
  margin-block-start: 0.25rem;
}

.cover-preview {
  position: relative;
  display: block;
  inline-size: min(100%, 22rem);
  aspect-ratio: 16 / 10;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  overflow: clip;
  background: var(--bg-image-stage);
}

.cover-preview img {
  position: absolute;
  inset: 0.5rem;
  inline-size: calc(100% - 1rem);
  block-size: calc(100% - 1rem);
  object-fit: contain;
}

.batch-danger-btn {
  border-color: var(--color-danger);
  color: var(--color-danger);
}

.content-label-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
}

.editor-tabs {
  display: inline-flex;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface);
  overflow: hidden;
}

.editor-tab {
  min-inline-size: 3.5rem;
  min-block-size: 2rem;
  padding: 0.25rem 0.75rem;
  border: 0;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: var(--text-xs);
  font-weight: 600;
  cursor: pointer;
  transition: background-color var(--dur-fast) ease, color var(--dur-fast) ease;
}

.editor-tab + .editor-tab {
  border-inline-start: 1px solid var(--border-color);
}

.editor-tab.active {
  background: var(--color-selection-surface);
  box-shadow: inset 0 0 0 2px var(--color-selection-ring);
  color: var(--color-selection-strong);
}

.editor-tab:focus-visible,
.text-action:focus-visible,
.batch-danger-btn:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.content-workspace {
  display: grid;
  gap: 0.75rem;
  min-inline-size: 0;
}

.content-workspace.split {
  grid-template-columns: repeat(2, minmax(0, 1fr));
  align-items: stretch;
  gap: 1rem;
}

.editor-pane {
  display: grid;
  align-content: start;
  gap: 0.375rem;
  min-inline-size: 0;
}

.format-hint {
  margin: 0;
  color: var(--text-muted);
  font-size: var(--text-xs);
  line-height: 1.5;
}

.preview-pane {
  min-inline-size: 0;
  min-block-size: 18rem;
  max-block-size: 24rem;
  padding: 1rem;
  overflow: auto;
  overscroll-behavior: contain;
  box-sizing: border-box;
}

.preview-empty {
  margin: 0;
  color: var(--text-muted);
  font-size: var(--text-sm);
  text-align: center;
  padding-block: 3rem;
}

.dialog-actions {
  justify-content: flex-end;
}

:deep(.el-pagination button) {
  transition: transform var(--dur-press) var(--ease-out);
}

:deep(.el-pagination button):active {
  transform: scale(0.97);
}

@media (hover: hover) and (pointer: fine) {
  .text-action:hover:not(:disabled) {
    color: var(--color-primary-ink);
  }

  .danger-action:hover:not(:disabled) {
    color: var(--color-danger-hover);
  }

  .batch-danger-btn:hover:not(:disabled) {
    border-color: var(--color-danger);
    color: var(--color-danger);
  }

  .editor-tab:hover:not(.active) {
    background: var(--bg-surface-muted);
    color: var(--text-primary);
  }
}

@media (max-width: 40rem) {
  .filter-field,
  .keyword-field {
    flex: 1 1 100%;
  }

  .form-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .span-2 {
    grid-column: auto;
  }
}

@media (prefers-reduced-motion: reduce) {
  .text-action,
  :deep(.el-pagination button) {
    transition-property: opacity;
  }

  .text-action:active,
  :deep(.el-pagination button):active {
    transform: none;
  }
}
</style>
