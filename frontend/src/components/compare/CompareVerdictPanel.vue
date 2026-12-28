<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Check, MagicStick, RefreshRight, WarningFilled } from '@element-plus/icons-vue'
import { parseStructuredVerdictText, streamCompareVerdict } from '../../api/decision.js'

const props = defineProps({
  devices: { type: Array, required: true },
  category: { type: String, default: '' }
})

const emit = defineEmits(['verdict-change'])

const SCENARIOS_BY_CATEGORY = {
  phones: [
    { key: 'balanced', label: '日常均衡' },
    { key: 'camera', label: '影像拍照' },
    { key: 'gaming', label: '性能游戏' },
    { key: 'battery', label: '续航快充' },
    { key: 'portable', label: '轻薄手感' },
    { key: 'value', label: '高性价比' }
  ],
  laptops: [
    { key: 'office', label: '轻薄办公' },
    { key: 'creative', label: '剪辑创作' },
    { key: 'gaming', label: '性能游戏' },
    { key: 'battery', label: '续航便携' },
    { key: 'value', label: '高性价比' }
  ],
  tablets: [
    { key: 'balanced', label: '日常均衡' },
    { key: 'portable', label: '轻薄便携' },
    { key: 'creative', label: '学习创作' },
    { key: 'battery', label: '续航快充' },
    { key: 'value', label: '高性价比' }
  ],
  headphones: [
    { key: 'anc', label: '通勤降噪' },
    { key: 'hifi', label: '音质听感' },
    { key: 'battery', label: '长效续航' },
    { key: 'value', label: '高性价比' }
  ],
  'mobile-socs': [
    { key: 'performance', label: '极致性能' },
    { key: 'efficiency', label: '能效温控' },
    { key: 'balanced', label: '综合均衡' }
  ],
  cpus: [
    { key: 'performance', label: '极致性能' },
    { key: 'efficiency', label: '能效静音' },
    { key: 'value', label: '高性价比' }
  ],
  gpus: [
    { key: 'performance', label: '极致性能' },
    { key: 'efficiency', label: '能效功耗' },
    { key: 'value', label: '高性价比' }
  ]
}

const scenarios = computed(() => SCENARIOS_BY_CATEGORY[props.category] || SCENARIOS_BY_CATEGORY.phones)
const selectedScenario = ref('balanced')
const customNeed = ref('')
const streaming = ref(false)
const ruleVerdict = ref(null)
const aiText = ref('')
const metaInfo = ref(null)
const streamNotice = ref('')
let abortController = null

const deviceKey = computed(() => props.devices.map((d) => d.id).join(','))
const aiSections = computed(() => parseStructuredVerdictText(aiText.value))
const hasResult = computed(() => Boolean(ruleVerdict.value || aiSections.value.length))

watch(scenarios, (list) => {
  if (!list.some((item) => item.key === selectedScenario.value)) {
    selectedScenario.value = list[0]?.key || 'balanced'
  }
}, { immediate: true })

// 对比机型变更后立即中止旧流并重置裁决结果，防止旧机型的裁决错配到新列表。
watch(deviceKey, () => {
  stopStream()
  ruleVerdict.value = null
  aiText.value = ''
  metaInfo.value = null
  streamNotice.value = ''
  emit('verdict-change', null)
})

watch([ruleVerdict, aiSections], () => {
  if (!ruleVerdict.value && !aiSections.value.length) {
    emit('verdict-change', null)
    return
  }
  emit('verdict-change', {
    scenarioLabel: ruleVerdict.value?.scenarioLabel || scenarios.value.find((s) => s.key === selectedScenario.value)?.label || '综合均衡',
    headline: ruleVerdict.value?.headline || '',
    sections: aiSections.value
  })
})

function stopStream() {
  if (abortController) {
    abortController.abort()
    abortController = null
  }
  streaming.value = false
}

