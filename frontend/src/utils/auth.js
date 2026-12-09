import { computed, ref } from 'vue'
import { clearFavoriteCache } from './favorite.js'

const TOKEN_KEY = 'Authorization'
const USER_KEY = 'userInfo'
const EXPIRES_KEY = 'authExpiresAt'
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

function readInitialAuth() {
  const sessionToken = sessionStorage.getItem(TOKEN_KEY)
  if (sessionToken) {
    return {
      token: sessionToken,
      userInfo: readUserInfo(sessionStorage)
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

export const authState = ref(readInitialAuth())

export const isLoggedIn = computed(() => Boolean(authState.value.token))
export const isAdmin = computed(() => authState.value.userInfo?.role === 'ADMIN')

export function getToken() {
  return authState.value.token
}

export function getUserInfo() {
  return authState.value.userInfo
}

export function setAuth(loginVO, remember = false) {
  const userInfo = {
    userId: loginVO.userId,
    username: loginVO.username,
    nickname: loginVO.nickname,
    role: loginVO.role,
    authorities: loginVO.authorities
  }
  authState.value = { token: loginVO.token, userInfo }
  if (remember) {
    sessionStorage.removeItem(TOKEN_KEY)
    sessionStorage.removeItem(USER_KEY)
    localStorage.setItem(TOKEN_KEY, loginVO.token)
    localStorage.setItem(USER_KEY, JSON.stringify(userInfo))
    localStorage.setItem(EXPIRES_KEY, String(Date.now() + REMEMBER_DURATION_MS))
  } else {
    clearLocalAuth()
    sessionStorage.setItem(TOKEN_KEY, loginVO.token)
    sessionStorage.setItem(USER_KEY, JSON.stringify(userInfo))
  }
}

export function updateAuthUserInfo(patch) {
  if (!authState.value.userInfo || !patch || typeof patch !== 'object') return
  const nextUserInfo = { ...authState.value.userInfo, ...patch }
  authState.value = { ...authState.value, userInfo: nextUserInfo }
  try {
    if (sessionStorage.getItem(TOKEN_KEY)) {
      sessionStorage.setItem(USER_KEY, JSON.stringify(nextUserInfo))
    } else if (localStorage.getItem(TOKEN_KEY)) {
      localStorage.setItem(USER_KEY, JSON.stringify(nextUserInfo))
    }
  } catch {
  }
}

export function clearAuth() {
  authState.value = { token: '', userInfo: null }
  sessionStorage.removeItem(TOKEN_KEY)
  sessionStorage.removeItem(USER_KEY)
  clearLocalAuth()
  clearFavoriteCache()
}
