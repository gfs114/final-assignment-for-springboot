<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import {
  ArrowDown, Cellphone, Check, Cpu, EditPen, House, Menu, Moon, Reading, Search as SearchIcon,
  Setting, Sunny, Switch, SwitchButton, Trophy, User
} from '@element-plus/icons-vue'
import { authState, isAdmin, isLoggedIn } from '../../utils/core/auth.js'
import { headerJourneyTone, theme, toggleTheme } from '../../utils/core/theme.js'
import { signOut as signOutSession } from '../../api/auth.js'
import { pageDevices } from '../../api/device.js'
import { DEVICE_KEYWORD_LIMIT, normalizeAssetUrl, normalizeDeviceKeyword } from '../../utils/core/format.js'
import GlassSurface from './GlassSurface.vue'

const RECENT_SEARCH_KEY = 'recentSearches'
const MAX_RECENT_SEARCHES = 8
const SUGGEST_DEBOUNCE_MS = 300

const route = useRoute()
const router = useRouter()
const keyword = ref(normalizeDeviceKeyword(route.query.keyword))
const scrolled = ref(false)
const navRef = ref(null)
const navIndicatorRef = ref(null)
const hoveredNavPath = ref('')
const focusedNavPath = ref('')
const toneSyncing = ref(false)
const searchWrapRef = ref(null)
const searchInputRef = ref(null)
const dropdownOpen = ref(false)
const suggestions = ref([])
const suggestLoading = ref(false)
const suggestError = ref(false)
const failedSuggestImages = ref(new Set())
const recentSearches = ref(readRecentSearches())
const activeIndex = ref(-1)

let suggestTimer = null
let focusShortcutTimer = null
let enterSelectTimer = null
let suppressShortcutSlash = false
let justSelectedOnEnter = false
let suggestSeq = 0
let allowNavHover = false
let toneSyncFrameA = null
let toneSyncFrameB = null

const isHeroRoute = computed(() => ['home', 'home_backup', 'home_test'].includes(route.name))
const isJourneyDark = computed(() => route.name === 'home' && headerJourneyTone.value === 'dark')
const isHeaderDark = computed(() => theme.value === 'dark' || isJourneyDark.value)
const isOverlay = computed(() => isHeroRoute.value && !scrolled.value)

function triggerToneSync() {
  toneSyncing.value = true
  if (toneSyncFrameA !== null) cancelAnimationFrame(toneSyncFrameA)
  if (toneSyncFrameB !== null) cancelAnimationFrame(toneSyncFrameB)
  toneSyncFrameA = requestAnimationFrame(() => {
    toneSyncFrameA = null
    toneSyncFrameB = requestAnimationFrame(() => {
      toneSyncFrameB = null
      toneSyncing.value = false
    })
  })
}

// 顶栏深浅态切换瞬间同步关闭子项色值滞后过渡，避免暗玻璃底已生效而文字/搜索框仍停在浅色帧。
watch(isHeaderDark, triggerToneSync, { flush: 'sync' })
const trimmedKeyword = computed(() => normalizeDeviceKeyword(keyword.value))
const isRecentMode = computed(() => !trimmedKeyword.value)
const showDropdown = computed(() => (
  dropdownOpen.value && (Boolean(trimmedKeyword.value) || recentSearches.value.length > 0)
))

const selectableOptions = computed(() => {
  if (isRecentMode.value) {
    return recentSearches.value.map((text, index) => ({
      id: `search-opt-recent-${index}`,
      type: 'recent',
      text
    }))
  }
  const items = suggestions.value.map((device, index) => ({
    id: `search-opt-device-${device.id ?? index}`,
    type: 'device',
    device
  }))
  if (trimmedKeyword.value) {
    items.push({
      id: 'search-opt-all',
      type: 'all',
      text: trimmedKeyword.value
    })
  }
  return items
})

const activeOptionId = computed(() => {
  if (!showDropdown.value || activeIndex.value < 0) return ''
  return selectableOptions.value[activeIndex.value]?.id || ''
})

// 短屏下只滚动面板内的选项，输入框继续接收方向键。
watch(activeOptionId, (id) => {
  if (id) document.getElementById(id)?.scrollIntoView({ block: 'nearest' })
}, { flush: 'post' })

function readRecentSearches() {
  try {
    const raw = localStorage.getItem(RECENT_SEARCH_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) {
      localStorage.removeItem(RECENT_SEARCH_KEY)
      return []
    }
    return parsed
      .map(normalizeDeviceKeyword)
      .filter(Boolean)
      .slice(0, MAX_RECENT_SEARCHES)
  } catch {
    try {
      localStorage.removeItem(RECENT_SEARCH_KEY)
    } catch {
    }
    return []
  }
}

function saveRecentSearches(list) {
  try {
    localStorage.setItem(RECENT_SEARCH_KEY, JSON.stringify(list))
  } catch {
  }
}

function recordRecentSearch(term) {
  const cleaned = term.trim()
  if (!cleaned) return
  const next = [cleaned, ...recentSearches.value.filter((item) => item !== cleaned)].slice(0, MAX_RECENT_SEARCHES)
  recentSearches.value = next
  saveRecentSearches(next)
}

