<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createBrand,
  deleteBrand,
  listAllBrands,
  listBrands,
  updateBrand,
  uploadFile
} from '../../api/admin.js'
import { BRAND_RELATION_MAP, normalizeAssetUrl, validateImageFile } from '../../utils/format.js'

const route = useRoute()
const router = useRouter()
const loading = ref(false)
const saving = ref(false)
const deletingId = ref(null)
const uploading = ref(false)
const dialogVisible = ref(false)
const editingId = ref(null)
const previewFailed = ref(false)
const formRef = ref()
const logoFileInput = ref()
const records = ref([])
const allBrands = ref(null)
const loadingBrands = ref(false)
const brandsByName = computed(() => new Map((allBrands.value || []).map(item => [item.name, item])))
const total = ref(0)
const narrow = ref(false)
const narrowQuery = window.matchMedia('(max-width: 48rem)')
const query = reactive({
  pageNum: 1,
  pageSize: 20,
  keyword: ''
})

function emptyBrand() {
  return {
    name: '',
    parentName: '',
    rootName: '',
    level: 1,
    relationType: 'independent',
    relationNote: '',
    effectiveFrom: '',
    effectiveTo: '',
    logo: '',
    sortOrder: 0
  }
}

const form = reactive(emptyBrand())

function validateName(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请输入品牌名称'))
  else callback()
}

// 从父品牌逐级向上找，改名时也要通过原记录 ID 识别自身和下属品牌。
function validateParent(rule, value, callback) {
  const parentName = value?.trim()
  if (!parentName || !allBrands.value) return callback()
  const name = form.name.trim()
  const visited = new Set()
  let current = parentName
  while (current) {
    const brand = brandsByName.value.get(current)
    if (current === name || (editingId.value && brand?.id === editingId.value)) {
      return callback(new Error(current === parentName ? '父品牌不能是品牌自身' : '父子品牌不能形成循环引用'))
    }
    if (!brand) return callback(new Error(current === parentName ? '指定的父品牌不存在' : '上级品牌不存在，请先检查品牌层级'))
    if (visited.has(current)) return callback(new Error('上级品牌存在循环引用'))
    visited.add(current)
    current = brand.parentName
  }
  callback()
}

function validateLevel(rule, value, callback) {
  // 父品牌尚未匹配时由父品牌字段提示，避免同时报层级错误。
  if (value === '') return callback()
  const level = Number(value)
  if (!Number.isInteger(level) || level < 1 || level > 3) {
    callback(new Error('品牌最多支持三级'))
  } else if (editingId.value && allBrands.value) {
    // 移动品牌时整棵子树会一起移动，最深的后代也不能超过三级。
    const original = allBrands.value.find(item => item.id === editingId.value)
    if (!original) return callback(new Error('当前品牌不存在，请刷新列表'))
    const children = allBrands.value.filter(item => item.parentName === original.name)
    const height = children.some(child => allBrands.value.some(item => item.parentName === child.name))
      ? 2 : children.length ? 1 : 0
    if (level + height > 3) callback(new Error('移动后下属品牌会超过三级'))
    else callback()
  } else callback()
}

function validateSortOrder(rule, value, callback) {
  const order = Number(value)
  if (!Number.isInteger(order)) callback(new Error('排序必须为整数'))
  else if (order < -2147483648 || order > 2147483647) callback(new Error('排序须在 -2147483648 至 2147483647 之间'))
  else callback()
}

function validateWindow(rule, value, callback) {
  if (value && !/^\d{4}-(0[1-9]|1[0-2])$/.test(value)) {
    callback(new Error('请填写正确的年月'))
  } else if (form.effectiveFrom && form.effectiveTo && form.effectiveFrom > form.effectiveTo) {
    callback(new Error('生效结束时间不能早于开始时间'))
  } else callback()
}

