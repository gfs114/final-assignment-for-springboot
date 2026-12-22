import runnerImgSrc from '../assets/zhang-run/zhang-runner.png'
import duckImgSrc from '../assets/zhang-run/zhang-duck.png'
import qiaoleziImgSrc from '../assets/zhang-run/qiaolezi.png'
import spriteBottleImgSrc from '../assets/zhang-run/sprite-bottle.png'
import treadmillImgSrc from '../assets/zhang-run/treadmill.png'
import bgmSrc from '../assets/zhang-run/bgm.m4a'
import meetRunnerSrc from '../assets/zhang-run/meet_runner.mp3'
import deathSrc from '../assets/zhang-run/death.mp3'

export const ZHANG_CANVAS_W_DESKTOP = 1200
export const ZHANG_CANVAS_W_NARROW = 640
export const ZHANG_CANVAS_W = ZHANG_CANVAS_W_DESKTOP
export const ZHANG_CANVAS_H = 300
export const MAX_PURPLE = 9
export const MAX_TREADMILL = 30

const HIGH_SCORE_KEY = 'zhang-run-high-score'
const GROUND_Y = 260
const PLAYER_X_DESKTOP = 100
const PLAYER_X_NARROW = 64
const PLAYER_W_STAND = 52
const PLAYER_H_STAND = 70
const PLAYER_W_DUCK = 48
const PLAYER_H_DUCK = 42
const PLAYER_GROUND_Y = GROUND_Y - PLAYER_H_STAND
const SPRITE_W = 44
const SPRITE_H = 40
const SPRITE_AIR_MIN_Y = 148
const SPRITE_AIR_MAX_Y = 185
const GRAVITY = 0.55
const JUMP_VEL = -11.5
const BASE_SPEED = 6
const MAX_SPEED = 20
const OBSTACLE_POOL_SIZE = 30
const FRAME_MS = 1000 / 60
const GAMEOVER_COOLDOWN_MS = 450
const FEEDBACK_DURATION_MS = 600
const BLINK_DURATION_MS = 400
const MONO_CYCLE_INTERVAL = 404
const MONO_CYCLE_DURATION = 202

const SKYLINE_SHAPES = [
  { w: 55, h: 70, yOff: 100 },
  { w: 38, h: 48, yOff: 122 },
  { w: 70, h: 85, yOff: 85 },
  { w: 42, h: 55, yOff: 115 },
  { w: 58, h: 65, yOff: 105 },
  { w: 33, h: 40, yOff: 130 },
  { w: 65, h: 75, yOff: 95 },
  { w: 46, h: 58, yOff: 112 },
  { w: 60, h: 72, yOff: 98 }
]

const CLOUD_PATTERNS = [
  [70, 18, 15, 8, 40, 12],
  [80, 20, 20, 10, 50, 14],
  [60, 16, 12, 7, 35, 10],
  [90, 22, 22, 11, 55, 15],
  [75, 18, 18, 9, 45, 13]
]

const LIGHT_THEME = {
  skyTop: '#dbeafe',
  skyMid: '#e8f2ff',
  skyBot: '#f0f7ff',
  skyline: '#c4d4e8',
  cloud: '#d7e4f2',
  chassis: '#c0c0c0',
  belt: '#2a2a2a',
  groove: '#3d3d3d',
  beltTop: '#555',
  beltBot: '#444',
  rail: '#999',
  railHighlight: '#bbb',
  horizon: '#535353',
  rollerStops: ['#ddd', '#fff', '#999', '#666'],
  rollerStroke: '#555',
  feedbackPurple: '#7e22ce',
  feedbackOrange: '#c2410c'
}

