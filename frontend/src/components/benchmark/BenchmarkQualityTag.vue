<script setup>
import { computed } from 'vue'
import { QUALITY_FLAG_META } from '../../utils/benchmark/benchmarkColors.js'

const props = defineProps({
  flag: { type: String, required: true },
  compact: Boolean
})

const meta = computed(() => QUALITY_FLAG_META[props.flag] || {
  label: props.flag,
  tone: 'muted',
  tip: ''
})
</script>

<template>
  <span
    class="bm-quality-tag"
    :class="[`is-${meta.tone}`, { 'is-compact': compact }]"
    :title="meta.tip || meta.label"
  >
    {{ meta.label }}
  </span>
</template>

<style scoped>
.bm-quality-tag {
  display: inline-flex;
  align-items: center;
  padding: 0.14rem 0.48rem;
  border-radius: 999px;
  font-size: 0.7rem;
  font-weight: 600;
  line-height: 1.3;
  white-space: nowrap;
  border: 1px solid transparent;
}

.bm-quality-tag.is-compact {
  padding: 0.08rem 0.38rem;
  font-size: 0.66rem;
}

.bm-quality-tag.is-info {
  color: #1d4ed8;
  background: rgb(29 78 216 / 10%);
  border-color: rgb(29 78 216 / 22%);
}

.bm-quality-tag.is-warn {
  color: #b45309;
  background: rgb(245 158 11 / 12%);
  border-color: rgb(245 158 11 / 28%);
}

.bm-quality-tag.is-danger {
  color: #be123c;
  background: rgb(225 29 72 / 11%);
  border-color: rgb(225 29 72 / 26%);
}

.bm-quality-tag.is-muted {
  color: var(--text-secondary, #475569);
  background: rgb(148 163 184 / 12%);
  border-color: rgb(148 163 184 / 24%);
}

:global(.is-dark) .bm-quality-tag.is-info {
  color: #93c5fd;
  background: rgb(59 130 246 / 18%);
  border-color: rgb(96 165 250 / 32%);
}

:global(.is-dark) .bm-quality-tag.is-warn {
  color: #fcd34d;
  background: rgb(245 158 11 / 18%);
  border-color: rgb(251 191 36 / 32%);
}

:global(.is-dark) .bm-quality-tag.is-danger {
  color: #fda4af;
  background: rgb(244 63 94 / 18%);
  border-color: rgb(251 113 133 / 34%);
}
</style>
