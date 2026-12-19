<script setup>
import { computed, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowLeft } from '@element-plus/icons-vue'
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
        <ArrowLeft aria-hidden="true" />
      </button>
      <h1>{{ phone.name }}</h1>
    </header>
    <PhoneModel3D :key="phone.slug" :phone="phone" active :auto-orbit="false" />
    <a v-if="phone.brand === 'HUAWEI'" class="credit" :href="harmonyLicense" target="_blank" rel="noopener">
      屏幕字体 HarmonyOS Sans
    </a>
  </main>
</template>

<style scoped>
.explore-page {
  --text-primary: light-dark(#212226, #f2f3f5);
  --text-muted: light-dark(#606266, #bfc2c8);
  display: grid;
  grid-template-rows: auto minmax(0, 1fr) auto;
  block-size: 100dvh;
  box-sizing: border-box;
  padding: max(0.75rem, env(safe-area-inset-top)) 1rem max(1.25rem, env(safe-area-inset-bottom));
  background:
    radial-gradient(ellipse at center, color-mix(in srgb, var(--accent) 14%, transparent), transparent 68%),
    var(--bg-page);
}

header {
  position: relative;
  display: grid;
  place-items: center;
  min-block-size: 2.75rem;
}

.back {
  position: absolute;
  inset-inline-start: 0;
  display: grid;
  place-items: center;
  inline-size: 2.75rem;
  aspect-ratio: 1;
  border: none;
  border-radius: 50%;
  background: color-mix(in srgb, var(--text-primary) 9%, transparent);
  color: var(--text-primary);
  cursor: pointer;
}

.back:hover {
  background: color-mix(in srgb, var(--text-primary) 15%, transparent);
}

.back svg {
  inline-size: 1.35rem;
}

h1 {
  margin: 0 3rem;
  color: var(--text-primary);
  font-size: clamp(1rem, 2vw, 1.35rem);
  font-weight: 600;
  line-height: 1.3;
  text-align: center;
}

.credit {
  justify-self: center;
  margin-block-start: 0.75rem;
  color: var(--text-muted);
  font-size: 0.7rem;
}

.explore-page :deep(.model-canvas) {
  touch-action: none;
}

.explore-page :deep(.fold-toggle) {
  min-block-size: 2.375rem;
  font-size: 0.875rem;
}

.explore-page :deep(.model-controls) {
  inset-block-end: -2.5rem;
}

.explore-page :deep(.manual-fold .model-controls) {
  inset-block-end: -4.75rem;
}

@media (max-width: 32rem) {
  .explore-page {
    padding-inline: 0.625rem;
  }

  .explore-page :deep(.model-controls) {
    gap: 0.35rem;
  }

  .explore-page :deep(.fold-toggle) {
    padding-inline: 0.5rem;
    font-size: 0.78rem;
  }
}
</style>
