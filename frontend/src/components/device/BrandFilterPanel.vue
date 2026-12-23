<script setup>
import { computed, ref, useId, watch } from 'vue'

const props = defineProps({
  brands: { type: Array, default: () => [] },
  modelValue: { type: String, default: '' },
  includeSubBrands: { type: Boolean, default: true }
})

const emit = defineEmits(['update:modelValue', 'update:includeSubBrands'])
const subId = `sub-brands-${useId()}`
const expanded = ref(new Set())

const visibleNodes = computed(() => {
  const list = []
  flatten(props.brands, 0, list)
  return list
})

function flatten(nodes, depth, list) {
  for (const node of nodes || []) {
    list.push({ node, depth })
    if (node.children?.length && expanded.value.has(node.name)) {
      flatten(node.children, depth + 1, list)
    }
  }
}

function findAncestors(nodes, target, trail) {
  for (const node of nodes || []) {
    if (node.name === target) return trail
    if (node.children?.length) {
      const hit = findAncestors(node.children, target, [...trail, node.name])
      if (hit) return hit
    }
  }
  return null
}

watch(() => [props.brands, props.modelValue], () => {
  if (!props.modelValue) return
  const ancestors = findAncestors(props.brands, props.modelValue, [])
  if (!ancestors?.length) return
  const next = new Set(expanded.value)
  for (const name of ancestors) next.add(name)
  expanded.value = next
}, { immediate: true })

function selectNode(item) {
  emit('update:modelValue', item.node.name)
  if (item.node.children?.length) {
    const next = new Set(expanded.value)
    if (next.has(item.node.name)) {
      next.delete(item.node.name)
    } else {
      next.add(item.node.name)
    }
    expanded.value = next
  }
}

function onSubChange(event) {
  emit('update:includeSubBrands', event.target.checked)
}

function displayDeviceCount(node) {
  return props.includeSubBrands ? node.deviceCount : (node.directDeviceCount ?? node.deviceCount)
}
</script>

<template>
  <section class="brand-filter">
    <div class="brand-head">
      <h2 class="filter-title">品牌</h2>
      <div class="sub-brand-switch">
        <input :id="subId" type="checkbox" :checked="includeSubBrands" @change="onSubChange">
        <label :for="subId">含子品牌</label>
      </div>
    </div>
    <ul class="brand-list">
      <li>
        <button
          type="button"
          class="brand-item"
          :class="{ selected: !modelValue }"
          :aria-pressed="!modelValue"
          @click="emit('update:modelValue', '')"
        >
          <span class="brand-name">全部品牌</span>
        </button>
      </li>
      <li v-for="item in visibleNodes" :key="item.node.id ?? item.node.name">
        <button
          type="button"
          class="brand-item"
          :class="{ selected: modelValue === item.node.name }"
          :style="{ paddingInlineStart: `${0.625 + item.depth * 0.875}rem` }"
          :aria-pressed="modelValue === item.node.name"
          :aria-expanded="item.node.children?.length ? expanded.has(item.node.name) : undefined"
          @click="selectNode(item)"
        >
          <span
            v-if="item.node.children?.length"
            class="brand-caret"
            :class="{ open: expanded.has(item.node.name) }"
            aria-hidden="true"
          >▸</span>
          <span class="brand-name">{{ item.node.name }}</span>
          <span v-if="displayDeviceCount(item.node) != null" class="brand-count">{{ displayDeviceCount(item.node) }}</span>
        </button>
      </li>
    </ul>
    <p v-if="!brands.length" class="brand-empty">暂无品牌</p>
  </section>
</template>

<style scoped>
.brand-filter {
  min-inline-size: 0;
}

.brand-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.5rem;
  margin-block-end: 0.625rem;
}

.filter-title {
  color: var(--tech-ink, var(--alg-text, var(--text-primary)));
  font-size: 0.8125rem;
  font-weight: 500;
  line-height: 1.3;
  letter-spacing: 0;
}

.sub-brand-switch {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  color: var(--tech-ink-2, var(--alg-text-2, var(--text-secondary)));
  font-size: 0.75rem;
  font-weight: 500;
}

.sub-brand-switch input {
  inline-size: 0.875rem;
  block-size: 0.875rem;
  margin: 0;
  accent-color: var(--tech-ink, var(--alg-accent, var(--color-selection)));
  cursor: pointer;
}

.sub-brand-switch label {
  cursor: pointer;
}

/* 独立限定品牌列表高度，保证下方的发布年份与价格区间在桌面端首屏直接可见 */
.brand-list {
  display: grid;
  gap: 0.125rem;
  max-block-size: 21rem;
  padding-inline-end: 0.625rem;
  list-style: none;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  scrollbar-color: var(--tech-rule-strong, var(--alg-hairline-strong, var(--border-color))) transparent;
}

.brand-item {
  display: flex;
  align-items: center;
  gap: 0.375rem;
  inline-size: 100%;
  min-block-size: 2rem;
  padding: 0.3125rem 0.625rem;
  border: 0;
  border-radius: 0.5rem;
  background: transparent;
  color: var(--tech-ink-2, var(--alg-text-body, var(--text-secondary)));
  font-size: 0.875rem;
  font-weight: 400;
  text-align: start;
  transition:
    transform 100ms ease-out,
    background-color 160ms var(--alg-ease-out, ease),
    color 160ms var(--alg-ease-out, ease);
}

.brand-item.selected {
  background: var(--tech-tile, var(--alg-accent-soft, var(--color-selection-soft)));
  color: var(--tech-ink, var(--alg-accent-ink, var(--color-selection-strong)));
  font-weight: 500;
}

.brand-item:active {
  transform: scale(0.98);
}

.brand-item:focus-visible {
  outline: 2px solid var(--tech-ink, var(--alg-accent, var(--color-selection)));
  outline-offset: -2px;
}

.brand-caret {
  flex: none;
  display: inline-grid;
  place-items: center;
  inline-size: 0.75rem;
  color: var(--tech-ink-3, var(--alg-text-3, var(--text-muted)));
  font-size: 0.75rem;
  transition: transform 160ms var(--alg-ease-out, ease);
}

.brand-caret.open {
  transform: rotate(90deg);
}

.brand-name {
  flex: 1;
  min-inline-size: 0;
  overflow-wrap: break-word;
}

.brand-count {
  flex: none;
  color: var(--tech-ink-3, var(--alg-text-3, var(--text-muted)));
  font-size: 0.75rem;
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}

.brand-item.selected .brand-count,
.brand-item.selected .brand-caret {
  color: inherit;
  opacity: 0.82;
}

.brand-empty {
  color: var(--tech-ink-3, var(--alg-text-3, var(--text-muted)));
  font-size: 0.75rem;
}

@media (hover: hover) and (pointer: fine) {
  .brand-item:hover:not(.selected) {
    background: var(--tech-tile, var(--alg-band-alt, var(--bg-surface-muted)));
    color: var(--tech-ink, var(--alg-text, var(--text-primary)));
  }
}

@media (pointer: coarse) {
  .brand-item {
    min-block-size: 2.75rem;
  }

  .sub-brand-switch label {
    display: inline-flex;
    align-items: center;
    min-block-size: 2.75rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .brand-item {
    transition-property: background-color, color;
  }

  .brand-caret {
    transition: none;
  }

  .brand-item:active {
    transform: none;
  }
}
</style>