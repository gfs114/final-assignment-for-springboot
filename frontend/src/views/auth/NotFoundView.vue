<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import NotFoundGame from '@not-found-game'

const MAX_PATH_LENGTH = 48

const route = useRoute()
const router = useRouter()

const requestedPath = computed(() => {
  const raw = route.fullPath || '/'
  try {
    return decodeURIComponent(raw)
  } catch {
    return raw
  }
})

function formatDisplayPath(path) {
  if (path.length <= MAX_PATH_LENGTH) {
    return path
  }
  const headLength = 24
  const tailLength = MAX_PATH_LENGTH - headLength - 1
  return `${path.slice(0, headLength)}…${path.slice(-tailLength)}`
}

const displayPath = computed(() => formatDisplayPath(requestedPath.value))

function goBack() {
  if (window.history.state?.back) {
    router.back()
  } else {
    router.push('/')
  }
}
</script>

<template>
  <section class="not-found-page" aria-labelledby="not-found-title">
    <div class="not-found-shell">
      <div class="not-found-game">
        <NotFoundGame />
      </div>

      <h1 id="not-found-title" class="not-found-title">找不到这个页面</h1>

      <div class="not-found-suggestions">
        <p class="not-found-suggestions-label">请试试以下办法：</p>
        <ul class="not-found-list">
          <li>检查网址拼写是否正确</li>
          <li>
            <button type="button" class="not-found-link-action" @click="goBack">返回上一页</button>
          </li>
          <li>
            <router-link to="/" class="not-found-link-action">回到首页</router-link>
          </li>
        </ul>
      </div>

      <p class="not-found-code" :title="requestedPath">ERR_404_NOT_FOUND · {{ displayPath }}</p>
    </div>
  </section>
</template>

<style scoped>
.not-found-page {
  min-block-size: calc(100dvh - var(--header-height) - 4.5rem);
  padding: clamp(2.5rem, 10vh, 6rem) 1.5rem 3rem;
}

.not-found-shell {
  margin-inline: auto;
  inline-size: min(100%, 42rem);
  text-align: start;
}

.not-found-game {
  margin-block-end: 1.75rem;
  inline-size: 100%;
  scroll-margin-block: 1.5rem;
}

.not-found-title {
  margin: 0;
  color: var(--text-primary);
  font-size: clamp(1.5rem, 1.25rem + 0.8vw, 1.875rem);
  font-weight: 600;
  letter-spacing: 0;
  line-height: 1.3;
}

.not-found-suggestions {
  margin-block-start: 1.25rem;
  color: var(--text-secondary);
  line-height: 1.8;
}

.not-found-suggestions-label {
  margin: 0;
  letter-spacing: 0;
}

.not-found-list {
  margin: 0;
  padding-inline-start: 1.5rem;
  list-style: disc;
}

.not-found-link-action {
  display: inline;
  padding: 0;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--color-primary-ink);
  font: inherit;
  text-decoration: none;
  cursor: pointer;
  transition: color var(--dur-fast) ease;
}

.not-found-link-action:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 3px;
}

.not-found-code {
  margin-block: 1.25rem 0;
  color: var(--text-muted);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: var(--text-xs);
  letter-spacing: 0.02em;
  overflow-wrap: anywhere;
}

@media (hover: hover) and (pointer: fine) {
  .not-found-link-action:hover {
    text-decoration: underline;
    text-underline-offset: 0.2em;
  }
}

@media (max-width: 40rem) {
  .not-found-page {
    padding: 1.5rem 1.25rem 2.5rem;
  }

  .not-found-game {
    margin-block-end: 1.25rem;
  }
}
</style>
