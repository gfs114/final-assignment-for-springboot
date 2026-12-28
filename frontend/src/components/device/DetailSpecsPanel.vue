<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { Search, TopRight } from '@element-plus/icons-vue'

const props = defineProps({
  detailSpecs: { type: Object, default: null },
  deviceName: { type: String, default: '设备' },
  // 设备详情页提供「规格参数」标题行的挂载点，把来源与筛选工具条投递到该处。
  toolbarTarget: { type: Object, default: null }
})

const keyword = ref('')
const tableRef = ref(null)
const expandedKeys = ref(new Set())
const expandableKeys = ref(new Set())
let measureFrame = 0

// 详细规格直接铺成连续参数行，不再渲染分组标题；保留原始分组顺序与筛选能力。
const allItems = computed(() => {
  const source = props.detailSpecs?.sections
  if (!Array.isArray(source)) return []
  const rows = []
  source.forEach((section, sectionIndex) => {
    if (!Array.isArray(section?.items)) return
    section.items.forEach((item, itemIndex) => {
      if (!item?.label || !item?.value) return
      const cleanLabel = String(item.label).replace(/^\s*#{1,6}\s*/gm, '').trim()
      const cleanValue = String(item.value).replace(/^\s*#{1,6}\s*/gm, '').replace(/\*\*/g, '').trim()
      if (!cleanLabel || !cleanValue) return
      rows.push({
        key: `${sectionIndex}-${itemIndex}`,
        label: cleanLabel,
        value: cleanValue
      })
    })
  })
  return rows
})

const normalizedKeyword = computed(() => keyword.value.trim().toLowerCase())

// 常见别称只做轻量扩展：例如 Apple 官方规格写作“防溅、抗水、防尘”，搜索“防水”时仍能命中。
const SEARCH_ALIASES = {
  防水: ['防水', '抗水', '防溅', '防尘', 'ip6', 'ipx'],
  防尘: ['防尘', '防溅', '抗水', 'ip6', 'ipx'],
  续航: ['续航', '电池'],
  快充: ['快充', '快速充电', '充电']
}

const visibleItems = computed(() => {
  const query = normalizedKeyword.value
  if (!query) return allItems.value
  const terms = [query, ...(SEARCH_ALIASES[query] || [])]
  return allItems.value.filter((item) => {
    const haystack = `${item.label} ${item.value}`.toLowerCase()
    return terms.some((term) => haystack.includes(term))
  })
})

const sourceLink = computed(() => {
  const source = props.detailSpecs
  const url = typeof source?.sourceUrl === 'string' ? source.sourceUrl.trim() : ''
  if (source?.sourceType !== 'official' || !url) return ''
  return /^https?:\/\//i.test(url) ? url : ''
})

// 来源标签只展示受控的中文来源；旧数据若夹带已移除的参数库字样，统一降级为中性标签。
const sourceLabel = computed(() => {
  const raw = typeof props.detailSpecs?.sourceLabel === 'string' ? props.detailSpecs.sourceLabel.trim() : ''
  if (/zol|中关村在线/i.test(raw)) return '参数参考'
  if (props.detailSpecs?.sourceType === 'official') return raw || '厂商官方规格'
  return '参数参考'
})

watch(() => props.detailSpecs, () => {
  keyword.value = ''
  expandedKeys.value = new Set()
}, { immediate: true })

function isExpanded(key) {
  return expandedKeys.value.has(key)
}

function isExpandable(key) {
  return expandableKeys.value.has(key)
}

function toggleItem(key) {
  const next = new Set(expandedKeys.value)
  if (next.has(key)) {
    next.delete(key)
  } else {
    next.add(key)
  }
  expandedKeys.value = next
}

// 临时去掉单行截断和“展开”按钮，按当前窄屏/桌面宽度测量完整内容是否超过一行。
function measureRows() {
  const table = tableRef.value
  if (!table) {
    expandableKeys.value = new Set()
    return
  }
  table.classList.add('is-measuring')
  const next = new Set()
  for (const el of table.querySelectorAll('.spec-value-text')) {
    const style = window.getComputedStyle(el)
    const lineHeight = parseFloat(style.lineHeight) || parseFloat(style.fontSize) * 1.6
    if (el.scrollHeight > lineHeight * 1.5) {
      next.add(el.dataset.specKey)
    }
  }
  table.classList.remove('is-measuring')
  expandableKeys.value = next
}

function scheduleMeasure() {
  window.cancelAnimationFrame(measureFrame)
  measureFrame = window.requestAnimationFrame(() => {
    measureFrame = 0
    measureRows()
  })
}

watch(visibleItems, async () => {
  await nextTick()
  measureRows()
})

onMounted(() => {
  nextTick(measureRows)
  window.addEventListener('resize', scheduleMeasure)
})

onBeforeUnmount(() => {
  window.cancelAnimationFrame(measureFrame)
  window.removeEventListener('resize', scheduleMeasure)
})

// 长串官方规格按分号轻度分行，配合 td 的 pre-line 提升可读性；短值保持单行。
function formatSpecValue(value) {
  const text = String(value ?? '').replace(/\r\n/g, '\n')
  if (text.length <= 36) return text
  const parts = text.split('；')
  if (parts.length < 3) return text
  return parts.map((part) => part.trim()).filter(Boolean).join('；\n')
}
</script>

<template>
  <div class="detail-specs-panel">
    <Teleport v-if="toolbarTarget" :to="toolbarTarget">
      <div class="detail-specs-toolbar">
        <a
          v-if="sourceLink"
          class="spec-source spec-source-link"
          :href="sourceLink"
          target="_blank"
          rel="noopener noreferrer"
        >
          <span>{{ sourceLabel }}</span>
          <el-icon aria-hidden="true"><TopRight /></el-icon>
        </a>
        <span v-else class="spec-source">{{ sourceLabel }}</span>
        <div class="detail-specs-controls">
          <el-input
            v-model="keyword"
            class="spec-filter-input"
            placeholder="筛选参数名或数值"
            aria-label="筛选完整技术规格"
            clearable
          >
            <template #prefix>
              <el-icon aria-hidden="true"><Search /></el-icon>
            </template>
          </el-input>
        </div>
      </div>
    </Teleport>

    <div v-if="visibleItems.length" class="detail-specs-list">
      <table ref="tableRef" class="detail-specs-table">
        <caption class="visually-hidden">{{ deviceName }} 完整技术规格</caption>
        <tbody>
          <tr v-for="item in visibleItems" :key="item.key">
            <th scope="row">{{ item.label }}</th>
            <td>
              <div class="spec-value-box">
                <span
                  :id="`detail-spec-value-${item.key}`"
                  class="spec-value-text"
                  :class="{ 'is-clamped': isExpandable(item.key) && !isExpanded(item.key) }"
                  :data-spec-key="item.key"
                >{{ formatSpecValue(item.value) }}</span>
                <button
                  v-if="isExpandable(item.key)"
                  type="button"
                  class="spec-expand-toggle"
                  :aria-expanded="isExpanded(item.key)"
                  :aria-controls="`detail-spec-value-${item.key}`"
                  @click="toggleItem(item.key)"
                >
                  {{ isExpanded(item.key) ? '收起' : '展开' }}
                </button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else class="specs-filter-empty" role="status">未找到匹配的参数项</p>
  </div>
</template>

<style scoped>
.detail-specs-panel {
  min-inline-size: 0;
}

.detail-specs-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.875rem 1.5rem;
  min-inline-size: 0;
}

.spec-source {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  max-inline-size: 100%;
  padding: 0.25rem 0.625rem;
  border: 1px solid var(--border-subtle);
  border-radius: 999px;
  color: var(--text-secondary);
  font-size: 0.8125rem;
  line-height: 1.4;
  text-decoration: none;
  overflow-wrap: anywhere;
  transition: color 160ms ease, border-color 160ms ease, background-color 160ms ease;
}

.spec-source .el-icon {
  flex: none;
  font-size: 0.75rem;
}

.spec-source-link {
  color: var(--alg-accent-ink);
}

.spec-source-link:focus-visible,
.spec-expand-toggle:focus-visible {
  outline: 2px solid var(--alg-accent);
  outline-offset: 2px;
}

.detail-specs-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 0.5rem 0.75rem;
  min-inline-size: 0;
}