async function runVerdict() {
  if (props.devices.length < 2) return
  stopStream()
  streaming.value = true
  ruleVerdict.value = null
  aiText.value = ''
  metaInfo.value = null
  streamNotice.value = ''

  const controller = new AbortController()
  abortController = controller
  try {
    await streamCompareVerdict(
      {
        deviceIds: props.devices.map((d) => d.id),
        scenario: selectedScenario.value,
        customNeed: customNeed.value.trim() || undefined
      },
      {
        onRule(data) {
          ruleVerdict.value = data
        },
        onMeta(meta) {
          metaInfo.value = meta
          if (meta && meta.aiAvailable === false && meta.fallbackReason) {
            streamNotice.value = meta.fallbackReason
          }
        },
        onDelta(chunk) {
          if (chunk?.content) {
            aiText.value += chunk.content
          }
        },
        onError(err) {
          streamNotice.value = err?.message || 'AI 点评暂不可用，已保留规则裁决结果'
        },
        onDone() {
          // 正常完成
        }
      },
      controller.signal
    )
  } catch (err) {
    if (!controller.signal.aborted) {
      const msg = err?.message || '裁决生成失败，请稍后重试'
      if (ruleVerdict.value) {
        streamNotice.value = msg
      } else {
        ElMessage.error(msg)
      }
    }
  } finally {
    if (abortController === controller) {
      abortController = null
      streaming.value = false
    }
  }
}

onBeforeUnmount(stopStream)
</script>

<template>
  <section class="verdict-panel" aria-labelledby="verdict-heading">
    <div class="verdict-bar">
      <div class="verdict-bar-top">
        <div class="verdict-title-wrap">
          <el-icon class="verdict-title-icon" aria-hidden="true"><MagicStick /></el-icon>
          <h2 id="verdict-heading" class="verdict-title">AI 场景裁决</h2>
        </div>
        <div class="scenario-chips" role="radiogroup" aria-label="选择核心使用场景">
          <button
            v-for="item in scenarios"
            :key="item.key"
            type="button"
            role="radio"
            class="scenario-chip"
            :class="{ 'is-active': selectedScenario === item.key }"
            :aria-checked="selectedScenario === item.key"
            @click="selectedScenario = item.key"
          >
            {{ item.label }}
          </button>
        </div>
      </div>

      <form class="verdict-action-row" @submit.prevent="runVerdict">
        <label class="visually-hidden" for="compare-custom-need">补充具体需求</label>
        <input
          id="compare-custom-need"
          v-model="customNeed"
          type="text"
          class="verdict-input"
          maxlength="120"
          placeholder="可选：补充偏好（如预算上限、单手握持、常玩游戏等）"
        >
        <button
          v-if="streaming"
          type="button"
          class="verdict-stop-btn"
          @click="stopStream"
        >
          停止生成
        </button>
        <button
          type="submit"
          class="verdict-run-btn"
          :disabled="streaming || devices.length < 2"
        >
          <el-icon aria-hidden="true"><RefreshRight v-if="hasResult && !streaming" /><MagicStick v-else /></el-icon>
          <span>{{ streaming ? '裁决生成中…' : hasResult ? '重新裁决' : '生成场景裁决' }}</span>
        </button>
      </form>
    </div>

    <div v-if="hasResult || streaming" class="verdict-body">
      <div v-if="ruleVerdict" class="rule-summary-card">
        <div class="rule-head">
          <span class="rule-winner-pill">
            <el-icon aria-hidden="true"><Check /></el-icon>
            <span>规则初选：{{ ruleVerdict.recommendedDeviceName }}</span>
          </span>
          <span v-if="metaInfo?.aiAvailable" class="rule-meta-tag">
            {{ metaInfo.model }}<template v-if="metaInfo.ragHits > 0"> · 引用 {{ metaInfo.ragHits }} 条评测</template>
          </span>
        </div>

        <p class="rule-headline">{{ ruleVerdict.headline }}</p>

        <div class="score-grid">
          <div
            v-for="item in ruleVerdict.deviceScores"
            :key="item.deviceId"
            class="score-item"
            :class="{ 'is-top': item.deviceId === ruleVerdict.recommendedDeviceId }"
          >
            <div class="score-item-head">
              <span class="score-name">{{ item.deviceName }}</span>
              <span class="score-val">{{ item.score }}</span>
            </div>
            <div class="score-track" aria-hidden="true">
              <span class="score-fill" :style="{ inlineSize: `${item.score}%` }"></span>
            </div>
            <div v-if="item.strengths?.length" class="score-tags">
              <span v-for="(tag, idx) in item.strengths" :key="idx" class="score-tag">{{ tag }}</span>
            </div>
          </div>
        </div>

        <div v-if="ruleVerdict.dimensions?.length" class="dimension-strip">
          <div v-for="dim in ruleVerdict.dimensions" :key="dim.key" class="dimension-pill">
            <span class="dim-label">{{ dim.label }}</span>
            <span class="dim-winner">{{ dim.winnerNames.join(' / ') }}</span>
          </div>
        </div>
      </div>

      <div v-if="aiSections.length" class="ai-verdict-grid">
        <article v-for="(sec, idx) in aiSections" :key="idx" class="ai-verdict-card">
          <h3 class="ai-card-title">{{ sec.title }}</h3>
          <p class="ai-card-body">{{ sec.body }}</p>
        </article>
      </div>
      <div v-else-if="streaming" class="ai-streaming-state" role="status">
        <span class="streaming-dot" aria-hidden="true"></span>
        <span>正在结合站内详规与评测知识库生成深度裁决…</span>
      </div>

      <p v-if="streamNotice" class="verdict-notice" role="status">
        <el-icon aria-hidden="true"><WarningFilled /></el-icon>
        <span>{{ streamNotice }}</span>
      </p>
    </div>
  </section>