function clearRecentSearches() {
  recentSearches.value = []
  activeIndex.value = -1
  try {
    localStorage.removeItem(RECENT_SEARCH_KEY)
  } catch {
  }
}

function clearSuggestTimer() {
  if (suggestTimer !== null) {
    window.clearTimeout(suggestTimer)
    suggestTimer = null
  }
}

function closeDropdown() {
  dropdownOpen.value = false
  activeIndex.value = -1
}

// 防抖等待期间输入仍会变化，序号和关键词都匹配时才能回填联想结果。
async function fetchSuggestions(queryText) {
  const seq = ++suggestSeq
  suggestions.value = []
  suggestLoading.value = true
  suggestError.value = false
  try {
    const data = await pageDevices(
      { keyword: queryText, pageNum: 1, pageSize: 5 },
      { silentError: true }
    )
    if (seq !== suggestSeq || trimmedKeyword.value !== queryText) return
    suggestions.value = data?.records || []
    failedSuggestImages.value = new Set()
  } catch {
    if (seq !== suggestSeq || trimmedKeyword.value !== queryText) return
    suggestions.value = []
    suggestError.value = true
  } finally {
    if (seq === suggestSeq) suggestLoading.value = false
  }
}

function scheduleSuggestions() {
  clearSuggestTimer()
  activeIndex.value = -1
  const q = trimmedKeyword.value
  if (!q) {
    suggestSeq += 1
    suggestions.value = []
    suggestLoading.value = false
    suggestError.value = false
    return
  }
  suggestions.value = []
  suggestLoading.value = true
  suggestError.value = false
  suggestTimer = window.setTimeout(() => {
    suggestTimer = null
    fetchSuggestions(q)
  }, SUGGEST_DEBOUNCE_MS)
}

function onSearchFocus() {
  dropdownOpen.value = true
  activeIndex.value = -1
  if (trimmedKeyword.value && !suggestions.value.length && !suggestLoading.value) {
    scheduleSuggestions()
  }
}

// 快捷键聚焦搜索框后，部分浏览器还会把这次按下的斜杠写入输入框。
function onSearchBeforeInput(event) {
  if (suppressShortcutSlash && event.data === '/') {
    event.preventDefault()
    suppressShortcutSlash = false
  }
}

function onSearchInput() {
  if (suppressShortcutSlash && keyword.value === '/') {
    keyword.value = ''
    suppressShortcutSlash = false
    return
  }
  suppressShortcutSlash = false
  dropdownOpen.value = true
  scheduleSuggestions()
}

function onSearchBlur() {
  closeDropdown()
}

function onSuggestImageError(id) {
  const next = new Set(failedSuggestImages.value)
  next.add(id)
  failedSuggestImages.value = next
}

function selectOption(option) {
  if (!option) return
  if (option.type === 'recent') {
    keyword.value = option.text
    submitSearch()
    return
  }
  if (option.type === 'device') {
    const slug = option.device?.slug
    closeDropdown()
    if (slug) {
      router.push(`/device/${encodeURIComponent(slug)}`)
    }
    return
  }
  if (option.type === 'all') {
    submitSearch()
  }
}

function onSearchKeydown(event) {
  // 输入法选词时，方向键和回车交由输入法处理。
  if (event.isComposing || event.keyCode === 229) return
  suppressShortcutSlash = false
  if (event.key === 'Escape') {
    if (showDropdown.value) {
      event.preventDefault()
      closeDropdown()
    }
    return
  }
  if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    if (!showDropdown.value) {
      dropdownOpen.value = true
      return
    }
    const list = selectableOptions.value
    if (!list.length) return
    event.preventDefault()
    if (event.key === 'ArrowDown') {
      activeIndex.value = activeIndex.value < list.length - 1 ? activeIndex.value + 1 : 0
    } else {
      activeIndex.value = activeIndex.value > 0 ? activeIndex.value - 1 : list.length - 1
    }
    return
  }
  if (event.key === 'Enter' && showDropdown.value && activeIndex.value >= 0) {
    const option = selectableOptions.value[activeIndex.value]
    if (option) {
      event.preventDefault()
      event.stopPropagation()
      // 同一次回车可能继续触发表单提交，避免重复跳转。
      justSelectedOnEnter = true
      if (enterSelectTimer !== null) window.clearTimeout(enterSelectTimer)
      enterSelectTimer = window.setTimeout(() => {
        justSelectedOnEnter = false
        enterSelectTimer = null
      }, 0)
      selectOption(option)
    }
  }
}

function isEditableTarget(target) {
  if (!(target instanceof Element)) return false
  const tag = target.tagName
  if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return true
  if (target.isContentEditable) return true
  return Boolean(target.closest('[contenteditable="true"], [contenteditable=""]'))
}

function onDocumentKeydown(event) {
  if (event.key !== '/' || event.ctrlKey || event.metaKey || event.altKey) return
  if (isEditableTarget(event.target) || isEditableTarget(document.activeElement)) return
  const input = searchInputRef.value
  if (!input || input.offsetParent === null) return
  event.preventDefault()
  suppressShortcutSlash = true
  input.focus()
  onSearchFocus()
  if (focusShortcutTimer !== null) window.clearTimeout(focusShortcutTimer)
  focusShortcutTimer = window.setTimeout(() => {
    suppressShortcutSlash = false
    focusShortcutTimer = null
  }, 100)
}