.spec-filter-input {
  inline-size: clamp(10.5rem, 24vw, 17rem);
}

.spec-filter-input :deep(.el-input__wrapper) {
  min-block-size: 2.25rem;
  padding-inline: 0.75rem;
  border-radius: 999px;
  background: var(--alg-canvas);
  box-shadow: 0 0 0 1px var(--alg-control-border) inset;
  transition: box-shadow 160ms ease;
}

.spec-filter-input :deep(.el-input__wrapper.is-focus) {
  box-shadow: 0 0 0 1px var(--alg-accent) inset, 0 0 0 3px var(--alg-accent-ring);
}

.spec-filter-input :deep(.el-input__inner) {
  color: var(--alg-text);
}

.spec-filter-input :deep(.el-input__inner::placeholder) {
  color: var(--alg-text-2);
}

.detail-specs-list {
  min-inline-size: 0;
}

.detail-specs-table {
  inline-size: 100%;
  border-collapse: collapse;
  table-layout: fixed;
  font-size: clamp(0.9375rem, 1vw + 0.25rem, 1.0625rem);
  line-height: 1.65;
  font-variant-numeric: tabular-nums;
}

.detail-specs-table tr {
  border-block-end: 1px solid var(--border-subtle);
}

.detail-specs-table :is(th, td) {
  padding-block: clamp(0.875rem, 1.6vw, 1.375rem);
  vertical-align: top;
  overflow-wrap: anywhere;
}

