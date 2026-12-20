import axios from 'axios'
import { ElMessage } from 'element-plus'
import router from '../router/index.js'
import { clearAuth, getToken, updateAuthUserInfo } from './auth.js'

const http = axios.create({
  // 本地开发时走 Vite 代理的相对路径；生产构建由 .env.production 指向线上后端。
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api/',
  timeout: 10000
})

let lastUnauthorizedMessage = 0

// 请求拦截器：统一附加 Bearer Token，由 auth.js 按 sessionStorage / localStorage 优先级读取
http.interceptors.request.use(
  (config) => {
    const token = getToken()
    config.sessionToken = token
    if (token) {
      config.headers.Authorization = `Bearer ${token}`
    }
    return config
  },
  (error) => Promise.reject(error)
)

// 响应拦截器：解包后端 JsonResult.data；对 401/403/404/400 做分级提示与登录失效重定向，支持 silentError 静默模式
http.interceptors.response.use(
  (res) => {
    // 切换账号后丢弃旧请求的结果，避免回填新账号的资料或收藏。
    if (res.config.sessionToken !== getToken()) return Promise.reject(new axios.CanceledError())
    if (res.data && res.data.code === 200) {
      return res.data.data
    }
    if (!res.config?.silentError) {
      ElMessage.error(res.data?.message || '操作失败')
    }
    return Promise.reject(res.data)
  },
  (error) => {
    if (error.config && error.config.sessionToken !== getToken()) return Promise.reject(error)
    const silent = Boolean(error.config?.silentError)
    const status = error.response?.status
    const data = error.response?.data
    const message = data?.message
    if (status === 400) {
      if (!silent) {
        const fieldMessage = data?.data && typeof data.data === 'object'
          ? Object.values(data.data)[0]
          : ''
        ElMessage.error(fieldMessage || message || '请求参数错误')
      }
    } else if (status === 401) {
      if (error.config?.url?.includes('/auth/login')) {
        if (!silent) {
          ElMessage.error(message || '用户名或密码错误')
        }
      } else {
        const now = Date.now()
        if (!silent && now - lastUnauthorizedMessage > 1500) {
          ElMessage.error(message || '未登录或 Token 已过期，请先登录')
          lastUnauthorizedMessage = now
        }
        if (!clearAuth(error.config.sessionToken)) return Promise.reject(error)
        if (router.currentRoute.value.path !== '/login') {
          const redirect = encodeURIComponent(router.currentRoute.value.fullPath)
          router.push(`/login?redirect=${redirect}`)
        }
      }
    } else if (status === 403) {
      // 管理接口统一要求 ADMIN，角色已被撤销时立即卸载旧后台页面。
      if (error.config?.url?.startsWith('/admin/')) {
        updateAuthUserInfo({ role: 'USER', authorities: ['ROLE_USER'] })
      }
      if (!silent) {
        ElMessage.error(message || '权限不足，无法访问该资源')
      }
    } else if (status === 404) {
      if (!silent && !error.config?.silent404) {
        ElMessage.error(message || '资源不存在')
      }
    } else if (!silent) {
      ElMessage.error(message || '系统异常，请稍后重试')
    }
    return Promise.reject(error)
  }
)

export default http
