<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Loading } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  batchDeleteDevices,
  createDevice,
  deleteDevice,
  getAdminDevice,
  listAllBrands,
  updateDevice,
  uploadFile
} from '../../api/admin.js'
import { pageDevices } from '../../api/device.js'
import BatchBar from '../../components/admin/BatchBar.vue'
import {
  CATEGORY_LIST,
  CATEGORY_MAP,
  formatPrice,
  normalizeAssetUrl,
  validateImageFile
} from '../../utils/format.js'

const FIELD_TAB_MAP = {
  name: { tab: 'basic', id: 'device-name' },
  slug: { tab: 'basic', id: 'device-slug' },
  category: { tab: 'basic', id: 'device-category' },
  brand: { tab: 'basic', id: 'device-brand' },
  parentBrand: { tab: 'basic', id: 'device-parent-brand' },
  rootBrand: { tab: 'basic', id: 'device-root-brand' },
  released: { tab: 'basic', id: 'device-released' },
  source: { tab: 'basic', id: 'device-source' },
  summary: { tab: 'basic', id: 'device-summary' },
  priceValue: { tab: 'pricing', id: 'device-price-value' },
  price: { tab: 'pricing', id: 'device-price' },
  image: { tab: 'media', id: 'device-image-path' }
}
const TAB_ORDER = ['basic', 'pricing', 'media']

const route = useRoute()
const router = useRouter()
const reservedSlugs = ['hot', 'compare', 'page', 'stats', 'id']
const loading = ref(false)
const detailLoading = ref(false)
const saving = ref(false)
const deletingId = ref(null)
const batchDeleting = ref(false)
const uploading = ref(false)
const dialogVisible = ref(false)
const activeTab = ref('basic')
const editingId = ref(null)
const editVersion = ref(null)
const previewFailed = ref(false)
const tableRef = ref()
const formRef = ref()
const imageFileInput = ref()
const records = ref([])
const selectedRows = ref([])
const total = ref(0)
const skuRows = ref([])
const specRows = ref([])
const brandOptions = ref([])
const errorFields = ref(new Set())
const narrow = ref(false)
const narrowQuery = window.matchMedia('(max-width: 48rem)')
const query = reactive({
  pageNum: 1,
  pageSize: 20,
  category: '',
  keyword: '',
  orderBy: 'released',
  isAsc: false
})
let detailRequest = 0
let initialSnapshot = ''

const tabHasError = computed(() => {
  const result = { basic: false, pricing: false, media: false }
  for (const field of errorFields.value) {
    const meta = FIELD_TAB_MAP[field]
    if (meta) result[meta.tab] = true
  }
  return result
})

function emptyDevice() {
  return {
    name: '',
    slug: '',
    category: 'phones',
    brand: '',
    parentBrand: '',
    rootBrand: '',
    released: '',
    price: '',
    priceValue: '',
    summary: '',
    source: '',
    image: ''
  }
}

const form = reactive(emptyDevice())

function validateSlug(rule, value, callback) {
  if (!value) callback(new Error('请输入设备 slug'))
  else if (value.length > 120) callback(new Error('slug 不能超过 120 个字符'))
  else if (!/^[a-z0-9-]+$/.test(value)) callback(new Error('slug 仅支持小写字母、数字与连字符'))
  else if (reservedSlugs.includes(value)) callback(new Error('该 slug 为保留词'))
  else callback()
}

function validateName(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请输入设备名称'))
  else callback()
}

function validateBrand(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请输入品牌'))
  else validateKnownBrand(rule, value, callback)
}

function validateKnownBrand(rule, value, callback) {
  const name = value?.trim()
  if (name && !brandOptions.value.some(item => item.name === name)) {
    callback(new Error('请先在品牌管理中添加该品牌'))
  } else callback()
}

// 价格框有改动时同步更新自动报价，避免旧文案遮盖新数值。
function syncPriceText(value) {
  const text = form.price.trim()
  if (text && text !== '暂无报价' && !/^[¥￥]?[\d,.]+元?( *起)?$/.test(text)) return
  form.price = value === '' || !Number.isFinite(Number(value)) ? '' : `¥${Number(value)}${text.endsWith('起') ? ' 起' : ''}`
}

// 基础报价与配置报价共用数据库的 DECIMAL(10, 2) 范围，提交前检查原始小数位。
function validPrice(value) {
  return /^(?:\d+(?:\.\d{0,2})?|\.\d{1,2})$/.test(String(value)) && Number(value) <= 99999999.99
}

function validatePriceValue(rule, value, callback) {
  if (value === '' || value == null || validPrice(value)) callback()
  else callback(new Error('价格应在 0 至 99999999.99 之间，最多保留两位小数'))
}

