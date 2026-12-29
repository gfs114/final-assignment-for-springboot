<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  ArrowRight, Check, Close, Cpu, Download, Link, MagicStick, Picture, Plus, RefreshRight, Search, Switch, WarningFilled
} from '@element-plus/icons-vue'
import { theme } from '../../utils/core/theme.js'
import { getDeviceById, getDeviceBySlug, pageDevices } from '../../api/device.js'
import { evaluateUpgradeCheck, parseStructuredVerdictText, streamUpgradeVerdict } from '../../api/decision.js'
import { downloadUpgradeReport } from '../../utils/compare/comparisonImage.js'
import {
  CATEGORY_LIST,
  CATEGORY_MAP,
  DEVICE_KEYWORD_LIMIT,
  formatPrice,
  normalizeAssetUrl,
  normalizeDeviceKeyword
} from '../../utils/core/format.js'

const route = useRoute()
const router = useRouter()

const PAIN_POINTS_BY_CATEGORY = {
  phones: [
    { key: 'battery', label: '续航焦虑' },
    { key: 'charging', label: '充电太慢' },
    { key: 'performance', label: '性能卡顿' },
    { key: 'storage', label: '存储告急' },
    { key: 'weight', label: '机身偏重' },
    { key: 'camera', label: '影像落后' },
    { key: 'screen', label: '屏幕观感一般' }
  ],
  laptops: [
    { key: 'battery', label: '续航焦虑' },
    { key: 'performance', label: '性能卡顿' },
    { key: 'weight', label: '机身偏重' },
    { key: 'storage', label: '存储告急' },
    { key: 'screen', label: '屏幕观感一般' }
  ],
  tablets: [
    { key: 'battery', label: '续航焦虑' },
    { key: 'performance', label: '性能卡顿' },
    { key: 'weight', label: '机身偏重' },
    { key: 'storage', label: '存储告急' },
    { key: 'screen', label: '屏幕观感一般' }
  ],
  headphones: [
    { key: 'battery', label: '续航焦虑' },
    { key: 'anc', label: '降噪与连接体验' },
    { key: 'weight', label: '佩戴偏重' }
  ],
  'mobile-socs': [
    { key: 'performance', label: '性能瓶颈' },
    { key: 'battery', label: '能效与发热' }
  ],
  cpus: [
    { key: 'performance', label: '性能瓶颈' },
    { key: 'battery', label: '功耗与发热' }
  ],
  gpus: [
    { key: 'performance', label: '帧率与算力不足' },
    { key: 'battery', label: '功耗偏高' }
  ]
}

const fromDevice = ref(null)
const toDevice = ref(null)
const selectedPainPoints = ref([])
const customNeed = ref('')
const report = ref(null)
const loadingReport = ref(false)
const reportError = ref('')
const exporting = ref(false)

const aiStreaming = ref(false)
const aiText = ref('')
const aiMeta = ref(null)
const aiNotice = ref('')
let aiAbortController = null

const pickerVisible = ref(false)
const pickerRole = ref('from') // 'from' | 'to'
const pickerCategory = ref('phones')
const pickerKeyword = ref('')
const pickerYear = ref('')
const pickerSortAsc = ref(false)
const pickerPage = ref(1)
const pickerTotal = ref(0)
const pickerList = ref([])
const pickerLoading = ref(false)
const pickerLoadingMore = ref(false)
const failedImages = ref(new Set())

const PICKER_PAGE_SIZE = 24
const PICKER_YEARS = [2026, 2025, 2024, 2023, 2022, 2021, 2020, 2019]

let reportSeq = 0
let pickerSeq = 0
let pickerSearchTimer = null

const activeCategory = computed(() => fromDevice.value?.category || toDevice.value?.category || '')
const lockedCategoryLabel = computed(() => CATEGORY_MAP[activeCategory.value] || activeCategory.value)
const painOptions = computed(() => PAIN_POINTS_BY_CATEGORY[activeCategory.value] || PAIN_POINTS_BY_CATEGORY.phones)
const aiSections = computed(() => parseStructuredVerdictText(aiText.value))
const canEvaluate = computed(() => Boolean(fromDevice.value?.id && toDevice.value?.id && fromDevice.value.id !== toDevice.value.id))

const verdictToneClass = computed(() => {
  const level = report.value?.verdictLevel
  if (level === 'RECOMMEND_NOW') return 'tone-ok'
  if (level === 'WAIT_DISCOUNT') return 'tone-warn'
  return 'tone-muted'
})

function onImageError(id) {
  const next = new Set(failedImages.value)
  next.add(id)
  failedImages.value = next
}

function detailPath(device) {
  return `/device/${encodeURIComponent(device.slug)}`
}

function chipMapPath(chipCategory, slug) {
  return {
    path: '/chip-map',
    query: {
      category: chipCategory || 'mobile-socs',
      ...(slug ? { focus: slug } : {})
    }
  }
}

function stopAiStream() {
  if (aiAbortController) {
    aiAbortController.abort()
    aiAbortController = null
  }
  aiStreaming.value = false
}

function clearAiState() {
  stopAiStream()
  aiText.value = ''
  aiMeta.value = null
  aiNotice.value = ''
}

function syncUpgradeUrl() {
  const nextQuery = { mode: 'upgrade' }
  if (fromDevice.value?.slug) nextQuery.from = fromDevice.value.slug
  if (toDevice.value?.slug) nextQuery.to = toDevice.value.slug
  if (route.query.mode === 'upgrade'
    && route.query.from === nextQuery.from
    && route.query.to === nextQuery.to) {
    return
  }
  router.replace({ path: '/compare', query: nextQuery })
}

async function resolveDeviceParam(param) {
  if (!param) return null
  const text = String(param).trim()
  if (!text) return null
  try {
    if (/^\d+$/.test(text)) {
      return await getDeviceById(Number(text))
    }
    return await getDeviceBySlug(text)
  } catch {
    return null
  }
}

async function hydrateFromRoute() {
  const painParam = typeof route.query.pain === 'string' ? route.query.pain.trim() : ''
  if (painParam) {
    const allowed = new Set(Object.values(PAIN_POINTS_BY_CATEGORY).flat().map((item) => item.key))
    const picked = painParam
      .split(',')
      .map((item) => item.trim())
      .filter((key) => allowed.has(key))
      .slice(0, 3)
    if (picked.length) selectedPainPoints.value = picked
  }
  const fromParam = route.query.from
  const toParam = route.query.to
  if (!fromParam && !toParam) return
  const [resolvedFrom, resolvedTo] = await Promise.all([
    fromParam ? resolveDeviceParam(fromParam) : Promise.resolve(null),
    toParam ? resolveDeviceParam(toParam) : Promise.resolve(null)
  ])
  if (resolvedFrom && resolvedTo && resolvedFrom.category !== resolvedTo.category) {
    // 若 URL 携带跨品类参数，保留意向新机并清空冲突旧机，确保同品类约束成立。
    fromDevice.value = null
    toDevice.value = resolvedTo
    ElMessage.warning('换机体检仅支持同品类设备，请重新选择同品类的旧机型')
    return
  }
  if (resolvedFrom) fromDevice.value = resolvedFrom
  if (resolvedTo) toDevice.value = resolvedTo
}

