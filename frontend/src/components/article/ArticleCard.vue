<script setup>
import { ref, watch } from 'vue'
import { ArrowRight } from '@element-plus/icons-vue'
import { ARTICLE_CATEGORY_MAP, normalizeAssetUrl } from '../../utils/format.js'

const props = defineProps({
  article: { type: Object, required: true },
  headingTag: { type: String, default: 'h2' }
})

const coverFailed = ref(false)
const articleCode = ref('')

function refreshCard() {
  coverFailed.value = false
  articleCode.value = String(props.article?.id || '').padStart(2, '0')
}

function formatDate(value) {
  return value ? String(value).slice(0, 10) : ''
}

function onCoverError() {
  coverFailed.value = true
}

watch(() => props.article?.id, refreshCard, { immediate: true })
</script>

<template>
  <article class="article-card">
    <router-link
      v-if="article.coverImage && !coverFailed"
      class="card-cover"
      :to="`/article/${article.id}`"
      tabindex="-1"
      aria-hidden="true"
    >
      <img
        class="product-stage-img"
        :src="normalizeAssetUrl(article.coverImage)"
        :alt="article.title"
        loading="lazy"
        @error="onCoverError"
      >
    </router-link>
    <div v-else class="card-cover is-empty" aria-hidden="true">
      <span>ARTICLE / {{ articleCode || '00' }}</span>
    </div>

    <div class="card-body">
      <div class="card-topline">
        <span class="card-category">{{ ARTICLE_CATEGORY_MAP[article.category] || article.category }}</span>
        <span class="card-code">#{{ articleCode || '00' }}</span>
      </div>
      <component :is="headingTag" class="card-title">
        <router-link :to="`/article/${article.id}`">{{ article.title }}</router-link>
      </component>
      <p v-if="article.summary" class="card-summary">{{ article.summary }}</p>
      <div class="card-footer">
        <p class="card-meta">
          <span v-if="article.authorNickname" class="card-author">
            {{ article.authorNickname }}
            <span v-if="article.authorRole === 'REVIEWER'" class="reviewer-pill">认证测评人</span>
          </span>
          <span v-if="article.createdAt">{{ formatDate(article.createdAt) }}</span>
          <span v-if="article.viewCount != null">阅读 {{ article.viewCount }}</span>
        </p>
        <el-icon class="card-arrow" aria-hidden="true"><ArrowRight /></el-icon>
      </div>
    </div>
  </article>
</template>

<style scoped>
.article-card {
  display: grid;
  grid-template-rows: auto 1fr;
  block-size: 100%;
  min-inline-size: 0;
  overflow: hidden;
  border: 1px solid var(--tech-rule, var(--border-subtle));
  border-radius: 1.125rem;
  background: var(--tech-surface, var(--bg-surface));
  color: var(--tech-ink, var(--text-primary));
  transition:
    border-color 180ms ease,
    transform 180ms var(--ease-out);
}

.card-cover {
  position: relative;
  display: block;
  aspect-ratio: 16 / 10;
  overflow: hidden;
  border-block-end: 1px solid var(--tech-rule, var(--border-subtle));
  background: var(--tech-tile, var(--bg-image-stage));
}

.card-cover img {
  position: absolute;
  inset: 1rem;
  inline-size: calc(100% - 2rem);
  block-size: calc(100% - 2rem);
  object-fit: contain;
}

.card-cover.is-empty {
  display: grid;
  place-items: center;
}

.card-cover.is-empty span {
  color: var(--tech-ink-3, var(--text-muted));
  font-family: var(--tech-font-mono, monospace);
  font-size: 0.625rem;
  letter-spacing: 0.12em;
}

.card-body {
  display: grid;
  grid-template-rows: auto auto 1fr auto;
  gap: 0.625rem;
  align-content: start;
  padding: 1rem;
}

.card-topline,
.card-footer,
.card-author {
  display: flex;
  align-items: center;
}

.card-topline,
.card-footer {
  justify-content: space-between;
  gap: 0.75rem;
}

.card-category,
.card-code,
.card-meta,
.reviewer-pill {
  font-family: var(--tech-font-mono, monospace);
  font-variant-numeric: tabular-nums;
}

.card-category {
  color: var(--tech-ink, var(--text-primary));
  font-size: 0.6875rem;
  font-weight: 500;
  letter-spacing: 0.04em;
}

.card-code {
  color: var(--tech-ink-3, var(--text-muted));
  font-size: 0.5625rem;
  letter-spacing: 0.08em;
}

.card-title {
  min-inline-size: 0;
  margin: 0;
  font-size: 1rem;
  font-weight: 500;
  line-height: 1.45;
}

.card-title a {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  border-radius: 0.25rem;
  color: var(--tech-ink, var(--text-primary));
  text-decoration: none;
  overflow-wrap: anywhere;
}

.card-summary {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  min-inline-size: 0;
  margin: 0;
  color: var(--tech-ink-2, var(--text-secondary));
  font-size: 0.8125rem;
  line-height: 1.65;
  overflow-wrap: anywhere;
}

.card-footer {
  align-items: flex-end;
  padding-block-start: 0.75rem;
  border-block-start: 1px solid var(--tech-rule, var(--border-subtle));
}

.card-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem 0.75rem;
  min-inline-size: 0;
  color: var(--tech-ink-3, var(--text-muted));
  font-size: 0.5625rem;
  line-height: 1.5;
}

.card-author {
  flex-wrap: wrap;
  gap: 0.375rem;
}

.reviewer-pill {
  padding: 0.05rem 0.35rem;
  border: 1px solid var(--tech-rule-strong, var(--border-color));
  border-radius: 999px;
  color: var(--tech-ink-2, var(--text-secondary));
  font-size: 0.5rem;
  line-height: 1.4;
}

.card-arrow {
  flex: none;
  color: var(--tech-ink-3, var(--text-muted));
  font-size: 0.875rem;
  transition: transform 160ms var(--ease-out), color 160ms ease;
}

.card-title a:focus-visible {
  outline: 2px solid var(--tech-ink, var(--color-selection));
  outline-offset: 2px;
}

@media (hover: hover) and (pointer: fine) {
  .article-card:hover {
    border-color: var(--tech-ink-3, var(--text-muted));
    transform: translateY(-2px);
  }

  .article-card:hover .card-arrow {
    color: var(--tech-ink, var(--text-primary));
    transform: translateX(2px);
  }
}

@media (max-width: 40rem) {
  .card-cover img {
    inset: 0.75rem;
    inline-size: calc(100% - 1.5rem);
    block-size: calc(100% - 1.5rem);
  }
}

@media (prefers-reduced-motion: reduce) {
  .article-card,
  .card-arrow {
    transition: none;
  }

  .article-card:hover,
  .article-card:hover .card-arrow {
    transform: none;
  }
}

@media (forced-colors: active) {
  .article-card,
  .card-cover,
  .card-footer {
    border-color: ButtonText;
  }
}
</style>
