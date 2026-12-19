<script setup>
import { computed, ref } from 'vue'
import { ArrowRight } from '@element-plus/icons-vue'
import { CATEGORY_LIST, CATEGORY_MAP, formatPrice, normalizeAssetUrl } from '../../utils/format.js'

const props = defineProps({
  devices: {
    type: Array,
    default: () => []
  },
  loading: {
    type: Boolean,
    default: false
  }
})

const failedImages = ref(new Set())

// 按品类自动挑出同品类、优先跨品牌的 2 台热门旗舰组成直达对比组（零后端改动）
const comparePairs = computed(() => {
  const byCategory = new Map()
  const seen = new Set()

  for (const device of props.devices || []) {
    if (!device?.id || !device.category || seen.has(device.id)) continue
    seen.add(device.id)
    if (!byCategory.has(device.category)) byCategory.set(device.category, [])
    byCategory.get(device.category).push(device)
  }

  const pairs = []
  for (const cat of CATEGORY_LIST) {
    const group = byCategory.get(cat.value) || []
    if (group.length < 2) continue
    const first = group[0]
    const diffBrand = group.find((item) => item.id !== first.id && item.brand && item.brand !== first.brand)
    const second = diffBrand || group[1]

    // 提取两台设备共同拥有的第 1 项核心规格作为参数差异速览
    let sharedSpec = null
    if (first.specs && second.specs) {
      for (const [specKey, leftVal] of Object.entries(first.specs)) {
        const rightVal = second.specs[specKey]
        if (leftVal && rightVal) {
          sharedSpec = { key: specKey, left: leftVal, right: rightVal }
          break
        }
      }
    }

    pairs.push({
      id: `${first.id}-${second.id}`,
      category: cat.value,
      categoryLabel: CATEGORY_MAP[cat.value] || cat.label,
      left: first,
      right: second,
      sharedSpec,
      comparePath: `/compare?ids=${encodeURIComponent(`${first.id},${second.id}`)}`
    })

    if (pairs.length >= 3) break
  }

  return pairs
})

function onImageError(id) {
  const next = new Set(failedImages.value)
  next.add(id)
  failedImages.value = next
}

function padIndex(index) {
  return String(index + 1).padStart(2, '0')
}
</script>

<template>
  <section
    v-if="loading || comparePairs.length"
    class="quick-compare-section"
    aria-labelledby="home-quick-compare"
  >
    <div class="section-header">
      <div class="section-heading-group">
        <span class="section-index" aria-hidden="true">03</span>
        <h2 id="home-quick-compare">同品类旗舰快比</h2>
      </div>
      <router-link to="/compare">自由对比</router-link>
    </div>

    <div v-if="loading" class="compare-grid" aria-hidden="true">
      <div v-for="n in 3" :key="n" class="compare-skeleton"></div>
    </div>

    <ul v-else class="compare-grid">
      <li v-for="(pair, index) in comparePairs" :key="pair.id">
        <article class="compare-pair-card">
          <header class="pair-head">
            <span class="pair-category">{{ pair.categoryLabel }}</span>
            <span class="pair-seq" aria-hidden="true">{{ padIndex(index) }}</span>
          </header>

          <div class="pair-duel">
            <div class="duel-item">
              <div class="duel-thumb">
                <img
                  v-if="pair.left.image && !failedImages.has(pair.left.id)"
                  class="lab-specimen-img"
                  :src="normalizeAssetUrl(pair.left.image)"
                  :alt="pair.left.name"
                  loading="lazy"
                  @error="onImageError(pair.left.id)"
                >
                <span v-else class="thumb-fallback">{{ pair.left.brand || '设备' }}</span>
              </div>
              <p class="duel-brand">{{ pair.left.brand }}</p>
              <h3 class="duel-name">{{ pair.left.name }}</h3>
              <p class="duel-price">{{ formatPrice(pair.left.price, pair.left.priceValue) }}</p>
            </div>

            <span class="duel-vs" aria-hidden="true">VS</span>

            <div class="duel-item">
              <div class="duel-thumb">
                <img
                  v-if="pair.right.image && !failedImages.has(pair.right.id)"
                  class="lab-specimen-img"
                  :src="normalizeAssetUrl(pair.right.image)"
                  :alt="pair.right.name"
                  loading="lazy"
                  @error="onImageError(pair.right.id)"
                >
                <span v-else class="thumb-fallback">{{ pair.right.brand || '设备' }}</span>
              </div>
              <p class="duel-brand">{{ pair.right.brand }}</p>
              <h3 class="duel-name">{{ pair.right.name }}</h3>
              <p class="duel-price">{{ formatPrice(pair.right.price, pair.right.priceValue) }}</p>
            </div>
          </div>

          <div v-if="pair.sharedSpec" class="pair-spec-preview">
            <span class="spec-preview-key">{{ pair.sharedSpec.key }}</span>
            <div class="spec-preview-vals">
              <span :title="pair.sharedSpec.left">{{ pair.sharedSpec.left }}</span>
              <span class="spec-divider" aria-hidden="true">/</span>
              <span :title="pair.sharedSpec.right">{{ pair.sharedSpec.right }}</span>
            </div>
          </div>

          <router-link class="pair-action" :to="pair.comparePath">
            <span>进入参数对比</span>
            <el-icon class="pair-arrow" aria-hidden="true"><ArrowRight /></el-icon>
          </router-link>
        </article>
      </li>
    </ul>
  </section>
