import http from '../utils/core/http.js'
import { getToken } from '../utils/core/auth.js'

const apiBase = String(http.defaults.baseURL || '/api').replace(/\/+$/, '')

/**
 * 获取指定芯片品类的图谱聚合数据（含品牌泳道、制程世代、搭载整机价格带与同代竞品）。
 */
export function getChipGraph(category = 'mobile-socs') {
  return http.get('/chips/graph', { params: { category } })
}

/**
 * 执行跨代换机量化体检（含芯片跨代穿透与痛点诊断），不触发大模型调用。
 */
export function evaluateUpgradeCheck(payload, config = {}) {
  return http.post('/devices/upgrade-check', payload, config)
}

/**
 * 发起对比场景裁决 SSE 流：后端先下发 rule 规则预评，再流式输出 delta AI 点评。
 */
export function streamCompareVerdict(payload, handlers = {}, signal) {
  return consumeDecisionSse('/devices/compare/verdict', payload, handlers, signal)
}

/**
 * 发起跨代换机 AI 诊断 SSE 流：后端先下发 report 体检数据，再流式输出 delta AI 建议。
 */
export function streamUpgradeVerdict(payload, handlers = {}, signal) {
  return consumeDecisionSse('/devices/upgrade-check/verdict', payload, handlers, signal)
}

/**
 * 将后端流式返回的【段落标题】内容拆分为干净的结构化卡片段，并防御性剥离意外 Markdown 符号。
 */
export function parseStructuredVerdictText(rawText) {
  const cleaned = String(rawText || '')
    .replace(/\r\n?/g, '\n')
    .replace(/^\s*#{1,6}\s+/gm, '')
    .replace(/\*\*(.+?)\*\*/g, '$1')
    .trim()
  if (!cleaned) return []

  const regex = /【([^】]{2,12})】/g
  const matches = []
  let m
  while ((m = regex.exec(cleaned)) !== null) {
    matches.push({ title: m[1].trim(), index: m.index, end: m.index + m[0].length })
  }
  if (!matches.length) {
    return [{ title: '综合裁决', body: cleaned }]
  }

  const sections = []
  for (let i = 0; i < matches.length; i++) {
    const start = matches[i].end
    const nextStart = i + 1 < matches.length ? matches[i + 1].index : cleaned.length
    const body = cleaned.slice(start, nextStart).replace(/^[:：\s]+/, '').trim()
    if (body) {
      sections.push({ title: matches[i].title, body })
    }
  }
  return sections
}

async function consumeDecisionSse(path, payload, handlers = {}, signal) {
  const headers = {
    'Content-Type': 'application/json',
    Accept: 'text/event-stream, application/json'
  }
  const token = getToken()
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }

  const response = await fetch(`${apiBase}${path}`, {
    method: 'POST',
    headers,
    body: JSON.stringify(payload),
    signal
  })

  if (!response.ok) {
    let message = '智能分析请求失败，请稍后重试'
    try {
      const json = await response.json()
      if (json?.message) message = json.message
    } catch {
      if (response.status === 429) message = '操作过于频繁，请稍后再试'
    }
    throw new Error(message)
  }

  const contentType = (response.headers.get('content-type') || '').toLowerCase()
  if (!contentType.includes('text/event-stream') || !response.body) {
    throw new Error('分析响应流格式异常，请稍后重试')
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let finished = false

  const dispatchBlock = (rawBlock) => {
    if (finished) return
    const lines = rawBlock.split(/\r?\n/)
    let eventName = 'message'
    const dataLines = []
    for (const line of lines) {
      if (line.startsWith('event:')) eventName = line.slice(6).trim()
      else if (line.startsWith('data:')) dataLines.push(line.slice(5).trimStart())
    }
    if (!dataLines.length) return
    const rawData = dataLines.join('\n')
    let parsed = rawData
    try {
      parsed = JSON.parse(rawData)
    } catch {
      // 保留原始文本
    }
    if (eventName === 'rule') handlers.onRule?.(parsed)
    else if (eventName === 'report') handlers.onReport?.(parsed)
    else if (eventName === 'meta') handlers.onMeta?.(parsed)
    else if (eventName === 'delta') handlers.onDelta?.(parsed)
    else if (eventName === 'error') {
      finished = true
      handlers.onError?.(parsed)
    } else if (eventName === 'done') {
      finished = true
      handlers.onDone?.(parsed)
    }
  }

  try {
    while (!finished) {
      const { done, value } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      const blocks = buffer.split(/\r?\n\r?\n/)
      buffer = blocks.pop() || ''
      for (const block of blocks) {
        if (finished) break
        if (block.trim()) dispatchBlock(block)
      }
    }
    if (!finished) {
      buffer += decoder.decode()
      if (buffer.trim()) {
        for (const block of buffer.split(/\r?\n\r?\n/)) {
          if (finished) break
          if (block.trim()) dispatchBlock(block)
        }
      }
    }
  } finally {
    reader.cancel().catch(() => {})
  }
}
