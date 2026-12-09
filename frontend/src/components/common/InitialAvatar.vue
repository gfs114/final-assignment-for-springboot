<script setup>
import { computed } from 'vue'

const props = defineProps({
  name: { type: String, default: '' },
  size: { type: String, default: '2.25rem' },
  fontSize: { type: String, default: '' },
  title: { type: String, default: '' }
})

const initial = computed(() => {
  const cleaned = (props.name || '').trim()
  return Array.from(cleaned)[0] || '用'
})

const avatarStyle = computed(() => ({
  inlineSize: props.size,
  blockSize: props.size,
  fontSize: props.fontSize || `calc(${props.size} * 0.4)`
}))
</script>

<template>
  <span
    class="initial-avatar"
    aria-hidden="true"
    :title="title || undefined"
    :style="avatarStyle"
  >{{ initial }}</span>
</template>

<style scoped>
.initial-avatar {
  display: inline-grid;
  place-items: center;
  flex: none;
  border-radius: 50%;
  background: var(--color-primary-soft);
  color: var(--color-primary-ink);
  font-weight: 700;
  line-height: 1;
  user-select: none;
}
</style>