const rules = {
  name: [
    { required: true, validator: validateName, trigger: 'blur' },
    { max: 160, message: '设备名称不能超过 160 个字符', trigger: 'blur' }
  ],
  slug: [
    { required: true, validator: validateSlug, trigger: 'blur' }
  ],
  category: [
    { required: true, message: '请选择品类', trigger: 'change' }
  ],
  brand: [
    { required: true, validator: validateBrand, trigger: 'blur' },
    { max: 64, message: '品牌不能超过 64 个字符', trigger: 'blur' }
  ],
  parentBrand: [
    { validator: validateKnownBrand, trigger: 'blur' },
    { max: 64, message: '父品牌不能超过 64 个字符', trigger: 'blur' }
  ],
  rootBrand: [
    { validator: validateKnownBrand, trigger: 'blur' },
    { max: 64, message: '根品牌不能超过 64 个字符', trigger: 'blur' }
  ],
  released: [
    { pattern: /^[0-9]{4}-(0[1-9]|1[0-2])$/, message: '发布年月格式应为 YYYY-MM', trigger: 'blur' }
  ],
  price: [
    { max: 64, message: '价格文案不能超过 64 个字符', trigger: 'blur' }
  ],
  priceValue: [
    { validator: validatePriceValue, trigger: ['blur', 'change'] }
  ],
  summary: [
    { max: 512, message: '摘要不能超过 512 个字符', trigger: 'blur' }
  ],
  source: [
    { max: 32, message: '来源不能超过 32 个字符', trigger: 'blur' }
  ],
  image: [
    { max: 255, message: '图片路径不能超过 255 个字符', trigger: 'blur' }
  ]
}

watch(() => form.image, () => {
  previewFailed.value = false
})

let listRequest = 0