function onDocumentPointerdown(event) {
  if (!dropdownOpen.value) return
  if (searchWrapRef.value && !searchWrapRef.value.contains(event.target)) {
    closeDropdown()
  }
}

watch(() => route.query.keyword, (value) => {
  keyword.value = normalizeDeviceKeyword(value)
})

watch(() => route.fullPath, () => {
  closeDropdown()
  hoveredNavPath.value = ''
  focusedNavPath.value = ''
  allowNavHover = false
  onScroll()
  nextTick(onScroll)
})

function onNavLinkEnter(path) {
  if (!allowNavHover) return
  hoveredNavPath.value = path
}

function onNavLinkPointerMove(path) {
  allowNavHover = true
  if (hoveredNavPath.value !== path) hoveredNavPath.value = path
}

function onScroll() {
  scrolled.value = window.scrollY > 24
}

onMounted(() => {
  onScroll()
  window.addEventListener('scroll', onScroll, { passive: true })
  document.addEventListener('keydown', onDocumentKeydown)
  document.addEventListener('pointerdown', onDocumentPointerdown)
})

onBeforeUnmount(() => {
  clearSuggestTimer()
  if (focusShortcutTimer !== null) {
    window.clearTimeout(focusShortcutTimer)
    focusShortcutTimer = null
  }
  if (enterSelectTimer !== null) {
    window.clearTimeout(enterSelectTimer)
    enterSelectTimer = null
  }
  if (toneSyncFrameA !== null) {
    cancelAnimationFrame(toneSyncFrameA)
    toneSyncFrameA = null
  }
  if (toneSyncFrameB !== null) {
    cancelAnimationFrame(toneSyncFrameB)
    toneSyncFrameB = null
  }
  suggestSeq += 1
  window.removeEventListener('scroll', onScroll)
  document.removeEventListener('keydown', onDocumentKeydown)
  document.removeEventListener('pointerdown', onDocumentPointerdown)
})

const links = computed(() => {
  const items = [
    { path: '/', label: '首页', icon: House, match: () => isHeroRoute.value },
    {
      path: '/devices',
      label: '全部机型',
      icon: Cellphone,
      match: (path) => path.startsWith('/devices')
        || path.startsWith('/device/')
        || path.startsWith('/category/')
    },
    {
      path: '/annual-2026',
      label: '2026年度手机',
      icon: Trophy,
      featured: true,
      match: (path) => path === '/annual-2026'
    },
    { path: '/compare', label: '参数对比', icon: Switch, match: (path) => path === '/compare' },
    { path: '/chip-map', label: '芯片图谱', icon: Cpu, match: (path) => path.startsWith('/chip-map') },
    { path: '/articles', label: '评测资讯', icon: Reading, match: (path) => path.startsWith('/articles') || path.startsWith('/article/') }
  ]
  // 创作中心仅在用户已登录时展示，未登录访客不显示入口
  if (isLoggedIn.value) {
    items.push({ path: '/creator', label: '创作中心', icon: EditPen, match: (path) => path.startsWith('/creator') })
  }
  items.push({ path: '/mine', label: '我的', icon: User, match: (path) => path === '/mine' })
  return items
})

const activeNavPath = computed(() => (
  links.value.find((link) => link.match(route.path))?.path || ''
))
const displayNavPath = computed(() => (
  hoveredNavPath.value || focusedNavPath.value || activeNavPath.value
))

let navIndicatorTween = null
let gsap = null
let navMotionLoading = false
let navResizeObserver = null
let navIndicatorFrame = null

function syncNavIndicator(animate = true) {
  const nav = navRef.value
  const indicator = navIndicatorRef.value
  const path = displayNavPath.value
  if (!nav || !indicator || !path) {
    navIndicatorTween?.kill()
    if (indicator) indicator.style.visibility = 'hidden'
    return
  }
  const target = Array.from(nav.querySelectorAll('[data-nav-path]'))
    .find((item) => item.dataset.navPath === path)
  if (!target) {
    navIndicatorTween?.kill()
    indicator.style.visibility = 'hidden'
    return
  }

  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const x = target.offsetLeft
  const width = target.offsetWidth

  // 首帧直接定位指示条，窄屏隐藏导航和减少动态效果时无需下载动画库。
  if (!gsap) {
    Object.assign(indicator.style, {
      transform: `translateX(${x}px)`, width: `${width}px`, opacity: '1', visibility: 'visible'
    })
    if (!reduceMotion && width && !navMotionLoading) {
      navMotionLoading = true
      import('gsap').then(core => { gsap = core.default }).catch(() => { navMotionLoading = false })
    }
    return
  }
  if (!animate || reduceMotion) {
    if (navIndicatorTween) navIndicatorTween.kill()
    gsap.set(indicator, { x, width, autoAlpha: 1 })
    return
  }

  // overwrite 让快速划过多个选项时从当前插值位置继续，不会中途跳回上一项。
  navIndicatorTween = gsap.to(indicator, {
    x,
    width,
    autoAlpha: 1,
    duration: 0.52,
    ease: 'power4.out',
    overwrite: 'auto'
  })
}

