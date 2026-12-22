import { computed, ref } from 'vue'
import { clearFavoriteCache } from './favorite.js'

const TOKEN_KEY = 'Authorization'
const USER_KEY = 'userInfo'
const EXPIRES_KEY = 'authExpiresAt'
const SESSION_DURATION_MS = 24 * 60 * 60 * 1000
const REMEMBER_DURATION_MS = 7 * 24 * 60 * 60 * 1000

function readUserInfo(storage) {
  const value = storage.getItem(USER_KEY)
  if (!value) return null
  try {
    return JSON.parse(value)
  } catch {
    storage.removeItem(USER_KEY)
    return null
  }
}

function clearLocalAuth() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
  localStorage.removeItem(EXPIRES_KEY)
}

// 优先读取当前会话 sessionStorage；若未命中再检查记住登录的 localStorage 并核验到期时间
function readInitialAuth() {
  const sessionToken = sessionStorage.getItem(TOKEN_KEY)
  if (sessionToken) {
    const sessionExpiresAt = Number(sessionStorage.getItem(EXPIRES_KEY))
    if (Number.isFinite(sessionExpiresAt) && sessionExpiresAt > 0 && Date.now() >= sessionExpiresAt) {
      sessionStorage.removeItem(TOKEN_KEY)
      sessionStorage.removeItem(USER_KEY)
      sessionStorage.removeItem(EXPIRES_KEY)
    } else {
      return {
        token: sessionToken,
        userInfo: readUserInfo(sessionStorage)
      }
    }
  }
  const localToken = localStorage.getItem(TOKEN_KEY)
  if (localToken) {
    const expiresAt = Number(localStorage.getItem(EXPIRES_KEY))
    if (!Number.isFinite(expiresAt) || Date.now() >= expiresAt) {
      clearLocalAuth()
      return { token: '', userInfo: null }
    }
    return {
      token: localToken,
      userInfo: readUserInfo(localStorage)
    }
  }
  return { token: '', userInfo: null }
}

// 将响应式登录态挂载为全局单例，避免 Vite HMR 热更新时 router/http 与页面组件持有两份 authState 引发登录跳转死循环
const AUTH_STATE_KEY = '__DIGITAL_CATALOG_AUTH_STATE__'
const AUTH_STORAGE_BOUND_KEY = '__DIGITAL_CATALOG_AUTH_STORAGE_BOUND__'

export const authState = globalThis[AUTH_STATE_KEY] || (globalThis[AUTH_STATE_KEY] = ref(readInitialAuth()))

export const isLoggedIn = computed(() => Boolean(authState.value.token))
export const isAdmin = computed(() => authState.value.userInfo?.role === 'ADMIN')
export const isReviewer = computed(() => authState.value.userInfo?.role === 'REVIEWER')

export function formatRoleLabel(role) {
  if (role === 'ADMIN') return '管理员'
  if (role === 'REVIEWER') return '认证测评人'
  return '用户'
}

export function getToken() {
  return authState.value.token
}

export function getUserInfo() {
  return authState.value.userInfo
}

// 写入登录态并按后端签发的 expiresIn 同步本地过期时间；切换账号前清空上一账号的收藏内存缓存
export function setAuth(loginVO, remember = false) {
  const userInfo = {
    userId: loginVO.userId,
    username: loginVO.username,
    nickname: loginVO.nickname,
    role: loginVO.role,
    authorities: loginVO.authorities
  }
  clearFavoriteCache()
  authState.value = { token: loginVO.token, userInfo }
  const serverTtl = Number(loginVO.expiresIn)
  const fallbackTtl = remember ? REMEMBER_DURATION_MS : SESSION_DURATION_MS
  const ttl = Number.isFinite(serverTtl) && serverTtl > 0 ? serverTtl : fallbackTtl
  const expiresAt = String(Date.now() + ttl)
  if (remember) {
    sessionStorage.removeItem(TOKEN_KEY)
    sessionStorage.removeItem(USER_KEY)
    sessionStorage.removeItem(EXPIRES_KEY)
    localStorage.setItem(TOKEN_KEY, loginVO.token)
    localStorage.setItem(USER_KEY, JSON.stringify(userInfo))
    localStorage.setItem(EXPIRES_KEY, expiresAt)
  } else {
    clearLocalAuth()
    sessionStorage.setItem(TOKEN_KEY, loginVO.token)
    sessionStorage.setItem(USER_KEY, JSON.stringify(userInfo))
    sessionStorage.setItem(EXPIRES_KEY, expiresAt)
  }
}

// 写入或刷新登录态中的部分用户信息；若多标签页已切号导致本地 Token 变化，则放弃覆盖并重新同步
export function updateAuthUserInfo(patch) {
  if (!authState.value.userInfo || !patch || typeof patch !== 'object') return
  try {
    const activeToken = authState.value.token
    const sessionToken = sessionStorage.getItem(TOKEN_KEY)
    const localToken = localStorage.getItem(TOKEN_KEY)
    if (sessionToken) {
      if (sessionToken !== activeToken) {
        syncAuthFromStorage()
        return
      }
      const nextUserInfo = { ...authState.value.userInfo, ...patch }
      authState.value = { ...authState.value, userInfo: nextUserInfo }
      sessionStorage.setItem(USER_KEY, JSON.stringify(nextUserInfo))
      return
    }
    if (localToken) {
      if (localToken !== activeToken) {
        syncAuthFromStorage()
        return
      }
      const nextUserInfo = { ...authState.value.userInfo, ...patch }
      authState.value = { ...authState.value, userInfo: nextUserInfo }
      localStorage.setItem(USER_KEY, JSON.stringify(nextUserInfo))
      return
    }
    syncAuthFromStorage()
  } catch {
  }
}

export function syncAuthFromStorage() {
  const prevToken = authState.value.token
  const next = readInitialAuth()
  authState.value = next
  if (next.token !== prevToken) {
    clearFavoriteCache()
  }
}

// 监听同源其他标签页对 localStorage 登录态的退出或切号操作，防止多标签页混用账号信息（HMR 下只注册一次）
if (typeof window !== 'undefined' && !globalThis[AUTH_STORAGE_BOUND_KEY]) {
  globalThis[AUTH_STORAGE_BOUND_KEY] = true
  window.addEventListener('storage', (event) => {
    if (event.storageArea !== localStorage) return
    if (event.key !== null && ![TOKEN_KEY, USER_KEY, EXPIRES_KEY].includes(event.key)) return
    if (sessionStorage.getItem(TOKEN_KEY)) return
    syncAuthFromStorage()
  })
}

// 退出旧会话时，保留其他标签页刚写入的新账号。
export function clearAuth(token = getToken()) {
  if (token !== getToken()) return false
  if (!sessionStorage.getItem(TOKEN_KEY) && localStorage.getItem(TOKEN_KEY) !== token) {
    syncAuthFromStorage()
    return false
  }
  authState.value = { token: '', userInfo: null }
  sessionStorage.removeItem(TOKEN_KEY)
  sessionStorage.removeItem(USER_KEY)
  sessionStorage.removeItem(EXPIRES_KEY)
  if (localStorage.getItem(TOKEN_KEY) === token) clearLocalAuth()
  clearFavoriteCache()
  return true
}
