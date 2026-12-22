import {
  CACTUS_LARGE_SPRITES,
  CACTUS_SMALL_SPRITES,
  CLOUD_SPRITE,
  MOON_SPRITES,
  PTERODACTYL_SPRITES,
  RESTART_ICON_SPRITE,
  STAR_SPRITES,
  TREX_SPRITES,
  drawMatrix,
  drawPixelText,
  measurePixelText
} from './dinoSprites.js'

export const CANVAS_WIDTH = 600
export const CANVAS_HEIGHT = 150

const HIGH_SCORE_STORAGE_KEY = 'dino-runner-high-score'
const PIXEL_SIZE = 2
const HORIZON_Y = 134
const GROUND_BOTTOM_Y = 138
const TREX_X = 25
const TREX_STAND_HEIGHT = 48
const TREX_DUCK_HEIGHT = 30
const TREX_GROUND_Y = GROUND_BOTTOM_Y - TREX_STAND_HEIGHT
const TREX_DUCK_Y = GROUND_BOTTOM_Y - TREX_DUCK_HEIGHT
const INITIAL_SPEED = 6
const MAX_SPEED = 13
const ACCELERATION = 0.001
const DISTANCE_COEFFICIENT = 0.025
const GRAVITY = 0.6
const INITIAL_JUMP_VELOCITY = -10.5
const SHORT_HOP_VELOCITY = -6
const MIN_JUMP_OFFSET = 34
const SPEED_DROP_COEFFICIENT = 3
const GAMEOVER_COOLDOWN_MS = 550
const NIGHT_INTERVAL_SCORE = 700
const NIGHT_DURATION_MS = 12000
const NIGHT_FADE_SPEED = 0.035
const PTERODACTYL_MIN_SCORE = 450
const MAX_OBSTACLE_DUPLICATION = 2
const FRAME_MS = 1000 / 60

const LIGHT_PALETTE = {
  bg: [255, 255, 255],
  ink: [83, 83, 83],
  muted: [118, 118, 118],
  cloud: [186, 186, 186],
  accent: [200, 16, 26]
}

const DARK_PALETTE = {
  bg: [27, 27, 27],
  ink: [188, 188, 188],
  muted: [140, 140, 140],
  cloud: [84, 84, 84],
  accent: [255, 107, 114]
}

const NIGHT_FROM_LIGHT_PALETTE = {
  bg: [24, 24, 27],
  ink: [216, 216, 222],
  muted: [158, 158, 168],
  cloud: [94, 94, 108],
  accent: [255, 117, 124]
}

const NIGHT_FROM_DARK_PALETTE = {
  bg: [242, 242, 244],
  ink: [66, 66, 72],
  muted: [108, 108, 116],
  cloud: [176, 176, 184],
  accent: [200, 16, 26]
}

const TREX_STAND_BOXES = [
  { x: 22, y: 2, w: 18, h: 14 },
  { x: 6, y: 18, w: 24, h: 16 },
  { x: 10, y: 34, w: 16, h: 10 }
]

const TREX_DUCK_BOXES = [
  { x: 4, y: 4, w: 50, h: 20 }
]

const PTERODACTYL_BOXES = [
  { x: 4, y: 12, w: 16, h: 10 },
  { x: 16, y: 10, w: 24, h: 14 }
]

const PTERODACTYL_Y_POSITIONS = [50, 74, 98]

function randomInt(min, max) {
  return Math.floor(Math.random() * (max - min + 1)) + min
}

function lerpChannel(a, b, t) {
  return Math.round(a + (b - a) * t)
}

function lerpRgb(c1, c2, t) {
  return `rgb(${lerpChannel(c1[0], c2[0], t)} ${lerpChannel(c1[1], c2[1], t)} ${lerpChannel(c1[2], c2[2], t)})`
}

function formatScore(value) {
  return String(Math.min(99999, Math.max(0, Math.floor(value)))).padStart(5, '0')
}

