<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowRight, Cpu, MagicStick, Switch, Trophy } from '@element-plus/icons-vue'
import { getChipGraph } from '../../api/decision.js'
import { annualPhones2026 } from '../../data/annualPhones2026.js'
import { formatPrice, normalizeAssetUrl } from '../../utils/core/format.js'

const router = useRouter()

const props = defineProps({
  devices: { type: Array, default: () => [] },
  darkMode: Boolean
})

const CHIP_CATS = [
  { value: 'mobile-socs', label: '手机芯片' },
  { value: 'cpus', label: '电脑芯片' },
  { value: 'gpus', label: '显卡' }
]

const AI_SCENARIO_PROMPTS = [
  { tag: '影像选购', text: '5000 元以内拍照最强的手机怎么选？' },
  { tag: '旗舰横评', text: '小米 17 Pro Max 和华为 Pura X Max 怎么选？' },
  { tag: '平板换代', text: 'iPad Pro 对比旧款值得升级吗？' },
  { tag: '降噪口碑', text: '索尼 WH-1000XM6 降噪与续航表现如何？' }
]

const ANNUAL_ROTATE_MS = 4500
const featuredAnnuals = annualPhones2026
const activeAnnualIndex = ref(0)
const activeAnnual = computed(() => featuredAnnuals[activeAnnualIndex.value] || featuredAnnuals[0] || null)
const annualPaused = ref(false)
const failedImages = ref(new Set())
let annualTimer = null

