<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import AdminKnowledgePanel from '../../components/admin/AdminKnowledgePanel.vue'
import {
  fetchAdminAiModels,
  getAdminAiConfig,
  getAdminAiLogs,
  rebuildAdminAiKnowledge,
  switchAdminAiProvider,
  testAdminAiConnection,
  updateAdminAiConfig
} from '../../api/ai.js'
import { formatDateTime } from '../../utils/format.js'

const API_PROTOCOL_OPTIONS = [
  { value: 'chat', label: 'OpenAI Chat（/v1/chat/completions）' },
  { value: 'responses', label: 'OpenAI Responses（/v1/responses）' },
  { value: 'anthropic', label: 'Anthropic（/v1/messages）' }
]

const ACTION_META_MAP = {
  SWITCH_PROVIDER: { label: '切换引擎', type: 'primary' },
  SWITCH_PROVIDER_CONFLICT: { label: '切换冲突回同步', type: 'warning' },
  UPDATE_CONFIG: { label: '更新参数', type: 'info' },
  REBUILD_RAG: { label: '重建知识库', type: 'success' },
  REBUILD_RAG_SUPERSEDED: { label: '旧重建跳过', type: 'warning' }
}

const SAVED_KEY_SENTINEL = '••••••••••••••••'

const route = useRoute()
const router = useRouter()

const activeTab = ref(route.query.tab === 'knowledge' ? 'knowledge' : 'config')
const knowledgeMounted = ref(activeTab.value === 'knowledge')
const knowledgePanelRef = ref(null)
const showingSavedMask = ref(false)

const loading = ref(true)
const loadFailed = ref(false)
const switching = ref(false)
const saving = ref(false)
const testingProvider = ref('')
const rebuilding = ref(false)
const fetchingProvider = ref('')
const logsLoading = ref(false)
const logsFailed = ref(false)

const config = ref(null)
// 表单版本只随整份回填更新，后台刷新、切换引擎时保留旧草稿的原始版本。
const draftVersion = ref(null)
const versionConflict = computed(() => config.value && draftVersion.value !== config.value.configVersion)
const auditLogs = ref([])
const testResult = ref(null)
const lastRebuild = ref(null)
const ragRebuildSuggested = ref(false)
const formRef = ref(null)
let configSeq = 0
let logsSeq = 0

const remoteModels = reactive({
  openai: { chat: [], embedding: [], all: [] },
  ollama: { chat: [], embedding: [], all: [] }
})

const form = reactive({
  openaiBaseUrl: '',
  openaiApiProtocol: 'chat',
  openaiApiKey: '',
  clearOpenaiApiKey: false,
  openaiModel: '',
  openaiEmbeddingModel: '',
  ollamaBaseUrl: '',
  ollamaModel: '',
  ollamaEmbeddingModel: '',
  rateLimitPerMinute: 20,
  memoryMaxMessages: 12,
  memoryTtlMinutes: 120
})

const busy = computed(() => (
  loading.value
  || switching.value
  || saving.value
  || Boolean(testingProvider.value)
  || rebuilding.value
  || Boolean(fetchingProvider.value)
))

const hasUnsavedChanges = computed(() => {
  if (!config.value) return false
  return String(form.openaiBaseUrl || '').trim() !== (config.value.openaiBaseUrl || '')
    || (form.openaiApiProtocol || 'chat') !== (config.value.openaiApiProtocol || 'chat')
    || String(form.openaiApiKey || '').trim().length > 0
    || form.clearOpenaiApiKey
    || String(form.openaiModel || '').trim() !== (config.value.openaiModel || '')
    || String(form.openaiEmbeddingModel || '').trim() !== (config.value.openaiEmbeddingModel || '')
    || String(form.ollamaBaseUrl || '').trim() !== (config.value.ollamaBaseUrl || '')
    || String(form.ollamaModel || '').trim() !== (config.value.ollamaModel || '')
    || String(form.ollamaEmbeddingModel || '').trim() !== (config.value.ollamaEmbeddingModel || '')
    || Number(form.rateLimitPerMinute) !== Number(config.value.rateLimitPerMinute ?? 20)
    || Number(form.memoryMaxMessages) !== Number(config.value.memoryMaxMessages ?? 12)
    || Number(form.memoryTtlMinutes) !== Number(config.value.memoryTtlMinutes ?? 120)
})

function formatRagModeLabel(mode) {
  if (mode === 'hybrid') return '混合向量检索'
  if (mode === 'keyword_fallback') return '关键词降级'
  return mode || '未构建'
}

const statusMetrics = computed(() => {
  if (!config.value) return []
  const isOllama = config.value.activeProvider === 'ollama'
  return [
    { label: '当前引擎', value: isOllama ? '本地 Ollama' : '在线 API' },
    { label: '当前模型', value: isOllama ? config.value.ollamaModel : config.value.openaiModel },
    { label: '检索模式', value: formatRagModeLabel(config.value.ragMode) },
    { label: '知识片段', value: Number(config.value.ragDocumentCount || 0).toLocaleString() }
  ]
})

// 默认端口与尾斜杠不影响密钥归属。保留原始路径，避免把同一网关的不同租户当成同一个接口。
function endpointId(value) {
  const text = String(value || '').trim()
  try {
    const url = new URL(text)
    const path = text.replace(/^https?:\/\/[^/]+/i, '').replace(/\/+$/, '')
    return url.origin + path
  } catch {
    return ''
  }
}

const endpointChanged = computed(() => endpointId(form.openaiBaseUrl) !== endpointId(config.value?.openaiBaseUrl))

const openaiHasDraft = computed(() => {
  if (!config.value) return false
  return String(form.openaiBaseUrl || '').trim() !== (config.value.openaiBaseUrl || '')
    || (form.openaiApiProtocol || 'chat') !== (config.value.openaiApiProtocol || 'chat')
    || String(form.openaiApiKey || '').trim().length > 0
    || form.clearOpenaiApiKey
    || String(form.openaiModel || '').trim() !== (config.value.openaiModel || '')
})