async function runQuantitativeCheck() {
  if (!canEvaluate.value) {
    report.value = null
    reportError.value = ''
    clearAiState()
    return
  }
  const seq = ++reportSeq
  loadingReport.value = true
  reportError.value = ''
  clearAiState()
  try {
    const data = await evaluateUpgradeCheck({
      fromDeviceId: fromDevice.value.id,
      toDeviceId: toDevice.value.id,
      painPoints: selectedPainPoints.value
    }, { silentError: true })
    if (seq !== reportSeq) return
    report.value = data
  } catch (err) {
    if (seq !== reportSeq) return
    report.value = null
    reportError.value = err?.message || '换机体检计算失败，请稍后重试'
  } finally {
    if (seq === reportSeq) {
      loadingReport.value = false
    }
  }
}

async function runAiDiagnosis() {
  if (!canEvaluate.value) return
  stopAiStream()
  aiStreaming.value = true
  aiText.value = ''
  aiMeta.value = null
  aiNotice.value = ''

  const controller = new AbortController()
  aiAbortController = controller
  try {
    await streamUpgradeVerdict(
      {
        fromDeviceId: fromDevice.value.id,
        toDeviceId: toDevice.value.id,
        painPoints: selectedPainPoints.value,
        customNeed: customNeed.value.trim() || undefined
      },
      {
        onReport(data) {
          report.value = data
        },
        onMeta(meta) {
          aiMeta.value = meta
          if (meta && meta.aiAvailable === false && meta.fallbackReason) {
            aiNotice.value = meta.fallbackReason
          }
        },
        onDelta(chunk) {
          if (chunk?.content) {
            aiText.value += chunk.content
          }
        },
        onError(err) {
          aiNotice.value = err?.message || 'AI 换机诊断暂不可用，已保留量化体检结论'
        }
      },
      controller.signal
    )
  } catch (err) {
    if (!controller.signal.aborted) {
      aiNotice.value = err?.message || 'AI 换机诊断生成失败，已保留量化体检结论'
    }
  } finally {
    if (aiAbortController === controller) {
      aiAbortController = null
      aiStreaming.value = false
    }
  }
}

function togglePainPoint(key) {
  const list = [...selectedPainPoints.value]
  const idx = list.indexOf(key)
  if (idx >= 0) {
    list.splice(idx, 1)
  } else {
    if (list.length >= 3) {
      ElMessage.warning('最多选择 3 项核心痛点，便于精准诊断')
      return
    }
    list.push(key)
  }
  selectedPainPoints.value = list
}

function swapDevices() {
  if (!fromDevice.value && !toDevice.value) return
  const temp = fromDevice.value
  fromDevice.value = toDevice.value
  toDevice.value = temp
  syncUpgradeUrl()
}

function clearSlot(role) {
  if (role === 'from') fromDevice.value = null
  else toDevice.value = null
  report.value = null
  clearAiState()
  syncUpgradeUrl()
}

function clearPickerSearchTimer() {
  if (pickerSearchTimer) {
    clearTimeout(pickerSearchTimer)
    pickerSearchTimer = null
  }
}

function onPickerKeywordInput() {
  clearPickerSearchTimer()
  pickerSearchTimer = setTimeout(() => {
    searchPicker()
  }, 260)
}

function openPicker(role) {
  clearPickerSearchTimer()
  pickerRole.value = role
  pickerKeyword.value = ''
  pickerYear.value = ''
  // 选当前旧机默认按发布时间最早优先，选意向新机默认最新优先，避免旧机弹窗首屏全被新款占满。
  pickerSortAsc.value = role === 'from'
  pickerPage.value = 1
  pickerTotal.value = 0
  const other = role === 'from' ? toDevice.value : fromDevice.value
  pickerCategory.value = other?.category || activeCategory.value || 'phones'
  pickerVisible.value = true
  searchPicker()
}

function selectPickerCategory(cat) {
  if (isPickerCategoryLocked.value || pickerCategory.value === cat) return
  pickerCategory.value = cat
  searchPicker()
}

function selectPickerYear(year) {
  const next = year === '' ? '' : String(year)
  if (pickerYear.value === next) return
  pickerYear.value = next
  searchPicker()
}

function togglePickerSort() {
  pickerSortAsc.value = !pickerSortAsc.value
  searchPicker()
}

const isPickerCategoryLocked = computed(() => {
  const other = pickerRole.value === 'from' ? toDevice.value : fromDevice.value
  return Boolean(other?.category)
})

const lockedPickerCategoryLabel = computed(() => {
  const other = pickerRole.value === 'from' ? toDevice.value : fromDevice.value
  return CATEGORY_MAP[other?.category] || ''
})

const hasMorePicker = computed(() => pickerList.value.length < pickerTotal.value)

async function searchPicker({ append = false } = {}) {
  clearPickerSearchTimer()
  const seq = ++pickerSeq
  const targetPage = append ? pickerPage.value + 1 : 1
  if (append) {
    pickerLoadingMore.value = true
  } else {
    pickerPage.value = 1
    pickerLoading.value = true
  }
  try {
    const selectedYearNum = pickerYear.value ? Number(pickerYear.value) : undefined
    const query = {
      keyword: normalizeDeviceKeyword(pickerKeyword.value) || undefined,
      category: pickerCategory.value || undefined,
      yearFrom: selectedYearNum,
      yearTo: selectedYearNum,
      pageNum: targetPage,
      pageSize: PICKER_PAGE_SIZE,
      orderBy: 'released',
      isAsc: pickerSortAsc.value
    }
    const res = await pageDevices(query)
    if (seq !== pickerSeq) return
    const records = res?.records || []
    pickerTotal.value = Number(res?.total || records.length)
    pickerPage.value = targetPage
    if (append) {
      const seen = new Set(pickerList.value.map((item) => item.id))
      pickerList.value = [...pickerList.value, ...records.filter((item) => !seen.has(item.id))]
    } else {
      pickerList.value = records
    }
  } catch {
    if (seq !== pickerSeq) return
    if (!append) {
      pickerList.value = []
      pickerTotal.value = 0
    }
  } finally {
    if (seq === pickerSeq) {
      pickerLoading.value = false
      pickerLoadingMore.value = false
    }
  }
}

function loadMorePicker() {
  if (pickerLoading.value || pickerLoadingMore.value || !hasMorePicker.value) return
  searchPicker({ append: true })
}

function pickDevice(item) {
  const other = pickerRole.value === 'from' ? toDevice.value : fromDevice.value
  if (other && other.id === item.id) {
    ElMessage.warning('旧机与意向新机不能选择同一款设备')
    return
  }
  if (other && other.category !== item.category) {
    ElMessage.warning(`换机体检仅支持同品类设备，当前已锁定【${CATEGORY_MAP[other.category]}】`)
    return
  }
  if (pickerRole.value === 'from') fromDevice.value = item
  else toDevice.value = item
  pickerVisible.value = false
  syncUpgradeUrl()
}