function startAnnualRotation() {
  stopAnnualRotation()
  if (featuredAnnuals.length <= 1) return
  if (typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return
  annualTimer = window.setInterval(() => {
    if (annualPaused.value || document.hidden) return
    activeAnnualIndex.value = (activeAnnualIndex.value + 1) % featuredAnnuals.length
  }, ANNUAL_ROTATE_MS)
}

function stopAnnualRotation() {
  if (annualTimer !== null) {
    window.clearInterval(annualTimer)
    annualTimer = null
  }
}

// 从真实入库的热门/最新设备中优先挑选两台同品类手机用于决策卡实时预览。
const vsPair = computed(() => {
  const pool = (props.devices || []).filter((item) => item && item.id && item.name)
  if (pool.length < 2) return []
  const byCategory = new Map()
  for (const item of pool) {
    const list = byCategory.get(item.category) || []
    if (!list.some((existing) => existing.id === item.id)) list.push(item)
    byCategory.set(item.category, list)
  }
  const phoneList = byCategory.get('phones') || []
  const pickTwo = (list) => {
    const withImg = list.filter((item) => Boolean(item.image))
    return (withImg.length >= 2 ? withImg : list).slice(0, 2)
  }
  if (phoneList.length >= 2) return pickTwo(phoneList)
  for (const list of byCategory.values()) {
    if (list.length >= 2) return pickTwo(list)
  }
  return []
})

const vsSpecRows = computed(() => {
  if (vsPair.value.length < 2) return []
  const [a, b] = vsPair.value
  const specsA = a.specs && typeof a.specs === 'object' ? a.specs : {}
  const specsB = b.specs && typeof b.specs === 'object' ? b.specs : {}
  const commonKeys = Object.keys(specsA).filter((key) => specsA[key] && specsB[key])
  return commonKeys.slice(0, 3).map((key) => ({
    key,
    left: String(specsA[key]).trim(),
    right: String(specsB[key]).trim()
  }))
})

const vsComparePath = computed(() => {
  if (vsPair.value.length < 2) return '/compare'
  return `/compare?ids=${vsPair.value[0].id},${vsPair.value[1].id}`
})

const vsUpgradePath = computed(() => {
  if (vsPair.value.length < 2) return '/compare?mode=upgrade'
  return {
    path: '/compare',
    query: {
      mode: 'upgrade',
      from: vsPair.value[1].slug,
      to: vsPair.value[0].slug
    }
  }
})

// 芯片图谱实时预览状态（按品类缓存，仅在挂载本组件时按需拉取）。
const activeChipCat = ref('mobile-socs')
const chipGraphCache = reactive({})
const chipLoading = ref(false)
const hoveredChipSlug = ref('')

async function loadChipPreview(cat) {
  activeChipCat.value = cat
  hoveredChipSlug.value = ''
  if (chipGraphCache[cat]) return
  chipLoading.value = true
  try {
    const data = await getChipGraph(cat)
    chipGraphCache[cat] = data || { lanes: [], totalChips: 0, totalLinkedDevices: 0 }
  } catch {
    chipGraphCache[cat] = { lanes: [], totalChips: 0, totalLinkedDevices: 0 }
  } finally {
    chipLoading.value = false
  }
}

const currentChipGraph = computed(() => chipGraphCache[activeChipCat.value] || null)

const chipPreviewNodes = computed(() => {
  const lanes = currentChipGraph.value?.lanes || []
  const flat = lanes.flatMap((lane) => (lane.chips || []).map((chip) => ({ ...chip, laneBrand: lane.brand })))
  if (!flat.length) return []
  const sorted = [...flat].sort((a, b) => {
    const linkDiff = (b.linkedDeviceCount || 0) - (a.linkedDeviceCount || 0)
    if (linkDiff !== 0) return linkDiff
    return String(b.released || '').localeCompare(String(a.released || ''))
  })
  return sorted.slice(0, 4).map((chip, idx) => ({
    ...chip,
    y: 26 + idx * 44,
    shortName: compactChipLabel(chip.name)
  }))
})

const activeChipSlug = computed(() => hoveredChipSlug.value || chipPreviewNodes.value[0]?.slug || '')

function compactChipLabel(name) {
  const cleaned = String(name || '')
    .replace(/^(高通|联发科|华为|Apple|AMD|Intel|NVIDIA)\s+/i, '')
    .trim()
  return cleaned.length > 18 ? `${cleaned.slice(0, 17)}…` : cleaned
}

function onImageError(key) {
  const next = new Set(failedImages.value)
  next.add(key)
  failedImages.value = next
}

function openChipNode(node) {
  if (!node?.slug) return
  router.push({ path: '/chip-map', query: { category: activeChipCat.value, focus: node.slug } })
}

// 首页 AI 能力卡直接唤醒全局侧栏助手并自动发起提问。
function wakeAiAssistant(prompt = '') {
  const text = String(prompt || '').trim()
  window.dispatchEvent(new CustomEvent('ai-assistant:ask', {
    detail: { prompt: text, autoSend: Boolean(text) }
  }))
}

onMounted(() => {
  loadChipPreview('mobile-socs')
  startAnnualRotation()
})

onBeforeUnmount(() => {
  stopAnnualRotation()
})
</script>

<template>
  <section
    id="home-features"
    class="home-section feature-matrix-section"
    :class="{ 'is-dark': darkMode }"
    aria-label="核心功能"
    data-feature-matrix
  >
    <div class="bento-grid">
      <!-- 卡片 1（7 列）：智能决策引擎（双机实时预览 + 参数对比 + 换机体检） -->
      <article class="bento-card bento-decision" data-bento-card>
        <header class="card-head">
          <div class="card-title-row">
            <span class="card-icon-badge" aria-hidden="true"><el-icon><Switch /></el-icon></span>
            <h3>参数对比与换机体检</h3>
          </div>
          <div class="card-head-links">
            <router-link :to="vsComparePath">多机横评</router-link>
            <router-link to="/compare?mode=upgrade">换机体检</router-link>
          </div>
        </header>

        <div v-if="vsPair.length >= 2" class="vs-preview-stage">
          <div class="vs-devices-row">
            <router-link class="vs-device-tile" :to="`/device/${encodeURIComponent(vsPair[0].slug)}`">
              <div class="vs-thumb">
                <img
                  v-if="vsPair[0].image && !failedImages.has(`vs-${vsPair[0].id}`)"
                  class="lab-specimen-img"
                  :src="normalizeAssetUrl(vsPair[0].image)"
                  :alt="vsPair[0].name"
                  loading="lazy"
                  @error="onImageError(`vs-${vsPair[0].id}`)"
                >
                <span v-else class="vs-thumb-fallback">{{ vsPair[0].brand }}</span>
              </div>
              <div class="vs-device-info">
                <span class="vs-brand">{{ vsPair[0].brand }}</span>
                <strong class="vs-name">{{ vsPair[0].name }}</strong>
                <span class="vs-price">{{ formatPrice(vsPair[0].price, vsPair[0].priceValue) }}</span>
              </div>
            </router-link>

            <span class="vs-badge" aria-hidden="true">VS</span>

            <router-link class="vs-device-tile" :to="`/device/${encodeURIComponent(vsPair[1].slug)}`">
              <div class="vs-thumb">
                <img
                  v-if="vsPair[1].image && !failedImages.has(`vs-${vsPair[1].id}`)"
                  class="lab-specimen-img"
                  :src="normalizeAssetUrl(vsPair[1].image)"
                  :alt="vsPair[1].name"
                  loading="lazy"
                  @error="onImageError(`vs-${vsPair[1].id}`)"
                >
                <span v-else class="vs-thumb-fallback">{{ vsPair[1].brand }}</span>
              </div>
              <div class="vs-device-info">
                <span class="vs-brand">{{ vsPair[1].brand }}</span>
                <strong class="vs-name">{{ vsPair[1].name }}</strong>
                <span class="vs-price">{{ formatPrice(vsPair[1].price, vsPair[1].priceValue) }}</span>
              </div>
            </router-link>
          </div>

          <dl v-if="vsSpecRows.length" class="vs-spec-strip">
            <div v-for="row in vsSpecRows" :key="row.key" class="vs-spec-row">
              <dd class="vs-spec-val is-left" :title="row.left">{{ row.left }}</dd>
              <dt class="vs-spec-key">{{ row.key }}</dt>
              <dd class="vs-spec-val is-right" :title="row.right">{{ row.right }}</dd>
            </div>
          </dl>

          <div class="vs-actions-row">
            <router-link class="bento-primary-btn" :to="vsComparePath">
              <span>对比这两台并生成 AI 裁决</span>
              <el-icon aria-hidden="true"><ArrowRight /></el-icon>
            </router-link>
            <router-link class="bento-ghost-btn" :to="vsUpgradePath">
              <span>测算换机提升</span>
            </router-link>
          </div>
        </div>

        <div v-else class="vs-empty-actions">
          <router-link class="bento-primary-btn" to="/compare">
            <span>进入参数对比</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </router-link>
          <router-link class="bento-ghost-btn" to="/compare?mode=upgrade">
            <span>开始跨代换机体检</span>
          </router-link>
        </div>
      </article>

      <!-- 卡片 2（5 列）：芯片图谱交互拓扑预览 -->
      <article class="bento-card bento-chip" data-bento-card>
        <header class="card-head">
          <div class="card-title-row">
            <span class="card-icon-badge" aria-hidden="true"><el-icon><Cpu /></el-icon></span>
            <h3>芯片图谱</h3>
          </div>
          <router-link class="card-head-link" :to="{ path: '/chip-map', query: { category: activeChipCat } }">
            <span>进入图谱</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </router-link>
        </header>

        <div class="chip-controls-row">
          <div class="chip-cat-tabs" role="tablist" aria-label="切换芯片图谱品类">
            <button
              v-for="cat in CHIP_CATS"
              :key="cat.value"
              type="button"
              role="tab"
              class="chip-cat-btn"
              :aria-selected="activeChipCat === cat.value"
              :class="{ active: activeChipCat === cat.value }"
              @click="loadChipPreview(cat.value)"
            >
              {{ cat.label }}
            </button>
          </div>
        </div>

        <div class="chip-topology-stage">
          <svg
            v-if="chipPreviewNodes.length"
            class="chip-svg"
            viewBox="0 0 380 186"
            role="img"
            aria-label="芯片关系拓扑预览"
          >
            <!-- 左侧架构总控节点 -->
            <g class="svg-hub">
              <rect x="8" y="64" width="92" height="58" rx="10" class="hub-rect" />
              <text x="54" y="88" text-anchor="middle" class="hub-kicker">CHIP MAP</text>
              <text x="54" y="107" text-anchor="middle" class="hub-title">
                {{ CHIP_CATS.find((c) => c.value === activeChipCat)?.label }}
              </text>
            </g>

            <!-- 贝塞尔脉冲连线与可点击芯片节点 -->
            <g v-for="node in chipPreviewNodes" :key="node.slug">
              <path
                :d="`M 100 93 C 142 93, 140 ${node.y}, 178 ${node.y}`"
                class="trace-base"
                :class="{ 'is-hot': activeChipSlug === node.slug }"
              />
              <path
                :d="`M 100 93 C 142 93, 140 ${node.y}, 178 ${node.y}`"
                class="trace-pulse"
                :class="{ 'is-hot': activeChipSlug === node.slug }"
              />
              <g
                role="link"
                tabindex="0"
                class="chip-node"
                :class="{ 'is-hot': activeChipSlug === node.slug }"
                :aria-label="`查看芯片 ${node.name}`"
                @mouseenter="hoveredChipSlug = node.slug"
                @focus="hoveredChipSlug = node.slug"
                @click="openChipNode(node)"
                @keydown.enter.prevent="openChipNode(node)"
              >
                <rect :x="178" :y="node.y - 16" width="194" height="32" rx="8" class="node-rect" />
                <circle cx="192" :cy="node.y" r="3.5" class="node-dot" />
                <text x="204" :y="node.y + 4" class="node-label">{{ node.shortName }}</text>
                <text x="362" :y="node.y + 4" text-anchor="end" class="node-meta">
                  {{ node.linkedDeviceCount || 0 }} 款
                </text>
              </g>
            </g>
          </svg>

          <div v-else-if="chipLoading" class="chip-skeleton" aria-hidden="true"></div>

          <div v-else class="chip-fallback-links">
            <router-link
              v-for="cat in CHIP_CATS"
              :key="cat.value"
              class="chip-fallback-row"
              :to="{ path: '/chip-map', query: { category: cat.value } }"
            >
              <span>{{ cat.label }}</span>
              <el-icon aria-hidden="true"><ArrowRight /></el-icon>
            </router-link>
          </div>
        </div>
      </article>

      <!-- 卡片 3（5 列）：2026 年度手机自动轮播展柜（融合 Stringers 流光扫边 + 20° 金属炫光扫光 + 左右视差切换，点击直达对应年度手机详情屏） -->
      <article
        v-if="activeAnnual"
        class="bento-card bento-annual"
        :class="{ 'is-paused': annualPaused }"
        :style="{ '--annual-accent': activeAnnual.palette?.accent || '#60a5fa' }"
        data-bento-card
        @mouseenter="annualPaused = true"
        @mouseleave="annualPaused = false"
        @focusin="annualPaused = true"
        @focusout="annualPaused = false"
      >
        <span :key="`glare-${activeAnnual.slug}`" class="annual-glare-sweep" aria-hidden="true"></span>
        <header class="card-head annual-head">
          <div class="card-title-row">
            <span class="card-icon-badge is-annual" aria-hidden="true"><el-icon><Trophy /></el-icon></span>
            <h3>2026 年度手机</h3>
          </div>
          <router-link
            class="card-head-link is-annual-link"
            :to="{ path: '/annual-2026', query: { slide: activeAnnualIndex + 1 } }"
          >
            <span>查看详情</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </router-link>
        </header>

        <Transition name="annual-swap" mode="out-in">
          <router-link
            :key="activeAnnual.slug"
            class="annual-stage"
            :to="{ path: '/annual-2026', query: { slide: activeAnnualIndex + 1 } }"
          >
            <div class="annual-media-frame">
              <img
                v-if="activeAnnual.image && !failedImages.has(`ann-${activeAnnual.slug}`)"
                class="annual-photo"
                :src="normalizeAssetUrl(activeAnnual.image)"
                :alt="activeAnnual.name"
                loading="lazy"
                @error="onImageError(`ann-${activeAnnual.slug}`)"
              >
              <span v-else class="annual-fallback">{{ activeAnnual.name }}</span>
            </div>

            <div class="annual-copy">
              <span class="annual-award-pill">{{ activeAnnual.award }}</span>
              <strong class="annual-name">{{ activeAnnual.name }}</strong>
              <span class="annual-price">{{ activeAnnual.price }}</span>
              <dl class="annual-specs">
                <div v-for="hl in (activeAnnual.highlights || []).slice(0, 3)" :key="hl.label">
                  <dt>{{ hl.label }}</dt>
                  <dd>{{ hl.value }}</dd>
                </div>
              </dl>
            </div>
          </router-link>
        </Transition>
      </article>

      <!-- 卡片 4（7 列）：AI 硬件导购（直连右下角全站 AI 悬浮助手） -->
      <article class="bento-card bento-ai" data-bento-card>
        <header class="card-head">
          <div class="card-title-row">
            <span class="card-icon-badge" aria-hidden="true"><el-icon><MagicStick /></el-icon></span>
            <h3>AI 硬件导购</h3>
          </div>
          <button type="button" class="bento-primary-btn ai-open-btn" @click="wakeAiAssistant('')">
            <span>立即提问</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </button>
        </header>

        <div class="ai-prompts-grid">
          <button
            v-for="item in AI_SCENARIO_PROMPTS"
            :key="item.text"
            type="button"
            class="ai-prompt-card"
            @click="wakeAiAssistant(item.text)"
          >
            <span class="ai-prompt-tag">{{ item.tag }}</span>
            <span class="ai-prompt-text">{{ item.text }}</span>
            <el-icon class="ai-prompt-arrow" aria-hidden="true"><ArrowRight /></el-icon>
          </button>
        </div>
      </article>
    </div>
  </section>
</template>

<style scoped>
.feature-matrix-section {
  margin-block-end: 3rem;
}

.bento-grid {
  display: grid;
  grid-template-columns: repeat(12, minmax(0, 1fr));
  gap: 1rem;
  perspective: 1100px;
}

.bento-card {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  gap: 1rem;
  padding: 1.25rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  color: var(--text-primary);
  min-inline-size: 0;
  transform-origin: center top;
  will-change: transform, opacity;
  transition: border-color 180ms ease, box-shadow 200ms ease;
}

.bento-card:hover {
  border-color: var(--border-color);
  box-shadow: var(--shadow-sm);
}

.bento-decision { grid-column: span 7; }
.bento-chip { grid-column: span 5; }
.bento-annual {
  grid-column: span 5;
  overflow: hidden;
}
.bento-ai { grid-column: span 7; }

.card-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem 0.75rem;
}

