<script setup>
import { computed, reactive } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Close, Delete } from '@element-plus/icons-vue'
import { compareCategoryLabel, compareList, clearCompare, removeFromCompare } from '../../utils/compare.js'
import { normalizeAssetUrl } from '../../utils/format.js'
import GlassSurface from './GlassSurface.vue'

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
      <GlassSurface wide :radius="32" />
      <span
        v-if="compareCategoryLabel"
        class="compare-category-badge"
        :title="`参数对比仅支持同品类设备（当前已锁定：${compareCategoryLabel}）`"
      >
        {{ compareCategoryLabel }}
      </span>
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
          <span class="device-name" :title="device.name">{{ device.name }}</span>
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
  --glass-tint: light-dark(rgb(250 252 255 / 46%), rgb(23 26 34 / 56%));
  --bar-ink: light-dark(#181d26, #fafbff);
  position: fixed;
  inset-block-end: calc(1rem + env(safe-area-inset-bottom));
  inset-inline-start: calc((100% - var(--ai-sidebar-offset, 0px)) / 2);
  z-index: 90;
  isolation: isolate;
  display: flex;
  align-items: center;
  gap: 0.5rem;
  inline-size: max-content;
  max-inline-size: min(100% - var(--ai-sidebar-offset, 0px) - 2rem, 68rem);
  padding: 0.625rem;
  border-radius: 32px;
  box-sizing: border-box;
  color: var(--bar-ink);
  transition:
    inset-inline-start 260ms cubic-bezier(0.22, 1, 0.36, 1),
    max-inline-size 260ms cubic-bezier(0.22, 1, 0.36, 1);
}

:global(html.ai-sidebar-resizing) .compare-bar {
  transition: none;
}

.compare-category-badge {
  flex: none;
  display: inline-flex;
  align-items: center;
  min-block-size: 2rem;
  padding: 0 0.7rem;
  border-radius: 999px;
  background: light-dark(rgb(0 113 227 / 12%), rgb(41 151 255 / 20%));
  color: light-dark(#005bb5, #7cc0ff);
  font-size: var(--text-xs);
  font-weight: 600;
  white-space: nowrap;
}

/* 仅设备列表横向滚动，右侧操作始终留在玻璃面板内。 */
.compare-items {
  display: flex;
  gap: 0.375rem;
  min-inline-size: 0;
  margin: 0;
  padding: 0;
  list-style: none;
  overflow-x: auto;
  overscroll-behavior-x: contain;
  scrollbar-width: thin;
  scroll-snap-type: x proximity;
  border-radius: 22px;
}

.compare-item {
  display: flex;
  align-items: center;
  gap: 0.375rem;
  inline-size: 13.5rem;
  min-inline-size: 11rem;
  padding: 0.375rem;
  scroll-snap-align: start;
  border-radius: 22px;
  background: light-dark(rgb(255 255 255 / 48%), rgb(255 255 255 / 9%));
  box-shadow: inset 0 1px 1px rgb(255 255 255 / 32%),
    inset 0 0 0 1px light-dark(rgb(39 52 78 / 10%), rgb(255 255 255 / 10%));
}

.compare-item img,
.image-fallback {
  inline-size: 2.5rem;
  aspect-ratio: 1;
  flex: none;
  border-radius: 1rem;
  background: light-dark(rgb(236 240 245 / 85%), rgb(255 255 255 / 20%));
  object-fit: contain;
}

.image-fallback {
  display: grid;
  place-items: center;
  color: var(--bar-ink);
}

.device-name {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  flex: 1;
  min-inline-size: 0;
  overflow: hidden;
  font-size: var(--text-xs);
  font-weight: 500;
  line-height: 1.3;
  overflow-wrap: anywhere;
}

.remove-button,
.clear-button {
  display: inline-grid;
  place-items: center;
  flex: none;
  min-inline-size: 2rem;
  min-block-size: 2rem;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--bar-ink);
  cursor: pointer;
  transition:
    transform var(--dur-press) var(--ease-out),
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.clear-button {
  min-inline-size: 2.75rem;
  min-block-size: 2.75rem;
  background: light-dark(rgb(27 40 65 / 7%), rgb(255 255 255 / 12%));
}

.remove-button:focus-visible {
  outline-offset: -3px;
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
  min-block-size: 2.75rem;
  padding: 0.5rem 0.875rem;
  border: 0;
  border-radius: 2rem;
  background: var(--color-primary);
  color: var(--color-on-primary);
  box-shadow: inset 0 1px 2px rgb(255 255 255 / 32%), 0 2px 6px rgb(12 15 26 / 12%);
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
  background: light-dark(rgb(27 40 65 / 10%), rgb(255 255 255 / 12%));
  color: light-dark(#555e6d, #cad0dc);
  box-shadow: none;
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

@media (max-width: 48rem) {
  .compare-bar {
    inset-block-end: calc(0.5rem + env(safe-area-inset-bottom));
    gap: 0.375rem;
    max-inline-size: calc(100% - 1rem);
    padding: 0.5rem;
  }

  .compare-item {
    flex: none;
    inline-size: auto;
    min-inline-size: 0;
    padding: 0.25rem;
    gap: 0;
  }

  .compare-item img,
  .image-fallback {
    inline-size: 2.25rem;
  }

  .device-name {
    display: none;
  }

  .primary-button {
    padding-inline: 0.75rem;
    gap: 0.25rem;
  }
}

@media (pointer: coarse) {
  .remove-button {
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

@media (forced-colors: active) {
  .compare-bar,
  .compare-item,
  .compare-actions button { outline: 1px solid ButtonText; }
}
</style>