async function copyUpgradeLink() {
  if (!canEvaluate.value) return
  const href = `${window.location.origin}${router.resolve({
    path: '/compare',
    query: { mode: 'upgrade', from: fromDevice.value.slug, to: toDevice.value.slug }
  }).href}`
  try {
    await navigator.clipboard.writeText(href)
    ElMessage.success('换机体检链接已复制')
  } catch {
    ElMessage.error('复制失败，请手动复制地址栏链接')
  }
}

async function exportUpgradeImage() {
  if (exporting.value || !report.value) return
  exporting.value = true
  try {
    await downloadUpgradeReport({
      report: {
        ...report.value,
        fromDevice: {
          ...report.value.fromDevice,
          image: report.value.fromDevice.image ? normalizeAssetUrl(report.value.fromDevice.image) : ''
        },
        toDevice: {
          ...report.value.toDevice,
          image: report.value.toDevice.image ? normalizeAssetUrl(report.value.toDevice.image) : ''
        }
      },
      aiSections: aiSections.value,
      dark: theme.value === 'dark'
    })
  } catch {
    ElMessage.error('换机体检长图导出失败，请稍后重试')
  } finally {
    exporting.value = false
  }
}

function openFullMatrixCompare() {
  if (!canEvaluate.value) return
  router.push({
    path: '/compare',
    query: { ids: `${fromDevice.value.id},${toDevice.value.id}` }
  })
}

watch(activeCategory, () => {
  const valid = new Set(painOptions.value.map((p) => p.key))
  selectedPainPoints.value = selectedPainPoints.value.filter((k) => valid.has(k))
})

watch(
  [() => fromDevice.value?.id, () => toDevice.value?.id, () => selectedPainPoints.value.join(',')],
  () => {
    runQuantitativeCheck()
  }
)

watch(
  () => [route.query.from, route.query.to],
  ([nextFrom, nextTo], [prevFrom, prevTo]) => {
    if (nextFrom === prevFrom && nextTo === prevTo) return
    if (nextFrom === fromDevice.value?.slug && nextTo === toDevice.value?.slug) return
    hydrateFromRoute()
  }
)

watch(pickerVisible, (visible) => {
  if (!visible) clearPickerSearchTimer()
})

onMounted(() => {
  hydrateFromRoute()
})

onBeforeUnmount(() => {
  clearPickerSearchTimer()
  stopAiStream()
})
</script>

