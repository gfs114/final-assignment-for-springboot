<script setup>
import { nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { ArrowLeft, Loading, Right, Warning } from '@element-plus/icons-vue'
import { checkUsername, login } from '../../api/auth.js'
import AuthShaderBackdrop from '../../components/auth/AuthShaderBackdrop.vue'
import { setAuth } from '../../utils/auth.js'

const route = useRoute()
const router = useRouter()
const formRef = ref()
const passwordInputRef = ref()
const step = ref('username')
const checking = ref(false)
const loading = ref(false)
const remember = ref(false)
const shaking = ref(false)
const usernameError = ref('')
const loginError = ref('')
const capsLockOn = ref(false)
const passwordFocused = ref(false)
const checkedUsername = ref('')

const form = reactive({
  username: '',
  password: ''
})

let shakeTimer = null
let focusTimer = null
let autofillTimer = null
let pendingPasswordFocus = false

const rules = {
  username: [
    { required: true, message: '请输入用户名', trigger: 'blur' },
    {
      validator: (rule, value, callback) => {
        if (!value?.trim()) callback(new Error('请输入用户名'))
        else callback()
      },
      trigger: 'blur'
    }
  ],
  password: [
    { required: true, whitespace: true, message: '请输入密码', trigger: 'blur' }
  ]
}

// 更换已校验的账号时退回第一步，防止把上一账号的密码提交给新账号。
watch(() => form.username, (value) => {
  if (usernameError.value) usernameError.value = ''
  if (step.value === 'password' && value !== checkedUsername.value) {
    step.value = 'username'
    pendingPasswordFocus = false
    clearFocusTimer()
    form.password = ''
    loginError.value = ''
    capsLockOn.value = false
    passwordFocused.value = false
    formRef.value?.clearValidate('password')
  }
})

function onPasswordInput() {
  if (loginError.value) loginError.value = ''
}

function clearFocusTimer() {
  if (focusTimer !== null) {
    window.clearTimeout(focusTimer)
    focusTimer = null
  }
}

function focusPasswordInput() {
  pendingPasswordFocus = false
  clearFocusTimer()
  passwordInputRef.value?.focus()
}

function onExpandTransitionEnd(event) {
  if (!pendingPasswordFocus) return
  if (event.target !== event.currentTarget || event.propertyName !== 'grid-template-rows') return
  if (step.value === 'password') {
    focusPasswordInput()
  }
}

async function triggerShake() {
  if (shakeTimer !== null) {
    window.clearTimeout(shakeTimer)
    shakeTimer = null
  }
  shaking.value = false
  await nextTick()
  shaking.value = true
  shakeTimer = window.setTimeout(() => {
    shaking.value = false
    shakeTimer = null
  }, 400)
}

async function handleCheckUsername() {
  if (checking.value || loading.value) return
  usernameError.value = ''
  loginError.value = ''
  const username = form.username.trim()
  const valid = await formRef.value?.validateField('username').then(() => true).catch(() => false)
  if (!valid || username !== form.username.trim() || checking.value) return
  checking.value = true
  try {
    const res = await checkUsername(username)
    // 输入框允许继续修改，只接受当前用户名的校验结果。
    if (username !== form.username.trim()) return
    if (res?.exists) {
      checkedUsername.value = form.username
      step.value = 'password'
      const reducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches
      if (reducedMotion) {
        await nextTick()
        focusPasswordInput()
      } else {
        pendingPasswordFocus = true
        clearFocusTimer()
        focusTimer = window.setTimeout(() => {
          if (pendingPasswordFocus && step.value === 'password') {
            focusPasswordInput()
          }
        }, 320)
      }
    } else {
      usernameError.value = 'not-found'
      await triggerShake()
    }
  } catch {
    if (username === form.username.trim()) usernameError.value = 'network'
  } finally {
    checking.value = false
  }
}

async function submitLogin() {
  if (loading.value || checking.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  loginError.value = ''
  loading.value = true
  try {
    const loginVO = await login({
      username: form.username.trim(),
      password: form.password,
      rememberMe: remember.value
    })
    setAuth(loginVO, remember.value)
    const rawRedirect = typeof route.query.redirect === 'string' ? route.query.redirect : ''
    const redirect = rawRedirect.startsWith('/') && !rawRedirect.startsWith('/login')
      ? rawRedirect
      : '/'
    await router.push(redirect)
  } catch (error) {
    const serverMessage = error?.response?.data?.message
      || (error && typeof error.code === 'number' ? error.message : '')
    loginError.value = serverMessage || '用户名或密码错误'
    form.password = ''
    await nextTick()
    formRef.value?.clearValidate('password')
    passwordInputRef.value?.focus()
  } finally {
    loading.value = false
  }
}

function handleSubmit() {
  if (step.value === 'username') {
    handleCheckUsername()
  } else {
    submitLogin()
  }
}

function onUsernameEnter() {
  if (step.value === 'username') {
    handleCheckUsername()
  } else {
    submitLogin()
  }
}

function openForgotPassword() {
  ElMessageBox.alert('请联系管理员重置密码', '忘记密码', {
    confirmButtonText: '知道了'
  })
}

function onPasswordFocus() {
  passwordFocused.value = true
}

function onPasswordBlur() {
  passwordFocused.value = false
  capsLockOn.value = false
}

function checkCapsLock(event) {
  if (!passwordFocused.value) return
  if (typeof event?.getModifierState === 'function') {
    capsLockOn.value = event.getModifierState('CapsLock')
  }
}

onMounted(() => {
  // 浏览器可能在挂载后才填入凭据，两个字段均已填好时直接展开密码步骤。
  autofillTimer = window.setTimeout(() => {
    if (step.value === 'username' && form.username.trim() && form.password) {
      checkedUsername.value = form.username
      step.value = 'password'
    }
  }, 500)
})

onBeforeUnmount(() => {
  if (shakeTimer !== null) window.clearTimeout(shakeTimer)
  clearFocusTimer()
  if (autofillTimer !== null) window.clearTimeout(autofillTimer)
})
</script>

<template>
  <main id="main-content" class="auth-page" tabindex="-1">
    <AuthShaderBackdrop :frame-offset="12000" />
    <router-link to="/" class="back-home-link">
      <el-icon aria-hidden="true"><ArrowLeft /></el-icon>
      <span>返回首页</span>
    </router-link>
    <section class="auth-card surface-panel" aria-labelledby="login-title">
      <div class="auth-card-head">
        <h1 id="login-title">登录</h1>
      </div>
      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-position="top"
        autocomplete="on"
        @submit.prevent="handleSubmit"
      >
        <el-form-item prop="username">
          <label for="login-username">用户名</label>
          <div
            class="username-input-wrap"
            :class="{ shake: shaking }"
            @animationend="shaking = false"
          >
            <el-input
              id="login-username"
              v-model="form.username"
              autocomplete="username"
              placeholder="请输入用户名"
              maxlength="32"
              autofocus
              @keydown.enter.prevent="onUsernameEnter"
            >
              <template #suffix>
                <button
                  v-if="step === 'username'"
                  type="button"
                  class="suffix-continue"
                  aria-label="继续"
                  :disabled="checking"
                  :aria-busy="checking ? 'true' : undefined"
                  @click="handleCheckUsername"
                >
                  <el-icon :class="{ 'is-loading': checking }" aria-hidden="true">
                    <Loading v-if="checking" />
                    <Right v-else />
                  </el-icon>
                </button>
              </template>
            </el-input>
          </div>
          <p v-if="usernameError === 'not-found'" class="username-feedback" role="alert">
            <span>该账号不存在，</span>
            <router-link to="/register" class="feedback-link">去注册</router-link>
          </p>
          <p v-else-if="usernameError === 'network'" class="username-feedback" role="alert">
            网络异常，请稍后重试
          </p>
        </el-form-item>

        <div
          class="password-collapse"
          :class="{ expanded: step === 'password' }"
          :inert="step !== 'password'"
          @transitionend="onExpandTransitionEnd"
        >
          <div class="password-collapse-inner">
            <div class="password-step-content">
              <el-form-item prop="password">
                <div class="password-label-row">
                  <label for="login-password">密码</label>
                  <button type="button" class="forgot-link" @click="openForgotPassword">
                    忘记密码？
                  </button>
                </div>
                <el-input
                  id="login-password"
                  ref="passwordInputRef"
                  v-model="form.password"
                  type="password"
                  autocomplete="current-password"
                  placeholder="请输入密码"
                  show-password
                  @focus="onPasswordFocus"
                  @blur="onPasswordBlur"
                  @input="onPasswordInput"
                  @keydown="checkCapsLock"
                  @keyup="checkCapsLock"
                  @keydown.enter.prevent="submitLogin"
                />
                <p v-if="passwordFocused && capsLockOn" class="caps-hint" aria-live="polite">
                  <el-icon aria-hidden="true"><Warning /></el-icon>
                  <span>大写锁定已开启</span>
                </p>
              </el-form-item>

              <div class="remember-row">
                <el-checkbox v-model="remember">7 天内免登录</el-checkbox>
              </div>

              <el-alert
                v-if="loginError"
                :title="loginError"
                type="error"
                :closable="false"
                show-icon
                role="alert"
                class="login-alert"
              />

              <button
                type="submit"
                class="primary-action submit-button"
                :disabled="loading"
                :aria-busy="loading ? 'true' : undefined"
              >
                <el-icon v-if="loading" class="is-loading" aria-hidden="true"><Loading /></el-icon>
                <span>{{ loading ? '登录中…' : '登录' }}</span>
              </button>
            </div>
          </div>
        </div>
      </el-form>
      <p class="auth-register-hint">
        <span>还没有账号？</span>
        <router-link to="/register" class="register-link">立即注册</router-link>
      </p>
    </section>
  </main>
</template>

<style scoped>
.auth-page {
  position: relative;
  display: grid;
  place-items: center;
  min-block-size: 100dvh;
  padding: 4rem 1rem 2rem;
  background: var(--bg-page);
  box-sizing: border-box;
  isolation: isolate;
}

.back-home-link {
  position: absolute;
  top: 1.25rem;
  left: 1.25rem;
  z-index: 2;
  display: inline-flex;
  align-items: center;
  gap: 0.375rem;
  min-block-size: 2.35rem;
  padding: 0.35rem 0.75rem;
  border: 1px solid color-mix(in srgb, var(--border-color) 65%, transparent);
  border-radius: var(--radius-md);
  background: color-mix(in srgb, var(--bg-surface) 76%, transparent);
  backdrop-filter: blur(12px);
  color: var(--text-primary);
  font-size: 0.875rem;
  font-weight: 500;
  text-decoration: none;
  transition:
    color var(--dur-fast) ease,
    border-color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    transform var(--dur-press) var(--ease-out);
}

.back-home-link:active {
  transform: scale(0.97);
}

.auth-card {
  position: relative;
  z-index: 1;
  inline-size: min(100%, 26rem);
  padding: 2.25rem;
  border-color: color-mix(in srgb, var(--border-color) 75%, transparent);
  background: color-mix(in srgb, var(--bg-surface) 88%, transparent);
  backdrop-filter: blur(20px) saturate(135%);
  box-shadow: var(--shadow-md);
}

.auth-card-head {
  margin-block-end: 1.75rem;
}

.el-form {
  display: grid;
  gap: 0;
}

:deep(.el-form-item) {
  margin-block-end: 0;
}

:deep(.el-form-item__content) {
  display: grid;
  gap: 0.45rem;
}

:deep(.el-form-item__error) {
  position: static;
  padding-block-start: 0.125rem;
  line-height: 1.4;
}

label {
  color: var(--text-secondary);
  font-size: 0.875rem;
  font-weight: 600;
}

.username-input-wrap {
  inline-size: 100%;
}

@keyframes username-shake {
  0%,
  100% {
    transform: translateX(0);
  }
  20%,
  60% {
    transform: translateX(-6px);
  }
  40%,
  80% {
    transform: translateX(6px);
  }
}

.username-input-wrap.shake {
  animation: username-shake 400ms var(--ease-out);
}

.suffix-continue {
  display: inline-grid;
  place-items: center;
  inline-size: 1.75rem;
  block-size: 1.75rem;
  padding: 0;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  cursor: pointer;
  transition:
    color var(--dur-fast) ease,
    background-color var(--dur-fast) ease,
    transform var(--dur-press) var(--ease-out);
}

.suffix-continue:active:not(:disabled) {
  transform: scale(0.94);
}

.suffix-continue:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.username-feedback {
  margin: 0;
  color: var(--color-danger);
  font-size: 0.8125rem;
  line-height: 1.5;
}

.feedback-link {
  color: inherit;
  font-weight: 600;
  text-decoration: underline;
  text-underline-offset: 2px;
}

.password-collapse {
  display: grid;
  grid-template-rows: 0fr;
  opacity: 0;
  transform: translateY(-0.5rem);
  transition:
    grid-template-rows var(--dur-normal) var(--ease-out),
    opacity var(--dur-normal) var(--ease-out),
    transform var(--dur-normal) var(--ease-out);
}

.password-collapse.expanded {
  grid-template-rows: 1fr;
  opacity: 1;
  transform: translateY(0);
}

.password-collapse-inner {
  overflow: hidden;
  min-height: 0;
}

.password-step-content {
  display: grid;
  gap: 1rem;
  padding-block-start: 1.125rem;
}

.password-label-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 0.5rem;
}

.forgot-link {
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--text-muted);
  font-size: 0.8125rem;
  cursor: pointer;
  transition: color var(--dur-fast) ease;
}