async function loadDevices() {
  const request = ++listRequest
  loading.value = true
  try {
    const data = await pageDevices({
      pageNum: query.pageNum,
      pageSize: query.pageSize,
      category: query.category || undefined,
      keyword: query.keyword.trim() || undefined,
      includeSubBrands: true,
      orderBy: query.orderBy,
      isAsc: query.isAsc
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
  loadDevices()
}

function resetFilters() {
  query.category = ''
  query.keyword = ''
  query.orderBy = 'released'
  query.isAsc = false
  search()
}

function changePage(page) {
  if (page === query.pageNum) return
  query.pageNum = page
  loadDevices()
}

function changePageSize(size) {
  query.pageSize = size
  query.pageNum = 1
  loadDevices()
}

function onNarrowChange(event) {
  narrow.value = event.matches
}

function buildFormSnapshot() {
  return JSON.stringify({
    form: { ...form },
    skuRows: skuRows.value,
    specRows: specRows.value
  })
}

function isFormDirty() {
  if (detailLoading.value || !initialSnapshot) return false
  return buildFormSnapshot() !== initialSnapshot
}

function onFieldValidate(prop, isValid) {
  if (!prop) return
  const next = new Set(errorFields.value)
  if (isValid) next.delete(prop)
  else next.add(prop)
  errorFields.value = next
}

function focusField(prop) {
  const meta = FIELD_TAB_MAP[prop]
  if (!meta) return
  const target = document.getElementById(meta.id)
  if (!target) return
  if (typeof target.focus === 'function') {
    target.focus()
    return
  }
  const inner = target.querySelector('input, textarea, select')
  inner?.focus()
}

function resetForm() {
  detailRequest += 1
  editingId.value = null
  editVersion.value = null
  activeTab.value = 'basic'
  detailLoading.value = false
  uploading.value = false
  previewFailed.value = false
  errorFields.value = new Set()
  initialSnapshot = ''
  initialSkuPrice = null
  brandOptions.value = []
  skuRows.value = []
  specRows.value = []
  Object.assign(form, emptyDevice())
  formRef.value?.clearValidate()
}

let brandRequest
async function ensureBrands() {
  if (brandOptions.value.length) return
  try {
    brandRequest ??= listAllBrands()
    brandOptions.value = await brandRequest
  } catch {
    brandOptions.value = []
  }
  brandRequest = null
}

function isWithinBrandWindow(brandItem, released) {
  if (!brandItem) return false
  const from = (brandItem.effectiveFrom || '').trim()
  const to = (brandItem.effectiveTo || '').trim()
  if (!from && !to) return true
  const month = typeof released === 'string' && /^\d{4}-\d{2}/.test(released.trim())
    ? released.trim().slice(0, 7)
    : ''
  if (!month) return true
  if (from && month < from) return false
  if (to && month > to) return false
  return true
}

function applyBrandHierarchy(brandItem) {
  if (isWithinBrandWindow(brandItem, form.released)) {
    form.parentBrand = brandItem.parentName || ''
    form.rootBrand = brandItem.rootName || brandItem.name || ''
  } else {
    form.parentBrand = ''
    form.rootBrand = brandItem.name || ''
  }
}

// 切换品牌时根据发布日期推导归属，清除选择时同时清空父品牌和根品牌。
function onBrandSelect(name) {
  const trimmed = typeof name === 'string' ? name.trim() : ''
  const hit = brandOptions.value.find((item) => item.name === trimmed)
  if (!hit) {
    form.parentBrand = ''
    form.rootBrand = trimmed
    return
  }
  applyBrandHierarchy(hit)
}

watch(() => form.released, () => {
  if (!dialogVisible.value || detailLoading.value) return
  const trimmed = form.brand?.trim()
  if (!trimmed) return
  const hit = brandOptions.value.find((item) => item.name === trimmed)
  if (hit && (hit.effectiveFrom || hit.effectiveTo)) {
    applyBrandHierarchy(hit)
  }
})

let initialSkuPrice = null

function defaultSkuLabel({ ram, rom, edition }) {
  const memory = [ram, rom].filter(Boolean).join('+')
  return edition && memory ? `${edition} / ${memory}` : memory || edition || ''
}

// 只把由配置字段生成的旧标签恢复为自动模式，手写的特殊版本名保持原样。
function isGeneratedLabel(item) {
  return item.label?.replace(/\s*·\s*/g, ' / ') === defaultSkuLabel(item)
}

function openCreate() {
  resetForm()
  ensureBrands()
  initialSnapshot = buildFormSnapshot()
  dialogVisible.value = true
}

async function openEdit(row) {
  resetForm()
  ensureBrands()
  editingId.value = row.id
  dialogVisible.value = true
  detailLoading.value = true
  const request = ++detailRequest
  // 使用后台专用详情接口加载回填数据，避免编辑动作误增前台设备热度
  try {
    const detail = await getAdminDevice(row.id)
    if (request !== detailRequest) return
    editVersion.value = detail.editVersion
    Object.assign(form, {
      name: detail.name || '',
      slug: detail.slug || '',
      category: detail.category || 'phones',
      brand: detail.brand || '',
      parentBrand: detail.parentBrand || '',
      rootBrand: detail.rootBrand || '',
      released: detail.released || '',
      price: detail.price || '',
      priceValue: detail.priceValue ?? '',
      summary: detail.summary || '',
      source: detail.source || '',
      image: detail.image || ''
    })
    if (detail.skus?.some(item => item.priceValue != null)) {
      initialSkuPrice = { price: form.price, value: form.priceValue }
    }
    skuRows.value = (detail.skus || []).map((item) => ({
      ram: item.ram || '',
      rom: item.rom || '',
      edition: item.edition || '',
      label: isGeneratedLabel(item) ? '' : item.label || '',
      originalLabel: item.label || '',
      price: item.priceValue == null ? item.price || '' : '',
      priceValue: item.priceValue ?? ''
    }))
    specRows.value = Object.entries(detail.specs || {}).map(([key, value]) => ({
      key,
      value: String(value ?? '')
    }))
    initialSnapshot = buildFormSnapshot()
  } catch {
    if (request === detailRequest) dialogVisible.value = false
  }
  if (request === detailRequest) detailLoading.value = false
}

function handleDrawerBeforeClose(done) {
  if (saving.value || uploading.value) return
  if (!isFormDirty()) {
    done()
    return
  }
  ElMessageBox.confirm('有未保存的修改，确定放弃吗？', '放弃修改', {
    confirmButtonText: '放弃',
    cancelButtonText: '继续编辑',
    type: 'warning'
  }).then(() => {
    done()
  }).catch(() => {})
}

function requestCloseDrawer() {
  handleDrawerBeforeClose(() => {
    dialogVisible.value = false
  })
}

function addSku() {
  skuRows.value.push({
    ram: '',
    rom: '',
    edition: '',
    label: '',
    price: '',
    priceValue: ''
  })
}

function removeSku(index) {
  skuRows.value.splice(index, 1)
}

function addSpec() {
  specRows.value.push({ key: '', value: '' })
}

function removeSpec(index) {
  specRows.value.splice(index, 1)
}

async function handleImageUpload(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file || !validateImageFile(file) || uploading.value) return
  const session = detailRequest
  uploading.value = true
  try {
    const result = await uploadFile(file)
    if (session !== detailRequest) return
    form.image = result.url
    ElMessage.success('图片上传成功')
  } finally {
    if (session === detailRequest) uploading.value = false
  }
}

function buildSkus() {
  const result = []
  const labels = new Set()
  for (let i = 0; i < skuRows.value.length; i += 1) {
    const row = skuRows.value[i]
    const ram = String(row.ram ?? '').trim()
    const rom = String(row.rom ?? '').trim()
    const edition = String(row.edition ?? '').trim()
    let label = String(row.label ?? '').trim()
    const price = String(row.price ?? '').trim()
    const rawPriceVal = String(row.priceValue ?? '').trim()
    if (!ram && !rom && !edition && !label && !price && !rawPriceVal) continue
    if (!label) {
      const generated = defaultSkuLabel({ ram, rom, edition })
      label = row.originalLabel?.replace(/\s*·\s*/g, ' / ') === generated ? row.originalLabel : generated
    }
    if (label.length > 160) {
      ElMessage.error(`第 ${i + 1} 行配置标签不能超过 160 个字符`)
      return null
    }
    if (!label) {
      ElMessage.error(`第 ${i + 1} 行配置请填写 RAM/ROM 或配置标签`)
      return null
    }
    if (labels.has(label)) {
      ElMessage.error(`配置标签“${label}”重复，请修改后再保存`)
      return null
    }
    labels.add(label)
    let priceValue = null
    if (rawPriceVal !== '') {
      if (!validPrice(rawPriceVal)) {
        ElMessage.error(`配置“${label}”的价格应在 0 至 99999999.99 之间，最多保留两位小数`)
        return null
      }
      priceValue = Number(rawPriceVal)
    }
    result.push({
      ram,
      rom,
      edition,
      label,
      price: priceValue != null ? null : (price || null),
      priceValue,
      sortOrder: result.length
    })
  }
  return result
}

function buildSpecs() {
  const specs = {}
  const keys = new Set()
  for (const [index, row] of specRows.value.entries()) {
    const key = row.key.trim()
    if (!key && !row.value.trim()) continue
    if (!key) {
      ElMessage.error(`请填写第 ${index + 1} 行的规格参数名`)
      return null
    }
    if (keys.has(key)) {
      ElMessage.error(`规格参数名“${key}”重复，请修改后再保存`)
      return null
    }
    keys.add(key)
    specs[key] = String(row.value ?? '')
  }
  return specs
}

// 提交前执行跨页签校验：若校验失败，按 TAB_ORDER 定位首个出错字段所在页签，点亮红点并自动切换聚焦
async function saveDevice() {
  if (detailLoading.value || saving.value || uploading.value) return
  const session = detailRequest
  await ensureBrands()
  if (session !== detailRequest || !dialogVisible.value || saving.value) return
  if (!brandOptions.value.length) {
    ElMessage.error('未获取到品牌，请重试或先在品牌管理中添加品牌')
    return
  }
  let invalidFields = null
  const valid = await formRef.value.validate().then(() => true).catch((fields) => {
    invalidFields = fields
    return false
  })
  if (session !== detailRequest || saving.value || uploading.value) return
  if (!valid) {
    const keys = Object.keys(invalidFields || {})
    errorFields.value = new Set(keys)
    let firstField = ''
    for (const tab of TAB_ORDER) {
      const hit = keys.find((key) => FIELD_TAB_MAP[key]?.tab === tab)
      if (hit) {
        firstField = hit
        break
      }
    }
    if (firstField) {
      activeTab.value = FIELD_TAB_MAP[firstField].tab
      await nextTick()
      focusField(firstField)
    }
    return
  }
  errorFields.value = new Set()
  const skus = buildSkus()
  if (!skus) {
    activeTab.value = 'pricing'
    return
  }
  const specs = buildSpecs()
  if (!specs) {
    activeTab.value = 'pricing'
    return
  }
  const editing = Boolean(editingId.value)
  // 保存冲突时保留当前输入，重新打开设备才能获取与表单匹配的新版本。
  if (editing && (!Number.isSafeInteger(editVersion.value) || editVersion.value < 0)) {
    ElMessage.warning('缺少设备版本，请重新打开编辑页')
    return
  }
  // 清空最后一个数值报价后，不能把之前自动推导的起步价当作独立报价再提交。
  const clearBase = initialSkuPrice && !skus.some(item => item.priceValue != null)
    && form.price === initialSkuPrice.price && String(form.priceValue) === String(initialSkuPrice.value)
  const payload = {
    editVersion: editing ? editVersion.value : undefined,
    slug: form.slug.trim(),
    category: form.category,
    brand: form.brand.trim(),
    parentBrand: form.parentBrand.trim() || null,
    rootBrand: form.rootBrand.trim() || null,
    name: form.name.trim(),
    released: form.released || null,
    price: clearBase ? null : form.price.trim() || null,
    priceValue: clearBase || form.priceValue === '' ? null : Number(form.priceValue),
    summary: form.summary.trim() || null,
    specs,
    skus,
    image: form.image.trim() || null,
    source: form.source.trim() || null
  }
  saving.value = true
  try {
    if (editing) await updateDevice(editingId.value, payload)
    else await createDevice(payload)
    ElMessage.success(editing ? '设备已更新' : '设备已创建')
    initialSnapshot = buildFormSnapshot()
    dialogVisible.value = false
    await loadDevices()
  } finally {
    saving.value = false
  }
}

async function removeDevice(row) {
  const confirmed = await ElMessageBox.confirm(`确定删除设备“${row.name}”吗？`, '删除设备', {
    confirmButtonText: '删除',
    cancelButtonText: '取消',
    type: 'warning'
  }).then(() => true, () => false)
  if (!confirmed) return
  deletingId.value = row.id
  try {
    await deleteDevice(row.id)
    ElMessage.success('设备已删除')
    clearSelection()
    if (records.value.length === 1 && query.pageNum > 1) query.pageNum -= 1
    await loadDevices()
  } finally {
    deletingId.value = null
  }
}

async function confirmBatchDelete() {
  if (!selectedRows.value.length || batchDeleting.value) return
  const count = selectedRows.value.length
  const names = selectedRows.value.slice(0, 5).map((item) => item.name).join('、')
  const summary = count > 5 ? `${names} 等 ${count} 台` : names
  const confirmed = await ElMessageBox.confirm(`确定删除以下设备吗？${summary}`, '批量删除设备', {
    confirmButtonText: '删除',
    cancelButtonText: '取消',
    type: 'warning'
  }).then(() => true, () => false)
  if (!confirmed) return
  const ids = selectedRows.value.map((item) => item.id)
  batchDeleting.value = true
  try {
    const result = await batchDeleteDevices(ids)
    const deletedCount = Number(result?.deletedCount) || 0
    ElMessage.success(`已删除 ${deletedCount} 台设备`)
    clearSelection()
    await loadDevices()
    if (records.value.length === 0 && query.pageNum > 1) {
      query.pageNum = Math.max(1, Math.min(query.pageNum - 1, Math.ceil(total.value / query.pageSize) || 1))
      await loadDevices()
    }
  } finally {
    batchDeleting.value = false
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
  narrowQuery.addEventListener('change', onNarrowChange)
  loadDevices()
  handleRouteAction()
})

onBeforeUnmount(() => {
  narrowQuery.removeEventListener('change', onNarrowChange)
})
</script>

<template>
  <div class="admin-page">
    <section class="workbench-sheet" aria-label="设备列表">
      <form class="workbench-toolbar" @submit.prevent="search">
        <div class="filter-field">
          <label for="device-filter-category">品类</label>
          <el-select
            id="device-filter-category"
            v-model="query.category"
            :empty-values="[null, undefined]"
            placeholder="全部品类"
            @change="search"
          >
            <el-option value="" label="全部品类" />
            <el-option
              v-for="item in CATEGORY_LIST"
              :key="item.value"
              :value="item.value"
              :label="item.label"
            />
          </el-select>
        </div>
        <div class="filter-field keyword-field">
          <label for="device-filter-keyword">关键词</label>
          <el-input
            id="device-filter-keyword"
            v-model="query.keyword"
            clearable
            autocomplete="off"
            maxlength="50"
            placeholder="设备名称、品牌或 slug"
            @clear="search"
            @keydown.enter.prevent="search"
          />
        </div>
        <div class="filter-field">
          <label for="device-filter-order">排序</label>
          <el-select id="device-filter-order" v-model="query.orderBy" @change="search">
            <el-option value="released" label="发布年月" />
            <el-option value="priceValue" label="价格" />
            <el-option value="id" label="ID" />
          </el-select>
        </div>
        <div class="filter-field direction-field">
          <label for="device-filter-direction">方向</label>
          <el-select id="device-filter-direction" v-model="query.isAsc" @change="search">
            <el-option :value="false" label="降序" />
            <el-option :value="true" label="升序" />
          </el-select>
        </div>
        <div class="filter-actions workbench-toolbar-end">
          <button type="submit" class="secondary-action">查询</button>
          <button type="button" class="secondary-action" @click="resetFilters">重置</button>
          <button type="button" class="primary-action" @click="openCreate">新建设备</button>
        </div>
      </form>

      <div v-if="selectedRows.length" class="workbench-batch">
        <BatchBar :count="selectedRows.length" :busy="batchDeleting" @clear="clearSelection">
          <button
            type="button"
            class="secondary-action is-danger-outline"
            :disabled="batchDeleting"
            @click="confirmBatchDelete"
          >{{ batchDeleting ? '删除中…' : '批量删除' }}</button>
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
        <el-table-column type="selection" width="48" :reserve-selection="true" />
        <el-table-column label="图片" width="82">
          <template #default="{ row }">
            <div class="device-image">
              <img
                v-if="row.image"
                :src="normalizeAssetUrl(row.image)"
                :alt="`${row.name} 产品图`"
                loading="lazy"
                @error="row.image = ''"
              >
              <span v-else aria-hidden="true">{{ row.name?.slice(0, 1) }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="设备" min-width="220">
          <template #default="{ row }">
            <div class="device-name">
              <strong>{{ row.name }}</strong>
              <span>{{ row.slug }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="品类" width="115">
          <template #default="{ row }">{{ CATEGORY_MAP[row.category] || row.category }}</template>
        </el-table-column>
        <el-table-column label="品牌" min-width="135">
          <template #default="{ row }">
            <div class="brand-cell">
              <span>{{ row.brand }}</span>
              <small v-if="row.parentBrand">父品牌 {{ row.parentBrand }}</small>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="发布年月" width="105">
          <template #default="{ row }">{{ row.released || '暂无' }}</template>
        </el-table-column>
        <el-table-column label="价格" min-width="120" show-overflow-tooltip>
          <template #default="{ row }">{{ formatPrice(row.price, row.priceValue) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="205" :fixed="narrow ? false : 'right'">
          <template #default="{ row }">
            <div class="table-actions">
              <button type="button" class="text-action" @click="openEdit(row)">编辑</button>
              <router-link
                :to="`/device/${encodeURIComponent(row.slug)}`"
                target="_blank"
                rel="noopener noreferrer"
                class="text-action front-link"
              >
                查看前台
              </router-link>
              <button
                type="button"
                class="text-action danger-action"
                :disabled="deletingId !== null"
                @click="removeDevice(row)"
              >
                {{ deletingId === row.id ? '删除中' : '删除' }}
              </button>
            </div>
          </template>
        </el-table-column>
        <template #empty>
          <span class="empty-text">暂无设备</span>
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

    <el-drawer
      v-model="dialogVisible"
      direction="rtl"
      size="min(44rem, 100%)"
      :title="editingId ? '编辑设备' : '新增设备'"
      :before-close="handleDrawerBeforeClose"
      destroy-on-close
      @closed="resetForm"
    >
      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        class="dialog-form"
        v-loading="detailLoading"
        @validate="onFieldValidate"
        @submit.prevent="saveDevice"
      >
        <el-tabs v-model="activeTab" class="drawer-tabs">
          <el-tab-pane name="basic">
            <template #label>
              <span class="tab-label">
                <span>基本信息</span>
                <span v-if="tabHasError.basic" class="tab-error-dot" aria-hidden="true"></span>
              </span>
            </template>
            <div class="form-grid">
              <el-form-item prop="name">
                <label for="device-name">设备名称</label>
                <el-input id="device-name" v-model="form.name" autocomplete="off" maxlength="160" />
              </el-form-item>
              <el-form-item prop="slug">
                <label for="device-slug">Slug</label>
                <el-input id="device-slug" v-model="form.slug" autocomplete="off" maxlength="120" />
              </el-form-item>
              <el-form-item prop="category">
                <label for="device-category">品类</label>
                <el-select id="device-category" v-model="form.category">
                  <el-option
                    v-for="item in CATEGORY_LIST"
                    :key="item.value"
                    :value="item.value"
                    :label="item.label"
                  />
                </el-select>
              </el-form-item>
              <el-form-item prop="brand">
                <label for="device-brand">品牌</label>
                <el-select
                  id="device-brand"
                  v-model="form.brand"
                  filterable
                  default-first-option
                  clearable
                  placeholder="请选择已登记的品牌"
                  @change="onBrandSelect"
                >
                  <el-option
                    v-for="item in brandOptions"
                    :key="item.id"
                    :label="item.parentName ? `${item.name}（${item.parentName}）` : item.name"
                    :value="item.name"
                  />
                </el-select>
              </el-form-item>
              <el-form-item prop="parentBrand">
                <label for="device-parent-brand">父品牌</label>
                <el-input
                  id="device-parent-brand"
                  v-model="form.parentBrand"
                  autocomplete="off"
                  maxlength="64"
                />
              </el-form-item>
              <el-form-item prop="rootBrand">
                <label for="device-root-brand">根品牌</label>
                <el-input
                  id="device-root-brand"
                  v-model="form.rootBrand"
                  autocomplete="off"
                  maxlength="64"
                />
              </el-form-item>
              <el-form-item prop="released">
                <label for="device-released">发布年月</label>
                <el-input
                  id="device-released"
                  v-model="form.released"
                  type="month"
                  autocomplete="off"
                />
              </el-form-item>
              <el-form-item prop="source">
                <label for="device-source">来源</label>
                <el-input id="device-source" v-model="form.source" autocomplete="off" maxlength="32" />
              </el-form-item>
              <el-form-item prop="summary" class="span-2">
                <label for="device-summary">摘要</label>
                <el-input
                  id="device-summary"
                  v-model="form.summary"
                  type="textarea"
                  autocomplete="off"
                  maxlength="512"
                  :rows="3"
                />
              </el-form-item>
            </div>
          </el-tab-pane>

          <el-tab-pane name="pricing">
            <template #label>
              <span class="tab-label">
                <span>价格与配置</span>
                <span v-if="tabHasError.pricing" class="tab-error-dot" aria-hidden="true"></span>
              </span>
            </template>
            <div class="tab-panel-stack">
              <div class="form-grid">
                <el-form-item prop="priceValue">
                  <label for="device-price-value">价格数值</label>
                  <el-input
                    id="device-price-value"
                    v-model="form.priceValue"
                    @input="syncPriceText"
                    type="number"
                    autocomplete="off"
                    min="0"
                    max="99999999.99"
                    step="0.01"
                  />
                </el-form-item>
                <el-form-item prop="price">
                  <label for="device-price">价格文案</label>
                  <el-input id="device-price" v-model="form.price" autocomplete="off" maxlength="64" />
                </el-form-item>
              </div>

              <section class="specs-editor" aria-labelledby="skus-title">
                <div class="specs-heading">
                  <h2 id="skus-title">配置报价</h2>
                  <button type="button" class="secondary-action" @click="addSku">新增配置</button>
                </div>
                <div v-if="skuRows.length" class="specs-list">
                  <div v-for="(row, index) in skuRows" :key="index" class="sku-row">
                    <div>
                      <label class="visually-hidden" :for="`sku-ram-${index}`">运行内存</label>
                      <el-input
                        :id="`sku-ram-${index}`"
                        v-model="row.ram"
                        autocomplete="off"
                        maxlength="32"
                        placeholder="RAM 如 12GB"
                      />
                    </div>
                    <div>
                      <label class="visually-hidden" :for="`sku-rom-${index}`">机身存储</label>
                      <el-input
                        :id="`sku-rom-${index}`"
                        v-model="row.rom"
                        autocomplete="off"
                        maxlength="32"
                        placeholder="ROM 如 256GB"
                      />
                    </div>
                    <div>
                      <label class="visually-hidden" :for="`sku-edition-${index}`">版本配置</label>
                      <el-input
                        :id="`sku-edition-${index}`"
                        v-model="row.edition"
                        autocomplete="off"
                        maxlength="120"
                        placeholder="版本/处理器(选填)"
                      />
                    </div>
                    <div>
                      <label class="visually-hidden" :for="`sku-price-val-${index}`">配置价格</label>
                      <el-input
                        :id="`sku-price-val-${index}`"
                        v-model="row.priceValue"
                        type="number"
                        min="0"
                        max="99999999.99"
                        step="0.01"
                        autocomplete="off"
                        placeholder="价格(元)"
                      />
                    </div>
                    <div>
                      <label class="visually-hidden" :for="`sku-label-${index}`">配置标签</label>
                      <el-input
                        :id="`sku-label-${index}`"
                        v-model="row.label"
                        autocomplete="off"
                        maxlength="160"
                        :placeholder="defaultSkuLabel(row) || '标签(留空自动生成)'"
                      />
                    </div>
                    <button
                      type="button"
                      class="text-action danger-action"
                      :aria-label="`删除第 ${index + 1} 行配置`"
                      @click="removeSku(index)"
                    >
                      删除
                    </button>
                  </div>
                </div>
                <p v-else class="specs-empty">暂无细分配置报价（留空则仅展示设备基础参考价）</p>
              </section>

              <section class="specs-editor" aria-labelledby="specs-title">
                <div class="specs-heading">
                  <h2 id="specs-title">规格参数</h2>
                  <button type="button" class="secondary-action" @click="addSpec">新增一行</button>
                </div>
                <div v-if="specRows.length" class="specs-list">
                  <div v-for="(row, index) in specRows" :key="index" class="spec-row">
                    <div>
                      <label class="visually-hidden" :for="`spec-key-${index}`">参数名</label>
                      <el-input
                        :id="`spec-key-${index}`"
                        v-model="row.key"
                        autocomplete="off"
                        placeholder="参数名"
                      />
                    </div>
                    <div>
                      <label class="visually-hidden" :for="`spec-value-${index}`">参数值</label>
                      <el-input
                        :id="`spec-value-${index}`"
                        v-model="row.value"
                        autocomplete="off"
                        placeholder="参数值"
                      />
                    </div>
                    <button
                      type="button"
                      class="text-action danger-action"
                      :aria-label="`删除第 ${index + 1} 行规格`"
                      @click="removeSpec(index)"
                    >
                      删除
                    </button>
                  </div>
                </div>
                <p v-else class="specs-empty">暂无规格参数</p>
              </section>
            </div>
          </el-tab-pane>

          <el-tab-pane name="media">
            <template #label>
              <span class="tab-label">
                <span>图片</span>
                <span v-if="tabHasError.media" class="tab-error-dot" aria-hidden="true"></span>
              </span>
            </template>
            <div class="tab-panel-stack">
              <el-form-item prop="image">
                <label for="device-image-path">图片路径</label>
                <el-input
                  id="device-image-path"
                  v-model="form.image"
                  autocomplete="off"
                  maxlength="255"
                  placeholder="/images/phones/example.jpg"
                />
                <div class="upload-row">
                  <label class="visually-hidden" for="device-image-file">上传设备图片</label>
                  <input
                    id="device-image-file"
                    ref="imageFileInput"
                    class="visually-hidden"
                    type="file"
                    accept=".jpg,.jpeg,.png,.webp,.svg,image/jpeg,image/png,image/webp,image/svg+xml"
                    @change="handleImageUpload"
                  >
                  <button
                    type="button"
                    class="secondary-action"
                    :disabled="uploading"
                    @click="imageFileInput.click()"
                  >
                    {{ uploading ? '上传中' : '上传图片' }}
                  </button>
                </div>
                <div v-if="form.image && !previewFailed" class="image-preview">
                  <img
                    :src="normalizeAssetUrl(form.image)"
                    alt="设备图片预览"
                    @error="previewFailed = true"
                  >
                </div>
              </el-form-item>
            </div>
          </el-tab-pane>
        </el-tabs>
      </el-form>
      <template #footer>
        <div class="drawer-footer">
          <button type="button" class="secondary-action" :disabled="saving" @click="requestCloseDrawer">取消</button>
          <button
            type="button"
            class="primary-action save-btn"
            :disabled="saving || uploading || detailLoading"
            :aria-busy="saving ? 'true' : undefined"
            @click="saveDevice"
          >
            <el-icon v-if="saving" class="is-loading" aria-hidden="true"><Loading /></el-icon>
            <span>{{ saving ? '保存中…' : '保存' }}</span>
          </button>
        </div>
      </template>
    </el-drawer>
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
.dialog-actions,
.specs-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.specs-heading {
  justify-content: space-between;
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
  flex: 1 1 14rem;
}

.direction-field {
  flex-basis: 6.5rem;
  min-inline-size: 5.5rem;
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

.device-image {
  position: relative;
  display: block;
  inline-size: 3.5rem;
  aspect-ratio: 4 / 3;
  border-radius: var(--radius-sm);
  background: var(--bg-image-stage);
  color: var(--text-muted);
  overflow: clip;
  box-sizing: border-box;
}

.device-image img {
  position: absolute;
  inset: 0.25rem;
  inline-size: calc(100% - 0.5rem);
  block-size: calc(100% - 0.5rem);
  object-fit: contain;
}

.device-image span {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
}

.device-name,
.brand-cell {
  display: grid;
  gap: 0.2rem;
  min-inline-size: 0;
}

.device-name strong,
.device-name span,
.brand-cell span,
.brand-cell small {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.device-name span,
.brand-cell small {
  color: var(--text-muted);
  font-size: var(--text-xs);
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

.text-action:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
  border-radius: var(--radius-xs);
}

.tab-label {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
}

.tab-error-dot {
  inline-size: 0.45rem;
  block-size: 0.45rem;
  border-radius: 50%;
  background: var(--color-danger);
}

.tab-panel-stack {
  display: grid;
  gap: 1.25rem;
}

.drawer-footer {
  display: flex;
  justify-content: flex-end;
  gap: 0.625rem;
}

.save-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.4rem;
}

.text-action:focus-visible,
.batch-danger-btn:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.empty-text,
.specs-empty {
  color: var(--text-muted);
}

.pagination-row {
  display: flex;
  justify-content: flex-end;
  padding: 1rem 0.25rem 0.25rem;
  overflow: auto;
  scrollbar-gutter: stable;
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

:deep(.el-drawer__body) {
  padding-block-start: 0.5rem;
}

.sku-row {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  align-items: center;
  gap: 0.5rem;
  padding: 0.625rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface-muted);
}

.sku-row > button {
  justify-self: end;
}

.upload-row {
  margin-block-start: 0.25rem;
}

.image-preview {
  position: relative;
  display: block;
  inline-size: min(100%, 18rem);
  aspect-ratio: 4 / 3;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-image-stage);
  overflow: clip;
  box-sizing: border-box;
}

.image-preview img {
  position: absolute;
  inset: 0.75rem;
  inline-size: calc(100% - 1.5rem);
  block-size: calc(100% - 1.5rem);
  object-fit: contain;
}

.specs-editor {
  display: grid;
  gap: 0.875rem;
  padding-block-start: 1rem;
  border-block-start: 1px solid var(--border-subtle);
}

.specs-list {
  display: grid;
  gap: 0.625rem;
}

.spec-row {
  display: grid;
  grid-template-columns: minmax(8rem, 0.75fr) minmax(10rem, 1.25fr) auto;
  align-items: center;
  gap: 0.625rem;
}

.specs-heading h2 {
  font-size: var(--text-base);
  letter-spacing: 0;
}

.spec-row > div,
.sku-row > div {
  min-inline-size: 0;
}

.specs-empty {
  padding: 1rem;
  border-radius: var(--radius-md);
  background: var(--bg-surface-muted);
  text-align: center;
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

  .danger-action:hover:not(:disabled),
  .batch-danger-btn:hover:not(:disabled) {
    border-color: var(--color-danger);
    color: var(--color-danger);
  }
}

@media (max-width: 40rem) {
  .filter-field,
  .keyword-field,
  .direction-field {
    flex: 1 1 100%;
  }

  .form-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .span-2 {
    grid-column: auto;
  }

  .spec-row {
    grid-template-columns: minmax(0, 1fr) auto;
  }

  .sku-row {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .sku-row > div:nth-child(3),
  .sku-row > div:nth-child(5) {
    grid-column: 1 / -1;
  }

  .sku-row > button {
    justify-self: start;
  }

  .spec-row > div:nth-child(2) {
    grid-column: 1 / -1;
    grid-row: 2;
  }

  .spec-row > button {
    grid-column: 2;
    grid-row: 1;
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