const ollamaHasDraft = computed(() => {
  if (!config.value) return false
  return String(form.ollamaBaseUrl || '').trim() !== (config.value.ollamaBaseUrl || '')
    || String(form.ollamaModel || '').trim() !== (config.value.ollamaModel || '')
})

function canShowSavedKeyMask() {
  return Boolean(config.value?.openaiConfigured)
    && !endpointChanged.value
    && !form.clearOpenaiApiKey
    && !form.openaiApiKey
}

// 后端仅返回脱敏配置状态；已保存密钥且未改动时以等宽密码圆点展示，提交与探测仍按留空（沿用已存密钥）处理。
const apiKeyDisplay = computed({
  get() {
    return showingSavedMask.value ? SAVED_KEY_SENTINEL : form.openaiApiKey
  },
  set(val) {
    const next = String(val ?? '')
    if (showingSavedMask.value) {
      showingSavedMask.value = false
      if (next.length < SAVED_KEY_SENTINEL.length && /^[•]+$/.test(next)) {
        form.openaiApiKey = ''
      } else {
        form.openaiApiKey = next.replaceAll('•', '')
      }
      return
    }
    form.openaiApiKey = next
  }
})

function handleApiKeyFocus(event) {
  if (showingSavedMask.value) {
    event?.target?.select?.()
  }
}

function handleApiKeyBlur() {
  if (!form.openaiApiKey) {
    showingSavedMask.value = canShowSavedKeyMask()
  }
}

const baseUrlPlaceholder = computed(() => {
  if (form.openaiApiProtocol === 'anthropic') return 'https://api.anthropic.com'
  return 'https://api.openai.com/v1'
})

const apiKeyPlaceholder = computed(() => {
  if (form.clearOpenaiApiKey) return '保存后将清空已存密钥'
  if (endpointChanged.value && config.value?.openaiConfigured) return '请填写新地址的密钥或勾选清空'
  return '请输入在线 API Key'
})

const testAlertType = computed(() => {
  if (!testResult.value) return 'info'
  if (testResult.value.reachable && testResult.value.modelReady) return 'success'
  if (testResult.value.reachable) return 'warning'
  return 'error'
})

const testAlertTitle = computed(() => {
  if (!testResult.value) return ''
  const name = testResult.value.provider === 'ollama' ? '本地 Ollama' : '在线 API'
  const scopeTag = testResult.value.isDraft ? '（草稿试测）' : ''
  const latency = testResult.value.latencyMs > 0 ? `（${testResult.value.latencyMs} ms）` : ''
  return `${name}${scopeTag}：${testResult.value.message}${latency}`
})

const rebuildAlertTitle = computed(() => {
  if (!lastRebuild.value) return ''
  const { documentCount, articleCount, durationMs, ragMode, status } = lastRebuild.value
  if (status === 'SUPERSEDED') {
    return '已有更新的知识库索引生效，本次旧构建结果已跳过发布'
  }
  const parts = [`知识库已重建：${Number(documentCount || 0).toLocaleString()} 条片段`]
  if (articleCount != null) parts.push(`收录 ${articleCount} 篇评测`)
  if (ragMode) parts.push(formatRagModeLabel(ragMode))
  if (durationMs > 0) parts.push(`耗时 ${durationMs} ms`)
  return parts.join(' · ')
})

// 与后端 validateHttpUrl 口径一致，提前在表单层拦截非 http(s) 地址与空白字符。
function validateHttpUrl(_rule, value, callback) {
  const text = typeof value === 'string' ? value.trim() : ''
  if (!text) {
    callback(new Error('地址不能为空'))
    return
  }
  if (/[\s\\?#]/.test(text) || text.length > 255 || !/^https?:\/\/[^/]/i.test(text)) {
    callback(new Error('请填写有效的 HTTP(S) 服务地址，不含查询参数或片段'))
    return
  }
  try {
    const parsed = new URL(text)
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      callback(new Error('仅支持 http 或 https 协议'))
      return
    }
    if (!parsed.hostname || parsed.port === '0') {
      callback(new Error('请输入有效的主机名'))
      return
    }
    if (parsed.username || parsed.password || /^https?:\/\/[^/]*@/i.test(text)) {
      callback(new Error('地址不允许内嵌账号密码'))
      return
    }
    callback()
  } catch {
    callback(new Error('请输入合法的 http 或 https 地址'))
  }
}

const rules = {
  openaiApiKey: [
    { max: 256, message: 'API Key 不能超过 256 个字符', trigger: 'blur' },
    {
      validator(_rule, value, callback) {
        if (endpointChanged.value && config.value?.openaiConfigured && !form.clearOpenaiApiKey && !value?.trim()) {
          return callback(new Error('更换地址后请填写新密钥或勾选清空'))
        }
        callback()
      },
      trigger: ['blur', 'change']
    }
  ],
  openaiBaseUrl: [
    { required: true, message: '在线接口地址不能为空', trigger: 'blur' },
    { validator: validateHttpUrl, trigger: 'blur' }
  ],
  openaiModel: [
    { required: true, message: '在线对话模型不能为空', trigger: ['change', 'blur'] },
    { max: 120, message: '模型名称不能超过 120 个字符', trigger: ['change', 'blur'] }
  ],
  openaiEmbeddingModel: [
    { max: 120, message: '向量模型名称不能超过 120 个字符', trigger: ['change', 'blur'] }
  ],
  ollamaBaseUrl: [
    { required: true, message: '本地 Ollama 地址不能为空', trigger: 'blur' },
    { validator: validateHttpUrl, trigger: 'blur' }
  ],
  ollamaModel: [
    { required: true, message: '本地 Ollama 对话模型不能为空', trigger: ['change', 'blur'] },
    { max: 120, message: '模型名称不能超过 120 个字符', trigger: ['change', 'blur'] }
  ],
  ollamaEmbeddingModel: [
    { max: 120, message: '向量模型名称不能超过 120 个字符', trigger: ['change', 'blur'] }
  ],
  rateLimitPerMinute: [
    { required: true, type: 'number', min: 1, max: 300, message: '范围 1 ~ 300', trigger: 'change' }
  ],
  memoryMaxMessages: [
    { required: true, type: 'number', min: 2, max: 40, message: '范围 2 ~ 40', trigger: 'change' }
  ],
  memoryTtlMinutes: [
    { required: true, type: 'number', min: 5, max: 1440, message: '范围 5 ~ 1440', trigger: 'change' }
  ]
}