</template>

<style scoped>
.verdict-panel {
  margin-block-end: 1.25rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.875rem;
  background: var(--tech-surface);
  overflow: hidden;
}

.verdict-bar {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
  padding: 0.875rem 1rem;
  background: var(--tech-tile);
}

.verdict-bar-top {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.625rem 1rem;
}

.verdict-title-wrap {
  display: inline-flex;
  align-items: center;
  gap: 0.45rem;
}

.verdict-title-icon {
  color: var(--tech-red);
  font-size: 1rem;
}

.verdict-title {
  margin: 0;
  font-size: 0.9375rem;
  font-weight: 600;
  color: var(--tech-ink);
  letter-spacing: 0;
}

.scenario-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 0.375rem;
}

.scenario-chip {
  height: 1.875rem;
  padding-inline: 0.75rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-surface);
  color: var(--tech-ink-2);
  font: inherit;
  font-size: 0.8125rem;
  cursor: pointer;
  transition: border-color 140ms ease, background-color 140ms ease, color 140ms ease;
}

.scenario-chip:hover {
  border-color: var(--tech-rule-strong);
  color: var(--tech-ink);
}

.scenario-chip.is-active {
  border-color: var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
  font-weight: 500;
}

.verdict-action-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.5rem;
}

.verdict-input {
  flex: 1 1 16rem;
  min-inline-size: 0;
  height: 2.25rem;
  padding-inline: 0.875rem;
  border: 1px solid var(--tech-rule);
  border-radius: 999px;
  background: var(--tech-surface);
  color: var(--tech-ink);
  font: inherit;
  font-size: 0.8125rem;
  outline: none;
  transition: border-color 140ms ease;
}

.verdict-input:focus {
  border-color: var(--tech-ink);
}

.verdict-input::placeholder {
  color: var(--tech-ink-3);
}

.verdict-run-btn,
.verdict-stop-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.375rem;
  height: 2.25rem;
  padding-inline: 1rem;
  border-radius: 999px;
  font: inherit;
  font-size: 0.8125rem;
  font-weight: 500;
  cursor: pointer;
  white-space: nowrap;
  transition: opacity 140ms ease, background-color 140ms ease;
}

.verdict-run-btn {
  border: 1px solid var(--tech-ink);
  background: var(--tech-ink);
  color: var(--tech-page);
}

.verdict-run-btn:hover:not(:disabled) {
  opacity: 0.88;
}

.verdict-run-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.verdict-stop-btn {
  border: 1px solid var(--tech-rule-strong);
  background: var(--tech-surface);
  color: var(--tech-ink);
}