function readHighScore() {
  try {
    const raw = Number.parseInt(localStorage.getItem(HIGH_SCORE_STORAGE_KEY) || '0', 10)
    return Number.isFinite(raw) && raw > 0 ? Math.min(99999, raw) : 0
  } catch {
    return 0
  }
}

function writeHighScore(value) {
  try {
    localStorage.setItem(HIGH_SCORE_STORAGE_KEY, String(Math.min(99999, Math.floor(value))))
  } catch {
  }
}

function buildTerrainPattern(length) {
  const bumps = []
  const pebbles = []
  let cursor = 110
  while (cursor < length - 40) {
    const type = Math.random() > 0.45 ? 'hill' : 'dip'
    const width = randomInt(14, 28)
    bumps.push({ x: cursor, width, type })
    cursor += width + randomInt(64, 150)
  }
  for (let x = 8; x < length; x += randomInt(14, 34)) {
    pebbles.push({
      x,
      y: HORIZON_Y + randomInt(4, 10),
      w: Math.random() > 0.65 ? 4 : 2
    })
  }
  return { length, bumps, pebbles }
}

function boxesIntersect(a, b) {
  return (
    a.x < b.x + b.w &&
    a.x + a.w > b.x &&
    a.y < b.y + b.h &&
    a.y + a.h > b.y
  )
}

