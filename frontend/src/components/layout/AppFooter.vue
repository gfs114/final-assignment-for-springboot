<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { compareList } from '../../utils/compare.js'

const route = useRoute()

const links = [
  { path: '/devices', label: '全部机型' },
  { path: '/compare', label: '参数对比' },
  { path: '/articles', label: '评测资讯' },
  { path: '/mine', label: '个人中心' }
]

const hasCompareBar = computed(() => compareList.value.length > 0 && route.path !== '/compare')
</script>

<template>
  <footer class="app-footer" :class="{ 'with-compare-bar': hasCompareBar }">
    <div class="footer-inner">
      <nav class="footer-nav" aria-label="页脚导航">
        <router-link v-for="link in links" :key="link.path" :to="link.path">
          {{ link.label }}
        </router-link>
      </nav>
      <p class="footer-note">© 2026 数码硬件图鉴 · 课程项目，参数与价格仅供参考</p>
    </div>
  </footer>
</template>

<style scoped>
.app-footer {
  border-block-start: 1px solid var(--border-subtle);
  background: var(--bg-page);
  padding-block: 2rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.app-footer.with-compare-bar {
  padding-block-end: 6.5rem;
}

.footer-inner {
  display: grid;
  gap: 0.75rem;
  max-inline-size: var(--container-max);
  margin-inline: auto;
  padding-inline: 1.75rem;
  box-sizing: border-box;
}

.footer-nav {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem 1.25rem;
}

.footer-nav a {
  border-radius: var(--radius-sm);
  color: var(--text-secondary);
  text-decoration: none;
  transition: color var(--dur-fast) ease;
}

.footer-nav a:focus-visible {
  outline: 2px solid var(--color-primary);
  outline-offset: 2px;
}

.footer-note {
  margin: 0;
  color: var(--text-muted);
  line-height: 1.6;
}

@media (hover: hover) and (pointer: fine) {
  .footer-nav a:hover {
    color: var(--text-primary);
  }
}

@media (max-width: 40rem) {
  .footer-inner {
    padding-inline: 0.75rem;
  }

  .app-footer.with-compare-bar {
    padding-block-end: 5.5rem;
  }
}
</style>