.card-title-row {
  display: flex;
  align-items: center;
  gap: 0.55rem;
  min-inline-size: 0;
}

.card-icon-badge {
  display: inline-grid;
  place-items: center;
  inline-size: 1.85rem;
  block-size: 1.85rem;
  border-radius: 0.5rem;
  background: var(--color-primary-soft);
  color: var(--color-primary);
  flex: none;
}

.card-head h3 {
  margin: 0;
  font-size: 1.0625rem;
  font-weight: 700;
  letter-spacing: 0;
  line-height: 1.25;
}

.card-head-links {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}

.card-head-links a,
.card-head-link {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  color: var(--color-primary);
  font-size: var(--text-xs);
  font-weight: 600;
  text-decoration: none;
}

.card-head-links a:hover,
.card-head-link:hover {
  text-decoration: underline;
}

/* ==================== 卡片 1：参数对比与换机体检 ==================== */
.vs-preview-stage {
  display: grid;
  gap: 0.875rem;
}

.vs-devices-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: center;
  gap: 0.625rem;
}

.vs-device-tile {
  display: grid;
  grid-template-columns: 3.75rem minmax(0, 1fr);
  align-items: center;
  gap: 0.65rem;
  padding: 0.65rem 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--bg-surface-muted) 32%, var(--bg-surface));
  color: inherit;
  text-decoration: none;
  transition: border-color 150ms ease, transform 160ms ease;
}