<template>
  <div class="upgrade-panel">
    <section class="upgrade-slots-grid" aria-label="选择当前旧机与意向新机">
      <div class="upgrade-slot" :class="{ 'is-filled': Boolean(fromDevice) }">
        <div class="slot-role-bar">
          <span class="role-badge">当前旧机</span>
          <button
            v-if="fromDevice"
            type="button"
            class="slot-clear-btn"
            aria-label="清空当前旧机"
            @click="clearSlot('from')"
          >
            <el-icon aria-hidden="true"><Close /></el-icon>
          </button>
        </div>

        <template v-if="fromDevice">
          <div class="slot-device-body">
            <div class="slot-thumb">
              <img
                v-if="fromDevice.image && !failedImages.has(fromDevice.id)"
                :src="normalizeAssetUrl(fromDevice.image)"
                :alt="fromDevice.name"
                @error="onImageError(fromDevice.id)"
              >
              <span v-else class="slot-thumb-empty">暂无图片</span>
            </div>
            <div class="slot-meta">
              <router-link class="slot-device-name" :to="detailPath(fromDevice)">{{ fromDevice.name }}</router-link>
              <div class="slot-device-sub">
                <span>{{ formatPrice(fromDevice.price, fromDevice.priceValue) }}</span>
                <span v-if="fromDevice.released">{{ fromDevice.released }}</span>
              </div>
              <button type="button" class="slot-change-btn" @click="openPicker('from')">更换旧机</button>
            </div>
          </div>
        </template>
        <button v-else type="button" class="slot-empty-trigger" @click="openPicker('from')">
          <el-icon class="slot-plus-icon" aria-hidden="true"><Plus /></el-icon>
          <span>选择正在使用的旧机型</span>
        </button>
      </div>

      <div class="upgrade-bridge">
        <button
          type="button"
          class="swap-btn"
          title="互换旧机与新机"
          aria-label="互换旧机与新机"
          :disabled="!fromDevice && !toDevice"
          @click="swapDevices"
        >
          <el-icon aria-hidden="true"><Switch /></el-icon>
        </button>
      </div>

      <div class="upgrade-slot" :class="{ 'is-filled': Boolean(toDevice) }">
        <div class="slot-role-bar">
          <span class="role-badge is-target">意向新机</span>
          <button
            v-if="toDevice"
            type="button"
            class="slot-clear-btn"
            aria-label="清空意向新机"
            @click="clearSlot('to')"
          >
            <el-icon aria-hidden="true"><Close /></el-icon>
          </button>
        </div>

        <template v-if="toDevice">
          <div class="slot-device-body">
            <div class="slot-thumb">
              <img
                v-if="toDevice.image && !failedImages.has(toDevice.id)"
                :src="normalizeAssetUrl(toDevice.image)"
                :alt="toDevice.name"
                @error="onImageError(toDevice.id)"
              >
              <span v-else class="slot-thumb-empty">暂无图片</span>
            </div>
            <div class="slot-meta">
              <router-link class="slot-device-name" :to="detailPath(toDevice)">{{ toDevice.name }}</router-link>
              <div class="slot-device-sub">
                <span>{{ formatPrice(toDevice.price, toDevice.priceValue) }}</span>
                <span v-if="toDevice.released">{{ toDevice.released }}</span>
              </div>
              <button type="button" class="slot-change-btn" @click="openPicker('to')">更换新机</button>
            </div>
          </div>
        </template>
        <button v-else type="button" class="slot-empty-trigger" @click="openPicker('to')">
          <el-icon class="slot-plus-icon" aria-hidden="true"><Plus /></el-icon>
          <span>选择计划升级的新机型</span>
        </button>
      </div>
    </section>

    <section class="pain-points-bar" aria-label="勾选旧机痛点">
      <span class="pain-label">当前痛点（最多选 3 项）</span>
      <div class="pain-chips">
        <button
          v-for="item in painOptions"
          :key="item.key"
          type="button"
          class="pain-chip"
          :class="{ 'is-active': selectedPainPoints.includes(item.key) }"
          :aria-pressed="selectedPainPoints.includes(item.key)"
          @click="togglePainPoint(item.key)"
        >
          <el-icon v-if="selectedPainPoints.includes(item.key)" aria-hidden="true"><Check /></el-icon>
          <span>{{ item.label }}</span>
        </button>
      </div>
    </section>

    <div v-if="loadingReport" class="upgrade-skeleton" aria-hidden="true"></div>
    <div v-else-if="reportError" class="upgrade-error">
      <p>{{ reportError }}</p>
      <button type="button" class="tech-btn-secondary" @click="runQuantitativeCheck">重新体检</button>
    </div>

    <template v-else-if="report">
      <section class="verdict-hero" :class="verdictToneClass" aria-labelledby="upgrade-score-heading">
        <div class="verdict-score-col">
          <span class="score-num">{{ report.upgradeScore }}</span>
          <span class="score-unit">/ 100</span>
        </div>
        <div class="verdict-copy-col">
          <div class="verdict-badge-row">
            <h2 id="upgrade-score-heading" class="verdict-tier-title">{{ report.verdictLabel }}</h2>
            <span class="gap-pill">{{ report.releaseGapLabel }}</span>
          </div>
          <p class="verdict-summary-text">{{ report.verdictSummary }}</p>
          <p class="verdict-price-text">{{ report.priceSummary }}</p>
        </div>
        <div class="verdict-hero-actions">
          <button type="button" class="tech-btn-primary" :disabled="exporting" @click="exportUpgradeImage">
            <el-icon aria-hidden="true"><Download /></el-icon>
            <span>{{ exporting ? '生成中…' : '导出体检长图' }}</span>
          </button>
          <button type="button" class="tech-btn-secondary" @click="copyUpgradeLink">
            <el-icon aria-hidden="true"><Link /></el-icon>
            <span>复制链接</span>
          </button>
          <button type="button" class="tech-btn-secondary" @click="openFullMatrixCompare">
            <span>转入详规横评</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </button>
        </div>
      </section>

      <section v-if="report.metrics?.length" class="upgrade-block" aria-labelledby="upgrade-metrics-title">
        <h2 id="upgrade-metrics-title" class="block-title">硬件跃升量化</h2>
        <div class="metric-delta-grid">
          <article
            v-for="item in report.metrics"
            :key="item.key"
            class="metric-delta-card"
            :class="`impact-${item.impact}`"
          >
            <div class="metric-head">
              <span class="metric-label">{{ item.label }}</span>
              <span class="metric-delta-pill">{{ item.deltaText }}</span>
            </div>
            <div class="metric-flow">
              <span class="metric-from">{{ item.fromDisplay }}</span>
              <span class="metric-arrow" aria-hidden="true">→</span>
              <span class="metric-to">{{ item.toDisplay }}</span>
            </div>
          </article>
        </div>
      </section>

      <section v-if="report.chipComparison?.available" class="upgrade-block" aria-labelledby="upgrade-chip-title">
        <div class="block-head-row">
          <h2 id="upgrade-chip-title" class="block-title">
            <el-icon aria-hidden="true"><Cpu /></el-icon>
            <span>核心芯片跨代联动</span>
          </h2>
          <router-link
            v-if="report.chipComparison.toChipSlug"
            class="chip-jump-link"
            :to="chipMapPath(report.chipComparison.chipCategory, report.chipComparison.toChipSlug)"
          >
            <span>在芯片图谱中查看</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </router-link>
        </div>
        <div class="chip-compare-card">
          <div class="chip-col">
            <span class="chip-role">旧机芯片</span>
            <router-link
              v-if="report.chipComparison.fromChipSlug"
              class="chip-name"
              :to="chipMapPath(report.chipComparison.chipCategory, report.chipComparison.fromChipSlug)"
            >
              {{ report.chipComparison.fromChipName }}
            </router-link>
            <span v-else class="chip-name is-muted">未收录独立芯片</span>
            <div class="chip-specs-row">
              <span>制程：{{ report.chipComparison.fromChipProcess }}</span>
              <span>主频：{{ report.chipComparison.fromChipFreq }}</span>
            </div>
          </div>
          <div class="chip-arrow-col" aria-hidden="true">→</div>
          <div class="chip-col">
            <span class="chip-role is-target">新机芯片</span>
            <router-link
              v-if="report.chipComparison.toChipSlug"
              class="chip-name"
              :to="chipMapPath(report.chipComparison.chipCategory, report.chipComparison.toChipSlug)"
            >
              {{ report.chipComparison.toChipName }}
            </router-link>
            <span v-else class="chip-name is-muted">未收录独立芯片</span>
            <div class="chip-specs-row">
              <span>制程：{{ report.chipComparison.toChipProcess }}</span>
              <span>主频：{{ report.chipComparison.toChipFreq }}</span>
            </div>
          </div>
        </div>
        <p class="chip-summary">{{ report.chipComparison.summary }}</p>
      </section>

      <section v-if="report.painPointFindings?.length" class="upgrade-block" aria-labelledby="upgrade-pain-title">
        <h2 id="upgrade-pain-title" class="block-title">痛点解决度诊断</h2>
        <div class="pain-findings-grid">
          <article
            v-for="item in report.painPointFindings"
            :key="item.key"
            class="pain-finding-card"
            :class="`status-${item.status}`"
          >
            <div class="finding-head">
              <span class="finding-label">{{ item.label }}</span>
              <span class="finding-badge">{{ item.statusLabel }}</span>
            </div>
            <p class="finding-detail">{{ item.detail }}</p>
          </article>
        </div>
      </section>

      <section class="upgrade-block ai-upgrade-block" aria-labelledby="upgrade-ai-title">
        <div class="block-head-row">
          <h2 id="upgrade-ai-title" class="block-title">
            <el-icon class="ai-icon-accent" aria-hidden="true"><MagicStick /></el-icon>
            <span>AI 换机诊断</span>
          </h2>
          <span v-if="aiMeta?.aiAvailable" class="ai-model-tag">
            {{ aiMeta.model }}<template v-if="aiMeta.ragHits > 0"> · 引用 {{ aiMeta.ragHits }} 条评测</template>
          </span>
        </div>

        <form class="ai-upgrade-form" @submit.prevent="runAiDiagnosis">
          <label class="visually-hidden" for="upgrade-custom-need">补充换机预算或使用习惯</label>
          <input
            id="upgrade-custom-need"
            v-model="customNeed"
            type="text"
            class="ai-upgrade-input"
            maxlength="120"
            placeholder="可选：补充使用习惯或预算（如再战三年、重度拍照、双持主力等）"
          >
          <button v-if="aiStreaming" type="button" class="tech-btn-secondary" @click="stopAiStream">停止生成</button>
          <button type="submit" class="tech-btn-primary" :disabled="aiStreaming">
            <el-icon aria-hidden="true"><RefreshRight v-if="aiSections.length && !aiStreaming" /><MagicStick v-else /></el-icon>
            <span>{{ aiStreaming ? '诊断生成中…' : aiSections.length ? '重新诊断' : '生成 AI 换机建议' }}</span>
          </button>
        </form>

        <div v-if="aiSections.length" class="ai-sections-grid">
          <article v-for="(sec, idx) in aiSections" :key="idx" class="ai-sec-card">
            <h3 class="ai-sec-title">{{ sec.title }}</h3>
            <p class="ai-sec-body">{{ sec.body }}</p>
          </article>
        </div>
        <div v-else-if="aiStreaming" class="ai-loading-row" role="status">
          <span class="loading-dot" aria-hidden="true"></span>
          <span>正在结合跨代参数与站内评测生成换机诊断…</span>
        </div>
        <p v-if="aiNotice" class="ai-notice-row" role="status">
          <el-icon aria-hidden="true"><WarningFilled /></el-icon>
          <span>{{ aiNotice }}</span>
        </p>
      </section>
    </template>

    <el-dialog
      v-model="pickerVisible"
      append-to-body
      class="upgrade-picker-dialog"
      modal-class="upgrade-picker-overlay"
      width="min(35rem, 94vw)"
      align-center
      destroy-on-close
    >
      <template #header="{ titleId }">
        <div class="upgrade-dialog-heading">
          <h2 :id="titleId" class="upgrade-dialog-title">
            {{ pickerRole === 'from' ? '选择当前在用旧机' : '选择计划入手新机' }}
          </h2>
        </div>
      </template>

      <div class="upgrade-dialog-category-bar" role="group" aria-label="按品类筛选">
        <template v-if="isPickerCategoryLocked">
          <span class="upgrade-dialog-lock-pill">已锁定同品类：仅可选【{{ lockedPickerCategoryLabel }}】</span>
        </template>
        <template v-else>
          <button
            v-for="cat in CATEGORY_LIST"
            :key="cat.value"
            type="button"
            class="upgrade-dialog-cat-chip"
            :class="{ 'is-active': pickerCategory === cat.value }"
            @click="selectPickerCategory(cat.value)"
          >
            {{ cat.label }}
          </button>
        </template>
      </div>

      <form class="upgrade-dialog-search" @submit.prevent="searchPicker()">
        <label class="visually-hidden" for="upgrade-picker-keyword">搜索机型</label>
        <el-input
          id="upgrade-picker-keyword"
          v-model="pickerKeyword"
          :prefix-icon="Search"
          clearable
          :maxlength="DEVICE_KEYWORD_LIMIT"
          placeholder="搜索设备名称（支持输入历代老型号）"
          @input="onPickerKeywordInput"
          @clear="searchPicker()"
          @keydown.enter.prevent="searchPicker()"
        />
        <button type="submit" class="upgrade-dialog-search-btn">搜索</button>
      </form>

      <div class="upgrade-dialog-filter-row" role="group" aria-label="按年份筛选与排序">
        <div class="upgrade-dialog-year-chips">
          <button
            type="button"
            class="upgrade-dialog-year-chip"
            :class="{ 'is-active': pickerYear === '' }"
            @click="selectPickerYear('')"
          >
            全部年份
          </button>
          <button
            v-for="year in PICKER_YEARS"
            :key="year"
            type="button"
            class="upgrade-dialog-year-chip"
            :class="{ 'is-active': pickerYear === String(year) }"
            @click="selectPickerYear(year)"
          >
            {{ year }}
          </button>
        </div>
        <button
          type="button"
          class="upgrade-dialog-sort-btn"
          :aria-label="pickerSortAsc ? '当前按最早优先排列，点击切换为最新优先' : '当前按最新优先排列，点击切换为最早优先'"
          @click="togglePickerSort"
        >
          {{ pickerSortAsc ? '最早优先 ↑' : '最新优先 ↓' }}
        </button>
      </div>

      <p v-if="pickerLoading" class="upgrade-dialog-tip" role="status">正在加载</p>
      <template v-else-if="pickerList.length">
        <ul class="upgrade-dialog-list" aria-label="可选机型">
          <li v-for="item in pickerList" :key="item.id">
            <span class="upgrade-dialog-thumb" aria-hidden="true">
              <img
                v-if="item.image && !failedImages.has(item.id)"
                :src="normalizeAssetUrl(item.image)"
                alt=""
                loading="lazy"
                @error="onImageError(item.id)"
              >
              <el-icon v-else><Picture /></el-icon>
            </span>
            <div class="upgrade-dialog-info">
              <span class="upgrade-dialog-name">{{ item.name }}</span>
              <span class="upgrade-dialog-meta-line">
                <span class="upgrade-dialog-cat-tag">{{ item.released || CATEGORY_MAP[item.category] }}</span>
                <span class="upgrade-dialog-price">{{ formatPrice(item.price, item.priceValue) }}</span>
              </span>
            </div>
            <button
              type="button"
              class="upgrade-dialog-add"
              :disabled="(pickerRole === 'from' && toDevice?.id === item.id) || (pickerRole === 'to' && fromDevice?.id === item.id)"
              @click="pickDevice(item)"
            >
              选择
            </button>
          </li>
        </ul>
        <div class="upgrade-dialog-footer">
          <span class="upgrade-dialog-count">已显示 {{ pickerList.length }} / 共 {{ pickerTotal }} 款</span>
          <button
            v-if="hasMorePicker"
            type="button"
            class="upgrade-dialog-more-btn"
            :disabled="pickerLoadingMore"
            @click="loadMorePicker"
          >
            {{ pickerLoadingMore ? '加载中…' : '加载更多机型' }}
          </button>
        </div>
      </template>
      <p v-else class="upgrade-dialog-tip" role="status">未找到匹配机型</p>
    </el-dialog>
  </div>
