<script setup>
import { computed, ref, watch } from 'vue'
import { parseArticleContent } from '../../utils/content/articleContent.js'

const props = defineProps({
  content: { type: String, default: '' }
})

const failedImages = ref(new Set())
const blocks = computed(() => parseArticleContent(props.content))

watch(() => props.content, () => {
  failedImages.value = new Set()
})

function onImageError(index) {
  const next = new Set(failedImages.value)
  next.add(index)
  failedImages.value = next
}
</script>

<template>
  <div class="article-content">
    <template v-for="(block, index) in blocks" :key="index">
      <h2 v-if="block.type === 'heading'" class="content-heading">{{ block.text }}</h2>
      <h3 v-else-if="block.type === 'subheading'" class="content-subheading">{{ block.text }}</h3>
      <ul v-else-if="block.type === 'list'" class="content-list">
        <li v-for="(segments, itemIndex) in block.items" :key="itemIndex">
          <template v-for="(seg, segIdx) in segments" :key="segIdx">
            <strong v-if="seg.type === 'strong'">{{ seg.text }}</strong>
            <code v-else-if="seg.type === 'code'" class="inline-code">{{ seg.text }}</code>
            <template v-else>{{ seg.text }}</template>
          </template>
        </li>
      </ul>
      <ol v-else-if="block.type === 'ordered-list'" class="content-list is-ordered">
        <li v-for="(segments, itemIndex) in block.items" :key="itemIndex">
          <template v-for="(seg, segIdx) in segments" :key="segIdx">
            <strong v-if="seg.type === 'strong'">{{ seg.text }}</strong>
            <code v-else-if="seg.type === 'code'" class="inline-code">{{ seg.text }}</code>
            <template v-else>{{ seg.text }}</template>
          </template>
        </li>
      </ol>
      <figure v-else-if="block.type === 'image'" class="content-figure">
        <img
          v-if="block.src && !failedImages.has(index)"
          class="content-image"
          :src="block.src"
          :alt="block.alt"
          loading="lazy"
          @error="onImageError(index)"
        >
        <figcaption v-if="block.alt" class="content-caption">{{ block.alt }}</figcaption>
      </figure>
      <blockquote v-else-if="block.type === 'quote'" class="content-quote">
        <template v-for="(seg, segIdx) in block.segments" :key="segIdx">
          <strong v-if="seg.type === 'strong'">{{ seg.text }}</strong>
          <code v-else-if="seg.type === 'code'" class="inline-code">{{ seg.text }}</code>
          <template v-else>{{ seg.text }}</template>
        </template>
      </blockquote>
      <p v-else class="content-paragraph">
        <template v-for="(seg, segIdx) in block.segments" :key="segIdx">
          <strong v-if="seg.type === 'strong'">{{ seg.text }}</strong>
          <code v-else-if="seg.type === 'code'" class="inline-code">{{ seg.text }}</code>
          <template v-else>{{ seg.text }}</template>
        </template>
      </p>
    </template>
  </div>
</template>

<style scoped>
.article-content {
  max-inline-size: 65ch;
  color: var(--tech-ink, var(--text-primary));
  font-size: 1rem;
  line-height: 1.85;
  text-wrap: pretty;
}

.content-heading {
  margin-block: 2rem 0.75rem;
  color: var(--tech-ink, var(--text-primary));
  font-size: 1.25rem;
  font-weight: 500;
  letter-spacing: 0;
  line-height: 1.35;
  overflow-wrap: break-word;
}

.content-subheading {
  margin-block: 1.35rem 0.5rem;
  color: var(--tech-ink, var(--text-primary));
  font-size: 1.0625rem;
  font-weight: 600;
  letter-spacing: 0;
  line-height: 1.4;
  overflow-wrap: break-word;
}

.content-list.is-ordered {
  list-style: decimal;
}

.inline-code {
  padding: 0.1rem 0.35rem;
  border-radius: 4px;
  background: var(--tech-tile, var(--bg-surface-muted));
  font-family: var(--tech-font-mono, ui-monospace, monospace);
  font-size: 0.875em;
}

.article-content > .content-heading:first-child {
  margin-block-start: 0;
}

.content-paragraph {
  margin-block: 0 1em;
  line-height: 1.85;
  overflow-wrap: break-word;
}

.content-list {
  margin-block: 0 1em;
  padding-inline-start: 1.5rem;
  list-style: disc;
  line-height: 1.85;
}

.content-list li + li {
  margin-block-start: 0.35rem;
}

.content-list li {
  overflow-wrap: break-word;
}

.content-list li::marker {
  color: var(--tech-ink-2, var(--text-secondary));
}

.content-quote {
  margin-inline: 0;
  margin-block: 0 1em;
  padding: 0.75rem 1rem;
  border-inline-start: 3px solid var(--tech-ink, var(--color-primary));
  border-radius: 0 0.625rem 0.625rem 0;
  background: var(--tech-tile, var(--bg-surface-muted));
  color: var(--tech-ink-2, var(--text-secondary));
  line-height: 1.85;
  overflow-wrap: break-word;
}

.content-figure {
  display: grid;
  gap: 0.5rem;
  margin-inline: 0;
  margin-block: 1.25rem;
}

.content-image {
  display: block;
  max-inline-size: 100%;
  block-size: auto;
  border: 1px solid var(--tech-rule, var(--border-subtle));
  border-radius: 0.75rem;
}

.content-caption {
  color: var(--tech-ink-3, var(--text-muted));
  font-family: var(--tech-font-mono, inherit);
  font-size: 0.625rem;
  line-height: 1.5;
  overflow-wrap: break-word;
}
</style>
