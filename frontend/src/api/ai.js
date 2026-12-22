import { ElMessage } from 'element-plus'
import router from '../router/index.js'
import http from '../utils/http.js'
import { clearAuth, getToken } from '../utils/auth.js'

const apiBase = (import.meta.env.VITE_API_BASE_URL || '/api/').replace(/\/+$/, '')
const STRUCTURED_EVENTS = new Set(['meta', 'delta', 'cards', 'actions', 'done', 'error'])
const VALID_PROVIDERS = new Set(['openai', 'ollama'])
const ALLOWED_ACTION_TYPES = new Set([
  'FAVORITE_DEVICE',
  'UNFAVORITE_DEVICE',
  'ADD_TO_COMPARE',
  'OPEN_CORRECTION',
  'NAVIGATE_DEVICE'
])
const CONVERSATION_ID_RE = /^[a-zA-Z0-9_-]{8,64}$/
const RAG_REBUILD_TIMEOUT_MS = 120000
const MODEL_LIST_TIMEOUT_MS = 12000

function isPlainObject(value) {
  return Boolean(value) && typeof value === 'object' && !Array.isArray(value)
}

function isNonEmptyString(value) {
  return typeof value === 'string' && value.trim().length > 0
}

function isPositiveSafeInt(value) {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0
}

function isValidDeviceCard(item) {
  return isPlainObject(item)
    && isPositiveSafeInt(item.id)
    && isNonEmptyString(item.slug)
    && isNonEmptyString(item.name)
}

function isValidActionItem(item) {
  return isPlainObject(item)
    && isNonEmptyString(item.actionId)
    && typeof item.actionType === 'string'
    && ALLOWED_ACTION_TYPES.has(item.actionType)
    && isNonEmptyString(item.title)
    && Array.isArray(item.devices)
    && item.devices.length > 0
    && item.devices.every(isValidDeviceCard)
}

// 严格按 OpenAPI AiStreamEvent 契约校验事件字段、正整数 ID、操作类型白名单、嵌套设备 slug 及会话归属。
function validateStructuredPayload(eventName, parsed, expectedConversationId) {
  if (eventName === 'meta') {
    if (!isPlainObject(parsed)
      || !VALID_PROVIDERS.has(parsed.provider)
      || !isNonEmptyString(parsed.model)
      || typeof parsed.conversationId !== 'string'
      || !CONVERSATION_ID_RE.test(parsed.conversationId)
      || !Number.isInteger(parsed.ragHits)
      || parsed.ragHits < 0) {
      return false
    }
    if (expectedConversationId && parsed.conversationId !== expectedConversationId) {
      return false
    }
    return true
  }
  if (eventName === 'delta') {
    return isPlainObject(parsed) && typeof parsed.content === 'string'
  }
  if (eventName === 'cards') {
    return Array.isArray(parsed) && parsed.every(isValidDeviceCard)
  }
  if (eventName === 'actions') {
    return Array.isArray(parsed) && parsed.every(isValidActionItem)
  }
  if (eventName === 'done') {
    return isPlainObject(parsed) && isNonEmptyString(parsed.finishReason)
  }
  if (eventName === 'error') {
    return isPlainObject(parsed) && Number.isInteger(parsed.code) && isNonEmptyString(parsed.message)
  }
  return isPlainObject(parsed)
}

export function getAiStatus() {
  return http.get('/ai/status')
}

export function clearAiConversation(conversationId, visitorId) {
  return http.delete(`/ai/conversations/${encodeURIComponent(conversationId)}`, {
    params: visitorId ? { visitorId } : undefined
  })
}

export function getAdminAiConfig() {
  return http.get('/admin/ai/config')
}

export function updateAdminAiConfig(payload) {
  return http.put('/admin/ai/config', payload)
}

export function testAdminAiConnection(provider) {
  return http.post('/admin/ai/test', provider ? { provider } : {})
}

export function fetchAdminAiModels(payload) {
  return http.post('/admin/ai/models', payload, { timeout: MODEL_LIST_TIMEOUT_MS })
}

export function switchAdminAiProvider(provider) {
  return http.put('/admin/ai/provider', { provider })
}

// 保持全局 Axios 默认 10 秒超时不变，仅为耗时可能较长的向量知识库重建单独放宽请求超时。
export function rebuildAdminAiKnowledge() {
  return http.post('/admin/ai/rag/rebuild', null, { timeout: RAG_REBUILD_TIMEOUT_MS })
}