</template>

<style scoped>
.quick-compare-section {
  margin-block-end: 3rem;
}

.section-heading-group {
  display: flex;
  align-items: baseline;
  gap: 0.625rem;
}

.section-index {
  color: var(--color-primary-ink);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 700;
  letter-spacing: 0.08em;
  font-variant-numeric: tabular-nums;
}

.compare-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 1rem;
  list-style: none;
}

.compare-grid li {
  min-inline-size: 0;
}

.compare-skeleton {
  min-block-size: 16.5rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface-muted);
}

.compare-pair-card {
  display: grid;
  grid-template-rows: auto 1fr auto auto;
  block-size: 100%;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-lg);
  background: var(--bg-surface);
  overflow: hidden;
  transition:
    border-color var(--dur-fast) ease,
    box-shadow var(--dur-fast) ease,
    transform var(--dur-fast) var(--ease-out);
}

.pair-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0.65rem 1rem;
  border-block-end: 1px solid var(--border-subtle);
  background: color-mix(in srgb, var(--bg-surface-muted) 45%, var(--bg-surface));
}

.pair-category {
  color: var(--text-secondary);
  font-size: var(--text-xs);
  font-weight: 600;
}

.pair-seq {
  color: var(--text-muted);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  letter-spacing: 0.08em;
  font-variant-numeric: tabular-nums;
}

.pair-duel {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: start;
  gap: 0.75rem;
  padding: 1rem;
}

.duel-item {
  display: grid;
  gap: 0.3rem;
  min-inline-size: 0;
}

.duel-thumb {
  display: grid;
  place-items: center;
  aspect-ratio: 4 / 3;
  padding: 0.5rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-image-stage);
  overflow: hidden;
}

.duel-thumb img {
  inline-size: 100%;
  block-size: 100%;
  max-block-size: 5.5rem;
  object-fit: contain;
  mix-blend-mode: multiply;
}

.thumb-fallback {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.duel-brand {
  margin-block-start: 0.25rem;
  color: var(--text-muted);
  font-size: 0.75rem;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.duel-name {
  min-block-size: 2.5rem;
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 700;
  line-height: 1.32;
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
}

.duel-price {
  color: var(--color-primary-ink);
  font-family: var(--font-mono);
  font-size: var(--text-xs);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}

.duel-vs {
  align-self: center;
  display: inline-grid;
  place-items: center;
  inline-size: 2rem;
  block-size: 2rem;
  margin-block-start: 1.35rem;
  border: 1px solid var(--border-color);
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
  color: var(--text-secondary);
  font-family: var(--font-mono);
  font-size: 0.7rem;
  font-weight: 700;
  letter-spacing: 0.06em;
}

.pair-spec-preview {
  display: grid;
  gap: 0.25rem;
  padding: 0.6rem 1rem;
  border-block-start: 1px solid var(--border-subtle);
  background: color-mix(in srgb, var(--bg-surface-muted) 35%, transparent);
}

.spec-preview-key {
  color: var(--text-muted);
  font-size: 0.75rem;
}

.spec-preview-vals {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  align-items: center;
  gap: 0.5rem;
  color: var(--text-secondary);
  font-family: var(--font-mono);
  font-size: 0.75rem;
  font-variant-numeric: tabular-nums;
}

.spec-preview-vals span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.spec-divider {
  color: var(--border-color);
}

.pair-action {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-block-size: 2.75rem;
  padding: 0.65rem 1rem;
  border-block-start: 1px solid var(--border-subtle);
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 600;
  text-decoration: none;
  transition:
    background-color var(--dur-fast) ease,
    color var(--dur-fast) ease;
}

.pair-arrow {
  transition: transform var(--dur-fast) var(--ease-out);
}

@media (hover: hover) and (pointer: fine) {
  .compare-pair-card:hover {
    border-color: var(--border-color);
    box-shadow: var(--shadow-sm);
    transform: translateY(-2px);
  }

  .pair-action:hover {
    background: var(--color-primary-soft);
    color: var(--color-primary-ink);
  }

  .pair-action:hover .pair-arrow {
    transform: translateX(3px);
  }
}

@media (max-width: 64rem) {
  .compare-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 44rem) {
  .compare-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (prefers-reduced-motion: reduce) {
  .compare-pair-card,
  .pair-arrow {
    transition: none;
  }

  .compare-pair-card:hover,
  .pair-action:hover .pair-arrow {
    transform: none;
  }
}
</style>
