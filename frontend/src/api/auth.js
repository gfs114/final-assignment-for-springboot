import { ElMessage } from 'element-plus'
import http from '../utils/http.js'
import { clearAuth, getToken, getUserInfo, updateAuthUserInfo } from '../utils/auth.js'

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

let profileRequest = null

// 路由和窗口共用请求，切号前发出的结果不能覆盖新账号。
export function refreshSession() {
  const token = getToken()
  if (!token) return Promise.resolve()
  if (profileRequest?.token === token) return profileRequest.promise
  const request = { token }
  profileRequest = request
  request.promise = getProfile({ silentError: true })
    .then((profile) => {
      if (request !== profileRequest || token !== getToken() || !profile?.role) return
      const current = getUserInfo()
      if (current?.role === profile.role && current.nickname === profile.nickname) return
      updateAuthUserInfo({
        nickname: profile.nickname,
        role: profile.role,
        authorities: [
          profile.role === 'ADMIN'
            ? 'ROLE_ADMIN'
            : profile.role === 'REVIEWER'
              ? 'ROLE_REVIEWER'
              : 'ROLE_USER'
        ]
      })
    })
    .catch(() => {
      // 401 由响应拦截器清理登录态，暂时断网时保留原来的资料。
    })
    .finally(() => {
      if (request === profileRequest) profileRequest = null
    })
  return request.promise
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
  const token = getToken()
  try {
    await logout()
    if (!clearAuth(token)) return
    ElMessage.success('已退出登录')
  } catch {
    if (!clearAuth(token)) return
    ElMessage.warning('已清除本机登录信息，未能确认服务器退出状态')
  }
  await router.replace('/')
}