.vs-device-tile:hover {
  border-color: var(--color-primary);
  transform: translateY(-1px);
}

.vs-thumb {
  display: grid;
  place-items: center;
  inline-size: 3.75rem;
  block-size: 3.75rem;
  padding: 0.25rem;
  border-radius: 0.45rem;
  background: var(--bg-image-stage);
}

.vs-thumb img {
  max-inline-size: 100%;
  max-block-size: 100%;
  object-fit: contain;
}

.vs-thumb-fallback {
  font-size: 0.72rem;
  color: #475569;
  font-weight: 600;
}

.vs-device-info {
  display: grid;
  gap: 0.15rem;
  min-inline-size: 0;
}

.vs-brand {
  font-size: 0.7rem;
  opacity: 0.68;
}

.vs-name {
  font-size: 0.84rem;
  font-weight: 700;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vs-price {
  font-family: var(--font-mono);
  font-size: 0.76rem;
  font-weight: 700;
  color: var(--color-primary);
  font-variant-numeric: tabular-nums;
}

.vs-badge {
  display: inline-grid;
  place-items: center;
  inline-size: 2rem;
  block-size: 2rem;
  border-radius: 999px;
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface-muted);
  font-family: var(--font-mono);
  font-size: 0.7rem;
  font-weight: 800;
  letter-spacing: 0.04em;
}