</template>

<style scoped>
.upgrade-panel {
  display: flex;
  flex-direction: column;
  gap: 1.25rem;
}

.upgrade-slots-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: stretch;
  gap: 0.875rem;
}

.upgrade-slot {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  padding: 1rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.875rem;
  background: var(--tech-surface);
}

.slot-role-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.role-badge {
  display: inline-flex;
  align-items: center;
  height: 1.5rem;
  padding-inline: 0.625rem;
  border-radius: 999px;
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  font-size: 0.75rem;
  font-weight: 600;
}

.role-badge.is-target {
  background: color-mix(in srgb, var(--tech-red) 12%, transparent);
  color: var(--tech-red);
}

.slot-clear-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  inline-size: 1.75rem;
  block-size: 1.75rem;
  border: 1px solid transparent;
  border-radius: 999px;
  background: transparent;
  color: var(--tech-ink-3);
  cursor: pointer;
}

.slot-clear-btn:hover {
  background: var(--tech-tile);
  color: var(--tech-ink);
}

.slot-device-body {
  display: flex;
  align-items: center;
  gap: 1rem;
}

.slot-thumb {
  flex: none;
  display: flex;
  align-items: center;
  justify-content: center;
  inline-size: 5.5rem;
  block-size: 5.5rem;
  padding: 0.5rem;
  border-radius: 0.75rem;
  background: #f5f5f7;
}

.slot-thumb img {
  max-inline-size: 100%;
  max-block-size: 100%;
  object-fit: contain;
  mix-blend-mode: multiply;
}

.slot-thumb-empty {
  font-size: 0.75rem;
  color: #6f7070;
}

.slot-meta {
  min-inline-size: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 0.35rem;
}

.slot-device-name {
  font-size: 1rem;
  font-weight: 600;
  color: var(--tech-ink);
  text-decoration: none;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.slot-device-name:hover {
  text-decoration: underline;
}

.slot-device-sub {
  display: flex;
  flex-wrap: wrap;
  gap: 0.625rem;
  font-family: var(--tech-font-mono);
  font-size: 0.8125rem;
  color: var(--tech-ink-2);
}

.slot-change-btn {
  align-self: flex-start;
  margin-top: 0.25rem;
  height: 1.75rem;
  padding-inline: 0.75rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-tile);
  color: var(--tech-ink);
  font: inherit;
  font-size: 0.75rem;
  cursor: pointer;
}