// 同步路由参数与页内标签，切换时保留配置草稿不丢失。
watch(() => route.query.tab, (tab) => {
  const next = tab === 'knowledge' ? 'knowledge' : 'config'
  if (activeTab.value !== next) {
    activeTab.value = next
  }
})

watch(activeTab, (tab) => {
  if (tab === 'knowledge') {
    knowledgeMounted.value = true
  }
  const currentQueryTab = route.query.tab === 'knowledge' ? 'knowledge' : 'config'
  if (currentQueryTab !== tab) {
    router.replace({ query: tab === 'knowledge' ? { ...route.query, tab: 'knowledge' } : {} }).catch(() => {})
  }
})

function handleKnowledgeChanged() {
  loadConfig()
  loadAuditLogs()
}

// 勾选清空密钥时同步清空新密钥输入，防止触发前后端互斥校验冲突。
watch(() => form.clearOpenaiApiKey, (checked) => {
  if (checked) {
    form.openaiApiKey = ''
  }
  showingSavedMask.value = canShowSavedKeyMask()
  formRef.value?.clearValidate('openaiApiKey')
})

// 临时输入的密钥也只供当前地址使用。
watch(() => endpointId(form.openaiBaseUrl), () => {
  form.openaiApiKey = ''
  showingSavedMask.value = canShowSavedKeyMask()
  formRef.value?.clearValidate('openaiApiKey')
})

function formatActionMeta(action) {
  return ACTION_META_MAP[action] || { label: action || '系统变更', type: 'info' }
}

function syncFormFromConfig(data) {
  if (!data) return
  draftVersion.value = data.configVersion
  form.openaiBaseUrl = data.openaiBaseUrl || ''
  form.openaiApiProtocol = data.openaiApiProtocol || 'chat'
  form.openaiApiKey = ''
  form.clearOpenaiApiKey = false
  showingSavedMask.value = Boolean(data.openaiConfigured)
  form.openaiModel = data.openaiModel || ''
  form.openaiEmbeddingModel = data.openaiEmbeddingModel || ''
  form.ollamaBaseUrl = data.ollamaBaseUrl || ''
  form.ollamaModel = data.ollamaModel || ''
  form.ollamaEmbeddingModel = data.ollamaEmbeddingModel || ''
  form.rateLimitPerMinute = Number(data.rateLimitPerMinute ?? 20)
  form.memoryMaxMessages = Number(data.memoryMaxMessages ?? 12)
  form.memoryTtlMinutes = Number(data.memoryTtlMinutes ?? 120)
}

async function loadConfig() {
  const seq = ++configSeq
  loading.value = true
  try {
    const data = await getAdminAiConfig()
    if (seq !== configSeq) return
    const keepDraft = hasUnsavedChanges.value
    config.value = data
    if (!keepDraft) syncFormFromConfig(data)
    loadFailed.value = false
  } catch {
    if (seq !== configSeq) return
    loadFailed.value = !config.value
  }
  if (seq === configSeq) loading.value = false
}

async function loadAuditLogs() {
  const seq = ++logsSeq
  logsLoading.value = true
  try {
    const list = await getAdminAiLogs(10)
    if (seq !== logsSeq) return
    auditLogs.value = Array.isArray(list) ? list : []
    logsFailed.value = false
  } catch {
    if (seq !== logsSeq) return
    logsFailed.value = true
  }
  if (seq === logsSeq) logsLoading.value = false
}

async function handleSwitchProvider(provider) {
  if (busy.value || config.value?.activeProvider === provider) return
  if (hasUnsavedChanges.value) {
    const confirmed = await ElMessageBox.confirm(
      '当前表单存在未保存修改，切换引擎不会自动保存草稿，是否仍继续切换？',
      '确认切换引擎',
      { confirmButtonText: '继续切换', cancelButtonText: '取消', type: 'warning' }
    ).then(() => true, () => false)
    if (!confirmed) return
  }
  const seq = ++configSeq
  switching.value = true
  try {
    const updated = await switchAdminAiProvider(provider)
    if (seq !== configSeq) return
    const keepDraft = hasUnsavedChanges.value
    config.value = updated
    if (!keepDraft) syncFormFromConfig(updated)
    testResult.value = null
    if (updated?.syncStatus === 'CONFLICT') {
      ElMessage.warning('检测到并发引擎切换，已同步当前生效引擎')
    } else if (updated?.syncStatus === 'PENDING_SYNC') {
      ElMessage.warning('引擎已在当前节点生效，待同步至 Redis')
    } else {
      ElMessage.success(updated?.activeProvider === 'ollama' ? '已切换至本地 Ollama 引擎' : '已切换至在线 API 引擎')
    }
    loadAuditLogs()
    knowledgePanelRef.value?.loadSummary()
  } finally {
    switching.value = false
  }
}

