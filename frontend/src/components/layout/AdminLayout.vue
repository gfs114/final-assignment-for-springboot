<script setup>
import { computed, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  Back,
  Box,
  CollectionTag,
  Cpu,
  Document,
  Expand,
  Finished,
  Fold,
  HomeFilled,
  Moon,
  Sunny,
  SwitchButton,
  Tickets,
  User
} from '@element-plus/icons-vue'
import { signOut } from '../../api/auth.js'
import { theme, toggleTheme } from '../../utils/core/theme.js'
import '../../assets/admin-theme.css'

const SIDEBAR_STORAGE_KEY = 'admin-sidebar-collapsed'

const route = useRoute()
const router = useRouter()

function readSidebarCollapsed() {
  return window.localStorage.getItem(SIDEBAR_STORAGE_KEY) === '1'
}

const sidebarCollapsed = ref(readSidebarCollapsed())

const links = [
  { path: '/admin', label: '概览', icon: HomeFilled, exact: true },
  { path: '/admin/devices', label: '设备管理', icon: Box },
  { path: '/admin/corrections', label: '审核中心', icon: Finished },
  { path: '/admin/brands', label: '品牌管理', icon: CollectionTag },
  { path: '/admin/articles', label: '资讯管理', icon: Document },
  { path: '/admin/users', label: '用户管理', icon: User },
  { path: '/admin/ai', label: 'AI 管理', icon: Cpu },
  { path: '/admin/logs', label: '日志管理', icon: Tickets }
]

const currentTitle = computed(() => {
  const lastMatched = route.matched[route.matched.length - 1]
  return lastMatched?.meta?.title || '后台管理'
})

const themeLabel = computed(() => (theme.value === 'dark' ? '切换为浅色主题' : '切换为深色主题'))
const collapseLabel = computed(() => (sidebarCollapsed.value ? '展开侧边栏' : '收起侧边栏'))

function isActive(link) {
  return link.exact ? route.path === link.path : route.path.startsWith(link.path)
}

// 持久化桌面端侧边栏伸缩状态，切页与刷新后保持用户的空间偏好。
function toggleSidebar() {
  sidebarCollapsed.value = !sidebarCollapsed.value
  window.localStorage.setItem(SIDEBAR_STORAGE_KEY, sidebarCollapsed.value ? '1' : '0')
}

function handleSignOut() {
  return signOut(router)
}
</script>

<template>
  <div class="admin-shell" :class="{ 'is-collapsed': sidebarCollapsed }">
    <a href="#main-content" class="skip-link visually-hidden">跳至主内容</a>
    <aside class="admin-sidebar">
      <div class="sidebar-top">
        <el-tooltip placement="right" :content="collapseLabel" :show-after="180">
          <span class="tooltip-wrap">
            <button
              type="button"
              class="sidebar-toggle"
              :aria-expanded="String(!sidebarCollapsed)"
              :aria-label="collapseLabel"
              @click="toggleSidebar"
            >
              <el-icon aria-hidden="true">
                <Expand v-if="sidebarCollapsed" />
                <Fold v-else />
              </el-icon>
            </button>
          </span>
        </el-tooltip>
      </div>
      <nav aria-label="后台导航">
        <el-tooltip
          v-for="link in links"
          :key="link.path"
          :disabled="!sidebarCollapsed"
          placement="right"
          :content="link.label"
          :show-after="120"
        >
          <router-link
            :to="link.path"
            :class="{ active: isActive(link) }"
            :aria-label="link.label"
            :title="link.label"
            :aria-current="isActive(link) ? 'page' : undefined"
          >
            <el-icon aria-hidden="true"><component :is="link.icon" /></el-icon>
            <span class="sidebar-label">{{ link.label }}</span>
          </router-link>
        </el-tooltip>
      </nav>
      <div class="sidebar-footer">
        <el-tooltip :disabled="!sidebarCollapsed" placement="right" :content="themeLabel" :show-after="120">
          <button
            type="button"
            class="footer-action"
            :aria-label="themeLabel"
            :title="themeLabel"
            @click="toggleTheme"
          >
            <el-icon aria-hidden="true"><Moon v-if="theme === 'light'" /><Sunny v-else /></el-icon>
            <span class="sidebar-label">{{ theme === 'dark' ? '浅色模式' : '深色模式' }}</span>
          </button>
        </el-tooltip>
        <el-tooltip :disabled="!sidebarCollapsed" placement="right" content="返回前台" :show-after="120">
          <router-link to="/" class="footer-action" aria-label="返回前台" title="返回前台">
            <el-icon aria-hidden="true"><Back /></el-icon>
            <span class="sidebar-label">返回前台</span>
          </router-link>
        </el-tooltip>
        <el-tooltip :disabled="!sidebarCollapsed" placement="right" content="退出登录" :show-after="120">
          <button
            type="button"
            class="footer-action logout-action"
            aria-label="退出登录"
            title="退出登录"
            @click="handleSignOut"
          >
            <el-icon aria-hidden="true"><SwitchButton /></el-icon>
            <span class="sidebar-label">退出登录</span>
          </button>
        </el-tooltip>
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
  display: flex;
  min-block-size: 100dvh;
  background: var(--bg-page);
}