.caps-hint {
  display: inline-flex;
  align-items: center;
  gap: 0.35rem;
  margin: 0;
  color: var(--text-muted);
  font-size: 0.8125rem;
  line-height: 1.4;
}

.remember-row {
  display: flex;
  align-items: center;
}

.remember-row :deep(.el-checkbox) {
  --el-checkbox-checked-text-color: var(--text-primary);
}

.login-alert {
  --el-alert-border-radius-base: var(--radius-sm);
}

.submit-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.5rem;
  inline-size: 100%;
  margin-block-start: 0.125rem;
}

.auth-register-hint {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 0.25rem;
  margin-block-start: 1.5rem;
  color: var(--text-secondary);
  font-size: 0.875rem;
}

.register-link {
  color: var(--color-primary-ink);
  font-weight: 700;
  text-decoration: none;
  transition: opacity var(--dur-fast) ease, transform var(--dur-press) var(--ease-out);
}

.register-link:active {
  transform: scale(0.97);
}

@media (hover: hover) and (pointer: fine) {
  .back-home-link:hover,
  .forgot-link:hover {
    color: var(--color-primary-ink);
  }

  .suffix-continue:hover:not(:disabled) {
    background: var(--bg-surface-muted);
    color: var(--color-primary-ink);
  }

  .register-link:hover {
    opacity: 0.85;
  }
}

@media (max-width: 30rem) {
  .auth-card {
    padding: 1.5rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .password-collapse {
    transition: none;
    transform: none;
  }

  .username-input-wrap.shake {
    animation: none;
  }

  .back-home-link,
  .suffix-continue,
  .forgot-link,
  .register-link {
    transition-property: opacity;
  }

  .back-home-link:active,
  .suffix-continue:active:not(:disabled),
  .register-link:active,
  .submit-button:active {
    transform: none;
  }
}

@media (prefers-reduced-transparency: reduce) {
  .back-home-link,
  .auth-card {
    background: var(--bg-surface);
    backdrop-filter: none;
  }
}
</style>