const rules = {
  effectiveFrom: [{ validator: validateWindow, trigger: 'change' }],
  effectiveTo: [{ validator: validateWindow, trigger: 'change' }],
  name: [
    { required: true, validator: validateName, trigger: 'blur' },
    { max: 64, message: '品牌名称不能超过 64 个字符', trigger: 'blur' }
  ],
  parentName: [
    { max: 64, message: '父品牌不能超过 64 个字符', trigger: 'blur' },
    { validator: validateParent, trigger: 'blur' }
  ],
  rootName: [
    { max: 64, message: '根品牌不能超过 64 个字符', trigger: 'blur' }
  ],
  level: [
    { required: true, validator: validateLevel, trigger: ['blur', 'change'] }
  ],
  sortOrder: [
    { validator: validateSortOrder, trigger: ['blur', 'change'] }
  ],
  relationType: [
    { max: 32, message: '关系类型不能超过 32 个字符', trigger: 'blur' }
  ],
  relationNote: [
    { max: 255, message: '关系说明不能超过 255 个字符', trigger: 'blur' }
  ],
  logo: [
    { max: 255, message: 'Logo 路径不能超过 255 个字符', trigger: 'blur' }
  ]
}

// 父品牌可能在其他分页中，只有完整列表能确定根品牌和层级。
const derivedHierarchy = computed(() => {
  const brandName = form.name.trim()
  const parentName = form.parentName.trim()
  if (!parentName) {
    return { rootName: brandName, level: 1 }
  }
  const parent = brandsByName.value.get(parentName)
  if (!parent) return { rootName: '', level: '' }
  return {
    rootName: parent.rootName || parent.name || parentName,
    level: (Number(parent.level) || 1) + 1
  }
})

watch(derivedHierarchy, ({ rootName, level }) => {
  form.rootName = rootName
  form.level = level
}, { immediate: true })

watch(() => form.logo, () => {
  previewFailed.value = false
})

function formatPeriod(row) {
  if (!row.effectiveFrom && !row.effectiveTo) return '长期有效'
  if (row.effectiveFrom && !row.effectiveTo) return `${row.effectiveFrom} 起`
  if (!row.effectiveFrom && row.effectiveTo) return `截至 ${row.effectiveTo}`
  return `${row.effectiveFrom} 至 ${row.effectiveTo}`
}

let listRequest = 0