.admin-sidebar {
  position: sticky;
  inset-block-start: 0;
  display: flex;
  flex-direction: column;
  flex: 0 0 auto;
  gap: 0.75rem;
  inline-size: 14rem;
  block-size: 100dvh;
  padding: 1rem 0.875rem 1.25rem;
  border-inline-end: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  overflow-x: hidden;
  overflow-y: auto;
  scrollbar-gutter: stable;
  overscroll-behavior: contain;
  box-sizing: border-box;
  transition:
    inline-size 220ms cubic-bezier(0.22, 1, 0.36, 1),
    padding-inline 220ms cubic-bezier(0.22, 1, 0.36, 1);
}

.admin-shell.is-collapsed .admin-sidebar {
  inline-size: 4.25rem;
  padding-inline: 0.5rem;
  scrollbar-gutter: auto;
}

.sidebar-top {
  display: flex;
  justify-content: flex-end;
  padding-block-end: 0.5rem;
  border-block-end: 1px solid var(--border-subtle);
}

.admin-shell.is-collapsed .sidebar-top {
  justify-content: center;
}

.tooltip-wrap {
  display: inline-flex;
}

nav {
  display: grid;
  gap: 0.25rem;
}

.sidebar-toggle {
  display: inline-grid;
  place-items: center;
  inline-size: 2.125rem;
  block-size: 2.125rem;
  padding: 0;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-muted);
  cursor: pointer;
  transition:
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    transform var(--dur-press) var(--ease-out);
}

nav a,
.footer-action {
  display: flex;
  align-items: center;
  gap: 0.625rem;
  inline-size: 100%;
  min-block-size: 2.375rem;
  padding: 0.45rem 0.65rem;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font-size: var(--text-sm);
  font-weight: 500;
  text-align: start;
  text-decoration: none;
  cursor: pointer;
  box-sizing: border-box;
  transition:
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    transform var(--dur-press) var(--ease-out);
}

.sidebar-toggle:focus-visible,
nav a:focus-visible,
.footer-action:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.sidebar-toggle .el-icon,
nav a .el-icon,
.footer-action .el-icon {
  flex-shrink: 0;
  font-size: 1rem;
  color: var(--text-muted);
  transition: color var(--dur-fast) ease;
}

.sidebar-label {
  min-inline-size: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.admin-shell.is-collapsed .sidebar-label {
  display: none;
}

.admin-shell.is-collapsed nav a,
.admin-shell.is-collapsed .footer-action {
  justify-content: center;
  padding-inline: 0;
}

nav a.active {
  background: var(--bg-surface-muted);
  color: var(--text-primary);
  font-weight: 600;
}

nav a.active .el-icon {
  color: var(--color-primary);
}

.sidebar-footer {
  display: grid;
  gap: 0.25rem;
  margin-block-start: auto;
  padding-block-start: 0.75rem;
  border-block-start: 1px solid var(--border-subtle);
}

.sidebar-toggle:active,
nav a:active,
.footer-action:active {
  transform: scale(0.98);
}

.admin-content {
  flex: 1 1 auto;
  min-inline-size: 0;
  padding: 1.5rem 2rem 2.5rem;
  box-sizing: border-box;
}

.admin-page-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 1rem;
  margin-block-end: 1.125rem;
}

.admin-page-head h1 {
  color: var(--text-primary);
  font-size: clamp(1.25rem, 1.15rem + 0.4vw, 1.4375rem);
  font-weight: 700;
  letter-spacing: 0;
}

@media (hover: hover) and (pointer: fine) {
  .sidebar-toggle:hover,
  nav a:hover,
  .footer-action:hover {
    background: var(--bg-surface-muted);
    color: var(--text-primary);
  }

  .sidebar-toggle:hover .el-icon,
  nav a:hover .el-icon,
  .footer-action:hover .el-icon {
    color: var(--text-primary);
  }

  nav a.active:hover .el-icon {
    color: var(--color-primary);
  }

  .footer-action.logout-action:hover,
  .footer-action.logout-action:hover .el-icon {
    background: var(--color-danger-soft);
    color: var(--color-danger);
  }
}

@media (max-width: 48rem) {
  .admin-sidebar,
  .admin-shell.is-collapsed .admin-sidebar {
    inline-size: 4.25rem;
    padding-inline: 0.5rem;
    scrollbar-gutter: auto;
  }

  .sidebar-top,
  .sidebar-label {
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
  .admin-sidebar {
    transition: none;
  }

  .sidebar-toggle,
  nav a,
  .footer-action {
    transition-property: opacity, color, background-color, border-color;
  }

  .sidebar-toggle:active,
  nav a:active,
  .footer-action:active {
    transform: none;
  }
}
</style>
