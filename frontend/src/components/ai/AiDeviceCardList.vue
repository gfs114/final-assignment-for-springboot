<script setup>
import { CATEGORY_MAP, formatPrice, normalizeAssetUrl } from '../../utils/core/format.js'

defineProps({
  cards: {
    type: Array,
    default: () => []
  }
})

const emit = defineEmits(['navigate'])
</script>

<template>
  <ul v-if="cards.length" class="ai-card-list" aria-label="推荐设备">
    <li v-for="item in cards" :key="item.id" class="ai-device-card">
      <div class="ai-device-thumb">
        <img
          v-if="item.image"
          :src="normalizeAssetUrl(item.image)"
          :alt="item.name"
          loading="lazy"
        >
        <span v-else aria-hidden="true">无图</span>
      </div>
      <div class="ai-device-info">
        <router-link
          :to="`/device/${item.slug}`"
          class="ai-device-name"
          @click="emit('navigate', item)"
        >{{ item.name }}</router-link>
        <p class="ai-device-meta">
          <span>{{ item.brand }}</span>
          <span>{{ CATEGORY_MAP[item.category] || item.category }}</span>
          <strong>{{ formatPrice(item.price, null) }}</strong>
        </p>
      </div>
    </li>
  </ul>
</template>

<style scoped>
.ai-card-list {
  display: grid;
  gap: 0.5rem;
  margin: 0.625rem 0 0;
  padding: 0;
  list-style: none;
}

.ai-device-card {
  display: flex;
  align-items: center;
  gap: 0.625rem;
  padding: 0.5rem 0.625rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
}

.ai-device-thumb {
  display: grid;
  place-items: center;
  flex: none;
  inline-size: 2.5rem;
  block-size: 2.5rem;
  padding: 0.2rem;
  border-radius: var(--radius-sm);
  background: var(--bg-image-stage);
  color: var(--text-muted);
  font-size: var(--text-xs);
  overflow: hidden;
  box-sizing: border-box;
}

.ai-device-thumb img {
  inline-size: 100%;
  block-size: 100%;
  object-fit: contain;
}

.ai-device-info {
  flex: 1;
  min-inline-size: 0;
}

.ai-device-name {
  display: block;
  overflow: hidden;
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 600;
  text-decoration: none;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-device-name:hover {
  color: var(--color-primary-ink);
}

.ai-device-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.375rem;
  margin: 0.2rem 0 0;
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.ai-device-meta strong {
  color: var(--text-primary);
  font-variant-numeric: tabular-nums;
}
</style>
