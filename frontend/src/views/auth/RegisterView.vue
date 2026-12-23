<script setup>
import { reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowLeft, Loading, Right } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { register } from '../../api/auth.js'
import DotMatrixNumber from '../../components/auth/DotMatrixNumber.vue'
import '../../assets/auth-theme.css'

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
  <main id="main-content" class="dot-auth auth-page page-enter" tabindex="-1">
    <div class="auth-frame">
      <div class="auth-topbar" data-enter>
        <router-link to="/" class="auth-back" aria-label="返回首页">
          <el-icon aria-hidden="true"><ArrowLeft /></el-icon>
        </router-link>
        <div class="auth-status" aria-label="安全连接">
          <span class="status-dot" aria-hidden="true"></span>
          <span>SECURE / LOCAL</span>
        </div>
      </div>

      <section class="auth-card" aria-labelledby="register-title" data-enter>
        <header class="auth-head">
          <div>
            <p class="auth-kicker">NEW ACCOUNT ( 02 )</p>
            <h1 id="register-title">注册</h1>
          </div>
          <div class="auth-dot-tile" aria-hidden="true">
            <DotMatrixNumber :dot-size="4" :gap="3" />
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
          class="auth-form auth-form--register"
          @submit.prevent="submitRegister"
        >
          <el-form-item prop="username" class="auth-field">
            <div class="auth-label-row">
              <label for="register-username">用户名</label>
              <span>ID</span>
            </div>
            <el-input
              id="register-username"
              v-model="form.username"
              class="auth-input"
              autocomplete="username"
              placeholder="3 至 32 位字母、数字或下划线"
              maxlength="32"
              autofocus
            />
          </el-form-item>

          <el-form-item prop="nickname" class="auth-field">
            <div class="auth-label-row">
              <label for="register-nickname">昵称</label>
              <span>NAME</span>
            </div>
            <el-input
              id="register-nickname"
              v-model="form.nickname"
              class="auth-input"
              autocomplete="nickname"
              placeholder="请输入显示昵称"
              maxlength="50"
            />
          </el-form-item>

          <el-form-item prop="email" class="auth-field">
            <div class="auth-label-row">
              <label for="register-email">邮箱</label>
              <span>MAIL / OPTIONAL</span>
            </div>
            <el-input
              id="register-email"
              v-model="form.email"
              class="auth-input"
              type="email"
              autocomplete="email"
              placeholder="请输入邮箱（选填）"
              maxlength="128"
            />
          </el-form-item>

          <el-form-item prop="password" class="auth-field">
            <div class="auth-label-row">
              <label for="register-password">密码</label>
              <span>KEY</span>
            </div>
            <el-input
              id="register-password"
              v-model="form.password"
              class="auth-input"
              type="password"
              autocomplete="new-password"
              placeholder="至少 6 位密码"
              maxlength="64"
              show-password
            />
          </el-form-item>

          <el-form-item prop="confirmPassword" class="auth-field">
            <div class="auth-label-row">
              <label for="register-confirm-password">确认密码</label>
              <span>VERIFY</span>
            </div>
            <el-input
              id="register-confirm-password"
              v-model="form.confirmPassword"
              class="auth-input"
              type="password"
              autocomplete="new-password"
              placeholder="请再次输入密码"
              maxlength="64"
              show-password
            />
          </el-form-item>

          <button
            type="submit"
            class="auth-primary submit-button"
            :disabled="loading"
            :aria-busy="loading ? 'true' : undefined"
          >
            <el-icon v-if="loading" class="is-loading" aria-hidden="true"><Loading /></el-icon>
            <span>{{ loading ? '注册中…' : '创建账号' }}</span>
            <el-icon v-if="!loading" aria-hidden="true"><Right /></el-icon>
          </button>
        </el-form>

        <div class="auth-switch">
          <span class="auth-switch-index">( 01 )</span>
          <span>已有账号？</span>
          <router-link to="/login" class="auth-link">返回登录</router-link>
        </div>
      </section>

      <footer class="auth-footer">
        <span>ENCRYPTED CHANNEL</span>
        <span>V.02</span>
      </footer>
    </div>
  </main>
</template>