.vs-spec-strip {
  display: grid;
  gap: 0.35rem;
  margin: 0;
  padding: 0.65rem 0.75rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--bg-surface-muted) 22%, var(--bg-surface));
}

.vs-spec-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 4.75rem minmax(0, 1fr);
  align-items: center;
  gap: 0.5rem;
  font-size: 0.75rem;
}

.vs-spec-key {
  text-align: center;
  opacity: 0.68;
  font-weight: 600;
  white-space: nowrap;
}

.vs-spec-val {
  margin: 0;
  font-family: var(--font-mono);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vs-spec-val.is-right {
  text-align: right;
}

.vs-actions-row,
.vs-empty-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.6rem;
}

.bento-primary-btn,
.bento-ghost-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.35rem;
  min-block-size: 2.2rem;
  padding-inline: 0.95rem;
  border-radius: 999px;
  font: inherit;
  font-size: 0.8125rem;
  font-weight: 600;
  text-decoration: none;
  cursor: pointer;
  transition: opacity 150ms ease, border-color 150ms ease, transform 150ms ease;
}

.bento-primary-btn {
  border: 1px solid var(--color-primary);
  background: var(--color-primary);
  color: #ffffff;
}

.bento-primary-btn:hover {
  opacity: 0.9;
  transform: translateY(-1px);
}