function queueNavIndicatorSync(animate = true) {
  if (navIndicatorFrame !== null) cancelAnimationFrame(navIndicatorFrame)
  navIndicatorFrame = requestAnimationFrame(() => {
    navIndicatorFrame = null
    syncNavIndicator(animate)
  })
}

function handleNavResize() {
  queueNavIndicatorSync(false)
}

function initNavIndicator() {
  queueNavIndicatorSync(false)
  if ('ResizeObserver' in window && navRef.value) {
    navResizeObserver = new ResizeObserver(handleNavResize)
    navResizeObserver.observe(navRef.value)
  }
  window.addEventListener('resize', handleNavResize)
  document.fonts?.ready.then(() => queueNavIndicatorSync(false))
}

function destroyNavIndicator() {
  if (navIndicatorFrame !== null) cancelAnimationFrame(navIndicatorFrame)
  if (navIndicatorTween) navIndicatorTween.kill()
  navResizeObserver?.disconnect()
  window.removeEventListener('resize', handleNavResize)
}

watch(displayNavPath, () => queueNavIndicatorSync(true), { flush: 'post' })
watch(links, () => nextTick(() => queueNavIndicatorSync(false)), { flush: 'post' })
onMounted(initNavIndicator)
onBeforeUnmount(destroyNavIndicator)

function handleFormSubmit() {
  if (justSelectedOnEnter) {
    justSelectedOnEnter = false
    return
  }
  if (showDropdown.value && activeIndex.value >= 0) {
    const option = selectableOptions.value[activeIndex.value]
    if (option) {
      selectOption(option)
      return
    }
  }
  submitSearch()
}

function submitSearch() {
  const value = trimmedKeyword.value
  if (value) recordRecentSearch(value)
  closeDropdown()
  router.push({ path: '/devices', query: value ? { keyword: value } : {} })
}

function signOut() {
  return signOutSession(router)
}
</script>

