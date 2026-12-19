<script setup>
defineProps({
  count: { type: Number, required: true },
  busy: { type: Boolean, default: false }
})

defineEmits(['clear'])
</script>

<template>
  <div v-if="count > 0" class="batch-bar surface-panel" role="region" aria-label="批量操作">
    <span class="batch-count" aria-live="polite">已选 {{ count }} 项</span>
    <div class="batch-actions">
      <slot />
      <button
        type="button"
        class="batch-clear"
        :disabled="busy"
        @click="$emit('clear')"
      >取消选择</button>
    </div>
  </div>
</template>

<style scoped>
.batch-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem 1rem;
  padding: 0.75rem 1rem;
  border-color: var(--color-selection);
  background: var(--color-selection-surface);
  box-shadow: 0 0 0 3px var(--color-selection-ring);
}

.batch-count {
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.batch-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.batch-clear {
  min-block-size: 2.25rem;
  padding: 0.35rem 0.625rem;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font: inherit;
  font-size: var(--text-sm);
  font-weight: 600;
  cursor: pointer;
  transition: color var(--dur-fast) ease;
}

.batch-clear:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.batch-clear:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

@media (hover: hover) and (pointer: fine) {
  .batch-clear:hover:not(:disabled) {
    color: var(--color-primary-ink);
  }
}
</style>