.bento-ghost-btn {
  border: 1px solid var(--border-color);
  background: var(--bg-surface);
  color: var(--text-primary);
}

.bento-ghost-btn:hover {
  border-color: var(--color-primary);
  color: var(--color-primary);
}

/* ==================== 卡片 2：芯片图谱 ==================== */
.chip-controls-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.chip-cat-tabs {
  display: inline-flex;
  gap: 0.25rem;
  padding: 0.2rem;
  border-radius: 0.5rem;
  background: var(--bg-surface-muted);
}

.chip-cat-btn {
  min-block-size: 1.65rem;
  padding-inline: 0.55rem;
  border: 0;
  border-radius: 0.35rem;
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: 0.74rem;
  font-weight: 600;
  cursor: pointer;
  transition: background-color 150ms ease, color 150ms ease;
}

.chip-cat-btn.active {
  background: var(--bg-surface);
  color: var(--color-primary);
  box-shadow: 0 1px 3px rgb(15 23 42 / 10%);
}

.chip-topology-stage {
  flex: 1;
  display: grid;
  place-items: center;
  padding: 0.45rem;
  border-radius: var(--radius-md);
  border: 1px solid var(--border-subtle);
  background: color-mix(in srgb, var(--bg-surface-muted) 28%, var(--bg-surface));
}

.chip-svg {
  inline-size: 100%;
  block-size: auto;
  display: block;
}

.hub-rect {
  fill: var(--bg-surface);
  stroke: var(--color-primary);
  stroke-width: 1.3;
}

.hub-kicker {
  fill: var(--color-primary);
  font-family: var(--font-mono);
  font-size: 9px;
  font-weight: 700;
  letter-spacing: 0.08em;
}

.hub-title {
  fill: var(--text-primary);
  font-size: 12px;
  font-weight: 700;
}

.trace-base {
  fill: none;
  stroke: var(--border-color);
  stroke-width: 1.25;
  transition: stroke 160ms ease;
}

.trace-base.is-hot {
  stroke: var(--color-primary);
}

.trace-pulse {
  fill: none;
  stroke: var(--color-primary);
  stroke-width: 1.6;
  stroke-dasharray: 5 11;
  opacity: 0.35;
  animation: chip-signal 2.4s linear infinite;
}

.trace-pulse.is-hot {
  opacity: 0.95;
  stroke-width: 2;
}

@keyframes chip-signal {
  from { stroke-dashoffset: 32; }
  to { stroke-dashoffset: 0; }
}

.chip-node {
  cursor: pointer;
}

.node-rect {
  fill: var(--bg-surface);
  stroke: var(--border-subtle);
  stroke-width: 1.1;
  transition: stroke 150ms ease, fill 150ms ease;
}

.chip-node.is-hot .node-rect,
.chip-node:hover .node-rect {
  stroke: var(--color-primary);
  fill: var(--color-primary-soft);
}

.node-dot {
  fill: var(--border-color);
  transition: fill 150ms ease;
}

.chip-node.is-hot .node-dot,
.chip-node:hover .node-dot {
  fill: var(--color-primary);
}

.node-label {
  fill: var(--text-primary);
  font-size: 11px;
  font-weight: 600;
}

.node-meta {
  fill: var(--color-primary);
  font-family: var(--font-mono);
  font-size: 10px;
  font-weight: 700;
}

.chip-skeleton {
  inline-size: 100%;
  min-block-size: 10rem;
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
}

.chip-fallback-links {
  inline-size: 100%;
  display: grid;
  gap: 0.45rem;
}

.chip-fallback-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0.65rem 0.8rem;
  border-radius: var(--radius-sm);
  border: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  color: inherit;
  font-size: 0.82rem;
  font-weight: 600;
  text-decoration: none;
}

/* ==================== 卡片 3：2026 年度手机 3D 展柜（深色光学质感 + Stringers 流光扫边/金属炫光） ==================== */
@property --annual-beam-angle {
  syntax: '<angle>';
  inherits: false;
  initial-value: 0deg;
}