async function handleSaveConfig() {
  if (busy.value || !formRef.value || versionConflict.value) return
  if (!Number.isSafeInteger(draftVersion.value) || draftVersion.value < 0) {
    ElMessage.warning('未取得配置版本，请重新加载')
    return
  }
  if (!await formRef.value.validate().catch(() => false)) return
  // 清空线上 API Key 属于高危操作，保存前要求管理员显式二次确认。
  if (form.clearOpenaiApiKey && config.value?.openaiConfigured) {
    const confirmed = await ElMessageBox.confirm(
      '确认清空已保存的在线 API Key？清空后若当前使用在线引擎，AI 助手将无法调用云端模型。',
      '确认清空密钥',
      { confirmButtonText: '确认清空并保存', cancelButtonText: '取消', type: 'warning' }
    ).then(() => true, () => false)
    if (!confirmed) return
  }

  const prevOpenaiEmbed = String(config.value?.openaiEmbeddingModel || '').trim()
  const prevOllamaEmbed = String(config.value?.ollamaEmbeddingModel || '').trim()
  const nextOpenaiEmbed = String(form.openaiEmbeddingModel || '').trim()
  const nextOllamaEmbed = String(form.ollamaEmbeddingModel || '').trim()
  const embeddingChanged = prevOpenaiEmbed !== nextOpenaiEmbed || prevOllamaEmbed !== nextOllamaEmbed

  const seq = ++configSeq
  saving.value = true
  try {
    const updated = await updateAdminAiConfig({
      configVersion: draftVersion.value,
      openaiBaseUrl: String(form.openaiBaseUrl || '').trim(),
      openaiApiProtocol: form.openaiApiProtocol || 'chat',
      openaiApiKey: form.clearOpenaiApiKey ? '' : String(form.openaiApiKey || '').trim(),
      clearOpenaiApiKey: form.clearOpenaiApiKey,
      openaiModel: String(form.openaiModel || '').trim(),
      openaiEmbeddingModel: nextOpenaiEmbed,
      ollamaBaseUrl: String(form.ollamaBaseUrl || '').trim(),
      ollamaModel: String(form.ollamaModel || '').trim(),
      ollamaEmbeddingModel: nextOllamaEmbed,
      rateLimitPerMinute: Number(form.rateLimitPerMinute),
      memoryMaxMessages: Number(form.memoryMaxMessages),
      memoryTtlMinutes: Number(form.memoryTtlMinutes)
    })
    if (seq !== configSeq) return
    config.value = updated
    syncFormFromConfig(updated)
    testResult.value = null
    if (embeddingChanged) {
      ragRebuildSuggested.value = true
    }
    ElMessage.success('AI 运行参数已保存并实时生效')
    loadAuditLogs()
    knowledgePanelRef.value?.loadSummary()
  } catch (error) {
    // 冲突只刷新服务端快照，不能给旧输入套上新版本自动重试。
    if (seq === configSeq && error.response?.status === 409) await loadConfig()
  } finally {
    saving.value = false
  }
}

async function handleResetForm() {
  if (!config.value) return
  if (versionConflict.value && hasUnsavedChanges.value) {
    const confirmed = await ElMessageBox.confirm('当前输入将被最新配置替换，未保存的密钥也会清空。', '采用最新配置', {
      confirmButtonText: '采用最新配置', cancelButtonText: '保留草稿', type: 'warning'
    }).then(() => true, () => false)
    if (!confirmed) return
  }
  syncFormFromConfig(config.value)
  formRef.value?.clearValidate()
}

// 双引擎独立连通性测试：允许直接使用当前表单未保存的草稿参数试测，确认可用后再保存或切换。
async function handleTestProvider(provider) {
  if (busy.value || !config.value) return
  const fieldsToValidate = provider === 'ollama'
    ? ['ollamaBaseUrl', 'ollamaModel']
    : ['openaiBaseUrl', 'openaiApiKey', 'openaiModel']
  if (formRef.value && !await formRef.value.validateField(fieldsToValidate).then(() => true, () => false)) return
  if (provider === 'openai' && !form.openaiApiKey.trim()
      && (form.clearOpenaiApiKey || endpointChanged.value || !config.value.openaiConfigured)) {
    ElMessage.warning('请填写当前在线接口的 API Key 后再测试连通性')
    return
  }

  const isDraft = provider === 'ollama' ? ollamaHasDraft.value : openaiHasDraft.value
  const payload = provider === 'ollama'
    ? {
        provider: 'ollama',
        baseUrl: String(form.ollamaBaseUrl || '').trim(),
        model: String(form.ollamaModel || '').trim()
      }
    : {
        provider: 'openai',
        baseUrl: String(form.openaiBaseUrl || '').trim(),
        apiProtocol: form.openaiApiProtocol || 'chat',
        apiKey: form.clearOpenaiApiKey ? '' : String(form.openaiApiKey || '').trim(),
        clearOpenaiApiKey: form.clearOpenaiApiKey,
        model: String(form.openaiModel || '').trim()
      }

  testingProvider.value = provider
  try {
    const res = await testAdminAiConnection(payload)
    testResult.value = res ? { ...res, isDraft } : null
  } finally {
    testingProvider.value = ''
  }
}

// 即时拉取云端或本地可用模型；直接使用当前表单里的地址与密钥（不落库），便于先选模型再统一保存。
async function handleFetchModels(provider) {
  if (busy.value) return
  const baseUrlField = provider === 'ollama' ? 'ollamaBaseUrl' : 'openaiBaseUrl'
  if (formRef.value && !await formRef.value.validateField(provider === 'ollama' ? baseUrlField : [baseUrlField, 'openaiApiKey']).then(() => true, () => false)) return
  if (provider === 'openai' && !form.openaiApiKey.trim()
      && (form.clearOpenaiApiKey || endpointChanged.value || !config.value?.openaiConfigured)) {
    ElMessage.warning('请填写当前在线接口的 API Key 后再获取模型')
    return
  }
  fetchingProvider.value = provider
  try {
    const payload = provider === 'ollama'
      ? { provider: 'ollama', baseUrl: form.ollamaBaseUrl.trim() }
      : {
          provider: 'openai',
          baseUrl: form.openaiBaseUrl.trim(),
          apiProtocol: form.openaiApiProtocol || 'chat',
          apiKey: form.clearOpenaiApiKey ? '' : form.openaiApiKey.trim(),
          clearOpenaiApiKey: form.clearOpenaiApiKey
        }
    const result = await fetchAdminAiModels(payload)
    remoteModels[provider] = {
      chat: Array.isArray(result?.chatModels) ? result.chatModels : [],
      embedding: Array.isArray(result?.embeddingModels) ? result.embeddingModels : [],
      all: Array.isArray(result?.allModels) ? result.allModels : []
    }
    const count = remoteModels[provider].all.length
    if (count > 0) {
      const latency = result?.latencyMs > 0 ? `（${result.latencyMs} ms）` : ''
      ElMessage.success(`${result.message}${latency}`)
    } else {
      ElMessage.warning(result?.message || '未获取到可用模型，请手动输入')
    }
  } finally {
    fetchingProvider.value = ''
  }
}

