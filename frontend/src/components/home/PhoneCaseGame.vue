<script setup>
import { computed, onMounted, ref } from 'vue'

const props = defineProps({ renderShell: { type: Function, required: true } })
const emit = defineEmits(['exit'])
const dialog = ref(null)
const shell = ref(null)
const layout = ref(null)
const prompts = ref([])
const hits = ref([])
const score = computed(() => hits.value.filter(Boolean).length)
const letter = computed(() => prompts.value[hits.value.length])
const elapsed = ref('')
let startedAt = 0

// 每轮随机出完四个键，换轮时避免连续两次出现同一个提示。
function restart() {
  const sequence = []
  for (let round = 0; round < 2; round++) {
    const keys = Object.keys(layout.value.keys)
    while (keys.length) {
      const choices = keys.filter(key => key !== sequence.at(-1))
      const key = choices[Math.floor(Math.random() * choices.length)]
      sequence.push(key)
      keys.splice(keys.indexOf(key), 1)
    }
  }
  hits.value = []
  prompts.value = sequence
  // 重开时按钮会被卸载，焦点留在弹窗内才能继续用键盘答题。
  dialog.value.focus()
  startedAt = performance.now()
}

function press(key) {
  if (!letter.value) return
  const hit = key === letter.value
  hits.value.push(hit)
  const button = dialog.value.querySelector('[data-key="' + key + '"]')
  const color = hit ? '#65ffca' : '#ff7b72'
  button.animate([
    { transform: 'scale(.88)', boxShadow: '0 0 0 3px ' + color, backgroundColor: color + '55' },
    { transform: 'scale(1)', boxShadow: '0 0 0 0 transparent', backgroundColor: 'transparent' }
  ], { duration: 230 })
  if (!letter.value) elapsed.value = ((performance.now() - startedAt) / 1000).toFixed(1)
}

function onKey(event) {
  if (event.ctrlKey || event.altKey || event.metaKey || event.repeat) return
  const key = event.key.toUpperCase()
  if (Object.hasOwn(layout.value.keys, key)) {
    event.preventDefault()
    press(key)
  }
}

onMounted(() => {
  layout.value = props.renderShell(shell.value)
  dialog.value.showModal()
  restart()
})
</script>

<template>
  <dialog ref="dialog" class="case-game" aria-label="小米 17 Pro Max 游戏壳"
          @keydown.stop="onKey" @wheel.stop @touchmove.stop @close="emit('exit')">
    <div class="game-bar">
      <strong>背屏挑战</strong>
      <button type="button" @click="dialog.close()">退出游戏</button>
    </div>
    <div class="score" aria-live="polite">
      <span v-if="letter">按下背屏显示的字母 · {{ score }} 分</span>
      <span v-else>答对 {{ score }} / {{ prompts.length }} · {{ elapsed }} 秒</span>
      <div class="rounds" aria-hidden="true">
        <i v-for="(_, i) in prompts" :key="i" :class="{ hit: hits[i], miss: hits[i] === false }"></i>
      </div>
    </div>
    <div class="phone">
      <canvas ref="shell" width="860" height="1720" aria-hidden="true"></canvas>
      <template v-if="layout">
        <output class="screen" :class="{ result: !letter }" :style="layout.screen">{{ letter || score + '/' + prompts.length }}</output>
        <button v-for="(position, key) in layout.keys" :key="key" class="case-key"
                :data-key="key" :aria-label="key" :style="position" :disabled="!letter"
                type="button" @click="press(key)"></button>
        <button v-if="!letter" type="button" class="retry" @click="restart">再玩一局</button>
      </template>
    </div>
  </dialog>
</template>

<style scoped>
:global(html:has(.case-game[open])) { overflow: hidden; }
.case-game {
  width: min(94vw, calc(50dvh - 65px), 30rem);
  max-width: none;
  max-height: none;
  border: 0;
  padding: 0;
  margin: auto;
  background: transparent;
  color: #effff9;
  overflow: visible;
  user-select: none;
}
.case-game::backdrop {
  background: radial-gradient(ellipse at center, #13463d, #061614 75%);
}
.game-bar, .rounds { display: flex; align-items: center; justify-content: space-between; }
.game-bar strong { font-size: 1.15rem; }
button {
  font: inherit;
  color: inherit;
  background: #ffffff12;
  border: 1px solid #ffffff42;
  border-radius: 2rem;
  padding: .5rem .9rem;
  cursor: pointer;
  touch-action: manipulation;
}
button:focus-visible { outline: 2px solid #8fe4c5; outline-offset: 2px; }
.score { margin: .65rem auto 1rem; font-size: .9rem; text-align: center; }
.rounds { gap: 5px; margin: .6rem 2% 0; }
.rounds i { flex: 1; height: 4px; background: #ffffff30; border-radius: 4px; }
.rounds .hit { background: #65ffca; }
.rounds .miss { background: #ff7b72; }
.phone { position: relative; container-type: inline-size; }
canvas { display: block; width: 100%; height: auto; }
.screen, .case-key, .retry { position: absolute; translate: -50% -50%; }
.screen {
  display: grid;
  place-items: center;
  width: 33%;
  aspect-ratio: 1;
  color: #7affd5;
  font: 800 15cqw/1 "JetBrains Mono Variable", monospace;
  text-shadow: 0 0 12px #36ffd999;
}
.screen.result { font-size: 11cqw; }
.case-key {
  width: 15.5%;
  aspect-ratio: 1;
  border: 0;
  padding: 0;
  background: transparent;
  border-radius: 50%;
}
.case-key:hover:enabled { box-shadow: 0 0 0 2px #ffffff70; }
.case-key:disabled { cursor: default; }
.retry {
  left: 50%;
  top: 81%;
  background: #8fe4c5;
  color: #06231b;
  font-weight: 600;
}
@media (max-height: 600px) and (orientation: landscape) {
  .case-game[open] {
    display: grid;
    width: min(94vw, 15rem + 49dvh);
    grid-template-columns: 1fr 49dvh;
    grid-template-rows: 1fr 1fr;
    column-gap: 1rem;
  }
  .game-bar { align-self: end; flex-wrap: wrap; }
  .score { width: 100%; }
  .phone { grid-area: 1 / 2 / 3 / 3; }
  .retry { white-space: nowrap; }
}
</style>