.bento-annual {
  position: relative;
  isolation: isolate;
  background:
    radial-gradient(ellipse 72% 65% at 24% 48%, color-mix(in srgb, var(--annual-accent) 24%, transparent), transparent 72%),
    #0e121a;
  border-color: rgb(255 255 255 / 12%);
  color: #f5f7fb;
  perspective: 960px;
  transition: border-color 320ms ease, background 420ms ease, box-shadow 200ms ease;
}

/* 借鉴 Stringers border-beam-card：沿卡片 1px 圆角轮廓等速巡航的彗尾光束，与 4.5s 自动刷新同频 */
.bento-annual::before {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: inherit;
  padding: 1.25px;
  background: conic-gradient(
    from var(--annual-beam-angle),
    transparent 0deg 268deg,
    color-mix(in srgb, var(--annual-accent) 42%, transparent) 308deg,
    var(--annual-accent) 344deg,
    #ffffff 356deg,
    transparent 360deg
  );
  -webkit-mask: linear-gradient(#000 0 0) content-box, linear-gradient(#000 0 0);
  -webkit-mask-composite: xor;
  mask-composite: exclude;
  pointer-events: none;
  z-index: 2;
  animation: annual-beam-orbit 4.5s linear infinite;
}

.bento-annual.is-paused::before {
  animation-play-state: paused;
}

/* 借鉴 Stringers metallic-glare-sweep：切机瞬间 20° 斜切双层棚灯高光扫过卡面 */
.annual-glare-sweep {
  position: absolute;
  inset: -25% -40%;
  pointer-events: none;
  z-index: 1;
  background: linear-gradient(
    110deg,
    transparent 36%,
    color-mix(in srgb, var(--annual-accent) 18%, transparent) 45%,
    rgb(255 255 255 / 22%) 50%,
    rgb(255 255 255 / 7%) 54%,
    transparent 62%
  );
  transform: translate3d(-62%, 0, 0);
  animation: annual-glare-pass 680ms cubic-bezier(0.22, 1, 0.36, 1) forwards;
}

@keyframes annual-beam-orbit {
  from { --annual-beam-angle: 0deg; }
  to { --annual-beam-angle: 360deg; }
}

@keyframes annual-glare-pass {
  0% { opacity: 0; transform: translate3d(-62%, 0, 0); }
  22% { opacity: 1; }
  100% { opacity: 0; transform: translate3d(68%, 0, 0); }
}

/* 2026 年度展柜在亮/暗主题下始终保持深色光学底座，标题须显式锁定浅白高对比。 */
.bento-annual h3,
.bento-annual .annual-name {
  color: #f8fafc;
}

.bento-annual:hover {
  border-color: color-mix(in srgb, var(--annual-accent) 46%, rgb(255 255 255 / 14%));
}

.card-icon-badge.is-annual {
  background: color-mix(in srgb, var(--annual-accent) 18%, transparent);
  color: var(--annual-accent);
}

.is-annual-link {
  color: var(--annual-accent);
}

.annual-stage {
  position: relative;
  z-index: 1;
  flex: 1;
  display: grid;
  grid-template-columns: 7.75rem minmax(0, 1fr);
  align-items: center;
  gap: 1rem;
  color: inherit;
  text-decoration: none;
  transform-style: preserve-3d;
}

/* 左右分层视差切换：退场向左轻收，入场主图与右侧参数错峰 50ms 落位 */
.annual-swap-enter-active {
  transition: opacity 340ms cubic-bezier(0.22, 1, 0.36, 1), transform 360ms cubic-bezier(0.22, 1, 0.36, 1);
}

.annual-swap-leave-active {
  transition: opacity 210ms ease-in, transform 220ms ease-in;
}

.annual-swap-enter-from {
  opacity: 0;
  transform: translate3d(28px, 0, 0) rotateY(5deg) scale(0.96);
}

.annual-swap-leave-to {
  opacity: 0;
  transform: translate3d(-24px, 0, 0) rotateY(-4deg) scale(0.97);
}

.annual-swap-enter-active .annual-copy {
  transition: opacity 320ms cubic-bezier(0.22, 1, 0.36, 1) 50ms, transform 340ms cubic-bezier(0.22, 1, 0.36, 1) 50ms;
}

.annual-swap-enter-from .annual-copy {
  opacity: 0;
  transform: translate3d(14px, 0, 0);
}

.annual-media-frame {
  position: relative;
  display: grid;
  place-items: center;
  inline-size: 7.75rem;
  block-size: 9.75rem;
  padding: 0.5rem;
  border-radius: 0.75rem;
  background: #ffffff;
  box-shadow: 0 14px 32px rgb(0 0 0 / 36%);
  overflow: hidden;
}

.annual-photo {
  max-inline-size: 100%;
  max-block-size: 100%;
  object-fit: contain;
  transition: transform 280ms ease;
}

.bento-annual:hover .annual-photo {
  transform: scale(1.04);
}

.annual-fallback {
  font-size: 0.75rem;
  color: #1e293b;
  text-align: center;
}

.annual-copy {
  display: grid;
  gap: 0.45rem;
  min-inline-size: 0;
}

.annual-award-pill {
  justify-self: start;
  padding: 0.16rem 0.55rem;
  border-radius: 999px;
  border: 1px solid color-mix(in srgb, var(--annual-accent) 45%, transparent);
  background: color-mix(in srgb, var(--annual-accent) 15%, transparent);
  color: var(--annual-accent);
  font-size: 0.72rem;
  font-weight: 600;
}

.annual-name {
  font-size: 1rem;
  font-weight: 700;
  line-height: 1.3;
}

.annual-price {
  font-family: var(--font-mono);
  font-size: 0.875rem;
  font-weight: 700;
  color: var(--annual-accent);
  font-variant-numeric: tabular-nums;
}

.annual-specs {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 0.35rem;
  margin: 0.15rem 0 0;
}

.annual-specs > div {
  min-inline-size: 0;
  padding: 0.32rem 0.35rem;
  border-radius: 0.4rem;
  background: rgb(255 255 255 / 6%);
  border: 1px solid rgb(255 255 255 / 8%);
}

.annual-specs dt {
  font-size: 0.66rem;
  color: rgb(226 232 240 / 72%);
  white-space: nowrap;
}

.annual-specs dd {
  margin: 0.1rem 0 0;
  font-family: var(--font-mono);
  font-size: 0.69rem;
  font-weight: 600;
  color: #ffffff;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* ==================== 卡片 4：AI 硬件导购 ==================== */

.ai-open-btn {
  min-block-size: 2rem;
  padding-inline: 0.9rem;
  font-size: 0.78rem;
}

.ai-prompts-grid {
  flex: 1;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.75rem;
  align-content: stretch;
}

.ai-prompt-card {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  grid-template-rows: auto auto;
  align-items: center;
  gap: 0.25rem 0.5rem;
  padding: 0.75rem 0.85rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--bg-surface-muted) 26%, var(--bg-surface));
  color: var(--text-primary);
  font: inherit;
  text-align: left;
  cursor: pointer;
  transition: border-color 160ms ease, background-color 160ms ease, transform 160ms ease;
}

