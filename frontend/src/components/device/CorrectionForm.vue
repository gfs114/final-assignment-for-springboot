<script setup>
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { EditPen } from '@element-plus/icons-vue'
import { getCorrectionFields, submitCorrection } from '../../api/correction.js'
import { getToken, isLoggedIn } from '../../utils/auth.js'
import { correctionLabel } from '../../utils/correction.js'

const props = defineProps({ deviceId: { type: Number, required: true } })
const emit = defineEmits(['opened'])
const route = useRoute()
const router = useRouter()
const open = ref(false)
const loading = ref(false)
const saving = ref(false)
const fields = ref({})
const form = ref()
const data = reactive({ fieldKey: '', newValue: '', evidence: '' })
const oldValue = computed(() => fields.value[data.fieldKey] ?? '')
let session = ''

const rules = {
  fieldKey: [{ required: true, message: '请选择纠错字段', trigger: 'change' }],
  newValue: [
    { required: true, whitespace: true, max: 512, message: '请填写 1 至 512 字的建议值', trigger: 'blur' },
    {
      validator: (_, value, done) => done(value.trim() === oldValue.value.trim()
        ? new Error('建议值与原值相同') : undefined),
      trigger: 'blur'
    }
  ],
  evidence: [{ required: true, whitespace: true, max: 512, message: '请填写 1 至 512 字的纠错依据', trigger: 'blur' }]
}

// 打开时直接读取服务端允许纠错的字段，避免把缓存中的过期参数当成审核基准。
async function show() {
  if (!isLoggedIn.value) {
    router.push({ path: '/login', query: { redirect: route.fullPath } })
    return
  }
  if (loading.value || open.value) return
  const deviceId = props.deviceId
  const path = route.path
  const autoOpen = route.query.openCorrection === '1'
  session = getToken()
  loading.value = true
  try {
    const result = await getCorrectionFields(deviceId)
    // 字段请求期间若切换了账号、机型或取消了自动打开，丢弃旧请求。
    if (session !== getToken() || path !== route.path || props.deviceId !== deviceId) return
    if (autoOpen && route.query.openCorrection !== '1') return
    fields.value = result
    Object.assign(data, { fieldKey: '', newValue: '', evidence: '' })
    open.value = true
    emit('opened', deviceId)
  } catch {
    open.value = false
  } finally {
    loading.value = false
  }
}

function changeField() {
  data.newValue = ''
  form.value?.clearValidate('newValue')
}

defineExpose({ show })

async function submit() {
  if (saving.value || !await form.value.validate().catch(() => false)) return
  if (session !== getToken()) {
    open.value = false
    ElMessage.warning('账号已变化，请重新打开纠错表单')
    return
  }
  saving.value = true
  try {
    await submitCorrection({ deviceId: props.deviceId, ...data, oldValue: oldValue.value })
    open.value = false
    ElMessage.success('已提交，可在“我的纠错”查看进度')
  } catch (error) {
    if (error.response?.status === 409) open.value = false
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <el-button class="correction-button" :icon="EditPen" round :loading="loading" @click="show">
    参数纠错
  </el-button>
  <el-dialog
    v-model="open"
    title="参数纠错"
    width="min(30rem, 92vw)"
    append-to-body
    align-center
    destroy-on-close
    :close-on-click-modal="false"
    :close-on-press-escape="!saving"
    :show-close="!saving"
  >
    <el-form ref="form" :model="data" :rules="rules" label-position="top" @submit.prevent="submit">
      <el-form-item label="纠错字段" prop="fieldKey">
        <el-select v-model="data.fieldKey" placeholder="选择要修改的参数" @change="changeField">
          <el-option v-for="key in Object.keys(fields)" :key="key" :label="correctionLabel(key)" :value="key" />
        </el-select>
      </el-form-item>
      <div v-if="data.fieldKey" class="original">
        <strong>当前值</strong>
        <span>{{ oldValue || '未填写' }}</span>
      </div>
      <el-form-item label="建议值" prop="newValue">
        <el-input v-model="data.newValue" type="textarea" :rows="3" maxlength="512" show-word-limit />
      </el-form-item>
      <el-form-item label="纠错依据" prop="evidence">
        <el-input v-model="data.evidence" type="textarea" :rows="3" maxlength="512" show-word-limit
          placeholder="例如，官网规格页或产品说明书中的信息" />
      </el-form-item>
      <div class="actions">
        <el-button :disabled="saving" @click="open = false">取消</el-button>
        <el-button type="primary" native-type="submit" :loading="saving">提交纠错</el-button>
      </div>
    </el-form>
  </el-dialog>
</template>

<style scoped>
.correction-button {
  color: var(--color-selection-strong);
  min-height: 2.5rem;
}
.original {
  display: grid;
  gap: 0.375rem;
  margin-bottom: 1rem;
  padding: 0.75rem 1rem;
  border-radius: 0.875rem;
  background: var(--color-selection-soft);
  color: var(--color-selection-strong);
  overflow-wrap: anywhere;
  white-space: pre-wrap;
  max-height: 8rem;
  overflow: auto;
}
.actions {
  display: flex;
  justify-content: flex-end;
}
</style>
