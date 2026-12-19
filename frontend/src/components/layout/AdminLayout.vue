<script setup>
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Back, Box, CollectionTag, Document, HomeFilled, Moon, Sunny, SwitchButton, User } from '@element-plus/icons-vue'
import { signOut } from '../../api/auth.js'
import { theme, toggleTheme } from '../../utils/theme.js'

const route = useRoute()
const router = useRouter()

const links = [
  { path: '/admin', label: '概览', icon: HomeFilled, exact: true },
  { path: '/admin/devices', label: '设备管理', icon: Box },
  { path: '/admin/brands', label: '品牌管理', icon: CollectionTag },
  { path: '/admin/articles', label: '资讯管理', icon: Document },
  { path: '/admin/users', label: '用户管理', icon: User }
]

const currentTitle = computed(() => {
  const lastMatched = route.matched[route.matched.length - 1]
  return lastMatched?.meta?.title || '后台管理'
})

const themeLabel = computed(() => (theme.value === 'dark' ? '切换为浅色主题' : '切换为深色主题'))

function isActive(link) {
  return link.exact ? route.path === link.path : route.path.startsWith(link.path)
}

function handleSignOut() {
  return signOut(router)
}
</script>

<template>
  <div class="admin-shell">
    <a href="#main-content" class="skip-link visually-hidden">跳至主内容</a>
    <aside class="admin-sidebar">
      <nav aria-label="后台导航">
        <router-link
          v-for="link in links"
          :key="link.path"
          :to="link.path"
          :class="{ active: isActive(link) }"
          :aria-label="link.label"
          :title="link.label"
          :aria-current="isActive(link) ? 'page' : undefined"
        >
          <el-icon aria-hidden="true"><component :is="link.icon" /></el-icon>
          <span>{{ link.label }}</span>
        </router-link>
      </nav>
      <div class="sidebar-footer">
        <button
          type="button"
          class="footer-action"
          :aria-label="themeLabel"
          :title="themeLabel"
          @click="toggleTheme"
        >
          <el-icon aria-hidden="true"><Moon v-if="theme === 'light'" /><Sunny v-else /></el-icon>
          <span>{{ theme === 'dark' ? '浅色模式' : '深色模式' }}</span>
        </button>
        <router-link to="/" class="footer-action" aria-label="返回前台" title="返回前台">
          <el-icon aria-hidden="true"><Back /></el-icon>
          <span>返回前台</span>
        </router-link>
        <button
          type="button"
          class="footer-action logout-action"
          aria-label="退出登录"
          title="退出登录"
          @click="handleSignOut"
        >
          <el-icon aria-hidden="true"><SwitchButton /></el-icon>
          <span>退出登录</span>
        </button>
      </div>
    </aside>
    <main id="main-content" class="admin-content" tabindex="-1">
      <header class="admin-page-head">
        <h1>{{ currentTitle }}</h1>
      </header>
      <router-view />
    </main>
  </div>
</template>

<style scoped>
.admin-shell {
  display: grid;
  grid-template-columns: 14rem minmax(0, 1fr);
  min-block-size: 100dvh;
  background: var(--bg-page);
}

.admin-sidebar {
  position: sticky;
  inset-block-start: 0;
  display: flex;
  flex-direction: column;
  gap: 1rem;
  block-size: 100dvh;
  padding: 1.25rem 0.875rem;
  border-inline-end: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  overflow-y: auto;
  scrollbar-gutter: stable;
  overscroll-behavior: contain;
  box-sizing: border-box;
}

nav {
  display: grid;
  gap: 0.25rem;
}

nav a,
.footer-action {
  display: flex;
  align-items: center;
  gap: 0.625rem;
  inline-size: 100%;
  min-block-size: 2.5rem;
  padding: 0.5rem 0.625rem;
  border: 0;
  border-inline-start: 3px solid transparent;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font-size: var(--text-sm);
  text-align: start;
  text-decoration: none;
  transition:
    color var(--dur-fast) ease,
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    transform var(--dur-press) var(--ease-out);
}

nav a.active {
  border-inline-start-color: var(--color-selection);
  background: var(--color-selection-surface);
  color: var(--color-selection-strong);
  font-weight: 700;
}

.sidebar-footer {
  display: grid;
  gap: 0.25rem;
  margin-block-start: auto;
}

nav a:active,
.footer-action:active {
  transform: scale(0.97);
}

.admin-content {
  min-inline-size: 0;
  padding: 2rem;
  box-sizing: border-box;
}

.admin-page-head {
  display: grid;
  gap: 0.5rem;
  margin-block-end: 1.5rem;
}

.admin-page-head h1 {
  color: var(--text-primary);
  font-size: clamp(1.375rem, 1.2rem + 0.6vw, 1.625rem);
  font-weight: 700;
  letter-spacing: 0;
}

@media (hover: hover) and (pointer: fine) {
  nav a:hover,
  .footer-action:hover {
    background: var(--bg-surface-muted);
    color: var(--text-primary);
  }

  .footer-action.logout-action:hover {
    color: var(--color-danger);
  }
}

@media (max-width: 48rem) {
  .admin-shell {
    grid-template-columns: 4.25rem minmax(0, 1fr);
  }

  .admin-sidebar {
    padding-inline: 0.5rem;
    scrollbar-gutter: auto;
  }

  nav a span,
  .footer-action span {
    display: none;
  }

  nav a,
  .footer-action {
    justify-content: center;
    padding-inline: 0;
  }

  .admin-content {
    padding: 1rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  nav a,
  .footer-action {
    transition-property: opacity, color, background-color, border-color;
  }

  nav a:active,
  .footer-action:active {
    transform: none;
  }
}
</style>