<template>
  <header
    class="app-header"
    :class="{
      overlay: isOverlay,
      'is-lab-home': isHeroRoute,
      'is-dark': isHeaderDark,
      'is-journey-dark': isJourneyDark,
      'is-tone-syncing': toneSyncing
    }"
  >
    <a href="#main-content" class="skip-link visually-hidden">跳至主内容</a>
    <div class="header-inner">
      <GlassSurface wide :dark="isHeaderDark" />
      <nav
        ref="navRef"
        class="desktop-nav"
        aria-label="主导航"
        @mouseleave="hoveredNavPath = ''"
      >
        <span ref="navIndicatorRef" class="nav-indicator" aria-hidden="true"></span>
        <router-link
          v-for="link in links"
          :key="link.path"
          :to="link.path"
          :data-nav-path="link.path"
          :class="{ active: link.match(route.path), 'is-featured': link.featured }"
          :aria-current="link.match(route.path) ? 'page' : undefined"
          @mouseenter="onNavLinkEnter(link.path)"
          @pointermove="onNavLinkPointerMove(link.path)"
          @focus="focusedNavPath = link.path"
          @blur="focusedNavPath = ''"
        >{{ link.label }}</router-link>
      </nav>
      <el-dropdown
        class="mobile-nav"
        trigger="click"
        placement="bottom-start"
        :show-arrow="false"
        :persistent="false"
        popper-class="header-nav-popper"
      >
        <button type="button" class="icon-button" aria-label="打开导航菜单">
          <el-icon aria-hidden="true"><Menu /></el-icon>
        </button>
        <template #dropdown>
          <div class="header-panel nav-popup">
            <GlassSurface panel :dark="isHeaderDark" :radius="7" />
            <el-dropdown-menu class="panel-list">
              <el-dropdown-item
                v-for="link in links"
                :key="link.path"
                :icon="link.icon"
                :class="{ 'is-featured': link.featured }"
                :aria-current="link.match(route.path) ? 'page' : undefined"
                @click="router.push(link.path)"
              >
                {{ link.label }}
                <el-icon v-if="link.match(route.path)" class="nav-check" aria-hidden="true"><Check /></el-icon>
              </el-dropdown-item>
            </el-dropdown-menu>
          </div>
        </template>
      </el-dropdown>
      <search ref="searchWrapRef" class="global-search">
        <form class="global-search-form" @submit.prevent="handleFormSubmit">
          <label for="header-search" class="visually-hidden">搜索设备</label>
          <input
            id="header-search"
            ref="searchInputRef"
            v-model="keyword"
            type="search"
            role="combobox"
            aria-autocomplete="list"
            :aria-expanded="String(showDropdown)"
            aria-controls="header-search-listbox"
            :aria-activedescendant="activeOptionId || undefined"
            autocomplete="off"
            :maxlength="DEVICE_KEYWORD_LIMIT"
            placeholder="搜索设备"
            @focus="onSearchFocus"
            @beforeinput="onSearchBeforeInput"
            @input="onSearchInput"
            @blur="onSearchBlur"
            @keydown="onSearchKeydown"
          >
          <button type="submit" class="search-button" aria-label="搜索">
            <el-icon aria-hidden="true"><SearchIcon /></el-icon>
          </button>
        </form>
        <div v-if="showDropdown" class="header-panel search-dropdown" @mousedown.prevent>
          <GlassSurface panel :dark="isHeaderDark" :radius="7" />
          <div
            id="header-search-listbox"
            class="panel-list"
            role="listbox"
            :aria-label="isRecentMode ? '最近搜索' : '搜索建议'"
          >
            <template v-if="isRecentMode">
              <div class="dropdown-header">
                <span class="dropdown-title">最近搜索</span>
                <button
                  type="button"
                  class="dropdown-clear"
                  @click="clearRecentSearches"
                >清空</button>
              </div>
              <div
                v-for="(option, index) in selectableOptions"
                :id="option.id"
                :key="option.id"
                class="dropdown-option recent-option"
                :class="{ active: index === activeIndex }"
                role="option"
                :aria-selected="index === activeIndex ? 'true' : 'false'"
                @click="selectOption(option)"
              >
                <el-icon class="recent-icon" aria-hidden="true"><SearchIcon /></el-icon>
                <span class="option-text">{{ option.text }}</span>
              </div>
            </template>
            <template v-else>
              <p v-if="suggestLoading" class="dropdown-status">正在搜索</p>
              <p v-else-if="suggestError" class="dropdown-status">搜索建议暂不可用</p>
              <p v-else-if="!suggestions.length" class="dropdown-status">没有找到相关机型</p>
              <div
                v-for="(option, index) in selectableOptions"
                :id="option.id"
                :key="option.id"
                class="dropdown-option"
                :class="{
                  'device-option': option.type === 'device',
                  'all-option': option.type === 'all',
                  active: index === activeIndex
                }"
                role="option"
                :aria-selected="index === activeIndex ? 'true' : 'false'"
                @click="selectOption(option)"
              >
                <template v-if="option.type === 'device'">
                  <img
                    v-if="option.device.image && !failedSuggestImages.has(option.device.id)"
                    class="suggest-thumb"
                    :src="normalizeAssetUrl(option.device.image)"
                    :alt="option.device.name"
                    @error="onSuggestImageError(option.device.id)"
                  >
                  <span class="suggest-info">
                    <span class="suggest-name">{{ option.device.name }}</span>
                    <span v-if="option.device.brand" class="suggest-brand">{{ option.device.brand }}</span>
                  </span>
                </template>
                <template v-else>
                  <span class="option-text">查看全部「{{ option.text }}」的结果</span>
                </template>
              </div>
            </template>
          </div>
        </div>
      </search>
      <div class="header-actions">
        <button
          type="button"
          class="icon-button"
          :aria-label="theme === 'dark' ? '切换为浅色主题' : '切换为深色主题'"
          @click="toggleTheme"
        >
          <el-icon aria-hidden="true"><Moon v-if="theme === 'light'" /><Sunny v-else /></el-icon>
        </button>
        <template v-if="isLoggedIn">
          <el-dropdown
            trigger="click"
            placement="bottom-end"
            :show-arrow="false"
            :persistent="false"
            popper-class="header-nav-popper"
          >
            <button type="button" class="user-trigger" aria-label="打开账号菜单">
              <el-icon aria-hidden="true"><User /></el-icon>
              <span>{{ authState.userInfo?.nickname || authState.userInfo?.username }}</span>
              <el-icon aria-hidden="true"><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <div class="header-panel nav-popup account-popup">
                <GlassSurface panel :dark="isHeaderDark" :radius="7" />
                <el-dropdown-menu class="panel-list">
                  <el-dropdown-item :icon="EditPen" @click="router.push('/creator')">
                    创作中心
                  </el-dropdown-item>
                  <el-dropdown-item v-if="isAdmin" :icon="Setting" @click="router.push('/admin')">
                    后台管理
                  </el-dropdown-item>
                  <el-dropdown-item :icon="SwitchButton" divided @click="signOut">
                    退出登录
                  </el-dropdown-item>
                </el-dropdown-menu>
              </div>
            </template>
          </el-dropdown>
        </template>
        <div v-else class="guest-links">
          <router-link to="/login" class="login-link">登录</router-link>
          <router-link to="/register" class="register-link" aria-label="注册账号">注册</router-link>
        </div>
      </div>
    </div>
  </header>
</template>