.slot-change-btn:hover {
  border-color: var(--tech-rule-strong);
}

.slot-empty-trigger {
  flex: 1;
  min-block-size: 6rem;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 0.45rem;
  border: 1px dashed var(--tech-rule-strong);
  border-radius: 0.75rem;
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  font: inherit;
  font-size: 0.875rem;
  cursor: pointer;
  transition: border-color 140ms ease, color 140ms ease;
}

.slot-empty-trigger:hover {
  border-color: var(--tech-ink);
  color: var(--tech-ink);
}

.slot-plus-icon {
  font-size: 1.25rem;
}

.upgrade-bridge {
  display: flex;
  align-items: center;
  justify-content: center;
}

.swap-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  inline-size: 2.5rem;
  block-size: 2.5rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-surface);
  color: var(--tech-ink);
  cursor: pointer;
  transition: border-color 140ms ease, background-color 140ms ease;
}

.swap-btn:hover:not(:disabled) {
  border-color: var(--tech-ink);
  background: var(--tech-tile);
}

.swap-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.pain-points-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.625rem 0.875rem;
  padding: 0.75rem 1rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.75rem;
  background: var(--tech-tile);
}

.pain-label {
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--tech-ink-2);
}

.pain-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem;
}

.pain-chip {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  height: 1.875rem;
  padding-inline: 0.75rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-surface);
  color: var(--tech-ink-2);
  font: inherit;
  font-size: 0.8125rem;
  cursor: pointer;
  transition: border-color 140ms ease, background-color 140ms ease, color 140ms ease;
}

.pain-chip.is-active {
  border-color: var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.verdict-hero {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 1.25rem;
  padding: 1.25rem 1.375rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.875rem;
  background: var(--tech-surface);
}

.verdict-hero.tone-ok {
  border-color: color-mix(in srgb, var(--tech-ok) 45%, var(--tech-rule));
  background: color-mix(in srgb, var(--tech-ok) 5%, var(--tech-surface));
}

.verdict-hero.tone-warn {
  border-color: color-mix(in srgb, var(--tech-warn) 45%, var(--tech-rule));
  background: color-mix(in srgb, var(--tech-warn) 5%, var(--tech-surface));
}

.verdict-score-col {
  display: flex;
  align-items: baseline;
  gap: 0.25rem;
  padding-inline-end: 1.125rem;
  border-inline-end: 1px solid var(--tech-rule);
}

.score-num {
  font-family: var(--tech-font-mono);
  font-size: 2.5rem;
  font-weight: 700;
  line-height: 1;
  font-variant-numeric: tabular-nums;
  color: var(--tech-ink);
}

.tone-ok .score-num { color: var(--tech-ok); }
.tone-warn .score-num { color: var(--tech-warn); }

.score-unit {
  font-family: var(--tech-font-mono);
  font-size: 0.875rem;
  color: var(--tech-ink-3);
}

.verdict-copy-col {
  min-inline-size: 0;
  display: flex;
  flex-direction: column;
  gap: 0.35rem;
}

.verdict-badge-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.625rem;
}

.verdict-tier-title {
  margin: 0;
  font-size: 1.125rem;
  font-weight: 700;
  color: var(--tech-ink);
  letter-spacing: 0;
}

.gap-pill {
  padding: 0.15rem 0.625rem;
  border-radius: 999px;
  background: var(--tech-tile);
  color: var(--tech-ink-2);
  font-size: 0.75rem;
  font-weight: 500;
}

.verdict-summary-text {
  margin: 0;
  font-size: 0.875rem;
  line-height: 1.55;
  color: var(--tech-ink);
}

.verdict-price-text {
  margin: 0;
  font-family: var(--tech-font-mono);
  font-size: 0.8125rem;
  color: var(--tech-ink-2);
}

.verdict-hero-actions {
  display: flex;
  flex-direction: column;
  gap: 0.45rem;
}

.tech-btn-primary,
.tech-btn-secondary {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.375rem;
  height: 2.125rem;
  padding-inline: 0.9375rem;
  border-radius: 999px;
  font: inherit;
  font-size: 0.8125rem;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
}

.tech-btn-primary {
  border: 1px solid var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.tech-btn-primary:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.tech-btn-secondary {
  border: 1px solid var(--tech-rule);
  background: var(--tech-surface);
  color: var(--tech-ink);
}

.tech-btn-secondary:hover {
  border-color: var(--tech-rule-strong);
  background: var(--tech-tile);
}

.upgrade-block {
  display: flex;
  flex-direction: column;
  gap: 0.875rem;
  padding: 1.125rem 1.25rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.875rem;
  background: var(--tech-surface);
}

.block-head-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.block-title {
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
  margin: 0;
  font-size: 0.9375rem;
  font-weight: 600;
  color: var(--tech-ink);
  letter-spacing: 0;
}

.ai-icon-accent {
  color: var(--tech-red);
}

.metric-delta-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(12.5rem, 1fr));
  gap: 0.625rem;
}

.metric-delta-card {
  display: flex;
  flex-direction: column;
  gap: 0.45rem;
  padding: 0.75rem 0.875rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.625rem;
  background: var(--tech-tile);
}

.metric-delta-card.impact-positive {
  border-color: color-mix(in srgb, var(--tech-ok) 35%, var(--tech-rule));
}

.metric-delta-card.impact-negative {
  border-color: color-mix(in srgb, var(--tech-red) 35%, var(--tech-rule));
}

.metric-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.metric-label {
  font-size: 0.8125rem;
  color: var(--tech-ink-2);
}

.metric-delta-pill {
  font-family: var(--tech-font-mono);
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--tech-ink-2);
}

.impact-positive .metric-delta-pill { color: var(--tech-ok); }
.impact-negative .metric-delta-pill { color: var(--tech-red); }

.metric-flow {
  display: flex;
  align-items: baseline;
  gap: 0.45rem;
  font-family: var(--tech-font-mono);
  font-size: 0.875rem;
}

.metric-from { color: var(--tech-ink-3); }
.metric-arrow { color: var(--tech-ink-3); }
.metric-to { color: var(--tech-ink); font-weight: 600; }

.chip-jump-link {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  font-size: 0.8125rem;
  color: var(--tech-red);
  text-decoration: none;
  font-weight: 500;
}

.chip-jump-link:hover {
  text-decoration: underline;
}

.chip-compare-card {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: center;
  gap: 0.875rem;
  padding: 0.875rem 1rem;
  border-radius: 0.625rem;
  background: var(--tech-tile);
}

.chip-col {
  min-inline-size: 0;
  display: flex;
  flex-direction: column;
  gap: 0.3rem;
}

.chip-role {
  font-size: 0.75rem;
  color: var(--tech-ink-3);
}

.chip-role.is-target {
  color: var(--tech-red);
  font-weight: 600;
}