/**
 * 发起 POST SSE 流式对话，自动附带 JWT Bearer 请求头、复用 401/403 登录态失效处理，
 * 严格按 OpenAPI 契约校验事件形态、终止原因及嵌套设备，并在任何正常结束或异常退出时主动释放 reader。
 */
export async function streamAiChat(payload, handlers = {}, signal) {
  const sessionToken = getToken()
  const expectedConversationId = typeof payload?.conversationId === 'string' ? payload.conversationId : ''
  const headers = {
    'Content-Type': 'application/json',
    Accept: 'text/event-stream, application/json'
  }
  if (sessionToken) {
    headers.Authorization = `Bearer ${sessionToken}`
  }

  const response = await fetch(`${apiBase}/ai/chat/stream`, {
    method: 'POST',
    headers,
    body: JSON.stringify(payload),
    signal
  })

  if (sessionToken !== getToken()) {
    return
  }

  if (!response.ok) {
    let message = 'AI 服务请求失败，请稍后重试'
    try {
      const json = await response.json()
      if (json?.message) message = json.message
    } catch {
      if (response.status === 429) message = '提问过于频繁，请稍后再试'
      else if (response.status === 401) message = '未登录或 Token 已过期，请先登录'
      else if (response.status === 403) message = '权限不足，无法访问该资源'
    }
    if (response.status === 401) {
      ElMessage.warning(message)
      const shouldRedirect = sessionToken ? clearAuth(sessionToken) : true
      if (shouldRedirect && router.currentRoute.value.path !== '/login') {
        router.push({ path: '/login', query: { redirect: router.currentRoute.value.fullPath } })
      }
    } else if (response.status === 403) {
      ElMessage.error(message)
    }
    throw new Error(message)
  }

  const contentType = (response.headers.get('content-type') || '').toLowerCase()
  if (!contentType.includes('text/event-stream')) {
    throw new Error('AI 响应格式异常，请稍后重试')
  }

  if (!response.body) {
    throw new Error('当前浏览器不支持流式响应')
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let receivedTerminal = false

  const dispatchBlock = (rawBlock) => {
    if (receivedTerminal || sessionToken !== getToken()) return
    const lines = rawBlock.split(/\r?\n/)
    let eventName = 'message'
    const dataLines = []
    for (const line of lines) {
      if (line.startsWith('event:')) {
        eventName = line.slice(6).trim()
      } else if (line.startsWith('data:')) {
        dataLines.push(line.slice(5).trimStart())
      }
    }
    if (!dataLines.length) return
    const rawData = dataLines.join('\n')
    let parsed = rawData
    if (STRUCTURED_EVENTS.has(eventName)) {
      try {
        parsed = JSON.parse(rawData)
      } catch {
        throw new Error('AI 流式数据格式异常，请重新生成')
      }
      if (!validateStructuredPayload(eventName, parsed, expectedConversationId)) {
        throw new Error('AI 流式数据格式异常，请重新生成')
      }
    } else {
      try {
        parsed = JSON.parse(rawData)
      } catch {
        // 非结构化事件保留纯文本
      }
    }
    if (eventName === 'meta') handlers.onMeta?.(parsed)
    else if (eventName === 'delta') handlers.onDelta?.(parsed)
    else if (eventName === 'cards') handlers.onCards?.(parsed)
    else if (eventName === 'actions') handlers.onActions?.(parsed)
    else if (eventName === 'done') {
      receivedTerminal = true
      const reason = parsed.finishReason.trim().toLowerCase()
      if (reason === 'error' || reason === 'failed') {
        throw new Error('AI 生成异常终止，请重新生成')
      }
      handlers.onDone?.(parsed)
    } else if (eventName === 'error') {
      receivedTerminal = true
      handlers.onError?.(parsed)
    }
  }

  try {
    while (!receivedTerminal) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      const blocks = buffer.split(/\r?\n\r?\n/)
      buffer = blocks.pop() || ''
      for (const block of blocks) {
        if (receivedTerminal) break
        if (block.trim()) dispatchBlock(block)
      }
    }

    if (!receivedTerminal) {
      buffer += decoder.decode()
      if (buffer.trim()) {
        for (const block of buffer.split(/\r?\n\r?\n/)) {
          if (receivedTerminal) break
          if (block.trim()) dispatchBlock(block)
        }
      }
    }
  } finally {
    // 无论正常终止还是解析异常，均主动取消并释放 reader，防止连接泄漏。
    reader.cancel().catch(() => {})
  }

  if (sessionToken === getToken() && !signal?.aborted && !receivedTerminal) {
    throw new Error('回答流意外中断，内容可能不完整，请重新生成')
  }
}
