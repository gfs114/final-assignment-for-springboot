<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppHeader from './components/layout/AppHeader.vue'
import AppFooter from './components/layout/AppFooter.vue'
import BackToTop from './components/layout/BackToTop.vue'
import CompareBar from './components/layout/CompareBar.vue'

const route = useRoute()
const isAdmin = computed(() => route.matched.some((record) => record.path === '/admin'))
const isAuthPage = computed(() => ['/login', '/register'].includes(route.path))
</script>

<template>
  <router-view v-if="isAdmin || isAuthPage" />
  <template v-else>
    <AppHeader />
    <main id="main-content" tabindex="-1">
      <router-view />
    </main>
    <AppFooter />
    <CompareBar />
    <BackToTop />
  </template>
</template>

<style scoped>
#main-content {
  min-block-size: calc(100dvh - var(--header-height));
}
</style>