.chip-name {
  font-size: 0.9375rem;
  font-weight: 600;
  color: var(--tech-ink);
  text-decoration: none;
}

.chip-name:hover:not(.is-muted) {
  text-decoration: underline;
}

.chip-name.is-muted {
  color: var(--tech-ink-3);
  font-weight: 400;
}

.chip-specs-row {
  display: flex;
  flex-wrap: wrap;
  gap: 0.75rem;
  font-family: var(--tech-font-mono);
  font-size: 0.75rem;
  color: var(--tech-ink-2);
}

.chip-arrow-col {
  font-size: 1.25rem;
  font-weight: 700;
  color: var(--tech-red);
}

.chip-summary {
  margin: 0;
  font-size: 0.8125rem;
  line-height: 1.6;
  color: var(--tech-ink-2);
}

.pain-findings-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(15rem, 1fr));
  gap: 0.625rem;
}

.pain-finding-card {
  display: flex;
  flex-direction: column;
  gap: 0.35rem;
  padding: 0.75rem 0.875rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.625rem;
  background: var(--tech-tile);
}

.finding-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.finding-label {
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--tech-ink);
}

.finding-badge {
  padding: 0.125rem 0.5rem;
  border-radius: 999px;
  font-size: 0.75rem;
  font-weight: 600;
  background: var(--tech-surface);
  color: var(--tech-ink-2);
}

.status-improved .finding-badge {
  background: color-mix(in srgb, var(--tech-ok) 14%, transparent);
  color: var(--tech-ok);
}

.status-regressed .finding-badge {
  background: color-mix(in srgb, var(--tech-red) 14%, transparent);
  color: var(--tech-red);
}

.status-moderate .finding-badge {
  background: color-mix(in srgb, var(--tech-warn) 14%, transparent);
  color: var(--tech-warn);
}

.finding-detail {
  margin: 0;
  font-size: 0.8125rem;
  line-height: 1.55;
  color: var(--tech-ink-2);
}

.ai-model-tag {
  font-family: var(--tech-font-mono);
  font-size: 0.75rem;
  color: var(--tech-ink-3);
}

.ai-upgrade-form {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem;
}

.ai-upgrade-input {
  flex: 1 1 16rem;
  min-inline-size: 0;
  height: 2.125rem;
  padding-inline: 0.875rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-tile);
  color: var(--tech-ink);
  font: inherit;
  font-size: 0.8125rem;
  outline: none;
}

.ai-upgrade-input:focus {
  border-color: var(--tech-ink);
  background: var(--tech-surface);
}

.ai-sections-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(15rem, 1fr));
  gap: 0.75rem;
}

.ai-sec-card {
  display: flex;
  flex-direction: column;
  gap: 0.35rem;
  padding: 0.75rem 0.875rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.625rem;
  background: var(--tech-tile);
}

.ai-sec-title {
  margin: 0;
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--tech-red);
  letter-spacing: 0;
}

.ai-sec-body {
  margin: 0;
  font-size: 0.8125rem;
  line-height: 1.65;
  color: var(--tech-ink);
  white-space: pre-line;
}

.ai-loading-row {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
  font-size: 0.8125rem;
  color: var(--tech-ink-2);
}

.loading-dot {
  inline-size: 0.5rem;
  block-size: 0.5rem;
  border-radius: 999px;
  background: var(--tech-red);
  animation: pulseDot 1.1s ease-in-out infinite;
}

.ai-notice-row {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  margin: 0;
  font-size: 0.75rem;
  color: var(--tech-warn);
}

.upgrade-skeleton {
  block-size: 16rem;
  border-radius: 0.875rem;
  background: var(--tech-tile);
  animation: pulseDot 1.4s ease-in-out infinite;
}

.upgrade-error {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
  padding: 1rem 1.25rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.75rem;
  background: var(--tech-tile);
}

.visually-hidden {
  position: absolute;
  inline-size: 1px;
  block-size: 1px;
  overflow: hidden;
  clip-path: inset(50%);
}

@media (max-width: 820px) {
  .upgrade-slots-grid,
  .verdict-hero,
  .chip-compare-card {
    grid-template-columns: minmax(0, 1fr);
  }
  .verdict-score-col {
    padding-inline-end: 0;
    padding-block-end: 0.75rem;
    border-inline-end: 0;
    border-block-end: 1px solid var(--tech-rule);
  }
  .verdict-hero-actions {
    flex-direction: row;
    flex-wrap: wrap;
  }
}

@keyframes pulseDot {
  0%, 100% { opacity: 0.45; }
  50% { opacity: 1; }
}
</style>

<style>
/* append-to-body 挂载至 body 的换机选机弹窗样式，兼容浅色与深色主题并避免被父级动效容器裁切。 */
.upgrade-picker-overlay {
  background: rgb(0 0 0 / 34%);
}

[data-theme="dark"] .upgrade-picker-overlay {
  background: rgb(0 0 0 / 66%);
}

.upgrade-picker-dialog.el-dialog {
  --up-surface: #ffffff;
  --up-ink: #040404;
  --up-muted: #595a5a;
  --up-line: #d8d9d9;
  --up-fill: #f4f4f4;
  --el-dialog-bg-color: var(--up-surface);
  --el-dialog-padding-primary: clamp(1.125rem, 3.5vw, 1.5rem);
  --el-dialog-box-shadow: 0 24px 64px rgb(0 0 0 / 18%);
  display: flex;
  flex-direction: column;
  max-block-size: min(40rem, 84dvh);
  border: 1px solid var(--up-line);
  border-radius: 1.5rem;
  background: var(--up-surface);
  color: var(--up-ink);
  overflow: hidden;
}

[data-theme="dark"] .upgrade-picker-dialog.el-dialog {
  --up-surface: #181818;
  --up-ink: #ffffff;
  --up-muted: #b1b3b3;
  --up-line: #2c2c2c;
  --up-fill: #232323;
  --el-dialog-box-shadow: 0 24px 64px rgb(0 0 0 / 55%);
}

.upgrade-picker-dialog .el-dialog__header {
  margin: 0;
  padding-block-end: 0.875rem;
  padding-inline-end: 3.25rem;
}

.upgrade-picker-dialog .el-dialog__headerbtn {
  top: clamp(1rem, 3vw, 1.25rem);
  right: clamp(1rem, 3vw, 1.25rem);
  inline-size: 2.375rem;
  block-size: 2.375rem;
  border: 1px solid var(--up-line);
  border-radius: 999px;
  background: var(--up-fill);
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.upgrade-picker-dialog .el-dialog__headerbtn:hover {
  border-color: var(--up-ink);
}

.upgrade-picker-dialog .el-dialog__close {
  color: var(--up-ink);
  font-size: 1rem;
}

.upgrade-picker-dialog .el-dialog__body {
  display: flex;
  flex-direction: column;
  flex: 1;
  min-block-size: 0;
  padding-top: 0;
  color: var(--up-ink);
}

.upgrade-dialog-heading {
  min-inline-size: 0;
}

.upgrade-dialog-title {
  margin: 0;
  font-size: 1.1875rem;
  font-weight: 500;
  color: var(--up-ink);
  letter-spacing: 0;
  line-height: 1.3;
}

.upgrade-dialog-category-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 0.4rem;
  flex: none;
  margin-block-end: 0.75rem;
}

