<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { refreshSession } from './api/auth.js'
import AppHeader from './components/layout/AppHeader.vue'
import BackToTop from './components/layout/BackToTop.vue'
import CompareBar from './components/layout/CompareBar.vue'
import AiAssistantWidget from './components/ai/AiAssistantWidget.vue'
import { authState, isAdmin as hasAdminRole, isLoggedIn } from './utils/auth.js'
import { ensureFavoritesLoaded } from './utils/favorite.js'

const route = useRoute()
const router = useRouter()
const isAdmin = computed(() => route.matched.some((record) => record.path === '/admin'))
const isAuthPage = computed(() => ['/login', '/register'].includes(route.path))

const protectedPage = computed(() => (
  isAdmin.value || route.path === '/mine' || route.path.startsWith('/creator')
))
const canShowPage = computed(() => !protectedPage.value ||
  (isLoggedIn.value && (!isAdmin.value || hasAdminRole.value)))

// 其他标签页退出或切换角色时，也要立即卸载已打开的受保护页面。
watch(canShowPage, (allowed) => {
  if (!allowed) {
    router.replace(isLoggedIn.value ? '/403' : { path: '/login', query: { redirect: route.fullPath } })
  }
}, { flush: 'sync' })

const sessionVersion = ref(0)

// 刷新或登录后拉取当前账号的收藏集合与最新角色权限，确保星标状态与管理员入口实时同步
watch(() => authState.value.token, (token) => {
  sessionVersion.value += 1
  if (!token) return
  ensureFavoritesLoaded()
  refreshSession()
}, { immediate: true })

function checkVisibleSession() {
  if (!document.hidden && isLoggedIn.value) refreshSession()
}

let roleTimer
onMounted(() => {
  window.addEventListener('focus', checkVisibleSession)
  document.addEventListener('visibilitychange', checkVisibleSession)
  roleTimer = window.setInterval(checkVisibleSession, 60000)
})

onBeforeUnmount(() => {
  window.removeEventListener('focus', checkVisibleSession)
  document.removeEventListener('visibilitychange', checkVisibleSession)
  window.clearInterval(roleTimer)
})
</script>

<template>
  <template v-if="isAdmin || isAuthPage || route.meta.standalone">
    <router-view v-if="canShowPage" :key="isAdmin ? sessionVersion : 0" />
  </template>
  <template v-else>
    <div class="app-stage">
      <AppHeader />
      <main id="main-content" tabindex="-1">
        <router-view v-if="canShowPage" :key="sessionVersion" />
      </main>
    </div>
    <CompareBar />
    <AiAssistantWidget />
    <BackToTop />
  </template>
</template>

<style scoped>
.app-stage {
  min-inline-size: 0;
  padding-inline-end: var(--ai-sidebar-offset, 0px);
  transition: padding-inline-end 260ms cubic-bezier(0.22, 1, 0.36, 1);
}

/* 技术风、详情页与芯片图谱画布底色延伸至悬浮液态玻璃顶栏后方，消除顶栏底部的色差接缝空带 */
.app-stage:has(.technical-page),
.app-stage:has(.catalog-shell) {
  background: #ffffff;
}

.app-stage:has(.technical-page.is-dark),
.app-stage:has(.catalog-shell.is-dark) {
  background: #000000;
}

.app-stage:has(.chipmap-shell) {
  background: #f2f3f5;
}

.app-stage:has(.chipmap-shell.is-dark) {
  background: #0a0b0e;
}

:global(html.ai-sidebar-resizing) .app-stage {
  transition: none;
}

#main-content {
  min-block-size: calc(100dvh - var(--header-height));
}

@media (prefers-reduced-motion: reduce) {
  .app-stage {
    transition: none;
  }
}
</style>