export function createDinoEngine(canvas, options = {}) {
  const ctx = canvas.getContext('2d')
  const audio = options.audio
  const onStatusChange = options.onStatusChange || (() => {})
  const onMilestone = options.onMilestone || (() => {})

  let themeMode = options.theme === 'dark' ? 'dark' : 'light'
  let reducedMotion = Boolean(options.reducedMotion)
  let rafId = 0
  let lastTimestamp = 0
  let destroyed = false

  const terrain = buildTerrainPattern(1200)

  const state = {
    status: 'idle',
    speed: INITIAL_SPEED,
    distance: 0,
    score: 0,
    highScore: readHighScore(),
    initialHighScore: 0,
    beatHighScore: false,
    horizonOffset: 0,
    horizonVisibleWidth: 68,
    gameOverTimestamp: 0,
    lastMilestone: 0,
    flashActive: false,
    flashScore: 0,
    flashTimer: 0,
    flashCount: 0,
    dino: {
      x: TREX_X,
      y: TREX_GROUND_Y,
      vy: 0,
      jumping: false,
      ducking: false,
      speedDrop: false,
      jumpHeld: false,
      runTimer: 0,
      runFrame: 0,
      blinkTimer: 0,
      nextBlinkMs: randomInt(2500, 5500),
      blinking: false
    },
    clouds: [],
    obstacles: [],
    obstacleHistory: [],
    night: {
      inverted: false,
      fade: 0,
      timerMs: 0,
      lastCycle: 0,
      moonPhase: 0,
      moonX: CANVAS_WIDTH - 90,
      stars: [
        { x: 140, y: 34, spriteIndex: 0 },
        { x: 380, y: 54, spriteIndex: 1 }
      ]
    }
  }

  function syncCanvasResolution() {
    const dpr = Math.min(window.devicePixelRatio || 1, 3)
    const targetWidth = Math.round(CANVAS_WIDTH * dpr)
    const targetHeight = Math.round(CANVAS_HEIGHT * dpr)
    if (canvas.width !== targetWidth || canvas.height !== targetHeight) {
      canvas.width = targetWidth
      canvas.height = targetHeight
    }
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
    ctx.imageSmoothingEnabled = false
  }

  function getActiveColors() {
    const base = themeMode === 'dark' ? DARK_PALETTE : LIGHT_PALETTE
    const nightTarget = themeMode === 'dark' ? NIGHT_FROM_DARK_PALETTE : NIGHT_FROM_LIGHT_PALETTE
    const t = state.night.fade
    if (t <= 0.001) {
      return {
        bg: lerpRgb(base.bg, base.bg, 0),
        ink: lerpRgb(base.ink, base.ink, 0),
        muted: lerpRgb(base.muted, base.muted, 0),
        cloud: lerpRgb(base.cloud, base.cloud, 0),
        accent: lerpRgb(base.accent, base.accent, 0)
      }
    }
    return {
      bg: lerpRgb(base.bg, nightTarget.bg, t),
      ink: lerpRgb(base.ink, nightTarget.ink, t),
      muted: lerpRgb(base.muted, nightTarget.muted, t),
      cloud: lerpRgb(base.cloud, nightTarget.cloud, t),
      accent: lerpRgb(base.accent, nightTarget.accent, t)
    }
  }

  function notifyStatus() {
    onStatusChange({
      status: state.status,
      score: state.score,
      highScore: state.highScore,
      beatHighScore: state.beatHighScore
    })
  }

  function spawnCloud(initialX) {
    state.clouds.push({
      x: initialX ?? CANVAS_WIDTH + randomInt(20, 80),
      y: randomInt(28, 74),
      gap: randomInt(110, 320)
    })
  }

  function pickObstacleType() {
    const candidates = ['cactusSmall', 'cactusLarge']
    if (state.score >= PTERODACTYL_MIN_SCORE) {
      candidates.push('pterodactyl')
    }
    for (let attempt = 0; attempt < 5; attempt += 1) {
      const choice = candidates[randomInt(0, candidates.length - 1)]
      const repeated =
        state.obstacleHistory.length >= MAX_OBSTACLE_DUPLICATION &&
        state.obstacleHistory
          .slice(0, MAX_OBSTACLE_DUPLICATION)
          .every((item) => item === choice)
      if (!repeated) return choice
    }
    return 'cactusSmall'
  }

  function spawnObstacle() {
    const type = pickObstacleType()
    state.obstacleHistory.unshift(type)
    if (state.obstacleHistory.length > MAX_OBSTACLE_DUPLICATION) {
      state.obstacleHistory.pop()
    }

    if (type === 'pterodactyl') {
      const y = PTERODACTYL_Y_POSITIONS[randomInt(0, PTERODACTYL_Y_POSITIONS.length - 1)]
      const width = 46
      const minGap = Math.round(width * state.speed + 150 * 0.6)
      state.obstacles.push({
        type,
        x: CANVAS_WIDTH + 12,
        y,
        width,
        height: 40,
        speedOffset: Math.random() > 0.5 ? 0.8 : -0.8,
        wingTimer: 0,
        wingFrame: 0,
        gap: randomInt(minGap, Math.round(minGap * 1.5))
      })
      return
    }

    const isLarge = type === 'cactusLarge'
    const unitWidth = isLarge ? 26 : 18
    const height = isLarge ? 50 : 36
    const maxSize = state.speed > 7.2 && state.score >= 60 ? 3 : state.score >= 30 ? 2 : 1
    const size = randomInt(1, maxSize)
    const variants = []
    for (let i = 0; i < size; i += 1) {
      variants.push(randomInt(0, 2))
    }
    const width = unitWidth * size
    const minBaseGap = isLarge ? 120 : 108
    const minGap = Math.round(width * state.speed * 0.55 + minBaseGap * 0.85 + state.speed * 10)
    state.obstacles.push({
      type,
      x: CANVAS_WIDTH + 12,
      y: GROUND_BOTTOM_Y - height,
      width,
      height,
      size,
      unitWidth,
      variants,
      speedOffset: 0,
      gap: randomInt(minGap, Math.round(minGap * 1.5))
    })
  }

  function getDinoHitboxes() {
    const dino = state.dino
    const source = dino.ducking && !dino.jumping ? TREX_DUCK_BOXES : TREX_STAND_BOXES
    return source.map((box) => ({
      x: dino.x + box.x,
      y: dino.y + box.y,
      w: box.w,
      h: box.h
    }))
  }

  function getObstacleHitboxes(obstacle) {
    if (obstacle.type === 'pterodactyl') {
      return PTERODACTYL_BOXES.map((box) => ({
        x: obstacle.x + box.x,
        y: obstacle.y + box.y,
        w: box.w,
        h: box.h
      }))
    }
    if (obstacle.type === 'cactusLarge') {
      return [
        { x: obstacle.x + 6, y: obstacle.y + 3, w: obstacle.width - 12, h: 14 },
        { x: obstacle.x + 3, y: obstacle.y + 15, w: obstacle.width - 6, h: 32 }
      ]
    }
    return [
      { x: obstacle.x + 4, y: obstacle.y + 2, w: obstacle.width - 8, h: 10 },
      { x: obstacle.x + 2, y: obstacle.y + 10, w: obstacle.width - 4, h: 24 }
    ]
  }

  // 先按横向距离排除前方障碍，再用分块碰撞框判断，减少透明边缘的误判。
  function hasCollision() {
    if (!state.obstacles.length) return false
    const first = state.obstacles[0]
    if (first.x > state.dino.x + 62 || first.x + first.width < state.dino.x) {
      return false
    }
    const dinoBoxes = getDinoHitboxes()
    const obsBoxes = getObstacleHitboxes(first)
    for (let i = 0; i < dinoBoxes.length; i += 1) {
      for (let j = 0; j < obsBoxes.length; j += 1) {
        if (boxesIntersect(dinoBoxes[i], obsBoxes[j])) {
          return true
        }
      }
    }
    return false
  }

  function resetRun(skipIntro) {
    state.status = skipIntro ? 'running' : 'intro'
    state.speed = INITIAL_SPEED
    state.distance = 0
    state.score = 0
    state.initialHighScore = state.highScore
    state.beatHighScore = false
    state.horizonOffset = 0
    state.horizonVisibleWidth = skipIntro ? CANVAS_WIDTH : 68
    state.lastMilestone = 0
    state.flashActive = false
    state.flashTimer = 0
    state.flashCount = 0
    state.obstacles = []
    state.obstacleHistory = []
    state.clouds = []
    if (!reducedMotion) {
      spawnCloud(CANVAS_WIDTH - 120)
    }
    state.night.inverted = false
    state.night.fade = 0
    state.night.timerMs = 0
    state.night.lastCycle = 0
    state.night.moonX = CANVAS_WIDTH - 90

    state.dino.y = TREX_GROUND_Y
    state.dino.vy = 0
    state.dino.jumping = false
    state.dino.ducking = false
    state.dino.speedDrop = false
    state.dino.runTimer = 0
    state.dino.runFrame = 0
    state.dino.blinking = false
    notifyStatus()
  }

  function startJump() {
    if (state.status === 'idle') {
      resetRun(false)
      state.dino.jumping = true
      state.dino.jumpHeld = true
      state.dino.vy = INITIAL_JUMP_VELOCITY
      audio?.playJump()
      return
    }
    if (state.status === 'gameover') {
      if (performance.now() - state.gameOverTimestamp >= GAMEOVER_COOLDOWN_MS) {
        resetRun(true)
        audio?.playJump()
      }
      return
    }
    if (!state.dino.jumping) {
      state.dino.ducking = false
      state.dino.y = TREX_GROUND_Y
      state.dino.jumping = true
      state.dino.jumpHeld = true
      state.dino.speedDrop = false
      state.dino.vy = INITIAL_JUMP_VELOCITY - state.speed / 14
      audio?.playJump()
    }
  }

  function releaseJump() {
    state.dino.jumpHeld = false
  }

  function setDuck(active) {
    if (state.status !== 'running' && state.status !== 'intro') {
      state.dino.ducking = false
      return
    }
    if (active) {
      if (state.dino.jumping) {
        state.dino.speedDrop = true
        state.dino.vy = Math.max(state.dino.vy, 1)
      } else {
        state.dino.ducking = true
        state.dino.y = TREX_DUCK_Y
      }
    } else {
      state.dino.speedDrop = false
      if (state.dino.ducking) {
        state.dino.ducking = false
        if (!state.dino.jumping) {
          state.dino.y = TREX_GROUND_Y
        }
      }
    }
  }

  function restart() {
    if (state.status === 'gameover') {
      resetRun(true)
      audio?.playJump()
    }
  }

  function triggerGameOver() {
    state.status = 'gameover'
    state.gameOverTimestamp = performance.now()
    state.dino.ducking = false
    if (state.dino.y > TREX_GROUND_Y) {
      state.dino.y = TREX_GROUND_Y
    }
    if (state.score > state.highScore) {
      state.highScore = state.score
      writeHighScore(state.highScore)
    }
    audio?.playHit()
    notifyStatus()
  }

  function updateIdle(dt) {
    if (reducedMotion) {
      state.dino.blinking = false
      return
    }
    state.dino.blinkTimer += dt
    if (!state.dino.blinking && state.dino.blinkTimer >= state.dino.nextBlinkMs) {
      state.dino.blinking = true
      state.dino.blinkTimer = 0
    } else if (state.dino.blinking && state.dino.blinkTimer >= 160) {
      state.dino.blinking = false
      state.dino.blinkTimer = 0
      state.dino.nextBlinkMs = randomInt(2600, 6200)
    }
  }

  function updateDinoPhysics(dt, step) {
    const dino = state.dino
    if (dino.jumping) {
      if (!dino.jumpHeld && !dino.speedDrop && dino.vy < SHORT_HOP_VELOCITY && dino.y <= TREX_GROUND_Y - MIN_JUMP_OFFSET) {
        dino.vy = SHORT_HOP_VELOCITY
      }
      const gravityStep = dino.speedDrop ? GRAVITY * SPEED_DROP_COEFFICIENT : GRAVITY
      dino.y += dino.vy * step
      dino.vy += gravityStep * step

      if (dino.y >= TREX_GROUND_Y) {
        dino.y = dino.ducking ? TREX_DUCK_Y : TREX_GROUND_Y
        dino.vy = 0
        dino.jumping = false
        if (dino.speedDrop) {
          dino.speedDrop = false
          dino.ducking = true
          dino.y = TREX_DUCK_Y
        }
      }
    } else {
      dino.y = dino.ducking ? TREX_DUCK_Y : TREX_GROUND_Y
      dino.runTimer += dt
      const frameDuration = Math.max(55, 115 - state.speed * 4)
      if (dino.runTimer >= frameDuration) {
        dino.runTimer = 0
        dino.runFrame = dino.runFrame === 0 ? 1 : 0
      }
    }
  }

  function updateNightMode(dt, step) {
    const night = state.night
    const cycle = Math.floor(state.score / NIGHT_INTERVAL_SCORE)
    if (cycle > night.lastCycle && !night.inverted) {
      night.lastCycle = cycle
      night.inverted = true
      night.timerMs = 0
      night.moonPhase = (night.moonPhase + 1) % MOON_SPRITES.length
      night.moonX = CANVAS_WIDTH - 75
      night.stars = [
        { x: randomInt(60, 260), y: randomInt(22, 62), spriteIndex: randomInt(0, STAR_SPRITES.length - 1) },
        { x: randomInt(320, 520), y: randomInt(24, 68), spriteIndex: randomInt(0, STAR_SPRITES.length - 1) }
      ]
    }

    if (night.inverted) {
      night.timerMs += dt
      night.fade = Math.min(1, night.fade + NIGHT_FADE_SPEED * step)
      night.moonX -= 0.22 * step
      if (night.moonX < -44) {
        night.moonX = CANVAS_WIDTH + 20
      }
      for (let i = 0; i < night.stars.length; i += 1) {
        night.stars[i].x -= 0.32 * step
        if (night.stars[i].x < -12) {
          night.stars[i].x = CANVAS_WIDTH + randomInt(10, 40)
          night.stars[i].y = randomInt(22, 68)
        }
      }
      if (night.timerMs >= NIGHT_DURATION_MS) {
        night.inverted = false
      }
    } else if (night.fade > 0) {
      night.fade = Math.max(0, night.fade - NIGHT_FADE_SPEED * step)
    }
  }

  function updateRunning(dt, step) {
    updateDinoPhysics(dt, step)

    if (state.status === 'intro') {
      state.horizonVisibleWidth = Math.min(CANVAS_WIDTH, state.horizonVisibleWidth + 24 * step)
      if (state.horizonVisibleWidth >= CANVAS_WIDTH && !state.dino.jumping) {
        state.status = 'running'
        notifyStatus()
      }
      return
    }

    state.speed = Math.min(MAX_SPEED, state.speed + ACCELERATION * step)
    const move = state.speed * step
    state.distance += move
    state.horizonOffset = (state.horizonOffset + move) % terrain.length

    const nextScore = Math.floor(state.distance * DISTANCE_COEFFICIENT)
    if (nextScore !== state.score) {
      state.score = nextScore
      if (state.initialHighScore > 0 && state.score > state.initialHighScore) {
        state.beatHighScore = true
        state.highScore = state.score
      }
      const milestone = Math.floor(state.score / 100) * 100
      if (milestone > 0 && milestone > state.lastMilestone) {
        state.lastMilestone = milestone
        state.flashActive = true
        state.flashScore = milestone
        state.flashTimer = 0
        state.flashCount = 0
        audio?.playScore()
        onMilestone(milestone)
      }
    }

    if (state.flashActive) {
      state.flashTimer += dt
      if (state.flashTimer >= 250) {
        state.flashTimer = 0
        state.flashCount += 1
        if (state.flashCount >= 8) {
          state.flashActive = false
        }
      }
    }

    if (!reducedMotion) {
      for (let i = state.clouds.length - 1; i >= 0; i -= 1) {
        state.clouds[i].x -= state.speed * 0.16 * step
        if (state.clouds[i].x < -60) {
          state.clouds.splice(i, 1)
        }
      }
      const lastCloud = state.clouds[state.clouds.length - 1]
      if (
        state.clouds.length < 4 &&
        (!lastCloud || CANVAS_WIDTH - lastCloud.x > lastCloud.gap) &&
        Math.random() < 0.025 * step
      ) {
        spawnCloud()
      }
    }

    for (let i = state.obstacles.length - 1; i >= 0; i -= 1) {
      const obs = state.obstacles[i]
      obs.x -= (state.speed + obs.speedOffset) * step
      if (obs.type === 'pterodactyl') {
        obs.wingTimer += dt
        if (obs.wingTimer >= 165) {
          obs.wingTimer = 0
          obs.wingFrame = obs.wingFrame === 0 ? 1 : 0
        }
      }
      if (obs.x + obs.width < -20) {
        state.obstacles.splice(i, 1)
      }
    }

    if (state.distance > 180) {
      const lastObs = state.obstacles[state.obstacles.length - 1]
      if (!lastObs || lastObs.x + lastObs.width + lastObs.gap < CANVAS_WIDTH) {
        spawnObstacle()
      }
    }

    updateNightMode(dt, step)

    if (hasCollision()) {
      triggerGameOver()
    }
  }

  function drawHorizon(colors) {
    ctx.save()
    if (state.status === 'idle' || state.status === 'intro') {
      ctx.beginPath()
      ctx.rect(16, HORIZON_Y - 8, state.horizonVisibleWidth, 24)
      ctx.clip()
    }

    ctx.fillStyle = colors.ink
    ctx.fillRect(0, HORIZON_Y, CANVAS_WIDTH, 2)

    const offset = state.horizonOffset
    for (let pass = 0; pass < 2; pass += 1) {
      const baseX = pass * terrain.length - offset
      if (baseX > CANVAS_WIDTH || baseX + terrain.length < 0) continue

      for (let i = 0; i < terrain.bumps.length; i += 1) {
        const bump = terrain.bumps[i]
        const bx = Math.round(baseX + bump.x)
        if (bx + bump.width < 0 || bx > CANVAS_WIDTH) continue
        ctx.fillStyle = colors.bg
        ctx.fillRect(bx, HORIZON_Y, bump.width, 2)
        ctx.fillStyle = colors.ink
        const dy = bump.type === 'hill' ? -2 : 2
        ctx.fillRect(bx, HORIZON_Y + dy, 2, 2)
        ctx.fillRect(bx + 2, HORIZON_Y + dy * 2, bump.width - 4, 2)
        ctx.fillRect(bx + bump.width - 2, HORIZON_Y + dy, 2, 2)
      }

      ctx.fillStyle = colors.muted
      for (let i = 0; i < terrain.pebbles.length; i += 1) {
        const pebble = terrain.pebbles[i]
        const px = Math.round(baseX + pebble.x)
        if (px < -4 || px > CANVAS_WIDTH) continue
        ctx.fillRect(px, pebble.y, pebble.w, 2)
      }
    }

    ctx.restore()
  }

  function drawNightSky(colors) {
    if (state.night.fade <= 0.04) return
    ctx.save()
    ctx.globalAlpha = state.night.fade * 0.85
    for (let i = 0; i < state.night.stars.length; i += 1) {
      const star = state.night.stars[i]
      drawMatrix(ctx, STAR_SPRITES[star.spriteIndex], star.x, star.y, 2, colors.ink)
    }
    const moonSprite = MOON_SPRITES[state.night.moonPhase]
    drawMatrix(ctx, moonSprite, state.night.moonX, 26, PIXEL_SIZE, colors.ink)
    ctx.restore()
  }

  function drawClouds(colors) {
    if (reducedMotion || !state.clouds.length) return
    for (let i = 0; i < state.clouds.length; i += 1) {
      const cloud = state.clouds[i]
      drawMatrix(ctx, CLOUD_SPRITE, cloud.x, cloud.y, PIXEL_SIZE, colors.cloud)
    }
  }

  function drawObstacles(colors) {
    for (let i = 0; i < state.obstacles.length; i += 1) {
      const obs = state.obstacles[i]
      if (obs.type === 'pterodactyl') {
        drawMatrix(ctx, PTERODACTYL_SPRITES[obs.wingFrame], obs.x, obs.y, PIXEL_SIZE, colors.ink)
      } else {
        const bank = obs.type === 'cactusLarge' ? CACTUS_LARGE_SPRITES : CACTUS_SMALL_SPRITES
        for (let k = 0; k < obs.size; k += 1) {
          drawMatrix(ctx, bank[obs.variants[k]], obs.x + k * obs.unitWidth, obs.y, PIXEL_SIZE, colors.ink)
        }
      }
    }
  }

  function drawDino(colors) {
    const dino = state.dino
    let sprite = TREX_SPRITES.standing
    if (state.status === 'gameover') {
      sprite = TREX_SPRITES.crash
    } else if (state.status === 'idle') {
      sprite = dino.blinking ? TREX_SPRITES.blink : TREX_SPRITES.standing
    } else if (dino.jumping) {
      sprite = TREX_SPRITES.standing
    } else if (dino.ducking) {
      sprite = dino.runFrame === 0 ? TREX_SPRITES.duck1 : TREX_SPRITES.duck2
    } else {
      sprite = dino.runFrame === 0 ? TREX_SPRITES.run1 : TREX_SPRITES.run2
    }
    ctx.fillStyle = colors.bg
    if (state.status === 'gameover') {
      ctx.fillRect(Math.round(dino.x) + 22, Math.round(dino.y) + 2, 6, 6)
    } else if (dino.ducking && !dino.jumping) {
      ctx.fillRect(Math.round(dino.x) + 38, Math.round(dino.y) + 4, 2, 2)
    } else if (!dino.blinking || state.status !== 'idle') {
      ctx.fillRect(Math.round(dino.x) + 24, Math.round(dino.y) + 4, 2, 2)
    }
    drawMatrix(ctx, sprite, dino.x, dino.y, PIXEL_SIZE, colors.ink)
  }

  function drawScoreboard(colors) {
    const showHighScore =
      state.highScore > 0 &&
      (state.initialHighScore > 0 || state.status === 'idle' || state.status === 'gameover')

    if (state.status === 'idle' && !showHighScore) return

    const digitPixel = 2
    const scoreText = formatScore(state.flashActive ? state.flashScore : state.score)
    const rightMargin = CANVAS_WIDTH - 14
    const scoreWidth = measurePixelText(scoreText, digitPixel, 1)
    const scoreX = rightMargin - scoreWidth
    const scoreY = 14

    const hideCurrentScore = state.flashActive && state.flashCount % 2 === 1
    if (!hideCurrentScore && state.status !== 'idle') {
      const scoreColor = state.beatHighScore ? colors.accent : colors.ink
      drawPixelText(ctx, scoreText, scoreX, scoreY, digitPixel, scoreColor, 1)
    }

    if (showHighScore) {
      const hiText = `HI ${formatScore(state.highScore)}`
      const hiWidth = measurePixelText(hiText, digitPixel, 1)
      const hiX = state.status === 'idle' ? rightMargin - hiWidth : scoreX - hiWidth - 18
      const hiColor = state.beatHighScore ? colors.accent : colors.muted
      drawPixelText(ctx, hiText, hiX, scoreY, digitPixel, hiColor, 1)
    }
  }

  function drawGameOverOverlay(colors) {
    if (state.status !== 'gameover') return
    const title = 'GAME OVER'
    const textWidth = measurePixelText(title, 2, 5)
    const textX = Math.round((CANVAS_WIDTH - textWidth) / 2)
    ctx.fillStyle = colors.bg
    ctx.fillRect(textX - 6, 42, textWidth + 12, 20)
    drawPixelText(ctx, title, textX, 46, 2, colors.ink, 5)

    const iconWidth = RESTART_ICON_SPRITE[0].length * PIXEL_SIZE
    const iconHeight = RESTART_ICON_SPRITE.length * PIXEL_SIZE
    const iconX = Math.round((CANVAS_WIDTH - iconWidth) / 2)
    ctx.fillStyle = colors.bg
    ctx.fillRect(iconX + 2, 76, iconWidth - 4, iconHeight - 4)
    drawMatrix(ctx, RESTART_ICON_SPRITE, iconX, 74, PIXEL_SIZE, colors.ink)
  }

  function render() {
    syncCanvasResolution()
    const colors = getActiveColors()
    ctx.fillStyle = colors.bg
    ctx.fillRect(0, 0, CANVAS_WIDTH, CANVAS_HEIGHT)

    drawNightSky(colors)
    drawClouds(colors)
    drawHorizon(colors)
    drawObstacles(colors)
    drawDino(colors)
    drawScoreboard(colors)
    drawGameOverOverlay(colors)
  }

  // 限制单帧推进时间，避免切回标签页时障碍物直接越过恐龙。
  function loop(timestamp) {
    if (destroyed) return
    if (!lastTimestamp) {
      lastTimestamp = timestamp
    }
    const dt = Math.min(50, Math.max(0, timestamp - lastTimestamp))
    lastTimestamp = timestamp
    const step = dt / FRAME_MS

    if (!document.hidden) {
      if (state.status === 'idle') {
        updateIdle(dt)
      } else if (state.status === 'intro' || state.status === 'running') {
        updateRunning(dt, step)
      }
      render()
    }

    rafId = window.requestAnimationFrame(loop)
  }

  function startLoop() {
    if (rafId) return
    lastTimestamp = 0
    render()
    rafId = window.requestAnimationFrame(loop)
  }

  function setThemeMode(mode) {
    themeMode = mode === 'dark' ? 'dark' : 'light'
    render()
  }

  function setReducedMotion(value) {
    reducedMotion = Boolean(value)
    if (reducedMotion) {
      state.clouds = []
      state.dino.blinking = false
    }
    render()
  }

  function getStatus() {
    return state.status
  }

  function destroy() {
    destroyed = true
    if (rafId) {
      window.cancelAnimationFrame(rafId)
      rafId = 0
    }
  }

  startLoop()

  return {
    startJump,
    releaseJump,
    setDuck,
    restart,
    setThemeMode,
    setReducedMotion,
    getStatus,
    destroy
  }
}
