import { ElMessage } from 'element-plus'
import http from '../utils/http.js'
import { clearAuth } from '../utils/auth.js'

export function register(data) {
  return http.post('/auth/register', data)
}

export function login(data) {
  return http.post('/auth/login', data, { silentError: true })
}

export const checkUsername = (username) =>
  http.post('/auth/check-username', { username }, { silentError: true })

export function getProfile(config) {
  return http.get('/user/profile', config)
}

export function updateProfile(data) {
  return http.put('/user/profile', data)
}

export function updatePassword(data) {
  return http.put('/user/password', data)
}

export function logout() {
  return http.post('/user/logout')
}

export async function signOut(router) {
  try {
    await logout()
  } catch {
  } finally {
    clearAuth()
    ElMessage.success('已退出登录')
    router.push('/')
  }
}