<script setup>
import { computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getProfile } from './api/auth.js'
import AppHeader from './components/layout/AppHeader.vue'
import BackToTop from './components/layout/BackToTop.vue'
import CompareBar from './components/layout/CompareBar.vue'
import { authState, updateAuthUserInfo } from './utils/auth.js'
import { ensureFavoritesLoaded } from './utils/favorite.js'

const route = useRoute()
const router = useRouter()
const isAdmin = computed(() => route.matched.some((record) => record.path === '/admin'))
const isAuthPage = computed(() => ['/login', '/register'].includes(route.path))

let profileSyncSeq = 0

// 刷新或登录后拉取当前账号的收藏集合与最新角色权限，确保星标状态与管理员入口实时同步
watch(() => authState.value.token, (token) => {
  const seq = ++profileSyncSeq
  if (!token) return
  ensureFavoritesLoaded()
  getProfile({ silentError: true })
    .then((profile) => {
      if (seq !== profileSyncSeq || authState.value.token !== token || !profile) return
      const nextRole = profile.role || authState.value.userInfo?.role
      const nextAuthorities = nextRole === 'ADMIN' ? ['ROLE_ADMIN'] : ['ROLE_USER']
      updateAuthUserInfo({
        nickname: profile.nickname,
        role: nextRole,
        authorities: nextAuthorities
      })
      if (isAdmin.value && nextRole !== 'ADMIN') {
        router.replace('/403')
      }
    })
    .catch(() => {
    })
}, { immediate: true })
</script>

<template>
  <router-view v-if="isAdmin || isAuthPage || route.meta.standalone" />
  <template v-else>
    <AppHeader />
    <main id="main-content" tabindex="-1">
      <router-view />
    </main>
    <CompareBar />
    <BackToTop />
  </template>
</template>

<style scoped>
#main-content {
  min-block-size: calc(100dvh - var(--header-height));
}
</style>