.upgrade-dialog-lock-pill {
  display: inline-flex;
  align-items: center;
  min-block-size: 1.85rem;
  padding-inline: 0.75rem;
  border: 1px solid var(--up-line);
  border-radius: 999px;
  background: var(--up-fill);
  color: var(--up-ink);
  font-size: 0.75rem;
  font-weight: 500;
}

.upgrade-dialog-cat-chip {
  height: 1.875rem;
  padding-inline: 0.75rem;
  border: 1px solid var(--up-line);
  border-radius: 999px;
  background: transparent;
  color: var(--up-muted);
  font: inherit;
  font-size: 0.75rem;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 150ms ease, border-color 150ms ease, color 150ms ease;
}

.upgrade-dialog-cat-chip:hover {
  border-color: var(--up-ink);
  color: var(--up-ink);
}

.upgrade-dialog-cat-chip.is-active {
  border-color: var(--up-ink);
  background: var(--up-ink);
  color: var(--up-surface);
}

.upgrade-dialog-search {
  display: flex;
  flex: none;
  gap: 0.5rem;
  margin-block-end: 0.625rem;
}

.upgrade-dialog-filter-row {
  display: flex;
  flex: none;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  margin-block-end: 0.75rem;
}

.upgrade-dialog-year-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 0.3rem;
}

.upgrade-dialog-year-chip {
  height: 1.6875rem;
  padding-inline: 0.55rem;
  border: 1px solid var(--up-line);
  border-radius: 999px;
  background: transparent;
  color: var(--up-muted);
  font: inherit;
  font-size: 0.72rem;
  font-variant-numeric: tabular-nums;
  cursor: pointer;
  transition: background-color 140ms ease, border-color 140ms ease, color 140ms ease;
}

.upgrade-dialog-year-chip:hover {
  border-color: var(--up-ink);
  color: var(--up-ink);
}

.upgrade-dialog-year-chip.is-active {
  border-color: var(--up-ink);
  background: var(--up-ink);
  color: var(--up-surface);
}

.upgrade-dialog-sort-btn {
  flex: none;
  height: 1.6875rem;
  padding-inline: 0.65rem;
  border: 1px solid var(--up-line);
  border-radius: 999px;
  background: var(--up-fill);
  color: var(--up-ink);
  font: inherit;
  font-size: 0.72rem;
  font-weight: 500;
  cursor: pointer;
  transition: border-color 140ms ease, background-color 140ms ease;
}

.upgrade-dialog-sort-btn:hover {
  border-color: var(--up-ink);
}

.upgrade-dialog-search .el-input {
  --el-input-bg-color: var(--up-fill);
  --el-input-border-color: var(--up-line);
  --el-input-text-color: var(--up-ink);
  --el-input-placeholder-color: var(--up-muted);
  --el-input-icon-color: var(--up-muted);
  --el-input-focus-border-color: var(--up-ink);
  flex: 1;
  min-inline-size: 0;
}

.upgrade-dialog-search .el-input__wrapper {
  min-block-size: 2.5rem;
  padding-inline: 0.875rem;
  border: 1px solid var(--up-line);
  border-radius: 0.625rem;
  background: var(--up-fill);
  box-shadow: none;
}

.upgrade-dialog-search .el-input__wrapper.is-focus {
  border-color: var(--up-ink);
  box-shadow: 0 0 0 1px var(--up-ink);
}

.upgrade-dialog-search-btn {
  flex: none;
  height: 2.5rem;
  padding-inline: 1.125rem;
  border: 1px solid var(--up-ink);
  border-radius: 999px;
  background: var(--up-ink);
  color: var(--up-surface);
  font: inherit;
  font-size: 0.8125rem;
  font-weight: 500;
  cursor: pointer;
}

.upgrade-dialog-search-btn:hover {
  opacity: 0.88;
}

.upgrade-dialog-list {
  flex: 1;
  min-block-size: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  margin: 0;
  padding: 0;
  list-style: none;
}

.upgrade-dialog-list li {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  padding: 0.625rem 0.25rem;
}

.upgrade-dialog-list li + li {
  border-top: 1px solid var(--up-line);
}

.upgrade-dialog-thumb {
  flex: none;
  inline-size: 2.875rem;
  block-size: 2.875rem;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--up-line);
  border-radius: 0.55rem;
  background: #f5f5f7;
  color: #6f7070;
}

.upgrade-dialog-thumb img {
  max-inline-size: 84%;
  max-block-size: 84%;
  object-fit: contain;
  mix-blend-mode: multiply;
}

.upgrade-dialog-info {
  min-inline-size: 0;
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 0.2rem;
}

.upgrade-dialog-name {
  font-size: 0.875rem;
  font-weight: 500;
  color: var(--up-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.upgrade-dialog-meta-line {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  font-size: 0.75rem;
  color: var(--up-muted);
}

.upgrade-dialog-cat-tag {
  padding: 0.05rem 0.4rem;
  border: 1px solid var(--up-line);
  border-radius: 4px;
  background: var(--up-fill);
}

.upgrade-dialog-price {
  font-variant-numeric: tabular-nums;
}

.upgrade-dialog-add {
  flex: none;
  height: 2rem;
  padding-inline: 0.9375rem;
  border: 1px solid var(--up-line);
  border-radius: 999px;
  background: var(--up-fill);
  color: var(--up-ink);
  font: inherit;
  font-size: 0.75rem;
  font-weight: 500;
  cursor: pointer;
  transition: background-color 150ms ease, border-color 150ms ease, color 150ms ease;
}

.upgrade-dialog-add:hover:not(:disabled) {
  border-color: var(--up-ink);
  background: var(--up-ink);
  color: var(--up-surface);
}

.upgrade-dialog-add:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.upgrade-dialog-footer {
  flex: none;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  padding-top: 0.75rem;
  margin-top: 0.25rem;
  border-top: 1px solid var(--up-line);
}

.upgrade-dialog-count {
  font-size: 0.75rem;
  font-variant-numeric: tabular-nums;
  color: var(--up-muted);
}

.upgrade-dialog-more-btn {
  height: 2rem;
  padding-inline: 0.9375rem;
  border: 1px solid var(--up-line);
  border-radius: 999px;
  background: var(--up-fill);
  color: var(--up-ink);
  font: inherit;
  font-size: 0.75rem;
  font-weight: 500;
  cursor: pointer;
  transition: border-color 140ms ease, background-color 140ms ease, color 140ms ease;
}

.upgrade-dialog-more-btn:hover:not(:disabled) {
  border-color: var(--up-ink);
  background: var(--up-ink);
  color: var(--up-surface);
}

.upgrade-dialog-more-btn:disabled {
  opacity: 0.55;
  cursor: wait;
}

.upgrade-dialog-tip {
  margin: 2rem 0;
  text-align: center;
  font-size: 0.8125rem;
  color: var(--up-muted);
}
</style>
