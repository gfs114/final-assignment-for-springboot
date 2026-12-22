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
  font-size: clamp(0.9375rem, 1vw + 0.25rem, 1.0625rem);
  line-height: 1.65;
  font-variant-numeric: tabular-nums;
}

.specs-table tr {
  border-block-end: 1px solid var(--border-subtle);
}

.specs-table tr:first-child {
  border-block-start: 1px solid var(--alg-hairline-strong);
}

.specs-table :is(th, td) {
  padding-block: clamp(0.875rem, 1.6vw, 1.375rem);
  vertical-align: top;
  overflow-wrap: anywhere;
}

.specs-table th {
  inline-size: clamp(6.75rem, 28%, 17rem);
  padding-inline-end: 1rem;
  color: var(--text-secondary);
  font-weight: 500;
  text-align: start;
}

.specs-table td {
  color: var(--text-primary);
  font-weight: 500;
  white-space: pre-line;
}

.specs-empty {
  padding: 1.5rem 0;
  color: var(--text-muted);
  font-size: 0.875rem;
  text-align: center;
}
</style>
