<script setup>
import { computed, reactive } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Close, Delete } from '@element-plus/icons-vue'
import { compareList, clearCompare, removeFromCompare } from '../../utils/compare.js'
import { normalizeAssetUrl } from '../../utils/format.js'

const route = useRoute()
const router = useRouter()
const failedImages = reactive(new Map())
const visible = computed(() => compareList.value.length > 0
  && !route.matched.some((record) => record.path === '/admin')
  && route.path !== '/compare'
  && route.path !== '/annual-2026')
const canCompare = computed(() => compareList.value.length >= 2)

function hasImageError(device) {
  return failedImages.get(device.id) === normalizeAssetUrl(device.image)
}

function markImageError(device) {
  failedImages.set(device.id, normalizeAssetUrl(device.image))
}

function removeDevice(id) {
  failedImages.delete(id)
  removeFromCompare(id)
}

function clearDevices() {
  failedImages.clear()
  clearCompare()
}

function startCompare() {
  router.push({
    path: '/compare',
    query: { ids: compareList.value.map((item) => item.id).join(',') }
  })
}
</script>

<template>
  <transition name="compare-bar">
    <section v-if="visible" class="compare-bar" aria-label="已选对比设备">
      <ul class="compare-items">
        <li v-for="device in compareList" :key="device.id" class="compare-item">
          <img
            v-if="device.image && !hasImageError(device)"
            :key="normalizeAssetUrl(device.image)"
            :src="normalizeAssetUrl(device.image)"
            :alt="device.name"
            @error="markImageError(device)"
          >
          <span v-else class="image-fallback" aria-hidden="true">
            {{ device.brand?.slice(0, 1) }}
          </span>
          <span class="device-name">{{ device.name }}</span>
          <button
            type="button"
            class="remove-button"
            :aria-label="`移除 ${device.name}`"
            @click="removeDevice(device.id)"
          >
            <el-icon aria-hidden="true"><Close /></el-icon>
          </button>
        </li>
      </ul>
      <div class="compare-actions">
        <button
          type="button"
          class="clear-button"
          aria-label="清空对比列表"
          @click="clearDevices"
        >
          <el-icon aria-hidden="true"><Delete /></el-icon>
        </button>
        <button type="button" class="primary-button" :disabled="!canCompare" @click="startCompare">
          开始对比
          <span>{{ compareList.length }}/4</span>
        </button>
      </div>
    </section>
  </transition>
</template>

<style scoped>
.compare-bar {
  position: fixed;
  inset-block-end: 1rem;
  inset-inline-start: 50%;
  z-index: 90;
  display: flex;
  align-items: center;
  gap: 0.75rem;
  width: min(calc(100% - 2rem), 62rem);
  padding: 0.625rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-lg);
  background: color-mix(in srgb, var(--bg-elevated) 96%, transparent);
  box-shadow: var(--shadow-md);
  box-sizing: border-box;
  backdrop-filter: blur(20px) saturate(150%);
}

.compare-items {
  display: flex;
  gap: 0.5rem;
  flex: 1;
  min-inline-size: 0;
  margin: 0;
  padding: 0;
  list-style: none;
  overflow: auto;
  scrollbar-gutter: stable;
  overscroll-behavior: contain;
}

.compare-item {
  display: flex;
  align-items: center;
  gap: 0.5rem;
  flex: 1 1 0;
  min-inline-size: 8rem;
  padding: 0.375rem;
  border-radius: var(--radius-md);
  background: var(--bg-surface-muted);
}

.compare-item img,
.image-fallback {
  inline-size: 2.5rem;
  aspect-ratio: 1;
  flex: none;
  border-radius: var(--radius-sm);
  background: var(--bg-image-stage);
  object-fit: contain;
}

.image-fallback {
  display: grid;
  place-items: center;
  color: var(--text-muted);
}

.device-name {
  flex: 1;
  min-inline-size: 0;
  overflow: hidden;
  color: var(--text-primary);
  font-size: var(--text-xs);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.remove-button,
.clear-button {
  display: inline-grid;
  place-items: center;
  flex: none;
  min-inline-size: 1.75rem;
  min-block-size: 1.75rem;
  padding: 0;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-muted);
  cursor: pointer;
  transition:
    transform var(--dur-press) var(--ease-out),
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.compare-actions {
  display: flex;
  align-items: center;
  gap: 0.375rem;
  flex: none;
}

.primary-button {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
  min-block-size: 2.5rem;
  padding: 0.5rem 0.875rem;
  border: 0;
  border-radius: var(--radius-md);
  background: var(--color-primary);
  color: var(--color-on-primary);
  font: inherit;
  font-size: var(--text-sm);
  font-weight: 600;
  cursor: pointer;
  transition:
    transform var(--dur-press) var(--ease-out),
    opacity var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.primary-button:disabled {
  cursor: not-allowed;
  opacity: 0.45;
}

.primary-button span {
  font-size: var(--text-xs);
  font-weight: 500;
  font-variant-numeric: tabular-nums;
}

.remove-button:active,
.clear-button:active,
.primary-button:active {
  transform: scale(0.97);
}

@media (hover: hover) and (pointer: fine) {
  .remove-button:hover,
  .clear-button:hover {
    background: var(--bg-surface);
    color: var(--text-primary);
  }

  .primary-button:hover:not(:disabled) {
    background: var(--color-primary-hover);
  }
}

@media (max-width: 40rem) {
  .compare-bar {
    inset-block-end: 0.5rem;
    gap: 0.375rem;
    width: calc(100% - 1rem);
  }

  .compare-item {
    min-inline-size: 3.25rem;
  }

  .device-name {
    display: none;
  }

  .primary-button span {
    display: none;
  }
}

@media (pointer: coarse) {
  .remove-button,
  .clear-button {
    min-inline-size: 2.75rem;
    min-block-size: 2.75rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .remove-button,
  .clear-button,
  .primary-button {
    transition-property: opacity;
  }

  .remove-button:active,
  .clear-button:active,
  .primary-button:active {
    transform: none;
  }
}

@media (prefers-reduced-transparency: reduce) {
  .compare-bar {
    background: var(--bg-elevated);
    backdrop-filter: none;
  }
}
</style>