.ai-prompt-card:hover {
  border-color: var(--color-primary);
  background: var(--color-primary-soft);
  transform: translateY(-1px);
}

.ai-prompt-tag {
  grid-column: 1;
  font-size: 0.7rem;
  font-weight: 700;
  color: var(--color-primary);
}

.ai-prompt-text {
  grid-column: 1;
  font-size: 0.82rem;
  font-weight: 600;
  line-height: 1.38;
}

.ai-prompt-arrow {
  grid-column: 2;
  grid-row: 1 / span 2;
  color: var(--color-primary);
  opacity: 0.65;
  transition: transform 160ms ease, opacity 160ms ease;
}

.ai-prompt-card:hover .ai-prompt-arrow {
  transform: translateX(3px);
  opacity: 1;
}

@media (max-width: 68rem) {
  .bento-decision,
  .bento-chip,
  .bento-annual,
  .bento-ai {
    grid-column: span 12;
  }
}

@media (max-width: 44rem) {
  .vs-devices-row {
    grid-template-columns: minmax(0, 1fr);
  }

  .vs-badge {
    justify-self: center;
  }

  .annual-stage {
    grid-template-columns: minmax(0, 1fr);
  }

  .annual-media-frame {
    inline-size: 100%;
    block-size: 9rem;
  }

  .ai-prompts-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (prefers-reduced-motion: reduce) {
  .trace-pulse,
  .bento-annual::before,
  .annual-glare-sweep {
    animation: none;
  }

  .bento-card,
  .vs-device-tile,
  .annual-photo,
  .ai-prompt-card,
  .bento-primary-btn,
  .annual-swap-enter-active,
  .annual-swap-leave-active,
  .annual-swap-enter-active .annual-copy {
    transition: none;
  }
}
</style>
