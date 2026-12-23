<script setup>
import { nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { ArrowLeft, Loading, Right, Warning } from '@element-plus/icons-vue'
import { checkUsername, login } from '../../api/auth.js'
import DotMatrixNumber from '../../components/auth/DotMatrixNumber.vue'
import { setAuth } from '../../utils/auth.js'
import '../../assets/auth-theme.css'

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
  <main id="main-content" class="dot-auth auth-page" tabindex="-1">
    <div class="auth-frame">
      <div class="auth-topbar">
        <router-link to="/" class="auth-back" aria-label="返回首页">
          <el-icon aria-hidden="true"><ArrowLeft /></el-icon>
        </router-link>
        <div class="auth-status" aria-label="安全连接">
          <span class="status-dot" aria-hidden="true"></span>
          <span>SECURE / LOCAL</span>
        </div>
      </div>

      <section class="auth-card" aria-labelledby="login-title">
        <header class="auth-head">
          <div>
            <p class="auth-kicker">ACCOUNT ( {{ step === 'username' ? '01' : '02' }} )</p>
            <h1 id="login-title">登录</h1>
          </div>
          <div class="auth-dot-tile" aria-hidden="true">
            <DotMatrixNumber :value="step === 'username' ? '01' : '02'" :dot-size="4" :gap="3" />
            <span>5 × 7 / LED</span>
          </div>
        </header>

        <div class="auth-rule" aria-hidden="true"></div>

        <el-form
          ref="formRef"
          :model="form"
          :rules="rules"
          label-position="top"
          autocomplete="on"
          class="auth-form"
          @submit.prevent="handleSubmit"
        >
          <el-form-item prop="username" class="auth-field">
            <div class="auth-label-row">
              <label for="login-username">用户名</label>
              <span>ID</span>
            </div>
            <div
              class="username-input-wrap"
              :class="{ shake: shaking }"
              @animationend="shaking = false"
            >
              <el-input
                id="login-username"
                v-model="form.username"
                class="auth-input"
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
                <el-form-item prop="password" class="auth-field">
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
                    class="auth-input"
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
                  <span class="mono-note">SESSION / 7D</span>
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
                  class="auth-primary submit-button"
                  :disabled="loading"
                  :aria-busy="loading ? 'true' : undefined"
                >
                  <el-icon v-if="loading" class="is-loading" aria-hidden="true"><Loading /></el-icon>
                  <span>{{ loading ? '登录中…' : '登录' }}</span>
                  <el-icon v-if="!loading" aria-hidden="true"><Right /></el-icon>
                </button>
              </div>
            </div>
          </div>
        </el-form>

        <div class="auth-switch">
          <span class="auth-switch-index">( 02 )</span>
          <span>还没有账号？</span>
          <router-link to="/register" class="auth-link">创建账号</router-link>
        </div>
      </section>

      <footer class="auth-footer">
        <span>ENCRYPTED CHANNEL</span>
        <span>V.01</span>
      </footer>
    </div>
  </main>
</template>
