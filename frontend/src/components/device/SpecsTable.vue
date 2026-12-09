<script setup>
import { computed } from 'vue'

const props = defineProps({
  specs: { type: Object, default: () => ({}) },
  caption: { type: String, default: '设备规格参数' }
})

const entries = computed(() => Object.entries(props.specs || {}))
</script>

<template>
  <div class="specs-wrap">
    <table v-if="entries.length" class="specs-table">
      <caption class="visually-hidden">{{ caption }}</caption>
      <tbody>
        <tr v-for="[key, value] in entries" :key="key">
          <th scope="row">{{ key }}</th>
          <td>{{ value }}</td>
        </tr>
      </tbody>
    </table>
    <p v-else class="specs-empty">暂无规格数据</p>
  </div>
</template>

<style scoped>
.specs-wrap {
  min-inline-size: 0;
}

.specs-table {
  inline-size: 100%;
  border-collapse: collapse;
  table-layout: fixed;
  font-size: var(--text-sm);
  font-variant-numeric: tabular-nums;
}

.specs-table tr {
  border-block-end: 1px solid var(--border-subtle);
}

.specs-table tr:first-child {
  border-block-start: 1px solid var(--border-subtle);
}

.specs-table th {
  inline-size: clamp(6rem, 30%, 10rem);
  padding: 0.625rem 0.75rem;
  background: var(--bg-surface-muted);
  color: var(--text-secondary);
  font-weight: 500;
  text-align: start;
  vertical-align: top;
  overflow-wrap: break-word;
}

.specs-table td {
  padding: 0.625rem 0.75rem;
  color: var(--text-primary);
  vertical-align: top;
  overflow-wrap: break-word;
  white-space: pre-line;
}

.specs-empty {
  padding: 1.5rem 0;
  color: var(--text-muted);
  font-size: 0.875rem;
  text-align: center;
}
</style>