async function loadBrands() {
  const request = ++listRequest
  loading.value = true
  try {
    const data = await listBrands({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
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
  } finally {
    if (request === listRequest) loading.value = false
  }
}

function search() {
  query.pageNum = 1
  loadBrands()
}

function resetFilters() {
  query.keyword = ''
  search()
}

function changePage(page) {
  if (page === query.pageNum) return
  query.pageNum = page
  loadBrands()
}

function changePageSize(size) {
  query.pageSize = size
  query.pageNum = 1
  loadBrands()
}

function onNarrowChange(event) {
  narrow.value = event.matches
}

let dialogSession = 0

function resetForm() {
  dialogSession += 1
  allBrands.value = null
  loadingBrands.value = false
  editingId.value = null
  uploading.value = false
  previewFailed.value = false
  Object.assign(form, emptyBrand())
  formRef.value?.clearValidate()
}

async function ensureAllBrands() {
  const session = dialogSession
  loadingBrands.value = true
  try {
    const brands = await listAllBrands()
    if (session === dialogSession) allBrands.value = brands
  } catch {
    // 请求失败由拦截器提示，保留草稿，点击保存时重试。
  } finally {
    if (session === dialogSession) loadingBrands.value = false
  }
}

function openCreate() {
  resetForm()
  ensureAllBrands()
  dialogVisible.value = true
}

function openEdit(row) {
  resetForm()
  ensureAllBrands()
  editingId.value = row.id
  Object.assign(form, {
    name: row.name || '',
    parentName: row.parentName || '',
    rootName: row.rootName || '',
    level: row.level ?? 1,
    relationType: row.relationType || 'independent',
    relationNote: row.relationNote || '',
    effectiveFrom: row.effectiveFrom || '',
    effectiveTo: row.effectiveTo || '',
    logo: row.logo || '',
    sortOrder: row.sortOrder ?? 0
  })
  dialogVisible.value = true
}

async function handleLogoUpload(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file || !validateImageFile(file) || uploading.value) return
  const session = dialogSession
  uploading.value = true
  try {
    const result = await uploadFile(file)
    if (session !== dialogSession) return
    form.logo = result.url
    ElMessage.success('Logo 上传成功')
  } catch {
  } finally {
    if (session === dialogSession) uploading.value = false
  }
}

async function saveBrand() {
  if (saving.value || uploading.value || loadingBrands.value) return
  const session = dialogSession
  if (!allBrands.value) await ensureAllBrands()
  if (session !== dialogSession || !allBrands.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid || session !== dialogSession) return
  const editing = Boolean(editingId.value)
  saving.value = true
  const payload = {
    name: form.name.trim(),
    parentName: form.parentName.trim() || null,
    rootName: form.rootName.trim() || null,
    level: Number(form.level),
    relationType: form.relationType.trim() || 'independent',
    relationNote: form.relationNote.trim(),
    effectiveFrom: form.effectiveFrom || null,
    effectiveTo: form.effectiveTo || null,
    logo: form.logo.trim() || null,
    sortOrder: Number(form.sortOrder) || 0
  }
  try {
    if (editingId.value) await updateBrand(editingId.value, payload)
    else await createBrand(payload)
    ElMessage.success(editing ? '品牌已更新' : '品牌已创建')
    // 慢请求只能关闭发起保存的弹窗，保留后来打开的草稿。
    if (session === dialogSession) dialogVisible.value = false
    await loadBrands()
  } catch {
  } finally {
    saving.value = false
  }
}

async function removeBrand(row) {
  try {
    await ElMessageBox.confirm(`确定删除品牌“${row.name}”吗？`, '删除品牌', {
      confirmButtonText: '删除',
      cancelButtonText: '取消',
      type: 'warning'
    })
  } catch {
    return
  }
  deletingId.value = row.id
  try {
    await deleteBrand(row.id)
    ElMessage.success('品牌已删除')
    if (records.value.length === 1 && query.pageNum > 1) query.pageNum -= 1
    await loadBrands()
  } catch {
  } finally {
    deletingId.value = null
  }
}

function handleRouteAction() {
  if (route.query.action === 'create') {
    openCreate()
    router.replace({ path: route.path })
  }
}

onMounted(() => {
  narrow.value = narrowQuery.matches
  narrowQuery.addEventListener('change', onNarrowChange)
  loadBrands()
  handleRouteAction()
})

onBeforeUnmount(() => {
  narrowQuery.removeEventListener('change', onNarrowChange)
})
</script>

<template>
  <div class="admin-page">
    <section class="workbench-sheet" aria-label="品牌列表">
      <form class="workbench-toolbar" @submit.prevent="search">
        <div class="filter-field keyword-field">
          <label for="brand-filter-keyword">关键词</label>
          <el-input
            id="brand-filter-keyword"
            v-model="query.keyword"
            clearable
            autocomplete="off"
            placeholder="品牌名称"
            @clear="search"
            @keydown.enter.prevent="search"
          />
        </div>
        <div class="filter-actions workbench-toolbar-end">
          <button type="submit" class="secondary-action">查询</button>
          <button type="button" class="secondary-action" @click="resetFilters">重置</button>
          <button type="button" class="primary-action" @click="openCreate">新建品牌</button>
        </div>
      </form>

      <div class="workbench-table-wrap">
      <el-table :data="records" v-loading="loading" row-key="id">
        <el-table-column label="Logo" width="90">
          <template #default="{ row }">
            <div class="brand-logo" :class="{ 'has-logo': Boolean(row.logo) }">
              <img
                v-if="row.logo"
                :src="normalizeAssetUrl(row.logo)"
                :alt="`${row.name} Logo`"
                loading="lazy"
                @error="row.logo = ''"
              >
              <span v-else>{{ row.name?.slice(0, 1) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column prop="name" label="品牌名" min-width="140" show-overflow-tooltip />
        <el-table-column label="父品牌" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">{{ row.parentName || '无' }}</template>
        </el-table-column>
        <el-table-column label="根品牌" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">{{ row.rootName || '无' }}</template>
        </el-table-column>
        <el-table-column label="层级" width="75">
          <template #default="{ row }">{{ row.level }} 级</template>
        </el-table-column>
        <el-table-column label="关系类型" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">{{ BRAND_RELATION_MAP[row.relationType] || row.relationType }}</template>
        </el-table-column>
        <el-table-column label="生效时间窗" min-width="150">
          <template #default="{ row }">{{ formatPeriod(row) }}</template>
        </el-table-column>
        <el-table-column prop="sortOrder" label="排序" width="75" />
        <el-table-column label="操作" width="140" :fixed="narrow ? false : 'right'">
          <template #default="{ row }">
            <div class="table-actions">
              <button type="button" class="text-action" @click="openEdit(row)">编辑</button>
              <button
                type="button"
                class="text-action danger-action"
                :disabled="deletingId !== null"
                @click="removeBrand(row)"
              >
                {{ deletingId === row.id ? '删除中' : '删除' }}
              </button>
            </div>
          </template>
        </el-table-column>
        <template #empty>
          <span class="empty-text">暂无品牌</span>
        </template>
      </el-table>
      </div>
      <div class="workbench-footer">
        <el-pagination
          :current-page="query.pageNum"
          :page-size="query.pageSize"
          :total="total"
          :page-sizes="[20, 50, 100]"
          :pager-count="5"
          :layout="narrow ? 'prev, pager, next' : 'total, sizes, prev, pager, next, jumper'"
          @current-change="changePage"
          @size-change="changePageSize"
        />
      </div>
    </section>

    <el-dialog
      v-model="dialogVisible"
      :title="editingId ? '编辑品牌' : '新建品牌'"
      width="min(46rem, 94%)"
      destroy-on-close
      @closed="resetForm"
    >
      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        class="dialog-form"
        @submit.prevent="saveBrand"
      >
        <div class="form-grid">
          <el-form-item prop="name">
            <label for="brand-name">品牌名称</label>
            <el-input id="brand-name" v-model="form.name" autocomplete="off" maxlength="64" />
          </el-form-item>
          <el-form-item prop="relationType">
            <label for="brand-relation-type">关系类型</label>
            <el-select id="brand-relation-type" v-model="form.relationType">
              <el-option value="independent" label="独立品牌" />
              <el-option value="subbrand" label="旗下子品牌" />
              <el-option value="subsidiary" label="子公司" />
              <el-option value="historical_subbrand" label="历史子品牌" />
              <el-option value="returned_subbrand" label="回归子品牌" />
            </el-select>
          </el-form-item>
          <el-form-item prop="parentName">
            <label for="brand-parent-name">父品牌</label>
            <el-input
              id="brand-parent-name"
              v-model="form.parentName"
              autocomplete="off"
              maxlength="64"
            />
          </el-form-item>
          <el-form-item prop="rootName">
            <label for="brand-root-name">根品牌（自动推导）</label>
            <el-input
              id="brand-root-name"
              :model-value="derivedHierarchy.rootName"
              disabled
              placeholder="随父品牌自动推导"
            />
          </el-form-item>
          <el-form-item prop="level">
            <label for="brand-level">层级（自动推导）</label>
            <el-input
              id="brand-level"
              :model-value="String(derivedHierarchy.level)"
              disabled
            />
          </el-form-item>
          <el-form-item prop="sortOrder">
            <label for="brand-sort-order">排序</label>
            <el-input
              id="brand-sort-order"
              v-model="form.sortOrder"
              type="number"
              autocomplete="off"
              step="1"
            />
          </el-form-item>
          <el-form-item prop="effectiveFrom">
            <label for="brand-effective-from">生效开始</label>
            <el-input
              id="brand-effective-from"
              v-model="form.effectiveFrom"
              type="month"
              autocomplete="off"
            />
          </el-form-item>
          <el-form-item prop="effectiveTo">
            <label for="brand-effective-to">生效结束</label>
            <el-input
              id="brand-effective-to"
              v-model="form.effectiveTo"
              type="month"
              autocomplete="off"
            />
          </el-form-item>
          <el-form-item prop="relationNote" class="span-2">
            <label for="brand-relation-note">关系说明</label>
            <el-input
              id="brand-relation-note"
              v-model="form.relationNote"
              type="textarea"
              autocomplete="off"
              maxlength="255"
              :rows="3"
            />
          </el-form-item>
          <el-form-item prop="logo" class="span-2">
            <label for="brand-logo-path">Logo 路径</label>
            <el-input
              id="brand-logo-path"
              v-model="form.logo"
              autocomplete="off"
              maxlength="255"
              placeholder="/images/brands/example.png"
            />
            <div class="upload-row">
              <label class="visually-hidden" for="brand-logo-file">上传品牌 Logo</label>
              <input
                id="brand-logo-file"
                ref="logoFileInput"
                class="visually-hidden"
                type="file"
                accept=".jpg,.jpeg,.png,.webp,.svg,image/jpeg,image/png,image/webp,image/svg+xml"
                @change="handleLogoUpload"
              >
              <button
                type="button"
                class="secondary-action"
                :disabled="uploading"
                @click="logoFileInput.click()"
              >
                {{ uploading ? '上传中' : '上传 Logo' }}
              </button>
            </div>
            <div v-if="form.logo && !previewFailed" class="logo-preview">
              <img
                :src="normalizeAssetUrl(form.logo)"
                alt="品牌 Logo 预览"
                @error="previewFailed = true"
              >
            </div>
          </el-form-item>
        </div>
        <div class="dialog-actions">
          <button type="button" class="secondary-action" @click="dialogVisible = false">取消</button>
          <button type="submit" class="primary-action" :disabled="saving || uploading || loadingBrands">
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

.filter-field {
  display: grid;
  flex: 1 1 16rem;
  max-inline-size: 24rem;
  gap: 0.3rem;
}

.filter-field label,
.dialog-form label {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
}

.filter-field :deep(.el-input__wrapper) {
  min-block-size: 2.25rem;
}

.brand-logo {
  position: relative;
  display: grid;
  place-items: center;
  inline-size: 3.25rem;
  aspect-ratio: 4 / 3;
  padding: 0.35rem;
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
  color: var(--text-secondary);
  font-weight: 700;
  overflow: clip;
  box-sizing: border-box;
}

.brand-logo.has-logo {
  background: var(--bg-logo-stage);
}

.brand-logo img {
  inline-size: auto;
  block-size: auto;
  max-inline-size: 100%;
  max-block-size: 1.5rem;
  object-fit: contain;
}

.text-action {
  min-block-size: 2rem;
  padding: 0.25rem 0.35rem;
  border: 0;
  background: transparent;
  color: var(--text-primary);
  font-size: 0.875rem;
  font-weight: 500;
  transition: color var(--dur-fast) ease, transform var(--dur-press) var(--ease-out);
}

.text-action:active {
  transform: scale(0.97);
}

.text-action:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.text-action:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
  border-radius: var(--radius-xs);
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

.logo-preview {
  display: grid;
  place-items: center;
  inline-size: 8rem;
  aspect-ratio: 4 / 3;
  padding: 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-logo-stage);
  box-sizing: border-box;
}

.logo-preview img {
  inline-size: 100%;
  block-size: 100%;
  object-fit: contain;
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
}

@media (max-width: 36rem) {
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