// 组装分组下拉选项：优先展示匹配类型的云端/本地模型，并保留当前值以便未拉取前也能正常回显。
function buildSelectGroups(provider, kind, currentValue) {
  const bucket = remoteModels[provider]
  const groups = []
  const seen = new Set()
  const primary = kind === 'embedding' ? (bucket?.embedding || []) : (bucket?.chat || [])
  const primaryLabel = kind === 'embedding' ? '向量模型' : '对话模型'
  if (primary.length) {
    primary.forEach((id) => seen.add(id))
    groups.push({ label: primaryLabel, options: primary })
  }
  const others = (bucket?.all || []).filter((id) => !seen.has(id))
  if (others.length) {
    others.forEach((id) => seen.add(id))
    groups.push({ label: '其他模型', options: others })
  }
  const current = String(currentValue || '').trim()
  if (current && !seen.has(current)) {
    groups.unshift({ label: '当前配置', options: [current] })
  }
  return groups
}

const openaiChatGroups = computed(() => buildSelectGroups('openai', 'chat', form.openaiModel))
const openaiEmbeddingGroups = computed(() => buildSelectGroups('openai', 'embedding', form.openaiEmbeddingModel))
const ollamaChatGroups = computed(() => buildSelectGroups('ollama', 'chat', form.ollamaModel))
const ollamaEmbeddingGroups = computed(() => buildSelectGroups('ollama', 'embedding', form.ollamaEmbeddingModel))

async function handleRebuildRag(skipConfirm = false) {
  if (busy.value) return
  if (!skipConfirm) {
    const confirmed = await ElMessageBox.confirm(
      '重建知识库将扫描全站设备与已发布评测并刷新检索索引，耗时可能持续数十秒，确认继续？',
      '确认重建知识库',
      { confirmButtonText: '开始重建', cancelButtonText: '取消', type: 'info' }
    ).then(() => true, () => false)
    if (!confirmed) return
  }
  rebuilding.value = true
  try {
    const result = await rebuildAdminAiKnowledge()
    lastRebuild.value = result || null
    if (result?.published === false || result?.status === 'SUPERSEDED') {
      ElMessage.warning('已有更新的知识库索引生效，本次旧构建结果已跳过')
    } else {
      ragRebuildSuggested.value = false
      ElMessage.success(`知识库已重建（${result?.documentCount || 0} 条片段）`)
    }
    await Promise.allSettled([loadConfig(), loadAuditLogs()])
    knowledgePanelRef.value?.loadSummary()
  } finally {
    rebuilding.value = false
  }
}

function handleBeforeUnload(event) {
  if (!hasUnsavedChanges.value) return
  event.preventDefault()
  event.returnValue = ''
}

// 存在未保存参数草稿时拦截站内路由跳转，防止误触侧栏菜单丢失配置。
onBeforeRouteLeave(() => {
  if (!hasUnsavedChanges.value || saving.value) return true
  return ElMessageBox.confirm(
    '当前页面有未保存的 AI 配置修改，离开将丢失草稿，确认离开？',
    '未保存的修改',
    { confirmButtonText: '放弃修改并离开', cancelButtonText: '留在本页', type: 'warning' }
  ).then(() => true, () => false)
})

onMounted(() => {
  window.addEventListener('beforeunload', handleBeforeUnload)
  loadConfig()
  loadAuditLogs()
})

onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', handleBeforeUnload)
})
</script>

