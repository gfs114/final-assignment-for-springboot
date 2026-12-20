<script setup>
import { computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Back, Moon, Sunny } from '@element-plus/icons-vue'
import { theme, toggleTheme } from '../../utils/theme.js'
import PhoneModel3D from '../../components/device/PhoneModel3D.vue'
import { annualPhones2026 } from '../../data/annualPhones2026.js'
import harmonyLicense from '../../assets/harmonyos-sans/LICENSE.txt?url'

const route = useRoute()
const router = useRouter()
const phone = computed(() => annualPhones2026.find(item => item.slug === route.params.slug))

watch(phone, (current) => {
  if (!current && route.name === 'annual-phone-explore') router.replace('/annual-2026')
}, { immediate: true })

function leaveExplore() {
  const back = window.history.state?.back
  if (back && router.resolve(back).path === '/annual-2026') {
    router.back()
  } else {
    router.replace({ path: '/annual-2026', query: { slide: phone.value.rank } })
  }
}
</script>

<template>
  <main v-if="phone" class="explore-page" :style="{ '--accent': phone.palette.accent }">
    <header>
      <button class="back" type="button" aria-label="返回年度手机" @click="leaveExplore">
        <el-icon><Back /></el-icon><span>年度手机</span>
      </button>
      <div class="identity">
        <p>{{ phone.award }}</p>
        <h1>{{ phone.name }}</h1>
      </div>
      <button type="button" class="theme-switch" :aria-label="theme === 'light' ? '切换深色' : '切换浅色'" @click="toggleTheme">
        <el-icon><Moon v-if="theme === 'light'" /><Sunny v-else /></el-icon>
      </button>
    </header>
    <PhoneModel3D :key="phone.slug" :phone="phone" active :auto-orbit="false" />
    <a v-if="phone.brand === 'HUAWEI'" class="credit" :href="harmonyLicense" target="_blank" rel="noopener">
      屏幕字体 HarmonyOS Sans
    </a>
  </main>
</template>

<style scoped>
.explore-page {
  --text-primary: light-dark(#1b1b20, #fbfaf8);
  --text-muted: light-dark(#575760, #c3c2c7);
  --tone: light-dark(color-mix(in srgb, var(--accent) 40%, #18120f), var(--accent));
  --rule: color-mix(in srgb, var(--text-primary) 14%, transparent);
  --surface: light-dark(#fff, #242426);
  display: grid;
  grid-template-rows: auto minmax(0, 1fr) auto;
  block-size: 100dvh;
  box-sizing: border-box;
  padding: max(1.4rem, env(safe-area-inset-top)) max(2vw, env(safe-area-inset-right)) max(1.5rem, env(safe-area-inset-bottom)) max(2vw, env(safe-area-inset-left));
  color: var(--text-primary);
  background:
    radial-gradient(ellipse at 50% 46%, color-mix(in srgb, var(--accent) 16%, transparent), transparent 65%),
    light-dark(#f7f7f6, #101012);
}

header {
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  align-items: center;
}

header button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 0.5rem;
  min-inline-size: 2.75rem;
  min-block-size: 2.75rem;
  border: 1px solid var(--rule);
  border-radius: 2rem;
  background: color-mix(in srgb, var(--surface) 72%, transparent);
  color: inherit;
  font: inherit;
  font-size: 0.875rem;
  cursor: pointer;
}

header button:hover {
  background: var(--surface);
  border-color: var(--tone);
}

header .el-icon {
  font-size: 1.2rem;
}

.back {
  justify-self: start;
  padding-inline: 1rem;
}

.theme-switch {
  justify-self: end;
}

.identity {
  text-align: center;
}

.identity p {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 0.7rem;
  margin: 0 0 0.25rem;
  color: var(--tone);
  font-size: 0.8125rem;
  letter-spacing: 0.12em;
  font-weight: 600;
}

.identity p::before,
.identity p::after {
  content: '';
  inline-size: 1.75rem;
  block-size: 1px;
  background: currentColor;
  opacity: 0.5;
}

h1 {
  margin: 0;
  font-size: clamp(1rem, 2vw, 1.625rem);
  font-weight: 650;
  line-height: 1.3;
  text-wrap: balance;
}

.credit {
  justify-self: center;
  margin-block-start: 0.75rem;
  color: var(--text-muted);
  font-size: 0.75rem;
  text-underline-offset: 0.18em;
}

@media (max-width: 44rem), (max-height: 32rem) {
  .explore-page {
    padding-block: max(0.75rem, env(safe-area-inset-top)) max(0.75rem, env(safe-area-inset-bottom));
  }

  header {
    grid-template-columns: 2.75rem minmax(0, 1fr) 2.75rem;
    gap: 0.35rem;
  }

  .back {
    padding: 0;
  }

  .back span {
    display: none;
  }
}

@media (max-height: 32rem) {
  .explore-page {
    padding-block: 0.25rem;
  }

  .identity p {
    display: none;
  }

  .credit {
    margin-block-start: 0.3rem;
    line-height: 1.15;
  }
}
</style>
