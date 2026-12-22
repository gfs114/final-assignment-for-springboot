<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  fetchAdminAiModels,
  getAdminAiConfig,
  rebuildAdminAiKnowledge,
  switchAdminAiProvider,
  testAdminAiConnection,
  updateAdminAiConfig
} from '../../api/ai.js'
import { formatDateTime } from '../../utils/format.js'

const loading = ref(true)
const loadFailed = ref(false)
const switching = ref(false)
const saving = ref(false)
const testing = ref(false)
const rebuilding = ref(false)
const fetchingProvider = ref('')
const config = ref(null)
const testResult = ref(null)
const formRef = ref(null)
let configSeq = 0

const remoteModels = reactive({
  openai: { chat: [], embedding: [], all: [] },
  ollama: { chat: [], embedding: [], all: [] }
})

const form = reactive({
  openaiBaseUrl: '',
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
  loading.value || switching.value || saving.value || testing.value || rebuilding.value || Boolean(fetchingProvider.value)
))

const hasUnsavedChanges = computed(() => {
  if (!config.value) return false
  return String(form.openaiBaseUrl || '').trim() !== (config.value.openaiBaseUrl || '')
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

const statusMetrics = computed(() => {
  if (!config.value) return []
  const isOllama = config.value.activeProvider === 'ollama'
  return [
    { label: '当前引擎', value: isOllama ? '本地 Ollama' : '在线 API' },
    { label: '当前模型', value: isOllama ? config.value.ollamaModel : config.value.openaiModel },
    { label: '知识片段', value: Number(config.value.ragDocumentCount || 0).toLocaleString() }
  ]
})

const apiKeyPlaceholder = computed(() => {
  if (form.clearOpenaiApiKey) return '保存后将清空已存密钥'
  if (config.value?.openaiConfigured) {
    const masked = config.value.openaiApiKeyMasked ? `（${config.value.openaiApiKeyMasked}）` : ''
    return `已配置${masked}，留空保持不变`
  }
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
  const latency = testResult.value.latencyMs > 0 ? `（${testResult.value.latencyMs} ms）` : ''
  return `${name}：${testResult.value.message}${latency}`
})

// 与后端 validateHttpUrl 口径一致，提前在表单层拦截非 http(s) 地址与空白字符。
function validateHttpUrl(_rule, value, callback) {
  const text = typeof value === 'string' ? value.trim() : ''
  if (!text) {
    callback(new Error('地址不能为空'))
    return
  }
  if (/\s/.test(text)) {
    callback(new Error('地址不能包含空格或换行'))
    return
  }
  try {
    const parsed = new URL(text)
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      callback(new Error('仅支持 http 或 https 协议'))
      return
    }
    if (!parsed.hostname) {
      callback(new Error('请输入有效的主机名'))
      return
    }
    if (parsed.username || parsed.password) {
      callback(new Error('地址不允许内嵌账号密码'))
      return
    }
    callback()
  } catch {
    callback(new Error('请输入合法的 http 或 https 地址'))
  }
}

const rules = {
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

// 勾选清空密钥时同步清空新密钥输入，防止触发前后端互斥校验冲突。
watch(() => form.clearOpenaiApiKey, (checked) => {
  if (checked) {
    form.openaiApiKey = ''
  }
})

function syncFormFromConfig(data) {
  if (!data) return
  form.openaiBaseUrl = data.openaiBaseUrl || ''
  form.openaiApiKey = ''
  form.clearOpenaiApiKey = false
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
    config.value = data
    syncFormFromConfig(data)
    loadFailed.value = false
  } catch {
    if (seq !== configSeq) return
    loadFailed.value = true
  } finally {
    if (seq === configSeq) loading.value = false
  }
}

async function handleSwitchProvider(provider) {
  if (busy.value || config.value?.activeProvider === provider) return
  const seq = ++configSeq
  switching.value = true
  try {
    const updated = await switchAdminAiProvider(provider)
    if (seq !== configSeq) return
    config.value = updated
    testResult.value = null
    if (updated?.syncStatus === 'CONFLICT') {
      ElMessage.warning('检测到并发引擎切换，已同步当前生效引擎')
    } else if (updated?.syncStatus === 'PENDING_SYNC') {
      ElMessage.warning('引擎已在当前节点生效，待同步至 Redis')
    } else {
      ElMessage.success(updated?.activeProvider === 'ollama' ? '已切换至本地 Ollama 引擎' : '已切换至在线 API 引擎')
    }
  } catch {
  } finally {
    switching.value = false
  }
}

async function handleSaveConfig() {
  if (busy.value || !formRef.value) return
  try {
    await formRef.value.validate()
  } catch {
    return
  }
  const seq = ++configSeq
  saving.value = true
  try {
    const updated = await updateAdminAiConfig({
      openaiBaseUrl: String(form.openaiBaseUrl || '').trim(),
      openaiApiKey: form.clearOpenaiApiKey ? '' : String(form.openaiApiKey || '').trim(),
      clearOpenaiApiKey: form.clearOpenaiApiKey,
      openaiModel: String(form.openaiModel || '').trim(),
      openaiEmbeddingModel: String(form.openaiEmbeddingModel || '').trim(),
      ollamaBaseUrl: String(form.ollamaBaseUrl || '').trim(),
      ollamaModel: String(form.ollamaModel || '').trim(),
      ollamaEmbeddingModel: String(form.ollamaEmbeddingModel || '').trim(),
      rateLimitPerMinute: Number(form.rateLimitPerMinute),
      memoryMaxMessages: Number(form.memoryMaxMessages),
      memoryTtlMinutes: Number(form.memoryTtlMinutes)
    })
    if (seq !== configSeq) return
    config.value = updated
    syncFormFromConfig(updated)
    testResult.value = null
    ElMessage.success('AI 运行参数已保存并实时生效')
  } catch {
  } finally {
    saving.value = false
  }
}

function handleResetForm() {
  if (!config.value) return
  syncFormFromConfig(config.value)
  formRef.value?.clearValidate()
}

async function handleTestConnection() {
  if (busy.value || !config.value) return
  if (hasUnsavedChanges.value) {
    ElMessage.warning('当前表单有未保存修改，请先点击保存配置后再测试连通性')
    return
  }
  testing.value = true
  try {
    testResult.value = await testAdminAiConnection(config.value.activeProvider)
  } catch {
  } finally {
    testing.value = false
  }
}

// 即时拉取云端或本地可用模型；直接使用当前表单里的地址与密钥（不落库），便于先选模型再统一保存。
async function handleFetchModels(provider) {
  if (busy.value) return
  const baseUrlField = provider === 'ollama' ? 'ollamaBaseUrl' : 'openaiBaseUrl'
  if (formRef.value) {
    try {
      await formRef.value.validateField(baseUrlField)
    } catch {
      return
    }
  }
  fetchingProvider.value = provider
  try {
    const payload = provider === 'ollama'
      ? { provider: 'ollama', baseUrl: form.ollamaBaseUrl.trim() }
      : {
          provider: 'openai',
          baseUrl: form.openaiBaseUrl.trim(),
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
  } catch {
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

async function handleRebuildRag() {
  if (busy.value) return
  rebuilding.value = true
  try {
    const result = await rebuildAdminAiKnowledge()
    if (result?.published === false || result?.status === 'SUPERSEDED') {
      ElMessage.warning('已有更新的知识库索引生效，本次旧构建结果已跳过')
    } else {
      ElMessage.success(`知识库已重建（${result?.documentCount || 0} 条片段）`)
    }
    await loadConfig()
  } catch {
  } finally {
    rebuilding.value = false
  }
}

onMounted(() => {
  loadConfig()
})
</script>

<template>
  <div class="admin-ai-page" v-loading="loading">
    <p v-if="loadFailed" class="error-banner" role="alert">
      AI 配置加载失败
      <button type="button" class="secondary-action" @click="loadConfig">重新加载</button>
    </p>

    <template v-else-if="config">
      <section class="panel surface-panel" aria-labelledby="ai-status-title">
        <div class="panel-heading">
          <h2 id="ai-status-title">AI 引擎状态</h2>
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
              @click="handleTestConnection"
            >{{ testing ? '检测中' : '测试连通性' }}</button>
            <button
              type="button"
              class="secondary-action"
              :disabled="busy"
              @click="handleRebuildRag"
            >{{ rebuilding ? '重建中' : '重建知识库' }}</button>
          </div>
        </div>

        <dl class="metric-strip">
          <div v-for="item in statusMetrics" :key="item.label">
            <dt>{{ item.label }}</dt>
            <dd>{{ item.value }}</dd>
          </div>
        </dl>

        <el-alert
          v-if="testResult"
          class="test-alert"
          :type="testAlertType"
          :title="testAlertTitle"
          show-icon
          closable
          @close="testResult = null"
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
          label-position="top"
          class="config-form"
          novalidate
          @submit.prevent="handleSaveConfig"
        >
          <section class="config-group" aria-labelledby="group-openai-title">
            <div class="group-header">
              <h3 id="group-openai-title">在线 API（OpenAI 兼容）</h3>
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
              </div>
            </div>
            <div class="field-grid">
              <el-form-item label="接口地址（Base URL）" prop="openaiBaseUrl">
                <el-input v-model="form.openaiBaseUrl" placeholder="https://api.deepseek.com" clearable />
              </el-form-item>

              <el-form-item label="API Key" prop="openaiApiKey">
                <div class="key-field">
                  <el-input
                    v-model="form.openaiApiKey"
                    type="password"
                    show-password
                    autocomplete="new-password"
                    :disabled="form.clearOpenaiApiKey"
                    :placeholder="apiKeyPlaceholder"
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

          <section class="config-group" aria-labelledby="group-ollama-title">
            <div class="group-header">
              <h3 id="group-ollama-title">本地 Ollama</h3>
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

          <div class="form-footer">
            <button type="submit" class="primary-action" :disabled="busy">
              {{ saving ? '保存中' : '保存配置' }}
            </button>
            <button type="button" class="secondary-action" :disabled="busy || !hasUnsavedChanges" @click="handleResetForm">
              重置修改
            </button>
          </div>
        </el-form>
      </section>
    </template>
  </div>
</template>

<style scoped>
.admin-ai-page {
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

/* 单层细线指标横带，取消卡片内再套圆角灰块。 */
.metric-strip {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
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

.test-alert {
  margin-block-start: 1rem;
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
  gap: 0;
  margin-block-start: 1rem;
}

/* 参数分组改用 1px 顶细线分隔，消除白卡内嵌多层边框盒。 */
.config-group {
  margin: 0;
  padding: 1.125rem 0 0.25rem;
  border-block-start: 1px solid var(--border-subtle);
}

.group-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.75rem;
  margin-block-end: 0.875rem;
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
  gap: 0.625rem;
  margin-block-start: 0.5rem;
  padding-block-start: 1rem;
  border-block-start: 1px solid var(--border-subtle);
}

.admin-ai-page button:focus-visible {
  outline: 2px solid var(--color-selection);
  outline-offset: 2px;
}

@media (max-width: 64rem) {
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
</style>