<template>
  <div class="admin-ai-page">
    <nav class="ai-tabs-bar" aria-label="AI 管理功能分区">
      <el-tabs v-model="activeTab" class="ai-view-tabs">
        <el-tab-pane label="引擎与配置" name="config" />
        <el-tab-pane label="知识库管理" name="knowledge" />
      </el-tabs>
    </nav>

    <div v-show="activeTab === 'config'" class="ai-tab-section" v-loading="loading">
      <p v-if="loadFailed" class="error-banner" role="alert">
        AI 配置加载失败
        <button type="button" class="secondary-action" @click="loadConfig">重新加载</button>
      </p>

      <template v-else-if="config">
      <section class="panel surface-panel" aria-labelledby="ai-status-title">
        <div class="panel-heading">
          <div class="heading-inline">
            <h2 id="ai-status-title">AI 引擎状态</h2>
            <el-tag
              v-if="config.syncStatus === 'PENDING_SYNC'"
              type="warning"
              size="small"
              effect="plain"
            >待同步至 Redis</el-tag>
          </div>
          <div class="panel-actions">
            <div class="segmented-control" role="group" aria-label="切换 AI 模型引擎">
              <button
                type="button"
                class="segmented-btn"
                :class="{ 'is-active': config.activeProvider === 'openai' }"
                :disabled="busy"
                @click="handleSwitchProvider('openai')"
              >在线 API</button>
              <button
                type="button"
                class="segmented-btn"
                :class="{ 'is-active': config.activeProvider === 'ollama' }"
                :disabled="busy"
                @click="handleSwitchProvider('ollama')"
              >本地 Ollama</button>
            </div>
            <button
              type="button"
              class="secondary-action"
              :disabled="busy"
              @click="handleRebuildRag(false)"
            >{{ rebuilding ? '重建中' : '重建知识库' }}</button>
          </div>
        </div>

        <dl class="metric-strip">
          <div v-for="item in statusMetrics" :key="item.label">
            <dt>{{ item.label }}</dt>
            <dd>{{ item.value }}</dd>
          </div>
        </dl>

        <div v-if="ragRebuildSuggested" class="inline-notice is-warning" role="status">
          <span>向量模型配置已变更，建议立即重建知识库以匹配新向量空间</span>
          <button
            type="button"
            class="secondary-action compact-action"
            :disabled="busy"
            @click="handleRebuildRag(true)"
          >{{ rebuilding ? '重建中' : '立即重建' }}</button>
        </div>

        <el-alert
          v-if="testResult"
          class="status-alert"
          :type="testAlertType"
          :title="testAlertTitle"
          show-icon
          closable
          @close="testResult = null"
        />

        <el-alert
          v-if="lastRebuild"
          class="status-alert"
          :type="lastRebuild.status === 'SUPERSEDED' ? 'warning' : 'success'"
          :title="rebuildAlertTitle"
          show-icon
          closable
          @close="lastRebuild = null"
        />

        <div class="status-meta">
          <span>知识库更新时间：{{ config.ragUpdatedAt ? formatDateTime(config.ragUpdatedAt) : '尚未构建' }}</span>
          <span>参数更新时间：{{ config.configUpdatedAt ? formatDateTime(config.configUpdatedAt) : '使用环境默认值' }}</span>
        </div>
      </section>

      <section class="panel surface-panel" aria-labelledby="ai-form-title">
        <div class="panel-heading">
          <h2 id="ai-form-title">运行参数配置</h2>
          <el-tag v-if="hasUnsavedChanges" type="warning" size="small" effect="plain">有未保存修改</el-tag>
        </div>

        <el-form
          ref="formRef"
          :model="form"
          :rules="rules"
          :disabled="saving"
          label-position="top"
          class="config-form"
          novalidate
          @submit.prevent="handleSaveConfig"
        >
          <section
            class="config-group engine-group"
            :class="config.activeProvider === 'openai' ? 'is-active-group' : 'is-standby-group'"
            aria-labelledby="group-openai-title"
          >
            <div class="group-header">
              <div class="heading-inline">
                <h3 id="group-openai-title">在线 API</h3>
                <span v-if="config.activeProvider === 'openai'" class="engine-badge is-live">生效中</span>
                <span v-else class="engine-badge">备用</span>
              </div>
              <div class="group-actions">
                <el-tag v-if="remoteModels.openai.all.length" size="small" effect="plain">
                  已获取 {{ remoteModels.openai.all.length }} 个
                </el-tag>
                <button
                  type="button"
                  class="secondary-action compact-action"
                  :disabled="busy"
                  @click="handleFetchModels('openai')"
                >{{ fetchingProvider === 'openai' ? '获取中' : '获取云端模型' }}</button>
                <button
                  type="button"
                  class="secondary-action compact-action"
                  :disabled="busy"
                  @click="handleTestProvider('openai')"
                >{{ testingProvider === 'openai' ? '检测中' : '测试连通性' }}</button>
              </div>
            </div>

            <div class="field-grid">
              <el-form-item label="接口协议" prop="openaiApiProtocol">
                <el-select v-model="form.openaiApiProtocol" :disabled="busy">
                  <el-option
                    v-for="opt in API_PROTOCOL_OPTIONS"
                    :key="opt.value"
                    :value="opt.value"
                    :label="opt.label"
                  />
                </el-select>
              </el-form-item>

              <el-form-item label="接口地址（Base URL）" prop="openaiBaseUrl">
                <el-input v-model="form.openaiBaseUrl" :placeholder="baseUrlPlaceholder" clearable />
              </el-form-item>

              <el-form-item label="API Key" prop="openaiApiKey" class="span-full">
                <div class="key-field">
                  <el-input
                    v-model="apiKeyDisplay"
                    type="password"
                    :show-password="!showingSavedMask"
                    autocomplete="new-password"
                    :disabled="form.clearOpenaiApiKey"
                    :placeholder="apiKeyPlaceholder"
                    @focus="handleApiKeyFocus"
                    @blur="handleApiKeyBlur"
                  />
                  <el-checkbox v-model="form.clearOpenaiApiKey">清空已保存密钥</el-checkbox>
                </div>
              </el-form-item>

              <el-form-item label="对话模型" prop="openaiModel">
                <el-select
                  v-model="form.openaiModel"
                  class="model-select"
                  filterable
                  allow-create
                  default-first-option
                  clearable
                  value-on-clear=""
                  :reserve-keyword="false"
                  :loading="fetchingProvider === 'openai'"
                  placeholder="请选择或输入对话模型"
                  no-data-text="请先点击「获取云端模型」或直接输入"
                  no-match-text="无匹配项，按回车使用输入名称"
                >
                  <el-option-group v-for="group in openaiChatGroups" :key="group.label" :label="group.label">
                    <el-option v-for="modelId in group.options" :key="modelId" :label="modelId" :value="modelId" />
                  </el-option-group>
                </el-select>
              </el-form-item>

              <el-form-item label="向量模型" prop="openaiEmbeddingModel">
                <el-select
                  v-model="form.openaiEmbeddingModel"
                  class="model-select"
                  filterable
                  allow-create
                  default-first-option
                  clearable
                  value-on-clear=""
                  :reserve-keyword="false"
                  :loading="fetchingProvider === 'openai'"
                  placeholder="留空则降级关键词检索"
                  no-data-text="请先点击「获取云端模型」或直接输入"
                  no-match-text="无匹配项，按回车使用输入名称"
                >
                  <el-option-group v-for="group in openaiEmbeddingGroups" :key="group.label" :label="group.label">
                    <el-option v-for="modelId in group.options" :key="modelId" :label="modelId" :value="modelId" />
                  </el-option-group>
                </el-select>
              </el-form-item>
            </div>
          </section>

          <section
            class="config-group engine-group"
            :class="config.activeProvider === 'ollama' ? 'is-active-group' : 'is-standby-group'"
            aria-labelledby="group-ollama-title"
          >
            <div class="group-header">
              <div class="heading-inline">
                <h3 id="group-ollama-title">本地 Ollama</h3>
                <span v-if="config.activeProvider === 'ollama'" class="engine-badge is-live">生效中</span>
                <span v-else class="engine-badge">备用</span>
              </div>
              <div class="group-actions">
                <el-tag v-if="remoteModels.ollama.all.length" size="small" effect="plain">
                  已获取 {{ remoteModels.ollama.all.length }} 个
                </el-tag>
                <button
                  type="button"
                  class="secondary-action compact-action"
                  :disabled="busy"
                  @click="handleFetchModels('ollama')"
                >{{ fetchingProvider === 'ollama' ? '获取中' : '获取本地模型' }}</button>
                <button
                  type="button"
                  class="secondary-action compact-action"
                  :disabled="busy"
                  @click="handleTestProvider('ollama')"
                >{{ testingProvider === 'ollama' ? '检测中' : '测试连通性' }}</button>
              </div>
            </div>
            <div class="field-grid">
              <el-form-item label="服务地址（Base URL）" prop="ollamaBaseUrl">
                <el-input v-model="form.ollamaBaseUrl" placeholder="http://localhost:11434" clearable />
              </el-form-item>

              <el-form-item label="对话模型" prop="ollamaModel">
                <el-select
                  v-model="form.ollamaModel"
                  class="model-select"
                  filterable
                  allow-create
                  default-first-option
                  clearable
                  value-on-clear=""
                  :reserve-keyword="false"
                  :loading="fetchingProvider === 'ollama'"
                  placeholder="请选择或输入本地对话模型"
                  no-data-text="请先点击「获取本地模型」或直接输入"
                  no-match-text="无匹配项，按回车使用输入名称"
                >
                  <el-option-group v-for="group in ollamaChatGroups" :key="group.label" :label="group.label">
                    <el-option v-for="modelId in group.options" :key="modelId" :label="modelId" :value="modelId" />
                  </el-option-group>
                </el-select>
              </el-form-item>

              <el-form-item label="向量模型" prop="ollamaEmbeddingModel">
                <el-select
                  v-model="form.ollamaEmbeddingModel"
                  class="model-select"
                  filterable
                  allow-create
                  default-first-option
                  clearable
                  value-on-clear=""
                  :reserve-keyword="false"
                  :loading="fetchingProvider === 'ollama'"
                  placeholder="留空则降级关键词检索"
                  no-data-text="请先点击「获取本地模型」或直接输入"
                  no-match-text="无匹配项，按回车使用输入名称"
                >
                  <el-option-group v-for="group in ollamaEmbeddingGroups" :key="group.label" :label="group.label">
                    <el-option v-for="modelId in group.options" :key="modelId" :label="modelId" :value="modelId" />
                  </el-option-group>
                </el-select>
              </el-form-item>
            </div>
          </section>

          <section class="config-group" aria-labelledby="group-limit-title">
            <div class="group-header">
              <h3 id="group-limit-title">限流与对话记忆</h3>
            </div>
            <div class="field-grid is-three">
              <el-form-item label="每分钟限流次数" prop="rateLimitPerMinute">
                <el-input-number v-model="form.rateLimitPerMinute" :min="1" :max="300" :step="1" controls-position="right" />
              </el-form-item>

              <el-form-item label="记忆保留条数" prop="memoryMaxMessages">
                <el-input-number v-model="form.memoryMaxMessages" :min="2" :max="40" :step="2" controls-position="right" />
              </el-form-item>

              <el-form-item label="记忆有效期（分钟）" prop="memoryTtlMinutes">
                <el-input-number v-model="form.memoryTtlMinutes" :min="5" :max="1440" :step="5" controls-position="right" />
              </el-form-item>
            </div>
          </section>

          <div class="form-footer" :class="{ 'is-sticky': hasUnsavedChanges }">
            <div class="footer-actions">
              <button type="submit" class="primary-action" :disabled="busy || versionConflict">
                {{ saving ? '保存中' : '保存配置' }}
              </button>
              <button type="button" class="secondary-action" :disabled="busy || (!hasUnsavedChanges && !versionConflict)" @click="handleResetForm">
                {{ versionConflict ? '采用最新配置' : '重置修改' }}
              </button>
            </div>
            <span v-if="versionConflict" role="alert" class="unsaved-hint">配置已更新，已保留当前输入</span>
            <span v-else-if="hasUnsavedChanges" class="unsaved-hint">存在未保存修改</span>
          </div>
        </el-form>
      </section>

      <section class="panel surface-panel" aria-labelledby="ai-logs-title">
        <div class="panel-heading">
          <h2 id="ai-logs-title">最近变更记录</h2>
          <button
            type="button"
            class="secondary-action compact-action"
            :disabled="logsLoading"
            @click="loadAuditLogs"
          >{{ logsLoading ? '刷新中' : '刷新记录' }}</button>
        </div>

        <p v-if="logsFailed" class="logs-empty" role="alert">变更记录加载失败</p>
        <p v-else-if="!logsLoading && !auditLogs.length" class="logs-empty">暂无 AI 管理操作记录</p>

        <ol v-else class="audit-list" v-loading="logsLoading">
          <li v-for="log in auditLogs" :key="log.logId" class="audit-row">
            <div class="audit-main">
              <el-tag :type="formatActionMeta(log.action).type" size="small" effect="plain">
                {{ formatActionMeta(log.action).label }}
              </el-tag>
              <span class="audit-reason">{{ log.reason || '无变更备注' }}</span>
            </div>
            <div class="audit-meta">
              <span>{{ log.operatorNickname || '管理员' }}</span>
              <time v-if="log.createdAt">{{ formatDateTime(log.createdAt) }}</time>
            </div>
          </li>
        </ol>
      </section>
      </template>
    </div>

    <AdminKnowledgePanel
      v-if="knowledgeMounted"
      v-show="activeTab === 'knowledge'"
      ref="knowledgePanelRef"
      @changed="handleKnowledgeChanged"
    />
  </div>