const DARK_THEME = {
  skyTop: '#0f172a',
  skyMid: '#162238',
  skyBot: '#1e293b',
  skyline: '#24344d',
  cloud: '#2e415e',
  chassis: '#35353c',
  belt: '#111114',
  groove: '#292930',
  beltTop: '#4a4a52',
  beltBot: '#2e2e35',
  rail: '#484852',
  railHighlight: '#62626e',
  horizon: '#686872',
  rollerStops: ['#666', '#9a9a9a', '#484848', '#2a2a2a'],
  rollerStroke: '#1e1e22',
  feedbackPurple: '#d8b4fe',
  feedbackOrange: '#fb923c'
}

const SPRITE_SOURCES = {
  runner: runnerImgSrc,
  duck: duckImgSrc,
  sprite: spriteBottleImgSrc,
  treadmill: treadmillImgSrc,
  qiaolezi: qiaoleziImgSrc
}

function readHighScore() {
  try {
    const val = Number.parseInt(localStorage.getItem(HIGH_SCORE_KEY) || '0', 10)
    return Number.isFinite(val) && val > 0 ? val : 0
  } catch {
    return 0
  }
}

function writeHighScore(value) {
  try {
    localStorage.setItem(HIGH_SCORE_KEY, String(Math.floor(value)))
  } catch {
  }
}

function positiveMod(value, mod) {
  return ((value % mod) + mod) % mod
}