<style scoped>
.app-header {
  --header-ink: light-dark(#17181d, #fafafa);
  --glass-tint: light-dark(rgb(255 255 255 / 42%), rgb(26 28 34 / 46%));
  position: sticky;
  inset-block-start: 0;
  z-index: 100;
  min-block-size: var(--header-height);
  box-sizing: border-box;
  padding: 0.375rem clamp(0.5rem, 2vw, 1.75rem);
  color: var(--header-ink);
  font-family: "MiSans VF", "MiSans", Inter, ui-sans-serif, system-ui, -apple-system, BlinkMacSystemFont,
    "Segoe UI", "Microsoft YaHei", sans-serif;
}

.app-header.overlay {
  --glass-tint: light-dark(rgb(255 255 255 / 24%), rgb(24 26 32 / 28%));
}

/* 3D 暗影棚漫游期间原生切为深色通透玻璃顶栏，通过 color-scheme: dark 同步翻转 GlassSurface 的 light-dark() 光学层。 */
.app-header.is-journey-dark {
  color-scheme: dark;
  --header-ink: #f5f7fb;
  --glass-tint: rgb(14 18 28 / 62%);
  --color-selection: #60a5fa;
  --color-selection-ring: rgb(147 197 253 / 36%);
  color: #f5f7fb;
}

.app-header.is-journey-dark :deep(.glass-surface.liquid-glass) {
  --glass-core: rgb(14 18 28 / 68%);
}

.app-header.is-journey-dark .desktop-nav a {
  color: rgb(245 247 251 / 86%);
}

.app-header.is-journey-dark .desktop-nav a.active,
.app-header.is-journey-dark .desktop-nav a:hover {
  color: #ffffff;
}

.app-header.is-journey-dark .global-search-form input,
.app-header.is-journey-dark .login-link,
.app-header.is-journey-dark .icon-button,
.app-header.is-journey-dark .search-button,
.app-header.is-journey-dark .user-trigger {
  color: #f5f7fb;
}

.app-header.is-journey-dark .global-search-form input::placeholder {
  color: rgb(226 232 240 / 62%);
}

/* 深浅态切换的同步提交帧禁用色彩滞后动画，防止玻璃底已切暗而导航文字/搜索框滞留浅色插值帧。 */
.app-header.is-tone-syncing,
.app-header.is-tone-syncing :deep(.glass-surface.liquid-glass),
.app-header.is-tone-syncing .desktop-nav a,
.app-header.is-tone-syncing .global-search-form,
.app-header.is-tone-syncing .search-button,
.app-header.is-tone-syncing .icon-button,
.app-header.is-tone-syncing .user-trigger,
.app-header.is-tone-syncing .guest-links a {
  transition: none !important;
}

/* 首页工业精密实验室主题作用域同步，避免与全站其余页面互相干扰 */
.app-header.is-lab-home {
  --bg-page: #f2f3f5;
  --bg-surface: #ffffff;
  --bg-surface-muted: #e8eaee;
  --bg-elevated: #ffffff;
  --border-color: #c8cdd8;
  --border-subtle: #e1e4ea;
  --text-primary: #000;
  --text-secondary: #000;
  --text-muted: #000;
  --color-primary: #1d4ed8;
  --color-primary-hover: #1e40af;
  --color-primary-soft: #eff4ff;
  --color-primary-ink: #000;
  --color-on-primary: #eaf8ff;
  --radius-sm: 4px;
  --radius-md: 8px;
}

.app-header.is-lab-home.is-dark {
  --bg-page: #0a0b0e;
  --bg-surface: #12141a;
  --bg-surface-muted: #1a1d26;
  --bg-elevated: #161922;
  --border-color: #32384b;
  --border-subtle: #222633;
  --text-primary: #fff;
  --text-secondary: #fff;
  --text-muted: #fff;
  --color-primary: #3b82f6;
  --color-primary-hover: #60a5fa;
  --color-primary-soft: rgba(59, 130, 246, 0.14);
  --color-primary-ink: #fff;
  --color-on-primary: #eaf8ff;
}

.header-inner {
  position: relative;
  isolation: isolate;
  display: flex;
  align-items: safe center;
  gap: 1.125rem;
  max-inline-size: var(--container-max);
  min-block-size: calc(var(--header-height) - 0.75rem);
  margin-inline: auto;
  padding-inline: 1rem 0.55rem;
  box-sizing: border-box;
}

.desktop-nav {
  position: relative;
  display: flex;
  align-items: center;
  gap: 0.25rem;
  flex: none;
}

.nav-indicator {
  position: absolute;
  inset-block-start: 50%;
  inset-inline-start: 0;
  z-index: 0;
  inline-size: 0;
  block-size: calc(100% - 0.25rem);
  translate: 0 -50%;
  border-radius: 2rem;
  background: linear-gradient(125deg, rgb(255 255 255 / 16%), transparent 75%),
    color-mix(in srgb, var(--color-selection) 16%, transparent);
  box-shadow: inset 0 1px 1px rgb(255 255 255 / 45%), inset 0 0 0 1px var(--color-selection-ring);
  opacity: 0;
  visibility: hidden;
  pointer-events: none;
  will-change: transform, width;
}

.desktop-nav a {
  position: relative;
  z-index: 1;
  padding: 0.5rem 0.7rem;
  border-radius: 2rem;
  color: var(--header-ink);
  font-size: var(--text-sm);
  font-weight: 500;
  text-decoration: none;
  white-space: nowrap;
  transition: color var(--dur-fast) ease;
}

.desktop-nav a.active {
  font-weight: 700;
}

.desktop-nav a.is-featured {
  color: light-dark(#c62828, #ff6b6b);
  font-weight: 600;
}

/* 导航和账号菜单都挂在 body 下，只清除这两处弹层的默认底色。 */
:global(.el-popper.header-nav-popper) {
  background: transparent;
  border: 0;
  border-radius: 21px;
  box-shadow: 0 10px 32px rgb(8 10 16 / 20%);
}

.header-panel {
  --glass-tint: light-dark(rgb(248 251 255 / 58%), rgb(19 22 30 / 67%));
  isolation: isolate;
  padding: 0.5rem;
  border-radius: 21px;
  box-sizing: border-box;
}

/* Liqvued 降级时不生成 SVG，增加底色遮盖，避免页面图文透过列表。 */
.header-panel .glass-panel:not(:has(svg)) {
  --glass-tint: light-dark(rgb(248 251 255 / 87%), rgb(19 22 30 / 86%));
}

.nav-popup {
  position: relative;
  inline-size: min(13rem, 100vw - 2rem);
  font-family: "MiSans VF", "MiSans", Inter, system-ui, sans-serif;
}

.account-popup {
  inline-size: min(10.5rem, 100vw - 2rem);
  /* 外层弹窗已有投影，裁掉玻璃层超出圆角的阴影。 */
  overflow: clip;
}

.account-popup :deep(.el-dropdown-menu__item--divided) {
  margin: 0.125rem 0.75rem;
  border-color: light-dark(rgb(32 47 69 / 16%), rgb(255 255 255 / 20%));
}

.header-panel .panel-list {
  max-block-size: calc(100dvh - var(--header-height) - 2rem);
  overflow: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  padding: 0;
  border-radius: 13px;
  background: transparent;
}

.nav-popup :deep(.el-dropdown-menu__item) {
  min-block-size: 2.75rem;
  padding: 0 0.75rem;
  border-radius: 13px;
  color: light-dark(#17181d, #fafafa);
  font-weight: 500;
}

.nav-popup :deep(.el-dropdown-menu__item.is-featured) {
  color: light-dark(#c62828, #ff6b6b);
  font-weight: 600;
}

.nav-popup :deep(.el-dropdown-menu__item .el-icon) {
  font-size: 1.0625rem;
  margin-inline-end: 0.75rem;
}

.nav-popup :deep(.el-dropdown-menu__item .nav-check) {
  margin-inline: auto 0;
  color: var(--color-selection-strong);
}

.nav-popup :deep(.el-dropdown-menu__item:not(.is-disabled):focus) {
  color: light-dark(#17181d, #fafafa);
  background: color-mix(in srgb, var(--color-selection) 15%, transparent);
}

.nav-popup :deep(.el-dropdown-menu__item[aria-current]),
.dropdown-option.active {
  background: linear-gradient(125deg, rgb(255 255 255 / 16%), transparent 75%),
    color-mix(in srgb, var(--color-selection) 16%, transparent);
  box-shadow: inset 0 1px 1px rgb(255 255 255 / 45%), inset 0 0 0 1px var(--color-selection-ring);
}

.global-search {
  position: relative;
  display: block;
  flex: 1 1 15rem;
  min-inline-size: 0;
  max-inline-size: 21rem;
  margin-inline-start: auto;
}

.search-dropdown {
  position: absolute;
  inset-block-start: calc(100% + 1rem);
  inset-inline: 0;
  z-index: 120;
}

.dropdown-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  padding: 0.25rem 0.5rem 0.375rem;
}

.dropdown-title {
  color: var(--header-ink);
  font-size: var(--text-xs);
  font-weight: 600;
}

.dropdown-clear {
  padding: 0.125rem 0.375rem;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--header-ink);
  font: inherit;
  font-size: var(--text-xs);
  cursor: pointer;
  transition: color var(--dur-fast) ease;
}

.dropdown-clear:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.dropdown-status {
  margin: 0;
  padding: 0.625rem 0.5rem;
  color: var(--header-ink);
  font-size: var(--text-xs);
  text-align: center;
}

.dropdown-option {
  display: flex;
  align-items: center;
  gap: 0.625rem;
  min-inline-size: 0;
  min-block-size: 2.625rem;
  box-sizing: border-box;
  padding: 0.5rem 0.625rem;
  border-radius: 13px;
  color: var(--header-ink);
  font-size: var(--text-sm);
  cursor: pointer;
  transition: background-color var(--dur-fast) ease, color var(--dur-fast) ease;
}

.dropdown-option.active,
.nav-popup :deep(.el-dropdown-menu__item:focus-visible) {
  outline: 2px solid var(--color-selection);
  outline-offset: -2px;
}

.recent-icon {
  flex: none;
  color: var(--header-ink);
  font-size: 0.875rem;
}

.option-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.suggest-thumb {
  inline-size: 2.25rem;
  block-size: 2.25rem;
  flex: none;
  padding: 0.125rem;
  border-radius: 0.5rem;
  background: var(--bg-image-stage);
  object-fit: contain;
  box-sizing: border-box;
}

.suggest-info {
  display: grid;
  gap: 0.1rem;
  flex: 1;
  min-inline-size: 0;
}

.suggest-name {
  overflow: hidden;
  color: var(--header-ink);
  font-size: var(--text-sm);
  font-weight: 600;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.suggest-brand {
  color: light-dark(#343c48, #e4ebf5);
  font-size: var(--text-xs);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.all-option {
  margin-block-start: 0.25rem;
  justify-content: center;
  background-color: light-dark(rgb(32 63 92 / 7%), rgb(255 255 255 / 10%));
  font-size: var(--text-xs);
  font-weight: 600;
}

.global-search-form {
  display: flex;
  align-items: center;
  inline-size: 100%;
  border: 1px solid var(--border-color);
  border-radius: 2rem;
  background: color-mix(in srgb, var(--bg-surface) 58%, transparent);
  transition: border-color var(--dur-fast) ease, background-color var(--dur-fast) ease;
}

.global-search-form:focus-within {
  border-color: var(--color-selection);
  background: var(--bg-surface);
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

.global-search-form input {
  flex: 1;
  min-inline-size: 0;
  min-block-size: 2.25rem;
  padding: 0.35rem 0.75rem;
  border: 0;
  outline: 0;
  background: transparent;
  color: var(--header-ink);
  font: inherit;
  font-size: var(--text-sm);
  box-sizing: border-box;
}

.global-search-form input::-webkit-search-cancel-button {
  cursor: pointer;
}

.global-search-form input::placeholder {
  color: color-mix(in srgb, var(--header-ink) 65%, transparent);
  opacity: 1;
}

.search-button,
.icon-button {
  display: inline-grid;
  place-items: center;
  flex: none;
  min-inline-size: 2.25rem;
  min-block-size: 2.25rem;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--header-ink);
  cursor: pointer;
  transition:
    transform var(--dur-press) var(--ease-out),
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.search-button:active,
.icon-button:active,
.user-trigger:active {
  transform: scale(0.97);
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 0.375rem;
  flex: none;
}

.user-trigger {
  display: inline-flex;
  align-items: center;
  gap: 0.4rem;
  max-inline-size: 10rem;
  min-block-size: 2.25rem;
  padding: 0.35rem 0.55rem;
  border: 0;
  border-radius: 2rem;
  background: transparent;
  color: var(--header-ink);
  font: inherit;
  font-size: var(--text-sm);
  cursor: pointer;
  transition: transform var(--dur-press) var(--ease-out), background-color var(--dur-fast) ease;
}

.user-trigger[aria-expanded="true"] {
  background: color-mix(in srgb, var(--color-selection) 16%, transparent);
  box-shadow: inset 0 0 0 1px var(--color-selection-ring);
}

.user-trigger span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.guest-links {
  display: flex;
  align-items: center;
  gap: 0.375rem;
  flex: none;
}

.guest-links a {
  padding: 0.4rem 0.75rem;
  border-radius: 2rem;
  color: var(--header-ink);
  font-size: var(--text-sm);
  font-weight: 600;
  text-decoration: none;
  white-space: nowrap;
  transition:
    transform var(--dur-press) var(--ease-out),
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease;
}

.guest-links .register-link {
  background: var(--color-primary);
  color: #fff;
}

.guest-links a:active {
  transform: scale(0.97);
}

.mobile-nav {
  display: none;
}

@media (hover: hover) and (pointer: fine) {
  .desktop-nav a:not(.active):hover {
    color: var(--color-selection-strong);
  }

  .dropdown-option:not(.active):hover {
    background-color: color-mix(in srgb, var(--color-selection) 14%, transparent);
  }

  .search-button:hover,
  .icon-button:hover,
  .user-trigger:not([aria-expanded="true"]):hover,
  .guest-links .login-link:hover {
    background: var(--bg-surface-muted);
    color: var(--header-ink);
  }

  .guest-links .register-link:hover {
    background: var(--color-primary-hover);
  }

  .dropdown-clear:hover {
    text-decoration: underline;
  }
}

@media (max-width: 68rem) {
  .desktop-nav {
    display: none;
  }

  .mobile-nav {
    display: block;
  }
}

@media (max-width: 40rem) {
  .header-inner {
    gap: 0.375rem;
    padding-inline: 0.375rem 0.5rem;
  }

  .header-actions {
    gap: 0.25rem;
  }

  .global-search-form input {
    padding-inline: 0.55rem 0;
    font-size: var(--text-xs);
  }

  .search-dropdown {
    inline-size: min(21rem, 100vw - 5rem);
  }

  .guest-links {
    gap: 0.25rem;
  }

  .guest-links a {
    padding: 0.35rem 0.5rem;
    font-size: var(--text-xs);
  }

  .user-trigger span,
  .user-trigger .el-icon:last-child {
    display: none;
  }
}

@media (forced-colors: active) {
  .desktop-nav a.active { text-decoration: underline; }
  .header-panel { outline: 1px solid CanvasText; }
}

@media (prefers-reduced-motion: reduce) {
  .desktop-nav a,
  .dropdown-option,
  .search-button,
  .icon-button,
  .user-trigger,
  .guest-links a {
    transition-property: opacity;
  }

  .search-button:active,
  .icon-button:active,
  .user-trigger:active,
  .guest-links a:active {
    transform: none;
  }
}
</style>
