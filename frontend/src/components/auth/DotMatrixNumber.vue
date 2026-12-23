<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'

const props = defineProps({
  value: { type: String, default: '' },
  dotSize: { type: Number, default: 4 },
  gap: { type: Number, default: 3 },
  label: { type: String, default: '' }
})

// 页面页头未传入 value 时显示本地日期，日号统一补足两位。
function getLocalDay() {
  return String(new Date().getDate()).padStart(2, '0')
}

const currentDay = ref(getLocalDay())
let midnightTimer = 0

// 页面跨天仍保持打开时，在本地午夜自动刷新日号。
function scheduleMidnightRefresh() {
  window.clearTimeout(midnightTimer)
  const now = new Date()
  const nextMidnight = new Date(now)
  nextMidnight.setHours(24, 0, 0, 50)
  midnightTimer = window.setTimeout(() => {
    currentDay.value = getLocalDay()
    scheduleMidnightRefresh()
  }, nextMidnight.getTime() - now.getTime())
}

onMounted(scheduleMidnightRefresh)
onBeforeUnmount(() => window.clearTimeout(midnightTimer))

const glyphs = {
  '0': [
    '01110',
    '10001',
    '10011',
    '10101',
    '11001',
    '10001',
    '01110'
  ],
  '1': [
    '00100',
    '01100',
    '00100',
    '00100',
    '00100',
    '00100',
    '01110'
  ],
  '2': [
    '01110',
    '10001',
    '00001',
    '00010',
    '00100',
    '01000',
    '11111'
  ],
  '3': [
    '11110',
    '00001',
    '00001',
    '01110',
    '00001',
    '00001',
    '11110'
  ],
  '4': [
    '00010',
    '00110',
    '01010',
    '10010',
    '11111',
    '00010',
    '00010'
  ],
  '5': [
    '11111',
    '10000',
    '10000',
    '11110',
    '00001',
    '00001',
    '11110'
  ],
  '6': [
    '01110',
    '10000',
    '10000',
    '11110',
    '10001',
    '10001',
    '01110'
  ],
  '7': [
    '11111',
    '00001',
    '00010',
    '00100',
    '01000',
    '01000',
    '01000'
  ],
  '8': [
    '01110',
    '10001',
    '10001',
    '01110',
    '10001',
    '10001',
    '01110'
  ],
  '9': [
    '01110',
    '10001',
    '10001',
    '01111',
    '00001',
    '00001',
    '01110'
  ],
  ' ': [
    '00000',
    '00000',
    '00000',
    '00000',
    '00000',
    '00000',
    '00000'
  ]
}

const displayValue = computed(() => props.value || currentDay.value)

const matrix = computed(() => {
  const chars = displayValue.value.split('')
  return Array.from({ length: 7 }, (_, row) => (
    chars.flatMap((char, index) => {
      const glyph = glyphs[char] || glyphs[' ']
      const dots = glyph[row].split('').map(Number)
      return index < chars.length - 1 ? [...dots, 0] : dots
    })
  ))
})
</script>

<template>
  <span
    class="dot-matrix"
    role="img"
    :aria-label="label || displayValue"
    :style="{ '--dot-size': `${dotSize}px`, '--dot-gap': `${gap}px` }"
  >
    <span v-for="(row, rowIndex) in matrix" :key="rowIndex" class="dot-row">
      <span
        v-for="(on, columnIndex) in row"
        :key="columnIndex"
        class="dot"
        :class="{ on }"
      ></span>
    </span>
  </span>
</template>

<style scoped>
.dot-matrix {
  display: inline-grid;
  gap: var(--dot-gap);
  line-height: 0;
}

.dot-row {
  display: flex;
  gap: var(--dot-gap);
}

.dot {
  inline-size: var(--dot-size);
  block-size: var(--dot-size);
  flex: none;
  border-radius: 50%;
  background: var(--auth-dot-off, #d8d9d9);
}

.dot.on {
  background: var(--auth-ink, #040404);
}
</style>