</template>

<style scoped>
.admin-ai-page {
  display: grid;
  gap: 1rem;
  min-inline-size: 0;
}

.ai-tabs-bar {
  padding-inline: 0.25rem;
}

.ai-view-tabs :deep(.el-tabs__header) {
  margin: 0;
}

.ai-view-tabs :deep(.el-tabs__item) {
  font-size: var(--text-sm);
  font-weight: 600;
}

.ai-tab-section {
  display: grid;
  gap: 1rem;
  min-inline-size: 0;
}

.error-banner {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  margin: 0;
  color: var(--color-danger);
}

.panel {
  padding: 1.25rem;
}

.panel-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
}

.heading-inline {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
}

.panel-heading h2 {
  margin: 0;
  color: var(--text-primary);
  font-size: 1rem;
  font-weight: 700;
  letter-spacing: 0;
}

.panel-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

/* 4 项单层细线指标横带：新增 RAG 检索模式直观透出。 */
.metric-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  margin: 1rem 0 0;
  padding-block: 0.875rem;
  border-block: 1px solid var(--border-subtle);
}

.metric-strip div {
  min-inline-size: 0;
  padding-inline: 1rem;
}

.metric-strip div:first-child {
  padding-inline-start: 0;
}

.metric-strip div + div {
  border-inline-start: 1px solid var(--border-subtle);
}

