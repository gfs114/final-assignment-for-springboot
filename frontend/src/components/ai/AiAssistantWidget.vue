<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Close, Connection, Delete, TopRight } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import MarkdownIt from 'markdown-it'
import { Bubble, Prompts, XSender } from 'vue-element-plus-x'
import 'vue-element-plus-x/styles/index.css'
import { clearAiConversation, getAiStatus, streamAiChat } from '../../api/ai.js'
import { authState, isLoggedIn, syncAuthFromStorage } from '../../utils/core/auth.js'
import { compareIds, compareList } from '../../utils/compare/compare.js'
import AiActionCard from './AiActionCard.vue'
import AiDeviceCardList from './AiDeviceCardList.vue'
import XiaoGinAvatar from './XiaoGinAvatar.vue'

const MAX_LOCAL_MESSAGES = 40
const FAB_POS_STORAGE_KEY = 'ai-fab-position'
const SIDEBAR_WIDTH_STORAGE_KEY = 'ai-sidebar-width'
const SIDEBAR_MIN_WIDTH = 320
const SIDEBAR_MAX_WIDTH = 560
const SIDEBAR_DEFAULT_WIDTH = 400
const SIDEBAR_DOCK_BREAKPOINT = 1024
const FAB_MARGIN_PX = 12
const FAB_DRAG_THRESHOLD_PX = 5
const FAB_FALLBACK_SIZE_PX = 44
const APP_BASE = (import.meta.env.BASE_URL || '/').replace(/\/+$/, '')
const INTERNAL_ROUTE_RE = /^\/(device|devices|article|articles|compare|category|mine|login|register)(\/|$|\?|#)/

// 用布局视口（不含滚动条）计算悬浮元素的可移动范围，缩放或窗口尺寸变化后仍能重新夹紧。
function readViewportMetrics() {
  if (typeof window === 'undefined') return { width: 1440, height: 900 }
  const root = document.documentElement
  return {
    width: Math.max(1, root.clientWidth || window.innerWidth || 1),
    height: Math.max(1, root.clientHeight || window.innerHeight || 1)
  }
}

// 禁用原始 HTML 解析防止 XSS，同时为站内链接补全部署子路径、为外链添加安全属性。
const markdown = new MarkdownIt({ html: false, linkify: true, breaks: true })
const defaultLinkOpen = markdown.renderer.rules.link_open
  || ((tokens, idx, options, env, self) => self.renderToken(tokens, idx, options))
markdown.renderer.rules.link_open = (tokens, idx, options, env, self) => {
  const token = tokens[idx]
  const href = token.attrGet('href') || ''
  if (INTERNAL_ROUTE_RE.test(href)) {
    token.attrSet('data-internal-path', href)
    if (APP_BASE) {
      token.attrSet('href', `${APP_BASE}${href}`)
    }
  } else if (/^https?:\/\//i.test(href)) {
    token.attrSet('target', '_blank')
    token.attrSet('rel', 'noopener noreferrer')
  }
  return defaultLinkOpen(tokens, idx, options, env, self)
}

const route = useRoute()
const router = useRouter()
const drawerOpen = ref(false)
const streaming = ref(false)
const statusInfo = ref(null)
const messages = ref([])
const senderRef = ref(null)
const listRef = ref(null)
const fabRef = ref(null)
const dragging = ref(false)
const fabPosRatio = ref(null)
const resizingSidebar = ref(false)
const headerBrandHovered = ref(false)
const isCompactViewport = ref(typeof window !== 'undefined' ? window.innerWidth < SIDEBAR_DOCK_BREAKPOINT : false)
const sidebarWidth = ref(SIDEBAR_DEFAULT_WIDTH)
const viewport = reactive(readViewportMetrics())
const effectiveSidebarWidth = computed(() => clampSidebarWidth(sidebarWidth.value))
const customPos = computed(() => (fabPosRatio.value ? positionFromRatio(fabPosRatio.value) : null))
const hasCompareBar = computed(() => compareList.value.length > 0 && route.path !== '/compare')

let activeRequest = null
let statusSeq = 0
let messageSeq = 0
let dragSession = null
let resizeSession = null
let lastDragEndAt = 0

function clampSidebarWidth(width) {
  const viewportCap = Math.max(SIDEBAR_MIN_WIDTH, Math.floor(viewport.width * 0.48))
  const upper = Math.min(SIDEBAR_MAX_WIDTH, viewportCap)
  return Math.round(Math.min(upper, Math.max(SIDEBAR_MIN_WIDTH, width)))
}

function loadSavedSidebarWidth() {
  const raw = Number(window.localStorage.getItem(SIDEBAR_WIDTH_STORAGE_KEY))
  if (Number.isFinite(raw) && raw >= SIDEBAR_MIN_WIDTH) {
    // 只保存用户期望的宽度；视口临时变窄时由 effectiveSidebarWidth 计算可用值，放大后可恢复。
    return Math.min(SIDEBAR_MAX_WIDTH, Math.round(raw))
  }
  return SIDEBAR_DEFAULT_WIDTH
}

function persistSidebarWidth(width) {
  window.localStorage.setItem(SIDEBAR_WIDTH_STORAGE_KEY, String(width))
}

// 桌面端停靠为非遮罩侧边栏并同步主内容右内边距；窄屏下自动回退为滑出浮层，不挤压正文。
function syncSidebarLayoutOffset() {
  if (typeof document === 'undefined') return
  const offset = drawerOpen.value && !isCompactViewport.value ? `${effectiveSidebarWidth.value}px` : '0px'
  document.documentElement.style.setProperty('--ai-sidebar-offset', offset)
}

const sidebarStyle = computed(() => (
  isCompactViewport.value ? undefined : { inlineSize: `${effectiveSidebarWidth.value}px` }
))

function cleanupResizeListeners() {
  window.removeEventListener('pointermove', handleResizePointerMove)
  window.removeEventListener('pointerup', handleResizePointerEnd)
  window.removeEventListener('pointercancel', handleResizePointerEnd)
  document.documentElement.classList.remove('ai-sidebar-resizing')
}

function handleResizePointerDown(event) {
  if (isCompactViewport.value) return
  if (event.pointerType === 'mouse' && event.button !== 0) return
  event.preventDefault()
  resizeSession = {
    pointerId: event.pointerId,
    startX: event.clientX,
    startWidth: effectiveSidebarWidth.value,
    moved: false
  }
  resizingSidebar.value = true
  document.documentElement.classList.add('ai-sidebar-resizing')
  try {
    event.currentTarget?.setPointerCapture?.(event.pointerId)
  } catch {
  }
  window.addEventListener('pointermove', handleResizePointerMove)
  window.addEventListener('pointerup', handleResizePointerEnd)
  window.addEventListener('pointercancel', handleResizePointerEnd)
}

function handleResizePointerMove(event) {
  if (!resizeSession || event.pointerId !== resizeSession.pointerId) return
  const delta = resizeSession.startX - event.clientX
  const nextWidth = clampSidebarWidth(resizeSession.startWidth + delta)
  if (nextWidth === effectiveSidebarWidth.value) return
  sidebarWidth.value = nextWidth
  resizeSession.moved = true
}

function handleResizePointerEnd(event) {
  if (!resizeSession || event.pointerId !== resizeSession.pointerId) return
  const moved = resizeSession.moved
  cleanupResizeListeners()
  resizeSession = null
  resizingSidebar.value = false
  if (moved) persistSidebarWidth(sidebarWidth.value)
}

function handleSidebarNavigate() {
  if (isCompactViewport.value) {
    closeDrawer()
  }
}

function handleBrandPointerEnter(event) {
  if (event.pointerType === 'touch') return
  headerBrandHovered.value = true
}

function handleBrandPointerLeave() {
  headerBrandHovered.value = false
}

function getFabTravel() {
  const size = fabRef.value?.offsetWidth || FAB_FALLBACK_SIZE_PX
  return {
    x: Math.max(0, viewport.width - size - FAB_MARGIN_PX * 2),
    y: Math.max(0, viewport.height - size - FAB_MARGIN_PX * 2)
  }
}

function clampFabPosition(x, y) {
  const travel = getFabTravel()
  const offsetX = Number.isFinite(x) ? x - FAB_MARGIN_PX : 0
  const offsetY = Number.isFinite(y) ? y - FAB_MARGIN_PX : 0
  return {
    x: Math.round(FAB_MARGIN_PX + Math.min(travel.x, Math.max(0, offsetX))),
    y: Math.round(FAB_MARGIN_PX + Math.min(travel.y, Math.max(0, offsetY)))
  }
}

// 把自定义位置保存为可移动范围的比例；浏览器缩放或窗口尺寸改变时由比例重新算出位置，
// 避免临时夹紧后的像素值覆盖用户原本停靠的位置，导致放大再缩小时助手球偏移。
function ratioFromFabPosition(pos) {
  const travel = getFabTravel()
  return {
    xRatio: travel.x > 0 ? Math.min(1, Math.max(0, (pos.x - FAB_MARGIN_PX) / travel.x)) : 0,
    yRatio: travel.y > 0 ? Math.min(1, Math.max(0, (pos.y - FAB_MARGIN_PX) / travel.y)) : 0
  }
}

function positionFromRatio(ratio) {
  const travel = getFabTravel()
  const xRatio = Math.min(1, Math.max(0, ratio?.xRatio || 0))
  const yRatio = Math.min(1, Math.max(0, ratio?.yRatio || 0))
  return {
    x: Math.round(FAB_MARGIN_PX + travel.x * xRatio),
    y: Math.round(FAB_MARGIN_PX + travel.y * yRatio)
  }
}

function loadSavedFabPosition() {
  const raw = window.localStorage.getItem(FAB_POS_STORAGE_KEY)
  if (!raw) return null
  try {
    const parsed = JSON.parse(raw)
    if (Number.isFinite(parsed?.xRatio) && Number.isFinite(parsed?.yRatio)) {
      return { xRatio: parsed.xRatio, yRatio: parsed.yRatio }
    }
    if (typeof parsed?.x !== 'number' || typeof parsed?.y !== 'number') return null
    if (!Number.isFinite(parsed.x) || !Number.isFinite(parsed.y)) return null
    // 兼容旧版直接保存像素坐标的数据，首次读取后按当前视口换算为比例并写回。
    return ratioFromFabPosition(clampFabPosition(parsed.x, parsed.y))
  } catch {
    return null
  }
}

function persistFabPosition(pos) {
  if (!pos) return
  window.localStorage.setItem(FAB_POS_STORAGE_KEY, JSON.stringify({ xRatio: pos.xRatio, yRatio: pos.yRatio }))
}

const fabStyle = computed(() => {
  if (!customPos.value) return undefined
  return {
    left: '0px',
    top: '0px',
    right: 'auto',
    bottom: 'auto',
    transform: `translate3d(${customPos.value.x}px, ${customPos.value.y}px, 0)`
  }
})

function cleanupDragListeners() {
  window.removeEventListener('pointermove', handleFabPointerMove)
  window.removeEventListener('pointerup', handleFabPointerEnd)
  window.removeEventListener('pointercancel', handleFabPointerEnd)
}

// 采用 Pointer Events + 5px 位移阈值区分点击与拖拽，确保随意拖动后松手不会误触打开抽屉。
function handleFabPointerDown(event) {
  if (event.pointerType === 'mouse' && event.button !== 0) return
  const el = fabRef.value
  if (!el) return
  const rect = el.getBoundingClientRect()
  dragSession = {
    pointerId: event.pointerId,
    startClientX: event.clientX,
    startClientY: event.clientY,
    startX: rect.left,
    startY: rect.top,
    moved: false
  }
  try {
    el.setPointerCapture?.(event.pointerId)
  } catch {
  }
  window.addEventListener('pointermove', handleFabPointerMove)
  window.addEventListener('pointerup', handleFabPointerEnd)
  window.addEventListener('pointercancel', handleFabPointerEnd)
}

function handleFabPointerMove(event) {
  if (!dragSession || event.pointerId !== dragSession.pointerId) return
  const dx = event.clientX - dragSession.startClientX
  const dy = event.clientY - dragSession.startClientY
  if (!dragSession.moved && Math.hypot(dx, dy) > FAB_DRAG_THRESHOLD_PX) {
    dragSession.moved = true
    dragging.value = true
  }
  if (dragSession.moved) {
    fabPosRatio.value = ratioFromFabPosition(clampFabPosition(dragSession.startX + dx, dragSession.startY + dy))
  }
}

function handleFabPointerEnd(event) {
  if (!dragSession || event.pointerId !== dragSession.pointerId) return
  const moved = dragSession.moved
  if (fabRef.value?.hasPointerCapture?.(event.pointerId)) {
    fabRef.value.releasePointerCapture(event.pointerId)
  }
  cleanupDragListeners()
  dragSession = null
  dragging.value = false
  if (moved) {
    persistFabPosition(fabPosRatio.value)
    // 使用时间戳防误触窗口，避免 Chromium 在 pointerup 后跨事件轮次派发 click 导致拖拽结束误开抽屉。
    lastDragEndAt = performance.now()
  }
}

function handleFabClick() {
  if (performance.now() - lastDragEndAt < 250) {
    return
  }
  openDrawer()
}

function handleViewportResize() {
  Object.assign(viewport, readViewportMetrics())
  isCompactViewport.value = window.innerWidth < SIDEBAR_DOCK_BREAKPOINT
  syncSidebarLayoutOffset()
}

function randomToken(prefix) {
  const bytes = window.crypto.getRandomValues(new Uint8Array(16))
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('')
  return `${prefix}_${hex}`
}

function getVisitorId() {
  let id = sessionStorage.getItem('ai_visitor_id')
  if (!id || !/^[a-zA-Z0-9_-]{8,64}$/.test(id)) {
    id = randomToken('vis')
    sessionStorage.setItem('ai_visitor_id', id)
  }
  return id
}

const conversationId = ref(randomToken('conv'))

const providerUnavailable = computed(() => Boolean(statusInfo.value && statusInfo.value.providerReady === false))

const unavailableNotice = computed(() => {
  if (!providerUnavailable.value) return ''
  const model = statusInfo.value?.modelName ? `「${statusInfo.value.modelName}」` : ''
  return statusInfo.value?.activeProvider === 'ollama'
    ? `本地 Ollama 暂未就绪，请先启动服务并安装模型${model}`
    : '在线 AI 尚未配置可用密钥，请联系管理员配置或切换引擎'
})

// 按当前浏览页面动态生成场景快捷提问，实现全站上下文感知。
const promptItems = computed(() => {
  if (route.path.startsWith('/device/') && route.params.slug) {
    return [
      { key: 'detail-eval', label: '分析当前机型的核心优缺点' },
      { key: 'detail-same', label: '推荐 3 台同价位竞品并说明差异' },
      { key: 'detail-fav', label: '帮我收藏这台设备' },
      { key: 'detail-fix', label: '这台设备参数有误，带我发起纠错' }
    ]
  }
  if (route.path === '/compare') {
    return [
      { key: 'cmp-diff', label: '帮我分析当前对比栏里的机型差异' },
      { key: 'cmp-rec', label: '4000 元以内大电池手机推荐' },
      { key: 'cmp-hot', label: '目前全站最热门的手机有哪些？' }
    ]
  }
  const base = [
    { key: 'rec-phone', label: '4000 元以内推荐几款手机并给理由' },
    { key: 'rec-cmp', label: '帮我把 iPhone 16 和 iPhone 16 Pro 加入对比' },
    { key: 'guide-heat', label: '设备热度和参数纠错规则是什么？' }
  ]
  if (isLoggedIn.value) {
    base.push({ key: 'mine-fav', label: '查看我收藏了哪些设备' })
  }
  return base
})

/** 渲染前规范化流式/非标准 Markdown，彻底消除缺空格 ##、行内 ## 或半截流式 # 裸露问题。 */
function normalizeMarkdownInput(raw) {
  if (!raw) return ''
  return String(raw)
    .replace(/\r\n/g, '\n')
    // 流式输出刚吐出孤立的 "#" 或 "##" 行时先隐藏，避免屏幕闪现原始井号
    .replace(/^[ \t]*#{1,6}[ \t]*$/gm, '')
    // 补齐缺空格标题（如 "##核心差异" -> "## 核心差异"）
    .replace(/^([ \t]*#{1,6})([^\s#\n])/gm, '$1 $2')
    // 句末紧跟行内 "## 标题" 时自动换行，让 markdown-it 正常渲染为标题
    .replace(/([。！？；：.!?;:])[ \t]*(#{1,6})[ \t]+/g, '$1\n\n$2 ')
    // 兜底清除仍留在行中的孤立 "## " 标记
    .replace(/([^\n#])[ \t]+#{2,6}[ \t]+/g, '$1 ')
}

function renderMarkdown(text) {
  return markdown.render(normalizeMarkdownInput(text))
}

// 拦截站内 Markdown 链接，确保在部署子路径与单页路由下都能准确跳转并收起抽屉。
function handleMarkdownClick(event) {
  const link = event.target?.closest?.('a')
  if (!link) return
  if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey || event.button !== 0) return
  const internalPath = link.getAttribute('data-internal-path')
  if (internalPath && INTERNAL_ROUTE_RE.test(internalPath)) {
    event.preventDefault()
    closeDrawer()
    router.push(internalPath)
  }
}

function scrollToBottom() {
  nextTick(() => {
    const el = listRef.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

function trimLocalMessages() {
  if (messages.value.length > MAX_LOCAL_MESSAGES) {
    messages.value.splice(0, messages.value.length - MAX_LOCAL_MESSAGES)
  }
}

async function refreshStatus() {
  const seq = ++statusSeq
  try {
    const data = await getAiStatus()
    if (seq === statusSeq && !streaming.value) statusInfo.value = data
  } catch {
    if (seq === statusSeq && !streaming.value) statusInfo.value = null
  }
}

// 未登录用户点击或调用选机助手时，先提示未登录并携带当前路径跳转至登录页。
function requireLoginForAi() {
  syncAuthFromStorage()
  if (isLoggedIn.value) return true
  closeDrawer()
  ElMessage.warning('请先登录后再使用选机助手')
  if (route.path !== '/login') {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
  }
  return false
}

function openDrawer() {
  if (!requireLoginForAi()) return
  drawerOpen.value = true
  refreshStatus()
}

// 供首页 AI 能力矩阵等外部入口一键唤醒助手并自动带入提问，同时沿用登录鉴权与流式互斥保护。
function handleExternalAiAsk(event) {
  const prompt = typeof event?.detail?.prompt === 'string' ? event.detail.prompt.trim() : ''
  const autoSend = event?.detail?.autoSend !== false
  if (!requireLoginForAi()) return
  drawerOpen.value = true
  refreshStatus()
  if (!prompt) return
  nextTick(() => {
    if (autoSend && !streaming.value) {
      sendText(prompt)
    }
  })
}

function closeDrawer() {
  drawerOpen.value = false
}

function stopStreaming() {
  const request = activeRequest
  if (!request) return
  // 先解除旧请求的所有权，再触发取消，避免它的回调结束下一轮生成。
  activeRequest = null
  streaming.value = false
  request.message.loading = false
  if (!request.message.content && !request.message.error) {
    request.message.content = '已停止生成'
  }
  request.controller.abort()
}

async function resetConversation(notify = true) {
  if (notify && !requireLoginForAi()) return
  stopStreaming()
  const oldConvId = conversationId.value
  const nextId = randomToken('conv')
  conversationId.value = nextId
  messages.value = []
  senderRef.value?.clear()
  if (!isLoggedIn.value) return
  await clearAiConversation(oldConvId, getVisitorId())
  if (notify && conversationId.value === nextId) ElMessage.success('已开启新对话')
}

async function sendText(rawText, { reuseUserBubble = false } = {}) {
  const text = typeof rawText === 'string' ? rawText.trim() : ''
  if (!text || streaming.value) return
  if (!requireLoginForAi()) return
  if (providerUnavailable.value) {
    ElMessage.warning(unavailableNotice.value)
    return
  }
  if (text.length > 1000) {
    ElMessage.warning('单次提问不能超过 1000 字')
    return
  }

  if (!reuseUserBubble) {
    messages.value.push({
      id: ++messageSeq,
      role: 'user',
      content: text,
      loading: false,
      cards: [],
      actions: [],
      sources: []
    })
  }

  const assistantMsg = {
    id: ++messageSeq,
    role: 'assistant',
    promptText: text,
    content: '',
    loading: true,
    error: '',
    cards: [],
    actions: [],
    sources: []
  }
  messages.value.push(assistantMsg)
  trimLocalMessages()
  const item = messages.value.at(-1)
  const request = {
    controller: new AbortController(),
    message: item,
    pendingCards: [],
    pendingActions: [],
    pendingSources: []
  }
  activeRequest = request
  statusSeq += 1
  scrollToBottom()

  streaming.value = true

  const pageContext = {
    path: route.path,
    deviceSlug: route.path.startsWith('/device/') && typeof route.params.slug === 'string'
      ? route.params.slug
      : undefined,
    compareIds: compareIds.value.slice(0, 4)
  }

  try {
    await streamAiChat(
      {
        conversationId: conversationId.value,
        visitorId: getVisitorId(),
        message: text,
        webSearch: true,
        pageContext
      },
      {
        onMeta(meta) {
          if (activeRequest === request && meta?.provider) {
            statusInfo.value = {
              ...(statusInfo.value || {}),
              activeProvider: meta.provider,
              providerReady: true,
              modelName: meta.model || statusInfo.value?.modelName
            }
          }
        },
        onDelta(chunk) {
          if (activeRequest !== request) return
          item.loading = false
          item.content += chunk?.content || ''
          scrollToBottom()
        },
        onCards(cards) {
          if (activeRequest === request && Array.isArray(cards)) {
            request.pendingCards = cards
          }
        },
        onActions(actions) {
          if (activeRequest === request && Array.isArray(actions)) {
            // 暂存操作卡片，仅在流式回答正常收到 done 终止事件后再开放确认执行。
            request.pendingActions = actions
          }
        },
        onSources(sources) {
          if (activeRequest === request && Array.isArray(sources)) {
            request.pendingSources = sources
          }
        },
        onError(err) {
          if (activeRequest !== request) return
          request.pendingCards = []
          request.pendingActions = []
          request.pendingSources = []
          item.cards = []
          item.actions = []
          item.sources = []
          item.loading = false
          item.error = err?.message || 'AI 服务暂时不可用'
          scrollToBottom()
        },
        onDone() {
          if (activeRequest !== request) return
          if (request.pendingCards.length) item.cards = request.pendingCards
          if (request.pendingActions.length) item.actions = request.pendingActions
          if (request.pendingSources.length) item.sources = request.pendingSources
          item.loading = false
          scrollToBottom()
        }
      },
      request.controller.signal
    )
  } catch (err) {
    if (activeRequest === request && err?.name !== 'AbortError') {
      request.pendingCards = []
      request.pendingActions = []
      request.pendingSources = []
      item.cards = []
      item.actions = []
      item.sources = []
      item.error = err?.message || '请求失败，请稍后重试'
    }
  }
  if (activeRequest === request) {
    item.loading = false
    streaming.value = false
    activeRequest = null
    scrollToBottom()
  }
}

function retryMessage(msg) {
  if (streaming.value || !msg?.promptText) return
  if (!requireLoginForAi()) return
  if (providerUnavailable.value) {
    ElMessage.warning(unavailableNotice.value)
    return
  }
  const index = messages.value.findIndex((entry) => entry.id === msg.id)
  if (index === -1) return
  const isLatestAssistant = index === messages.value.length - 1
  if (isLatestAssistant) {
    messages.value.splice(index, 1)
    sendText(msg.promptText, { reuseUserBubble: true })
  } else {
    sendText(msg.promptText)
  }
}

function handleSenderSubmit() {
  if (streaming.value) return
  if (!requireLoginForAi()) return
  if (providerUnavailable.value) {
    ElMessage.warning(unavailableNotice.value)
    return
  }
  const value = senderRef.value?.getModelValue?.()
  const text = value?.text?.trim() || ''
  if (!text) return
  senderRef.value?.clear()
  sendText(text)
}

function handlePromptClick(item) {
  if (!item?.label) return
  sendText(item.label)
}

// 切换或退出账号时立即清空本地会话与待确认卡片，并在退出后收起侧边栏，防止跨账号撤销或未登录滞留。
watch(() => authState.value.token, (token) => {
  stopStreaming()
  if (!token) {
    closeDrawer()
  }
  conversationId.value = randomToken('conv')
  messages.value = []
  senderRef.value?.clear()
  statusSeq += 1
}, { flush: 'sync' })

watch([drawerOpen, effectiveSidebarWidth, isCompactViewport], syncSidebarLayoutOffset, { immediate: true, flush: 'sync' })

onMounted(() => {
  Object.assign(viewport, readViewportMetrics())
  isCompactViewport.value = window.innerWidth < SIDEBAR_DOCK_BREAKPOINT
  sidebarWidth.value = loadSavedSidebarWidth()
  fabPosRatio.value = loadSavedFabPosition()
  if (fabPosRatio.value) persistFabPosition(fabPosRatio.value)
  syncSidebarLayoutOffset()
  window.addEventListener('resize', handleViewportResize, { passive: true })
  window.addEventListener('ai-assistant:ask', handleExternalAiAsk)
})

onBeforeUnmount(() => {
  statusSeq += 1
  stopStreaming()
  cleanupDragListeners()
  cleanupResizeListeners()
  window.removeEventListener('resize', handleViewportResize)
  window.removeEventListener('ai-assistant:ask', handleExternalAiAsk)
  document.documentElement.style.setProperty('--ai-sidebar-offset', '0px')
})
</script>

<template>
  <div class="ai-widget-root">
    <button
      v-show="!drawerOpen"
      ref="fabRef"
      type="button"
      class="ai-fab"
      :class="{
        'with-compare-bar': hasCompareBar && !customPos,
        'is-dragging': dragging,
        'is-custom-pos': Boolean(customPos)
      }"
      :style="fabStyle"
      aria-label="打开选机助手小gin（可拖拽移动位置）"
      @pointerdown="handleFabPointerDown"
      @click="handleFabClick"
    >
      <span class="ai-fab-orb" aria-hidden="true">
        <span class="ai-fab-orb-mesh" />
        <svg class="ai-fab-mark" viewBox="0 0 60 60" fill="none">
          <rect class="ai-bar ai-bar-a" x="10" y="28.1" width="33.5" height="5.8" rx="1.5" fill="#ffffff" />
          <rect class="ai-bar ai-bar-b" x="28.1" y="9" width="5.8" height="35" rx="1.5" fill="#ffffff" />
          <rect class="ai-bar ai-bar-c" x="28.1" y="18.5" width="5.8" height="31.5" rx="1.5" fill="#ffffff" />
        </svg>
      </span>
    </button>

    <transition name="ai-backdrop">
      <div
        v-if="drawerOpen && isCompactViewport"
        class="ai-sidebar-backdrop"
        aria-hidden="true"
        @click="closeDrawer"
      />
    </transition>

    <transition name="ai-sidebar">
      <aside
        v-show="drawerOpen"
        class="ai-sidebar"
        :class="{ 'is-overlay': isCompactViewport, 'is-resizing': resizingSidebar }"
        :style="sidebarStyle"
        role="complementary"
        aria-labelledby="ai-sidebar-title"
      >
        <div
          v-if="!isCompactViewport"
          class="ai-resize-handle"
          role="separator"
          aria-orientation="vertical"
          aria-label="拖动调整 AI 侧边栏宽度"
          @pointerdown="handleResizePointerDown"
        />

        <header class="ai-drawer-header">
          <div
            class="ai-header-brand"
            @pointerenter="handleBrandPointerEnter"
            @pointerleave="handleBrandPointerLeave"
          >
            <XiaoGinAvatar size="md" :active="streaming" :hovered="headerBrandHovered" />
            <h2 id="ai-sidebar-title" class="ai-drawer-title">选机助手小gin</h2>
          </div>
          <div class="ai-header-actions">
            <button
              type="button"
              class="ai-clear-btn"
              aria-label="清空对话"
              :disabled="!messages.length && !streaming"
              @click="resetConversation(true)"
            >
              <el-icon aria-hidden="true"><Delete /></el-icon>
              <span>清空</span>
            </button>
            <button
              type="button"
              class="ai-close-btn"
              aria-label="收起 AI 侧边栏"
              title="收起侧边栏"
              @click="closeDrawer"
            >
              <el-icon aria-hidden="true"><Close /></el-icon>
            </button>
          </div>
        </header>

        <div class="ai-drawer-body">
          <div v-if="providerUnavailable" class="ai-status-banner" role="alert">
            <span>{{ unavailableNotice }}</span>
            <button type="button" class="ai-retry-btn" @click="refreshStatus">重新检测</button>
          </div>

          <div ref="listRef" class="ai-message-scroll" role="log" aria-live="polite">
            <div v-if="!messages.length" class="ai-empty-prompts">
              <div class="ai-welcome-stage">
                <XiaoGinAvatar size="lg" :active="streaming" />
              </div>
              <Prompts :items="promptItems" vertical @item-click="handlePromptClick" />
            </div>

            <div v-else class="ai-bubble-stack">
              <Bubble
                v-for="msg in messages"
                :key="msg.id"
                :placement="msg.role === 'user' ? 'end' : 'start'"
                :loading="msg.loading"
                shape="corner"
                :variant="msg.role === 'user' ? 'filled' : 'outlined'"
                avatar-gap="10px"
                max-width="88%"
              >
                <template v-if="msg.role === 'assistant'" #avatar>
                  <XiaoGinAvatar size="sm" :active="Boolean(msg.loading)" />
                </template>
                <template #content>
                  <template v-if="msg.role === 'assistant'">
                    <div
                      v-if="msg.content"
                      class="ai-markdown"
                      v-html="renderMarkdown(msg.content)"
                      @click="handleMarkdownClick"
                    ></div>
                    <div v-if="msg.error" class="ai-error-bar" role="alert">
                      <span>{{ msg.error }}</span>
                      <button
                        v-if="msg.promptText && !streaming"
                        type="button"
                        class="ai-retry-btn"
                        @click="retryMessage(msg)"
                      >重新生成</button>
                    </div>
                  </template>
                  <div v-else class="ai-user-text">{{ msg.content }}</div>
                </template>
                <template v-if="msg.role === 'assistant' && (msg.cards?.length || msg.actions?.length || msg.sources?.length)" #footer>
                  <div class="ai-bubble-extras">
                    <AiDeviceCardList
                      v-if="msg.cards?.length"
                      :cards="msg.cards"
                      @navigate="handleSidebarNavigate"
                    />
                    <AiActionCard
                      v-for="act in msg.actions"
                      :key="act.actionId"
                      :action="act"
                      @close-drawer="handleSidebarNavigate"
                    />
                    <div v-if="msg.sources?.length" class="ai-web-sources" aria-label="联网参考来源">
                      <span class="ai-web-sources-title">
                        <el-icon aria-hidden="true"><Connection /></el-icon>
                        <span>联网参考来源</span>
                      </span>
                      <ul class="ai-web-source-list">
                        <li v-for="src in msg.sources" :key="src.url">
                          <a
                            :href="src.url"
                            target="_blank"
                            rel="noopener noreferrer"
                            class="ai-web-source-link"
                            :title="src.snippet || src.title"
                          >
                            <span class="ai-web-source-domain">{{ src.domain }}</span>
                            <span class="ai-web-source-name">{{ src.title }}</span>
                            <el-icon class="ai-web-source-arrow" aria-hidden="true"><TopRight /></el-icon>
                          </a>
                        </li>
                      </ul>
                    </div>
                  </div>
                </template>
              </Bubble>
            </div>
          </div>

          <div class="ai-sender-bar">
            <XSender
              ref="senderRef"
              :placeholder="providerUnavailable ? '当前 AI 引擎未就绪，请点击上方重新检测' : ''"
              :loading="streaming"
              :disabled="providerUnavailable"
              :max-length="1000"
              submit-type="enter"
              clearable
              @submit="handleSenderSubmit"
              @cancel="stopStreaming"
            />
          </div>
        </div>
      </aside>
    </transition>
  </div>
</template>

<style scoped>
.ai-fab {
  position: fixed;
  inset-inline-end: 1.5rem;
  inset-block-end: calc(5rem + env(safe-area-inset-bottom));
  z-index: 86;
  display: inline-grid;
  place-items: center;
  inline-size: 2.75rem;
  block-size: 2.75rem;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  cursor: grab;
  touch-action: none;
  user-select: none;
  -webkit-user-select: none;
  transition: inset-block-end var(--dur-normal) var(--ease-out);
}

.ai-fab.with-compare-bar {
  inset-block-end: calc(10.5rem + env(safe-area-inset-bottom));
}

.ai-fab.is-custom-pos {
  transition: none;
}

.ai-fab.is-dragging {
  cursor: grabbing;
}

.ai-fab-orb {
  position: relative;
  display: inline-grid;
  place-items: center;
  inline-size: 100%;
  block-size: 100%;
  border-radius: 50%;
  overflow: hidden;
  /* 精准对齐阿里云 AI 助手球体配色：右上珊瑚粉、中右紫红、左下亮钴蓝、左侧天蓝。 */
  background: linear-gradient(150deg, #9581f8 0%, #9870ea 45%, #528aff 100%);
  box-shadow:
    inset 0 1px 2px rgb(255 255 255 / 48%),
    inset 0 -1px 2px rgb(31 54 196 / 28%),
    0 6px 18px rgb(61 105 255 / 32%),
    0 2px 6px rgb(152 112 234 / 22%);
  transition:
    transform var(--dur-fast) var(--ease-out),
    box-shadow var(--dur-fast) ease;
}

.ai-fab-orb-mesh {
  position: absolute;
  inset: -16%;
  border-radius: 50%;
  background:
    radial-gradient(circle at 78% 22%, #d2819b 0%, rgb(210 129 155 / 0%) 52%),
    radial-gradient(circle at 86% 52%, #b77bcf 0%, rgb(183 123 207 / 0%) 52%),
    radial-gradient(circle at 14% 52%, #719bff 0%, rgb(113 155 255 / 0%) 54%),
    radial-gradient(circle at 46% 92%, #3d69ff 0%, rgb(61 105 255 / 0%) 58%),
    radial-gradient(circle at 76% 80%, #836bfa 0%, rgb(131 107 250 / 0%) 52%);
  animation: ai-orb-breathe 7.2s ease-in-out infinite;
  pointer-events: none;
}

.ai-fab-mark {
  position: relative;
  z-index: 1;
  inline-size: 2.3rem;
  block-size: 2.3rem;
  filter: drop-shadow(0 1px 2px rgb(38 56 170 / 26%));
}

/* 三条非对称白色光束围绕偏心轴心协作旋转，周期性在星号「*」与「× / 斜 + / 正 +」间弹性变形。 */
.ai-bar {
  transform-box: view-box;
  transform-origin: 31px 31px;
}

.ai-bar-a {
  animation: ai-bar-a-dance 4.8s cubic-bezier(0.4, 0, 0.2, 1) infinite;
}

.ai-bar-b {
  animation: ai-bar-b-dance 4.8s cubic-bezier(0.4, 0, 0.2, 1) infinite;
}

.ai-bar-c {
  animation: ai-bar-c-dance 4.8s cubic-bezier(0.4, 0, 0.2, 1) infinite;
}

@media (hover: hover) and (pointer: fine) {
  .ai-fab:not(.is-dragging):hover .ai-fab-orb {
    transform: translateY(-2px) scale(1.07);
    box-shadow:
      inset 0 1px 2px rgb(255 255 255 / 56%),
      inset 0 -1px 2px rgb(31 54 196 / 32%),
      0 10px 24px rgb(61 105 255 / 40%),
      0 3px 10px rgb(210 129 155 / 26%);
  }
}

.ai-fab:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 3px;
}

.ai-fab:not(.is-dragging):active .ai-fab-orb {
  transform: scale(0.94);
}

.ai-fab.is-dragging .ai-fab-orb {
  transform: scale(1.08);
  box-shadow:
    inset 0 1px 2px rgb(255 255 255 / 56%),
    0 14px 30px rgb(61 105 255 / 42%),
    0 4px 12px rgb(152 112 234 / 30%);
}

@keyframes ai-orb-breathe {
  0%, 100% {
    transform: rotate(0deg) scale(1);
  }

  50% {
    transform: rotate(16deg) scale(1.08);
  }
}

@keyframes ai-bar-a-dance {
  0%, 10% { transform: rotate(0deg); }
  19%, 24% { transform: rotate(-42deg); }
  34%, 42% { transform: rotate(0deg); }
  50%, 56% { transform: rotate(20deg); }
  66%, 74% { transform: rotate(0deg); }
  81%, 86% { transform: rotate(3deg); }
  94%, 100% { transform: rotate(0deg); }
}

@keyframes ai-bar-b-dance {
  0%, 10% { transform: rotate(20deg); }
  19%, 24% { transform: rotate(-42deg); }
  34%, 42% { transform: rotate(20deg); }
  50%, 56% { transform: rotate(20deg); }
  66%, 74% { transform: rotate(20deg); }
  81%, 86% { transform: rotate(3deg); }
  94%, 100% { transform: rotate(20deg); }
}

@keyframes ai-bar-c-dance {
  0%, 10% { transform: rotate(-34deg); }
  19%, 24% { transform: rotate(-42deg); }
  34%, 42% { transform: rotate(-34deg); }
  50%, 56% { transform: rotate(20deg); }
  66%, 74% { transform: rotate(-34deg); }
  81%, 86% { transform: rotate(-87deg); }
  94%, 100% { transform: rotate(-34deg); }
}

@media (prefers-reduced-motion: reduce) {
  .ai-fab-orb-mesh,
  .ai-bar-a,
  .ai-bar-b,
  .ai-bar-c {
    animation: none;
  }

  .ai-bar-b {
    transform: rotate(20deg);
  }

  .ai-bar-c {
    transform: rotate(-34deg);
  }

  .ai-fab:not(.is-dragging):hover .ai-fab-orb,
  .ai-fab:not(.is-dragging):active .ai-fab-orb {
    transform: none;
  }
}

.ai-sidebar-backdrop {
  position: fixed;
  inset: 0;
  z-index: 94;
  background: rgb(15 23 42 / 26%);
  backdrop-filter: blur(2px);
}

.ai-sidebar {
  position: fixed;
  inset-block: 0;
  inset-inline-end: 0;
  z-index: 95;
  display: flex;
  flex-direction: column;
  inline-size: min(25rem, 100vw);
  block-size: 100dvh;
  border-inline-start: 1px solid var(--border-subtle);
  background: var(--bg-surface);
  box-shadow: -8px 0 28px rgb(15 23 42 / 8%);
  box-sizing: border-box;
}

.ai-sidebar.is-overlay {
  inline-size: min(26rem, 100vw);
  box-shadow: -12px 0 36px rgb(15 23 42 / 18%);
}

.ai-resize-handle {
  position: absolute;
  inset-block: 0;
  inset-inline-start: -3px;
  z-index: 2;
  inline-size: 6px;
  cursor: col-resize;
  touch-action: none;
}

.ai-resize-handle::after {
  content: '';
  position: absolute;
  inset-block: 0;
  inset-inline-start: 2px;
  inline-size: 2px;
  background: transparent;
  transition: background-color var(--dur-fast) ease;
}

.ai-resize-handle:hover::after,
.ai-sidebar.is-resizing .ai-resize-handle::after {
  background: var(--color-selection);
}

.ai-sidebar-enter-active,
.ai-sidebar-leave-active {
  transition: transform 260ms cubic-bezier(0.22, 1, 0.36, 1);
}

.ai-sidebar-enter-from,
.ai-sidebar-leave-to {
  transform: translateX(100%);
}

.ai-backdrop-enter-active,
.ai-backdrop-leave-active {
  transition: opacity 200ms ease;
}

.ai-backdrop-enter-from,
.ai-backdrop-leave-to {
  opacity: 0;
}

.ai-drawer-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  flex-shrink: 0;
  padding: 0.95rem 1rem 0.95rem 1.25rem;
  border-block-end: 1px solid var(--border-subtle);
}

.ai-header-brand {
  display: inline-flex;
  align-items: center;
  gap: 0.625rem;
  min-inline-size: 0;
}

.ai-drawer-title {
  margin: 0;
  color: var(--text-primary);
  font-size: 1.05rem;
  font-weight: 700;
  letter-spacing: 0;
}

.ai-header-actions {
  display: flex;
  align-items: center;
  gap: 0.375rem;
}

.ai-clear-btn {
  display: inline-flex;
  align-items: center;
  gap: 0.25rem;
  min-block-size: 1.875rem;
  padding: 0 0.55rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font-size: var(--text-xs);
  cursor: pointer;
  transition: background-color var(--dur-fast) ease, color var(--dur-fast) ease;
}

.ai-clear-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.ai-close-btn {
  display: inline-grid;
  place-items: center;
  inline-size: 1.875rem;
  block-size: 1.875rem;
  padding: 0;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font-size: 1rem;
  cursor: pointer;
  transition: background-color var(--dur-fast) ease, color var(--dur-fast) ease;
}

@media (hover: hover) and (pointer: fine) {
  .ai-clear-btn:hover:not(:disabled),
  .ai-close-btn:hover {
    background: var(--bg-surface-muted);
    color: var(--text-primary);
  }
}

.ai-drawer-body {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-block-size: 0;
  gap: 0.75rem;
  padding: 1rem 1rem calc(1rem + env(safe-area-inset-bottom)) 1.125rem;
}

.ai-status-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  padding: 0.5rem 0.75rem;
  border: 1px solid var(--color-danger);
  border-radius: var(--radius-sm);
  background: color-mix(in srgb, var(--color-danger) 8%, transparent);
  color: var(--color-danger);
  font-size: var(--text-xs);
  line-height: 1.45;
}

.ai-message-scroll {
  flex: 1;
  min-block-size: 0;
  overflow-y: auto;
  /* 将左右内边距收回滚动容器内部，避免气泡头像光晕与悬浮微抬被滚动区左边界裁切。 */
  margin-inline: -1.125rem -1rem;
  padding: 0.5rem 1rem 0.75rem 1.125rem;
}

.ai-empty-prompts {
  display: flex;
  flex-direction: column;
  gap: 1rem;
  padding-block: 0.75rem 0.5rem;
}

.ai-welcome-stage {
  display: flex;
  justify-content: center;
  padding-block: 0.5rem 0.25rem;
}

.ai-bubble-stack {
  display: flex;
  flex-direction: column;
  gap: 0.875rem;
}

.ai-user-text {
  white-space: pre-wrap;
  word-break: break-word;
  font-size: var(--text-sm);
  line-height: 1.55;
}

.ai-markdown {
  font-size: var(--text-sm);
  line-height: 1.6;
  word-break: break-word;
}

.ai-markdown :deep(h1),
.ai-markdown :deep(h2),
.ai-markdown :deep(h3),
.ai-markdown :deep(h4) {
  margin: 0.75rem 0 0.4rem;
  color: var(--text-primary);
  font-size: 0.9375rem;
  font-weight: 600;
  line-height: 1.4;
  letter-spacing: 0;
}

.ai-markdown :deep(h1:first-child),
.ai-markdown :deep(h2:first-child),
.ai-markdown :deep(h3:first-child),
.ai-markdown :deep(h4:first-child) {
  margin-top: 0;
}

.ai-markdown :deep(p) {
  margin: 0 0 0.5rem;
}

.ai-markdown :deep(p:last-child) {
  margin-bottom: 0;
}

.ai-markdown :deep(ul),
.ai-markdown :deep(ol) {
  margin: 0.25rem 0 0.5rem;
  padding-inline-start: 1.25rem;
}

.ai-markdown :deep(code) {
  padding: 0.1rem 0.3rem;
  border-radius: 4px;
  background: var(--bg-surface-muted);
  font-size: 0.85em;
}

.ai-markdown :deep(a) {
  color: var(--color-primary-ink);
  text-decoration: underline;
  text-underline-offset: 2px;
}

.ai-error-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
  margin-block-start: 0.5rem;
  padding: 0.45rem 0.625rem;
  border: 1px solid color-mix(in srgb, var(--color-danger) 35%, transparent);
  border-radius: var(--radius-sm);
  background: color-mix(in srgb, var(--color-danger) 8%, transparent);
  color: var(--color-danger);
  font-size: var(--text-xs);
  line-height: 1.45;
}

.ai-error-bar:first-child {
  margin-block-start: 0;
}

.ai-retry-btn {
  flex: none;
  padding: 0.2rem 0.55rem;
  border: 1px solid currentColor;
  border-radius: var(--radius-sm);
  background: transparent;
  color: inherit;
  font-size: var(--text-xs);
  font-weight: 600;
  cursor: pointer;
}

.ai-bubble-extras {
  inline-size: 100%;
  min-inline-size: 0;
  max-inline-size: 100%;
}

.ai-web-sources {
  inline-size: 100%;
  min-inline-size: 0;
  max-inline-size: 100%;
  margin-block-start: 0.65rem;
  padding: 0.6rem 0.7rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  background: var(--bg-surface);
  box-sizing: border-box;
  overflow: hidden;
}

.ai-web-sources-title {
  display: inline-flex;
  align-items: center;
  gap: 0.3rem;
  margin-block-end: 0.45rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-weight: 600;
}

.ai-web-source-list {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 0.35rem;
  margin: 0;
  padding: 0;
  list-style: none;
}

.ai-web-source-list li {
  min-inline-size: 0;
  max-inline-size: 100%;
}

.ai-web-source-link {
  display: flex;
  align-items: center;
  gap: 0.45rem;
  inline-size: 100%;
  min-inline-size: 0;
  max-inline-size: 100%;
  padding: 0.35rem 0.5rem;
  border-radius: var(--radius-sm);
  background: var(--bg-surface-muted);
  color: var(--text-primary);
  font-size: var(--text-xs);
  text-decoration: none;
  box-sizing: border-box;
  overflow: hidden;
  transition: background-color 150ms ease, color 150ms ease;
}

.ai-web-source-link:hover {
  background: color-mix(in srgb, var(--color-primary) 12%, var(--bg-surface-muted));
  color: var(--color-primary-ink);
}

.ai-web-source-domain {
  flex: none;
  max-inline-size: 7.5rem;
  padding: 0.06rem 0.38rem;
  border-radius: 4px;
  background: var(--bg-surface);
  color: var(--text-muted);
  font-family: ui-monospace, monospace;
  font-size: 0.6875rem;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-web-source-name {
  flex: 1;
  min-inline-size: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ai-web-source-arrow {
  flex: none;
  color: var(--text-muted);
}

.ai-sender-bar {
  flex: none;
  padding-block-start: 0.25rem;
  border-block-start: 1px solid var(--border-subtle);
}

@media (hover: hover) and (pointer: fine) {
  .ai-clear-btn:hover:not(:disabled) {
    border-color: var(--border-strong);
    color: var(--text-primary);
  }
}

@media (prefers-reduced-motion: reduce) {
  .ai-fab {
    transition: none;
  }
}
</style>