.detail-specs-table th {
  inline-size: clamp(6.75rem, 28%, 17rem);
  padding-inline-end: 1rem;
  color: var(--text-secondary);
  font-weight: 500;
  text-align: start;
}

.detail-specs-table td {
  color: var(--text-primary);
  font-weight: 500;
  white-space: pre-line;
  font-variant-numeric: tabular-nums;
}

.spec-value-box {
  display: flex;
  align-items: flex-start;
  gap: 0.75rem;
}

.spec-value-text {
  flex: 1 1 auto;
  min-inline-size: 0;
  display: block;
  white-space: pre-line;
  font-variant-numeric: tabular-nums;
}

.spec-value-text.is-clamped {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 1;
  line-clamp: 1;
  overflow: hidden;
}

.spec-expand-toggle {
  flex: none;
  margin-block-start: 0.1em;
  padding: 0.1rem 0.15rem;
  border: 0;
  border-radius: 0.25rem;
  background: transparent;
  color: var(--alg-accent-ink);
  font: inherit;
  font-size: 0.8125rem;
  font-weight: 500;
  line-height: 1.5;
  white-space: nowrap;
  cursor: pointer;
}

.detail-specs-table.is-measuring .spec-value-box {
  display: block;
}

.detail-specs-table.is-measuring .spec-value-text {
  display: block;
  -webkit-line-clamp: unset;
  line-clamp: unset;
  overflow: visible;
}

.detail-specs-table.is-measuring .spec-expand-toggle {
  display: none;
}

.specs-filter-empty {
  margin: 0;
  padding-block: 2rem;
  color: var(--text-secondary);
  font-size: 0.9375rem;
  text-align: center;
}

@media (hover: hover) and (pointer: fine) {
  .spec-source-link:hover {
    border-color: var(--alg-control-border);
    background: var(--alg-hover);
  }

  .spec-expand-toggle:hover {
    text-decoration: underline;
    text-underline-offset: 0.2em;
  }
}

@media (max-width: 48rem) {
  .detail-specs-toolbar {
    flex-direction: column;
    align-items: stretch;
    gap: 0.875rem;
  }

  .detail-specs-toolbar > .spec-source {
    align-self: flex-start;
  }

  .detail-specs-controls {
    justify-content: flex-start;
    inline-size: 100%;
  }

  .spec-filter-input {
    flex: 1 1 10rem;
    inline-size: auto;
    min-inline-size: 0;
  }

  .spec-source {
    font-size: 0.75rem;
  }

  .detail-specs-table {
    font-size: 0.9375rem;
  }

  .detail-specs-table th {
    inline-size: 34%;
    padding-inline-end: 0.75rem;
  }

  .detail-specs-table :is(th, td) {
    padding-block: 0.75rem;
  }

  .spec-value-box {
    gap: 0.5rem;
  }

  .spec-expand-toggle {
    font-size: 0.75rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .spec-source,
  .spec-filter-input :deep(.el-input__wrapper) {
    transition-duration: 0.01ms;
  }
}
</style>