.metric-strip dt {
  color: var(--text-muted);
  font-size: var(--text-xs);
}

.metric-strip dd {
  margin: 0.3rem 0 0;
  color: var(--text-primary);
  font-size: 1rem;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  overflow-wrap: break-word;
}

.inline-notice {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  margin-block-start: 0.875rem;
  padding: 0.65rem 0.875rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  font-size: var(--text-xs);
  font-weight: 500;
}

.inline-notice.is-warning {
  border-color: color-mix(in srgb, var(--color-warning) 35%, var(--border-subtle));
  background: var(--adm-warning-soft, rgb(161 92 7 / 10%));
  color: var(--color-warning);
}

.status-alert {
  margin-block-start: 0.875rem;
}

.status-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem 1.75rem;
  margin-block-start: 0.875rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
}

.config-form {
  display: grid;
  gap: 0.875rem;
  margin-block-start: 1rem;
}

.config-group {
  margin: 0;
  padding: 1rem 0 0.25rem;
  border-block-start: 1px solid var(--border-subtle);
}

/* 双引擎同页平铺主次区分：激活引擎使用微强调浅底与边框，备用引擎保持退让。 */
.engine-group {
  padding: 1rem 1.125rem 0.375rem;
  border: 1px solid var(--border-subtle);
  border-radius: var(--radius-md);
  transition: border-color 180ms ease, background-color 180ms ease, opacity 180ms ease;
}

.engine-group.is-active-group {
  border-color: color-mix(in srgb, var(--color-primary) 42%, var(--border-color));
  background: color-mix(in srgb, var(--color-primary-soft) 42%, var(--bg-surface));
}

.engine-group.is-standby-group {
  background: color-mix(in srgb, var(--bg-surface-muted) 45%, var(--bg-surface));
}

.engine-badge {
  display: inline-flex;
  align-items: center;
  padding: 0.1rem 0.5rem;
  border-radius: 999px;
  border: 1px solid var(--border-color);
  color: var(--text-muted);
  font-size: 0.75rem;
  font-weight: 600;
  line-height: 1.4;
}

.engine-badge.is-live {
  border-color: color-mix(in srgb, var(--color-success) 38%, transparent);
  background: var(--adm-success-soft, rgb(22 121 74 / 10%));
  color: var(--color-success);
}

.group-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  margin-block-end: 0.75rem;
}

.group-header h3 {
  margin: 0;
  color: var(--text-primary);
  font-size: var(--text-sm);
  font-weight: 700;
  letter-spacing: 0;
}

.group-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.compact-action {
  min-block-size: 2rem;
  padding: 0 0.7rem;
  font-size: var(--text-xs);
}

.field-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 0.25rem 1.25rem;
}

.field-grid .span-full {
  grid-column: 1 / -1;
}

.field-grid.is-three {
  grid-template-columns: repeat(3, minmax(0, 1fr));
}

.key-field {
  display: grid;
  gap: 0.375rem;
  inline-size: 100%;
}

.field-grid :deep(.el-input-number),
.field-grid :deep(.el-select) {
  inline-size: 100%;
}

.form-footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  padding-block-start: 1rem;
  border-block-start: 1px solid var(--border-subtle);
}

/* 有未保存草稿时吸底常驻，避免长表单来回滚找保存按钮。 */
.form-footer.is-sticky {
  position: sticky;
  inset-block-end: 0;
  z-index: 12;
  margin-inline: -1.25rem;
  margin-block-end: -1.25rem;
  padding: 0.875rem 1.25rem;
  border-block-start: 1px solid var(--border-color);
  background: color-mix(in srgb, var(--bg-surface) 92%, transparent);
  backdrop-filter: blur(10px);
  -webkit-backdrop-filter: blur(10px);
  box-shadow: 0 -6px 18px rgb(0 0 0 / 6%);
}

.footer-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.625rem;
}

.unsaved-hint {
  color: var(--color-warning);
  font-size: var(--text-xs);
  font-weight: 600;
}

.logs-empty {
  margin: 1rem 0 0;
  color: var(--text-muted);
  font-size: var(--text-sm);
}

.audit-list {
  list-style: none;
  margin: 0.875rem 0 0;
  padding: 0;
  border-block-start: 1px solid var(--border-subtle);
}

.audit-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem 1rem;
  padding-block: 0.7rem;
  border-block-end: 1px solid var(--border-subtle);
}

.audit-main {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.6rem;
  min-inline-size: 0;
  flex: 1 1 20rem;
}

.audit-reason {
  color: var(--text-primary);
  font-size: var(--text-sm);
  overflow-wrap: anywhere;
}

.audit-meta {
  display: inline-flex;
  align-items: center;
  gap: 0.85rem;
  color: var(--text-muted);
  font-size: var(--text-xs);
  font-variant-numeric: tabular-nums;
  flex: none;
}

.admin-ai-page button:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

@media (max-width: 64rem) {
  .metric-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    row-gap: 0.875rem;
  }

  .metric-strip div:nth-child(odd) {
    padding-inline-start: 0;
    border-inline-start: 0;
  }

  .field-grid,
  .field-grid.is-three {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 36rem) {
  .metric-strip {
    grid-template-columns: minmax(0, 1fr);
    row-gap: 0.75rem;
  }

  .metric-strip div {
    padding-inline: 0;
    border-inline-start: 0;
  }
}

@media (prefers-reduced-motion: reduce) {
  .engine-group {
    transition: none;
  }
}
</style>