.verdict-body {
  display: flex;
  flex-direction: column;
  gap: 0.875rem;
  padding: 1rem;
  border-top: 1px solid var(--tech-rule);
}

.rule-summary-card {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

.rule-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.rule-winner-pill {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  padding: 0.25rem 0.75rem;
  border-radius: 999px;
  background: color-mix(in srgb, var(--tech-ok) 12%, transparent);
  color: var(--tech-ok);
  font-size: 0.8125rem;
  font-weight: 600;
}

.rule-meta-tag {
  font-family: var(--tech-font-mono);
  font-size: 0.75rem;
  color: var(--tech-ink-3);
}

.rule-headline {
  margin: 0;
  font-size: 0.875rem;
  line-height: 1.6;
  color: var(--tech-ink);
}

.score-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(13.5rem, 1fr));
  gap: 0.625rem;
}

.score-item {
  display: flex;
  flex-direction: column;
  gap: 0.4rem;
  padding: 0.6875rem 0.75rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.625rem;
  background: var(--tech-tile);
}

.score-item.is-top {
  border-color: color-mix(in srgb, var(--tech-ok) 45%, var(--tech-rule));
  background: color-mix(in srgb, var(--tech-ok) 5%, var(--tech-surface));
}

.score-item-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 0.5rem;
}

.score-name {
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--tech-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.score-val {
  font-family: var(--tech-font-mono);
  font-size: 0.875rem;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
  color: var(--tech-ink);
}

.score-item.is-top .score-val {
  color: var(--tech-ok);
}

.score-track {
  block-size: 0.3125rem;
  border-radius: 999px;
  background: var(--tech-rule);
  overflow: hidden;
}

.score-fill {
  display: block;
  block-size: 100%;
  border-radius: inherit;
  background: var(--tech-ink-2);
  transition: inline-size 280ms ease;
}

.score-item.is-top .score-fill {
  background: var(--tech-ok);
}

.score-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 0.25rem;
}

.score-tag {
  font-size: 0.75rem;
  line-height: 1.4;
  color: var(--tech-ink-2);
}

.score-tag + .score-tag::before {
  content: '· ';
  color: var(--tech-ink-3);
}

.dimension-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 0.45rem;
}

.dimension-pill {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  padding: 0.2rem 0.6rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.45rem;
  font-size: 0.75rem;
}

.dim-label {
  color: var(--tech-ink-3);
}

.dim-winner {
  color: var(--tech-ink);
  font-weight: 500;
}

.ai-verdict-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(15rem, 1fr));
  gap: 0.75rem;
  padding-top: 0.625rem;
  border-top: 1px dashed var(--tech-rule);
}

.ai-verdict-card {
  display: flex;
  flex-direction: column;
  gap: 0.375rem;
  padding: 0.75rem 0.875rem;
  border: 1px solid var(--tech-rule);
  border-radius: 0.625rem;
  background: var(--tech-surface);
}

.ai-card-title {
  margin: 0;
  font-size: 0.8125rem;
  font-weight: 600;
  color: var(--tech-red);
  letter-spacing: 0;
}

.ai-card-body {
  margin: 0;
  font-size: 0.8125rem;
  line-height: 1.65;
  color: var(--tech-ink);
  white-space: pre-line;
}

.ai-streaming-state {
  display: inline-flex;
  align-items: center;
  gap: 0.5rem;
  padding: 0.5rem 0.25rem;
  font-size: 0.8125rem;
  color: var(--tech-ink-2);
}

.streaming-dot {
  inline-size: 0.5rem;
  block-size: 0.5rem;
  border-radius: 999px;
  background: var(--tech-red);
  animation: pulseDot 1.1s ease-in-out infinite;
}

.verdict-notice {
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  margin: 0;
  font-size: 0.75rem;
  color: var(--tech-warn);
}

.visually-hidden {
  position: absolute;
  inline-size: 1px;
  block-size: 1px;
  overflow: hidden;
  clip-path: inset(50%);
}

@keyframes pulseDot {
  0%, 100% { opacity: 0.35; transform: scale(0.85); }
  50% { opacity: 1; transform: scale(1.1); }
}
</style>
