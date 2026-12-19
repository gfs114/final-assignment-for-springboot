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
    <h2 class="filter-title">品牌</h2>
    <div class="sub-brand-switch">
      <input :id="subId" type="checkbox" :checked="includeSubBrands" @change="onSubChange">
      <label :for="subId">包含子品牌</label>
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
          :style="{ paddingInlineStart: `${0.5 + item.depth * 0.875}rem` }"
          :aria-pressed="modelValue === item.node.name"
          :aria-expanded="item.node.children?.length ? expanded.has(item.node.name) : undefined"
          @click="selectNode(item)"
        >
          <span v-if="item.node.children?.length" class="brand-caret" aria-hidden="true">
            {{ expanded.has(item.node.name) ? '▾' : '▸' }}
          </span>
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

.filter-title {
  margin-block-end: 0.5rem;
  font-size: var(--text-sm);
}

.sub-brand-switch {
  display: flex;
  align-items: center;
  gap: 0.375rem;
  margin-block-end: 0.5rem;
  color: var(--text-secondary);
  font-size: var(--text-xs);
}

.sub-brand-switch input {
  inline-size: 1rem;
  block-size: 1rem;
  margin: 0;
}

.brand-list {
  display: grid;
  gap: 0.125rem;
  list-style: none;
}

.brand-item {
  display: flex;
  align-items: center;
  gap: 0.375rem;
  inline-size: 100%;
  min-block-size: 1.875rem;
  padding: 0.25rem 0.5rem;
  border: 1px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font-size: var(--text-sm);
  text-align: start;
  transition:
    transform var(--dur-press) var(--ease-out),
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.brand-item.selected {
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
  color: var(--color-selection-strong);
  font-weight: 700;
}

.brand-item:active {
  transform: scale(0.97);
}

.brand-caret {
  flex: none;
  inline-size: 0.875rem;
  color: var(--text-muted);
}

.brand-name {
  flex: 1;
  min-inline-size: 0;
  overflow-wrap: break-word;
}

.brand-count {
  flex: none;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.brand-empty {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

@media (hover: hover) and (pointer: fine) {
  .brand-item:hover:not(.selected) {
    background: var(--bg-surface-muted);
    color: var(--text-primary);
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
    transition-property: background-color, border-color, color;
  }

  .brand-item:active {
    transform: none;
  }
}
</style>