<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowLeft, Loading } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { register } from '../../api/auth.js'
import AuthShaderBackdrop from '../../components/auth/AuthShaderBackdrop.vue'

const router = useRouter()
const formRef = ref()
const loading = ref(false)
const form = reactive({
  username: '',
  nickname: '',
  email: '',
  password: '',
  confirmPassword: ''
})

function validateUsername(rule, value, callback) {
  const username = value?.trim() || ''
  if (!username) callback(new Error('请输入用户名'))
  else if (!/^[a-zA-Z0-9_]{3,32}$/.test(username)) callback(new Error('用户名需为 3 至 32 位字母、数字或下划线'))
  else callback()
}

function validateNickname(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请输入昵称'))
  else callback()
}

function validateConfirm(rule, value, callback) {
  if (!value?.trim()) callback(new Error('请再次输入密码'))
  else if (value !== form.password) callback(new Error('两次输入的密码不一致'))
  else callback()
}

const rules = {
  username: [
    { required: true, validator: validateUsername, trigger: 'blur' }
  ],
  nickname: [
    { required: true, validator: validateNickname, trigger: 'blur' },
    { max: 50, message: '昵称不能超过 50 个字符', trigger: 'blur' }
  ],
  email: [
    { type: 'email', message: '请输入正确的邮箱地址', trigger: 'blur' },
    { max: 128, message: '邮箱不能超过 128 个字符', trigger: 'blur' }
  ],
  password: [
    { required: true, whitespace: true, message: '请输入密码', trigger: 'blur' },
    { min: 6, max: 64, message: '密码长度需为 6 至 64 位', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, validator: validateConfirm, trigger: ['blur', 'change'] }
  ]
}

async function submitRegister() {
  if (loading.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  loading.value = true
  try {
    await register({
      username: form.username.trim(),
      password: form.password,
      nickname: form.nickname.trim(),
      email: form.email.trim()
    })
    ElMessage.success('注册成功，请登录')
    await router.push('/login')
  } catch {
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main id="main-content" class="auth-page" tabindex="-1">
    <AuthShaderBackdrop :frame-offset="28500" />
    <router-link to="/" class="back-home-link">
      <el-icon aria-hidden="true"><ArrowLeft /></el-icon>
      <span>返回首页</span>
    </router-link>
    <section class="auth-card surface-panel" aria-labelledby="register-title">
      <div class="auth-card-head">
        <h1 id="register-title">注册</h1>
      </div>
      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-position="top"
        autocomplete="on"
        @submit.prevent="submitRegister"
      >
        <el-form-item prop="username">
          <label for="register-username">用户名</label>
          <el-input
            id="register-username"
            v-model="form.username"
            autocomplete="username"
            placeholder="请输入 3 至 32 位用户名"
            maxlength="32"
            autofocus
          />
        </el-form-item>
        <el-form-item prop="nickname">
          <label for="register-nickname">昵称</label>
          <el-input
            id="register-nickname"
            v-model="form.nickname"
            autocomplete="nickname"
            placeholder="请输入显示昵称"
            maxlength="50"
          />
        </el-form-item>
        <el-form-item prop="email">
          <label for="register-email">邮箱</label>
          <el-input
            id="register-email"
            v-model="form.email"
            type="email"
            autocomplete="email"
            placeholder="请输入邮箱（选填）"
            maxlength="128"
          />
        </el-form-item>
        <el-form-item prop="password">
          <label for="register-password">密码</label>
          <el-input
            id="register-password"
            v-model="form.password"
            type="password"
            autocomplete="new-password"
            placeholder="请输入至少 6 位密码"
            maxlength="64"
            show-password
          />
        </el-form-item>
        <el-form-item prop="confirmPassword">
          <label for="register-confirm-password">确认密码</label>
          <el-input
            id="register-confirm-password"
            v-model="form.confirmPassword"
            type="password"
            autocomplete="new-password"
            placeholder="请再次输入密码"
            maxlength="64"
            show-password
          />
        </el-form-item>
        <button
          type="submit"
          class="primary-action submit-button"
          :disabled="loading"
          :aria-busy="loading ? 'true' : undefined"
        >
          <el-icon v-if="loading" class="is-loading" aria-hidden="true"><Loading /></el-icon>
          <span>{{ loading ? '注册中…' : '注册' }}</span>
        </button>
      </el-form>
      <p class="auth-login-hint">
        <span>已有账号？</span>
        <router-link to="/login" class="login-link">立即登录</router-link>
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
  inline-size: min(100%, 28rem);
  padding: 2.25rem;
  border-color: color-mix(in srgb, var(--border-color) 75%, transparent);
  background: color-mix(in srgb, var(--bg-surface) 88%, transparent);
  backdrop-filter: blur(20px) saturate(135%);
  box-shadow: var(--shadow-md);
}

.auth-card-head {
  margin-block-end: 1.5rem;
}

.el-form {
  display: grid;
  gap: 1rem;
}

:deep(.el-form-item) {
  margin-block-end: 0;
}

:deep(.el-form-item__content) {
  display: grid;
  gap: 0.4rem;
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

.submit-button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.5rem;
  inline-size: 100%;
  margin-block-start: 0.25rem;
}

.auth-login-hint {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 0.25rem;
  margin-block-start: 1.5rem;
  color: var(--text-secondary);
  font-size: 0.875rem;
}

.login-link {
  color: var(--color-primary-ink);
  font-weight: 700;
  text-decoration: none;
  transition: opacity var(--dur-fast) ease, transform var(--dur-press) var(--ease-out);
}

.login-link:active {
  transform: scale(0.97);
}

@media (hover: hover) and (pointer: fine) {
  .back-home-link:hover {
    color: var(--color-primary-ink);
  }

  .login-link:hover {
    opacity: 0.85;
  }
}

@media (max-width: 30rem) {
  .auth-card {
    padding: 1.5rem;
  }
}

@media (prefers-reduced-motion: reduce) {
  .back-home-link,
  .login-link {
    transition-property: opacity;
  }

  .back-home-link:active,
  .login-link:active,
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
