<script setup>
import { useRouter } from 'vue-router'
import { Lock } from '@element-plus/icons-vue'
import { isLoggedIn } from '../../utils/auth.js'

const router = useRouter()

function goBack() {
  if (window.history.state?.back) {
    router.back()
  } else {
    router.push('/')
  }
}
</script>

<template>
  <section class="forbidden-page" aria-labelledby="forbidden-title">
    <div class="forbidden-shell">
      <el-icon class="forbidden-icon" aria-hidden="true"><Lock /></el-icon>

      <h1 id="forbidden-title" class="forbidden-title">你没有权限访问这个页面</h1>
      <p class="forbidden-subtitle">如需访问，请联系管理员</p>

      <div class="forbidden-suggestions">
        <p class="forbidden-suggestions-label">请试试以下办法：</p>
        <ul class="forbidden-list">
          <li>
            <button type="button" class="forbidden-link-action" @click="goBack">返回上一页</button>
          </li>
          <li>
            <router-link to="/" class="forbidden-link-action">回到首页</router-link>
          </li>
          <li v-if="!isLoggedIn">
            <router-link to="/login" class="forbidden-link-action">登录其他账号</router-link>
          </li>
        </ul>
      </div>

      <p class="forbidden-code">FORBIDDEN</p>
    </div>
  </section>
</template>

<style scoped>
.forbidden-page {
  min-block-size: calc(100dvh - var(--header-height) - 4.5rem);
  padding: clamp(2.5rem, 10vh, 6rem) 1.5rem 3rem;
}

.forbidden-shell {
  margin-inline: auto;
  inline-size: min(100%, 42rem);
  text-align: start;
}

.forbidden-icon {
  display: block;
  margin-block-end: 1.25rem;
  color: var(--text-muted);
  font-size: 2.75rem;
}

.forbidden-title {
  margin: 0;
  color: var(--text-secondary);
  font-size: clamp(1.375rem, 1.2rem + 0.6vw, 1.625rem);
  font-weight: 500;
  letter-spacing: 0;
  line-height: 1.3;
}

.forbidden-subtitle {
  margin-block: 0.75rem 0;
  color: var(--text-muted);
  font-size: var(--text-sm);
  line-height: 1.6;
}

.forbidden-suggestions {
  margin-block-start: 1.25rem;
  color: var(--text-secondary);
  line-height: 1.8;
}

.forbidden-suggestions-label {
  margin: 0;
  letter-spacing: 0;
}

.forbidden-list {
  margin: 0;
  padding-inline-start: 1.5rem;
  list-style: disc;
}

.forbidden-link-action {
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

.forbidden-link-action:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 3px;
}

.forbidden-code {
  margin-block: 1.25rem 0;
  color: var(--text-muted);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: var(--text-xs);
  letter-spacing: 0.02em;
}

@media (hover: hover) and (pointer: fine) {
  .forbidden-link-action:hover {
    text-decoration: underline;
    text-underline-offset: 0.2em;
  }
}

@media (max-width: 40rem) {
  .forbidden-page {
    padding: 1.5rem 1.25rem 2.5rem;
  }
}
</style>