export function createZhangRunEngine(canvas, options = {}) {
  const ctx = canvas.getContext('2d')
  const onUpdate = options.onUpdate || (() => {})
  const onReady = options.onReady || (() => {})

  let themeMode = options.theme === 'dark' ? 'dark' : 'light'
  let reducedMotion = Boolean(options.reducedMotion)
  let muted = Boolean(options.muted)
  let logicalWidth =
    options.logicalWidth === ZHANG_CANVAS_W_NARROW ? ZHANG_CANVAS_W_NARROW : ZHANG_CANVAS_W_DESKTOP
  let rafId = 0
  let lastTs = 0
  let destroyed = false

  const tintCanvas = document.createElement('canvas')
  const tintCtx = tintCanvas.getContext('2d')

  let bgmAudio = null
  let deathAudio = null
  let meetRunnerAudio = null

  function ensureBgmAudio() {
    if (!bgmAudio) {
      bgmAudio = new Audio(bgmSrc)
      bgmAudio.preload = 'none'
      bgmAudio.loop = true
      bgmAudio.volume = 0.4
      bgmAudio.muted = muted
    }
    return bgmAudio
  }

  function ensureDeathAudio() {
    if (!deathAudio) {
      deathAudio = new Audio(deathSrc)
      deathAudio.preload = 'none'
      deathAudio.volume = 0.7
      deathAudio.muted = muted
    }
    return deathAudio
  }

  function ensureMeetRunnerAudio() {
    if (!meetRunnerAudio) {
      meetRunnerAudio = new Audio(meetRunnerSrc)
      meetRunnerAudio.preload = 'none'
      meetRunnerAudio.volume = 0.6
      meetRunnerAudio.muted = muted
    }
    return meetRunnerAudio
  }

  const obstacles = []
  for (let i = 0; i < OBSTACLE_POOL_SIZE; i += 1) {
    obstacles.push({ x: 0, y: 0, w: 0, h: 0, type: '', active: false })
  }

  const popups = []
  const spriteKeys = Object.keys(SPRITE_SOURCES)
  const rawImages = {}

  const state = {
    gameState: 'waiting',
    imagesReady: false,
    imagesLoaded: 0,
    imagesTotal: spriteKeys.length,
    score: 0,
    displayScore: 0,
    highScore: readHighScore(),
    previousHighScore: 0,
    isNewRecord: false,
    isMonoMode: false,
    purpleLevel: 0,
    treadmillCount: 0,
    speed: BASE_SPEED,
    deathMessage: '',
    gameOverTs: 0,
    playerY: PLAYER_GROUND_Y,
    playerVy: 0,
    isJumping: false,
    isDucking: false,
    playerFrame: 0,
    animTick: 0,
    blinkRemainingMs: 0,
    obstacleTimer: 0,
    obstacleInterval: 1500,
    scoreTimer: 0,
    groundOff: 0,
    bgOff: 0
  }

  function getPalette() {
    return themeMode === 'dark' ? DARK_THEME : LIGHT_THEME
  }

  function getPlayerX() {
    return logicalWidth <= ZHANG_CANVAS_W_NARROW ? PLAYER_X_NARROW : PLAYER_X_DESKTOP
  }

  function syncResolution() {
    const dpr = Math.min(window.devicePixelRatio || 1, 3)
    const w = Math.round(logicalWidth * dpr)
    const h = Math.round(ZHANG_CANVAS_H * dpr)
    if (canvas.width !== w || canvas.height !== h) {
      canvas.width = w
      canvas.height = h
    }
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
    ctx.imageSmoothingEnabled = true
    ctx.imageSmoothingQuality = 'high'
  }

  function emitSnapshot() {
    onUpdate({
      gameState: state.gameState,
      imagesReady: state.imagesReady,
      imagesLoaded: state.imagesLoaded,
      imagesTotal: state.imagesTotal,
      displayScore: state.displayScore,
      highScore: state.highScore,
      isNewRecord: state.isNewRecord,
      isMonoMode: state.isMonoMode,
      purpleLevel: state.purpleLevel,
      treadmillCount: state.treadmillCount,
      deathMessage: state.deathMessage
    })
  }

  function handleImageSettled() {
    if (destroyed) return
    state.imagesLoaded += 1
    if (state.imagesLoaded >= state.imagesTotal && !state.imagesReady) {
      state.imagesReady = true
      onReady()
    }
    emitSnapshot()
    if (state.gameState !== 'playing') {
      render()
    }
  }

  for (let i = 0; i < spriteKeys.length; i += 1) {
    const key = spriteKeys[i]
    const img = new Image()
    img.onload = handleImageSettled
    img.onerror = handleImageSettled
    img.src = SPRITE_SOURCES[key]
    rawImages[key] = img
  }

  function addFeedbackPopup(text, kind) {
    const box = getPlayerDrawBox()
    popups.push({
      text,
      kind,
      x: box.x + box.w / 2,
      y: box.y - 8,
      elapsed: 0,
      duration: FEEDBACK_DURATION_MS
    })
  }

  function syncMonoCycle() {
    const nextMono =
      state.displayScore >= MONO_CYCLE_INTERVAL &&
      state.displayScore % MONO_CYCLE_INTERVAL < MONO_CYCLE_DURATION
    if (nextMono !== state.isMonoMode) {
      state.isMonoMode = nextMono
      return true
    }
    return false
  }

  function startGame() {
    if (!state.imagesReady) return
    if (state.gameState === 'gameOver' && performance.now() - state.gameOverTs < GAMEOVER_COOLDOWN_MS) {
      return
    }
    state.gameState = 'playing'
    state.score = 0
    state.displayScore = 0
    state.previousHighScore = state.highScore
    state.isNewRecord = false
    state.isMonoMode = false
    state.purpleLevel = 0
    state.treadmillCount = 0
    state.speed = BASE_SPEED
    state.deathMessage = ''
    state.playerY = PLAYER_GROUND_Y
    state.playerVy = 0
    state.isJumping = false
    state.isDucking = false
    state.playerFrame = 0
    state.animTick = 0
    state.blinkRemainingMs = 0
    state.obstacleTimer = 0
    state.obstacleInterval = 1200
    state.scoreTimer = 0
    state.groundOff = 0
    state.bgOff = 0
    popups.length = 0

    for (let i = 0; i < obstacles.length; i += 1) {
      obstacles[i].active = false
    }

    if (!muted) {
      const bgm = ensureBgmAudio()
      bgm.muted = false
      bgm.currentTime = 0
      bgm.play().catch(() => {})
    }

    emitSnapshot()
    startLoop()
  }

  function triggerGameOver(message) {
    state.gameState = 'gameOver'
    state.deathMessage = message
    state.gameOverTs = performance.now()
    state.blinkRemainingMs = 0

    const brokeRecord = state.displayScore > state.previousHighScore && state.displayScore > 0
    state.isNewRecord = brokeRecord
    if (state.displayScore > state.highScore) {
      state.highScore = state.displayScore
      writeHighScore(state.highScore)
    }

    if (bgmAudio) {
      bgmAudio.pause()
      bgmAudio.currentTime = 0
    }
    if (!muted) {
      const death = ensureDeathAudio()
      death.muted = false
      death.currentTime = 0
      death.play().catch(() => {})
    }

    emitSnapshot()
    render()
    stopLoop()
  }

  function jump() {
    if (state.gameState !== 'playing') return
    if (state.isDucking) return
    if (!state.isJumping) {
      state.playerVy = JUMP_VEL
      state.isJumping = true
    }
  }

  function setDuck(active) {
    if (state.gameState !== 'playing') {
      state.isDucking = false
      return
    }
    if (active) {
      if (state.isJumping && !state.isDucking) {
        state.playerVy += 4
      }
      state.isDucking = true
    } else {
      state.isDucking = false
    }
  }

  function spawnOne() {
    const slot = obstacles.find((item) => !item.active)
    if (!slot) return

    let rightmostX = 0
    for (let i = 0; i < obstacles.length; i += 1) {
      if (obstacles[i].active) {
        rightmostX = Math.max(rightmostX, obstacles[i].x + obstacles[i].w)
      }
    }
    const minSpawnX = Math.max(logicalWidth + 20, rightmostX + Math.round(145 + state.speed * 8))

    const r = Math.random()
    let type = 'treadmill'
    let w = 48
    let h = 48
    let y = GROUND_Y - h

    if (r < 0.25) {
      type = 'sprite-ground'
      w = SPRITE_W
      h = SPRITE_H
      y = GROUND_Y - h
    } else if (r < 0.42) {
      type = 'sprite-air'
      w = SPRITE_W
      h = SPRITE_H
      y = SPRITE_AIR_MIN_Y + Math.floor(Math.random() * (SPRITE_AIR_MAX_Y - SPRITE_AIR_MIN_Y + 1))
    } else if (r < 0.67) {
      type = 'qiaolezi'
      w = 28
      h = 42
      y = GROUND_Y - h - 8
    } else {
      type = 'treadmill'
      w = 48
      h = 48
      y = GROUND_Y - h
    }

    slot.type = type
    slot.x = minSpawnX + Math.random() * 80
    slot.y = y
    slot.w = w
    slot.h = h
    slot.active = true
  }

  function onHit(obstacle) {
    if (obstacle.type === 'sprite-ground' || obstacle.type === 'sprite-air') {
      triggerGameOver('被雪碧绊倒了！')
      return
    }

    if (obstacle.type === 'qiaolezi') {
      state.purpleLevel += 1
      addFeedbackPopup('+1 巧乐兹', 'qiaolezi')
      if (!reducedMotion) {
        state.blinkRemainingMs = BLINK_DURATION_MS
      }
      if (state.purpleLevel >= MAX_PURPLE) {
        triggerGameOver('张老师巧乐兹摄入过量！')
      } else {
        emitSnapshot()
      }
      return
    }

    if (obstacle.type === 'treadmill') {
      if (!muted) {
        const sfx = ensureMeetRunnerAudio()
        sfx.muted = false
        sfx.currentTime = 0
        sfx.play().catch(() => {})
      }

      const now = new Date()
      if (now.getHours() === 14 && now.getMinutes() === 30) {
        triggerGameOver('下午两点半还跑步？')
        return
      }

      state.treadmillCount += 1
      addFeedbackPopup('加速！', 'treadmill')
      if (!reducedMotion) {
        state.blinkRemainingMs = BLINK_DURATION_MS
      }
      if (state.treadmillCount >= MAX_TREADMILL) {
        triggerGameOver('你跑不过我你信吗')
      } else {
        state.speed = Math.min(state.speed + 0.5, MAX_SPEED)
        emitSnapshot()
      }
    }
  }

  function getPlayerDrawBox() {
    const playerX = getPlayerX()
    if (state.isDucking) {
      return {
        x: playerX,
        y: state.playerY + PLAYER_H_STAND - PLAYER_H_DUCK,
        w: PLAYER_W_DUCK,
        h: PLAYER_H_DUCK
      }
    }
    return {
      x: playerX,
      y: state.playerY,
      w: PLAYER_W_STAND,
      h: PLAYER_H_STAND
    }
  }

  // 按角色姿势和障碍物类型内缩碰撞框，命中后立即停用该对象，防止重复结算。
  function checkCollisions() {
    const box = getPlayerDrawBox()
    const px = box.x + 6
    const py = box.y + 5
    const pw = box.w - 12
    const ph = box.h - 10

    for (let i = 0; i < obstacles.length; i += 1) {
      const o = obstacles[i]
      if (!o.active) continue
      const pad = o.type === 'sprite-ground' || o.type === 'sprite-air' ? 5 : 2
      if (
        px < o.x + o.w - pad &&
        px + pw > o.x + pad &&
        py < o.y + o.h - pad &&
        py + ph > o.y + pad
      ) {
        o.active = false
        onHit(o)
        if (state.gameState !== 'playing') return
      }
    }
  }

  function update(dt, factor) {
    const inAir = state.isJumping || state.playerY < PLAYER_GROUND_Y
    if (inAir) {
      state.playerVy += GRAVITY * factor
      state.playerY += state.playerVy * factor
      if (state.playerY >= PLAYER_GROUND_Y) {
        state.playerY = PLAYER_GROUND_Y
        state.playerVy = 0
        state.isJumping = false
      }
    }

    if (!state.isJumping && !state.isDucking) {
      state.animTick += factor
      if (state.animTick >= 7) {
        state.animTick = 0
        state.playerFrame = state.playerFrame === 0 ? 1 : 0
      }
    }

    if (state.blinkRemainingMs > 0) {
      state.blinkRemainingMs = Math.max(0, state.blinkRemainingMs - dt)
    }

    for (let i = popups.length - 1; i >= 0; i -= 1) {
      popups[i].elapsed += dt
      if (!reducedMotion) {
        popups[i].y -= 0.55 * factor
      }
      if (popups[i].elapsed >= popups[i].duration) {
        popups.splice(i, 1)
      }
    }

    for (let i = 0; i < obstacles.length; i += 1) {
      const o = obstacles[i]
      if (!o.active) continue
      o.x -= state.speed * factor
      if (o.x + o.w < -60) {
        o.active = false
      }
    }

    checkCollisions()
    if (state.gameState !== 'playing') return

    state.scoreTimer += dt
    const tickInterval = Math.max(22, 120 - state.speed * 4.5)
    let needsEmit = false
    while (state.scoreTimer >= tickInterval) {
      state.scoreTimer -= tickInterval
      state.score += 1
      const nextDisplay = Math.floor(state.score / 4)
      if (nextDisplay !== state.displayScore) {
        state.displayScore = nextDisplay
        needsEmit = true
        if (syncMonoCycle()) {
          needsEmit = true
        }
      }
      const scoreBonus = Math.floor(state.score / 1000) * 0.1
      const targetSpeed = BASE_SPEED + scoreBonus
      state.speed = Math.max(state.speed, Math.min(targetSpeed, MAX_SPEED))
    }
    if (needsEmit) {
      emitSnapshot()
    }

    state.obstacleTimer += dt
    if (state.obstacleTimer >= state.obstacleInterval) {
      state.obstacleTimer = 0
      state.obstacleInterval = Math.max(550, 1400 + Math.random() * 2400 - state.speed * 35)
      spawnOne()
    }

    state.groundOff = (state.groundOff + state.speed * factor) % 60
    if (!reducedMotion) {
      state.bgOff = (state.bgOff + state.speed * 0.22 * factor) % (logicalWidth + 300)
    }
  }

  function drawBackground(palette) {
    const grad = ctx.createLinearGradient(0, 0, 0, GROUND_Y)
    grad.addColorStop(0, palette.skyTop)
    grad.addColorStop(0.65, palette.skyMid)
    grad.addColorStop(1, palette.skyBot)
    ctx.fillStyle = grad
    ctx.fillRect(0, 0, logicalWidth, GROUND_Y)

    const skylineSpan = logicalWidth + 240
    ctx.fillStyle = palette.skyline
    for (let i = 0; i < SKYLINE_SHAPES.length; i += 1) {
      const s = SKYLINE_SHAPES[i]
      const bx = Math.round(positiveMod(i * 170 - state.bgOff, skylineSpan) - 120)
      const by = GROUND_Y - s.h - s.yOff
      ctx.fillRect(bx, by, s.w, s.h)
    }

    if (!reducedMotion) {
      const cloudSpan = logicalWidth + 300
      ctx.fillStyle = palette.cloud
      for (let i = 0; i < CLOUD_PATTERNS.length; i += 1) {
        const p = CLOUD_PATTERNS[i]
        const cx = Math.round(positiveMod(i * 260 - state.bgOff * 0.55, cloudSpan) - 150)
        const cy = Math.round(28 + Math.sin(i * 2.1) * 22)
        ctx.fillRect(cx, cy, p[0], p[1])
        ctx.fillRect(cx + p[2], cy - p[3], p[4], p[5])
      }
    }
  }

  function drawTreadmillGround(palette) {
    const topY = GROUND_Y
    const bottomY = ZHANG_CANVAS_H
    const beltH = bottomY - topY

    ctx.fillStyle = palette.chassis
    ctx.fillRect(0, topY, logicalWidth, beltH)

    const rollerSpacing = 60
    const rollerCY = bottomY - 12
    const rollerW = 12
    for (let i = 0; i < Math.ceil(logicalWidth / rollerSpacing) + 2; i += 1) {
      const rx = Math.round(i * rollerSpacing - state.groundOff - rollerSpacing / 2)
      if (rx + rollerW < -10 || rx > logicalWidth + 10) continue
      const rollGrad = ctx.createLinearGradient(0, rollerCY - 5, 0, rollerCY + 5)
      rollGrad.addColorStop(0, palette.rollerStops[0])
      rollGrad.addColorStop(0.3, palette.rollerStops[1])
      rollGrad.addColorStop(0.6, palette.rollerStops[2])
      rollGrad.addColorStop(1, palette.rollerStops[3])
      ctx.fillStyle = rollGrad
      ctx.beginPath()
      ctx.roundRect(rx, rollerCY - 3, rollerW, 8, 3)
      ctx.fill()
      ctx.strokeStyle = palette.rollerStroke
      ctx.lineWidth = 0.8
      ctx.stroke()
    }

    const beltPad = 2
    ctx.fillStyle = palette.belt
    ctx.fillRect(0, topY + beltPad, logicalWidth, beltH - beltPad - 5)

    const grooveSpacing = 14
    const beltScroll = (state.groundOff * 0.85) % grooveSpacing
    ctx.strokeStyle = palette.groove
    ctx.lineWidth = 1
    for (let i = 0; i < Math.ceil(logicalWidth / grooveSpacing) + 2; i += 1) {
      const gx = Math.round(i * grooveSpacing - beltScroll)
      ctx.beginPath()
      ctx.moveTo(gx, topY + beltPad + 1)
      ctx.lineTo(gx, bottomY - 6)
      ctx.stroke()
    }

    ctx.strokeStyle = palette.beltTop
    ctx.lineWidth = 1
    ctx.beginPath()
    ctx.moveTo(0, topY + beltPad)
    ctx.lineTo(logicalWidth, topY + beltPad)
    ctx.stroke()

    ctx.strokeStyle = palette.beltBot
    ctx.lineWidth = 1.5
    ctx.beginPath()
    ctx.moveTo(0, bottomY - 5)
    ctx.lineTo(logicalWidth, bottomY - 5)
    ctx.stroke()

    ctx.fillStyle = palette.rail
    ctx.fillRect(0, topY, 3, beltH)
    ctx.fillRect(logicalWidth - 3, topY, 3, beltH)
    ctx.fillStyle = palette.railHighlight
    ctx.fillRect(0, topY, 1, beltH)
    ctx.fillRect(logicalWidth - 1, topY, 1, beltH)

    ctx.strokeStyle = palette.horizon
    ctx.lineWidth = 2.5
    ctx.beginPath()
    ctx.moveTo(0, topY)
    ctx.lineTo(logicalWidth, topY)
    ctx.stroke()
  }

  function drawObstacles() {
    for (let i = 0; i < obstacles.length; i += 1) {
      const o = obstacles[i]
      if (!o.active) continue
      let key = 'treadmill'
      if (o.type === 'sprite-ground' || o.type === 'sprite-air') {
        key = 'sprite'
      } else if (o.type === 'qiaolezi') {
        key = 'qiaolezi'
      }
      const img = rawImages[key]
      if (img && img.complete && img.naturalWidth > 0) {
        ctx.drawImage(img, Math.round(o.x), Math.round(o.y), o.w, o.h)
      }
    }
  }

  function drawPlayer() {
    const key = state.isDucking ? 'duck' : 'runner'
    const source = rawImages[key]
    if (!source || !source.complete || source.naturalWidth === 0) return

    const box = getPlayerDrawBox()
    const bobY =
      !state.isJumping && !state.isDucking && state.gameState === 'playing' && state.playerFrame === 1
        ? -2
        : 0
    const dx = Math.round(box.x)
    const dy = Math.round(box.y + bobY)

    const isDim =
      !reducedMotion &&
      state.blinkRemainingMs > 0 &&
      Math.floor(state.blinkRemainingMs / 100) % 2 === 1

    ctx.save()
    if (isDim) {
      ctx.globalAlpha = 0.35
    }

    if (state.purpleLevel > 0 && tintCtx) {
      const scale = Math.min(window.devicePixelRatio || 1, 2)
      const tw = Math.round(box.w * scale)
      const th = Math.round(box.h * scale)
      if (tintCanvas.width !== tw || tintCanvas.height !== th) {
        tintCanvas.width = tw
        tintCanvas.height = th
      }
      tintCtx.imageSmoothingEnabled = true
      tintCtx.clearRect(0, 0, tw, th)
      tintCtx.globalCompositeOperation = 'source-over'
      tintCtx.globalAlpha = 1
      tintCtx.drawImage(source, 0, 0, tw, th)
      tintCtx.globalCompositeOperation = 'source-atop'
      tintCtx.fillStyle = '#9b59b6'
      tintCtx.globalAlpha = 0.1 + (state.purpleLevel / MAX_PURPLE) * 0.62
      tintCtx.fillRect(0, 0, tw, th)
      tintCtx.globalCompositeOperation = 'source-over'
      tintCtx.globalAlpha = 1
      ctx.drawImage(tintCanvas, dx, dy, box.w, box.h)
    } else {
      ctx.drawImage(source, dx, dy, box.w, box.h)
    }

    ctx.restore()
  }

  function drawFeedbackPopups(palette) {
    if (!popups.length) return
    ctx.save()
    ctx.font = '700 14px Inter, ui-sans-serif, system-ui, "Microsoft YaHei", sans-serif'
    ctx.textAlign = 'center'
    for (let i = 0; i < popups.length; i += 1) {
      const p = popups[i]
      const progress = p.elapsed / p.duration
      const alpha = reducedMotion ? (progress > 0.8 ? (1 - progress) * 5 : 1) : Math.max(0, 1 - progress)
      ctx.globalAlpha = Math.min(1, Math.max(0, alpha))
      ctx.fillStyle = p.kind === 'qiaolezi' ? palette.feedbackPurple : palette.feedbackOrange
      ctx.fillText(p.text, Math.round(p.x), Math.round(p.y))
    }
    ctx.restore()
  }

  function render() {
    syncResolution()
    const palette = getPalette()
    drawBackground(palette)
    drawTreadmillGround(palette)
    drawObstacles()
    drawPlayer()
    drawFeedbackPopups(palette)
  }

  function loop(ts) {
    if (destroyed) return
    if (!lastTs) lastTs = ts
    const dt = Math.min(50, Math.max(0, ts - lastTs))
    lastTs = ts

    if (state.gameState === 'playing') {
      if (!document.hidden && dt > 0) {
        update(dt, dt / FRAME_MS)
        render()
      }
      if (state.gameState === 'playing') {
        rafId = window.requestAnimationFrame(loop)
      }
    }
  }

  function startLoop() {
    stopLoop()
    lastTs = 0
    rafId = window.requestAnimationFrame(loop)
  }

  function stopLoop() {
    if (rafId) {
      window.cancelAnimationFrame(rafId)
      rafId = 0
    }
  }

  function setLogicalWidth(nextWidth) {
    const normalized =
      nextWidth === ZHANG_CANVAS_W_NARROW ? ZHANG_CANVAS_W_NARROW : ZHANG_CANVAS_W_DESKTOP
    if (normalized === logicalWidth) return
    logicalWidth = normalized
    render()
  }

  function setMuted(value) {
    muted = Boolean(value)
    if (muted) {
      if (bgmAudio) {
        bgmAudio.muted = true
        bgmAudio.pause()
      }
      if (deathAudio) {
        deathAudio.muted = true
        deathAudio.pause()
      }
      if (meetRunnerAudio) {
        meetRunnerAudio.muted = true
        meetRunnerAudio.pause()
      }
      return
    }
    if (deathAudio) {
      deathAudio.muted = false
    }
    if (meetRunnerAudio) {
      meetRunnerAudio.muted = false
    }
    if (state.gameState === 'playing' && !document.hidden) {
      const bgm = ensureBgmAudio()
      bgm.muted = false
      bgm.play().catch(() => {})
    }
  }

  function setThemeMode(mode) {
    themeMode = mode === 'dark' ? 'dark' : 'light'
    render()
  }

  function setReducedMotion(value) {
    reducedMotion = Boolean(value)
    if (reducedMotion) {
      state.blinkRemainingMs = 0
    }
    render()
  }

  // 切到后台时重置帧计时并暂停音乐，回来后仍尊重静音设置。
  function handleVisibilityChange() {
    if (state.gameState !== 'playing') return
    if (document.hidden) {
      lastTs = 0
      if (bgmAudio) {
        bgmAudio.pause()
      }
    } else if (!muted && bgmAudio) {
      bgmAudio.play().catch(() => {})
    }
  }

  function destroy() {
    destroyed = true
    stopLoop()
    if (bgmAudio) {
      bgmAudio.pause()
      bgmAudio.currentTime = 0
    }
    if (deathAudio) {
      deathAudio.pause()
      deathAudio.currentTime = 0
    }
    if (meetRunnerAudio) {
      meetRunnerAudio.pause()
      meetRunnerAudio.currentTime = 0
    }
  }

  render()
  emitSnapshot()

  return {
    startGame,
    jump,
    setDuck,
    setLogicalWidth,
    setMuted,
    setThemeMode,
    setReducedMotion,
    handleVisibilityChange,
    destroy
  }
}
