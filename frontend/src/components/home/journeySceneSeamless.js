import {
  AnimationMixer, DepthTexture, Group, MathUtils, Mesh, OrthographicCamera,
  PerspectiveCamera, PlaneGeometry, Scene, ShaderMaterial, SRGBColorSpace,
  Vector3, WebGLRenderTarget
} from 'three'
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js'
import { followPhone, keyboardEntry, orbitTablet, rail, revealFold, slope } from './journeyDevices.js'
import { createStudio } from './journeyStudio.js'
import { createMatePadScreen } from './journeyMatePad.js'
import { audioPass, clipPivot, headphones, matchArch } from './journeyAudio.js'
import { lineup, pullbackStart } from './journeyFinale.js'
import { PARTING_END, PARTING_EXIT_START, PARTING_START, partLineup } from './journeyParting.js'
import { createWave, waveTiming } from './journeyWave.js'
import { createInk, waveShader } from './journeyInk.js'
import { ease } from './journeyTimeline.js'

const assets = {
  fold: 'huawei-pura-x-max', mi: 'xiaomi-17-pro-max', pad: 'huawei-matepad-pro-max',
  keys: 'apple-magic-keyboard-13-m5', pen: 'apple-pencil-pro', air: 'apple-airpods-pro-3',
  clip: 'huawei-freeclip-2', buds: 'huawei-freebuds-pro-5', sony: 'sony-wh-1000xm6'
}
const sets = [['fold'], ['mi'], ['pad'], ['keys', 'pen'], ['air', 'clip', 'buds'], ['sony']]
const PREFETCH_ORDER = ['mi', 'pad', 'keys', 'pen', 'air', 'clip', 'buds', 'sony']
const rad = MathUtils.degToRad
const distance = 1 / Math.tan(rad(13))

function collectTextures(root) {
  const textures = new Set()
  root.traverse((node) => {
    if (!node.isMesh) return
    for (const mat of [node.material].flat()) {
      if (!mat) continue
      for (const value of Object.values(mat)) {
        if (value?.isTexture) textures.add(value)
      }
    }
  })
  return [...textures]
}

function makeGate() {
  const scene = new Scene()
  const camera = new OrthographicCamera(-1, 1, 1, -1, 0, 1)
  const buffers = [0, 1].map(() => new WebGLRenderTarget(1, 1, {
    colorSpace: SRGBColorSpace, samples: 2, resolveDepthBuffer: false
  }))
  buffers[0].depthTexture = new DepthTexture(1, 1)
  const ink = createInk()
  const uniforms = {
    ...ink.uniforms, pixel: { value: 1 }, fieldOpacity: { value: 0 },
    seam: { value: 0 }, slope: { value: slope },
    zMap: { value: buffers[0].depthTexture }, aperture: { value: 0 },
    focusRatio: { value: 1 }, focusBias: { value: 0 },
    outgoing: { value: buffers[0].texture }, incoming: { value: buffers[1].texture },
    ratio: { value: 1 }, phase: { value: 0 }, mode: { value: 0 }, travel: { value: 0 }
  }
  const quad = new Mesh(new PlaneGeometry(2, 2), new ShaderMaterial({
    uniforms, depthTest: false, depthWrite: false,
    vertexShader: `
      varying vec2 v;
      void main(){ v = uv; gl_Position = vec4(position.xy, 0., 1.); }
    `,
    fragmentShader: `
      varying vec2 v;
      uniform sampler2D outgoing, incoming;
      uniform float ratio, phase, mode, travel, seam, slope;
      ${waveShader}

      vec4 transition(vec4 a, vec4 b) {
        float pulse = sin(3.14159 * phase);
        vec4 col = a;
        if (mode == 3.) {
          col = soundBridge(a,b);
        } else if (mode == 2.) {
          float edge = seam + slope * ratio * (v.x - .5) - v.y;
          float light = .70*exp(-abs(edge)*185.) + .30*exp(-abs(edge)*21.);
          col = mix(a,b,smoothstep(-.009,.009,edge));
          col = mix(col,vec4(.79,.91,1.,1.),pulse*light);
        } else if (mode == 4.) {
          float x = (v.x-.5)*ratio;
          float edge = (phase*1.28 - .14 - v.x)*ratio + x*(v.y-.525)*.24;
          edge /= min(1., ratio / 1.4);
          float sheen = (.37*exp(-abs(edge)*35.) + .23*exp(-edge*edge*86.)) * pulse;
          col = mix(a,b,smoothstep(-.105,.105,edge));
          col.rgb = mix(col.rgb, vec3(.91,.96,1.)*col.a, sheen);
        } else {
          bool iris = mode == 0.;
          float r = length((v - vec2(.5,.525)) * vec2(ratio, 1.));
          float opening = phase;
          float edge = opening * (length(vec2(.5*ratio,.525))+.23) - .115 - r;
          vec2 radial = v - vec2(.5,.525);
          float glass = pulse * exp(-abs(edge)*12.) * (iris ? .026 : .075);
          vec4 outer = texture2D(outgoing, v - radial * glass);
          vec4 inner = texture2D(incoming, v + radial * glass);
          col = mix(outer,inner,smoothstep(-.078,.078,edge));
          vec3 tint = iris ? mix(vec3(1.,.32,.065),vec3(.12,1.,.64),phase) : vec3(.32,.63,1.);
          float flare = (.17*exp(-abs(edge)*22.) + .34*exp(-abs(edge)*240.)) * pulse;
          col = mix(col,vec4(tint,1.),flare);
        }
        return col;
      }

      uniform sampler2D zMap;
      uniform float aperture, focusRatio, focusBias;
      float defocus(vec2 uv) {
        return (1. - textureLod(zMap, uv, 0.).r) * focusRatio + focusBias;
      }
      vec4 lens(vec4 center) {
        float delta = defocus(v);
        float radius = min(1., max(0.,abs(delta) - .035) * 5.) * aperture;
        if (radius < .00035 || center.a < .01) return center;
        vec4 sum = center * 2.;
        float weight = 2.;
        vec2 ray = vec2(.924,.383);
        for (int i=0; i<8; i++) {
          vec2 uv = v + ray * vec2(1./ratio, 1.) * radius;
          float w = 1. - smoothstep(.04,.16,abs(defocus(uv) - delta));
          sum += textureLod(outgoing,uv,0.) * w;
          weight += w;
          ray = mat2(.7071,.7071,-.7071,.7071) * ray;
        }
        return sum / weight;
      }
      void main(){
        vec4 col = texture2D(outgoing, v);
        if (aperture > 0.) col = lens(col);
        if (phase > 0.) col = transition(col, texture2D(incoming,v));
        gl_FragColor = vec4(col.rgb / max(.0001,col.a),col.a);
        #include <colorspace_fragment>
        gl_FragColor.rgb *= gl_FragColor.a;
      }
    `
  }))
  const wave = createWave(uniforms)
  scene.add(quad, wave)
  return {
    buffers, uniforms, scene, camera, ink, wave,
    dispose() {
      wave.geometry.dispose()
      wave.material.dispose()
      wave.dispose()
      ink.dispose()
      buffers.forEach(target => target.dispose())
      quad.geometry.dispose()
      quad.material.dispose()
    }
  }
}

function release(root) {
  root.traverse(node => {
    if (!node.isMesh) return
    node.geometry.dispose()
    for (const mat of [node.material].flat()) {
      for (const value of Object.values(mat)) {
        if (value?.isTexture) {
          value.dispose()
          value.source.data?.close?.()
        }
      }
      mat.dispose()
    }
  })
}

function makeActor(key, gltf) {
  const model = gltf.scene
  const mixer = new AnimationMixer(model)
  const clip = gltf.animations[0]
  const rig = model.getObjectByName('ProductMotion')
  if (['fold', 'mi', 'pen'].includes(key)) {
    clip.tracks = clip.tracks.filter(track => !track.name.startsWith('ProductMotion.'))
    rig.position.setScalar(0)
    rig.quaternion.identity()
  }
  mixer.clipAction(clip).play()
  const mount = new Group()
  const axis = new Group()
  mount.add(axis)
  if (!['air', 'clip', 'buds'].includes(key)) axis.rotation.x = Math.PI / 2
  axis.add(model)
  return {
    mount, model, mixer,
    lift: key === 'clip' ? clipPivot(model) : undefined,
    pose(frame, size, x = 0, y = 0, z = 0, pitch = 0, yaw = 0, roll = 0) {
      mount.visible = true
      mixer.setTime(frame / 30)
      mount.position.set(x, y, z)
      mount.rotation.set(rad(pitch), rad(yaw), rad(roll), 'ZXY')
      mount.scale.setScalar(size)
    },
    point(name, x = 0, y = 0, z = 0) {
      return model.getObjectByName(name).localToWorld(new Vector3(x, y, z))
    }
  }
}

/**
 * 面向首页的延展型一镜到底渲染器：
 * 0~100 进度严格复用 V7 运镜与材质，100~116 进度平滑切入第 8 幕「全家福散阵让位 + 品类悬停 3D 呼应」。
 */
export function createSeamlessJourney(renderer, invalidate, fail) {
  const scene = new Scene()
  const camera = new PerspectiveCamera(26, 1, .02, 12)
  const warmCamera = new PerspectiveCamera(26, 1, .05, 24)
  warmCamera.position.set(0, 0, 5)
  warmCamera.lookAt(0, 0, 0)
  // 2×2 离屏预热目标与主通道保持一致的 MSAA/Depth 格式，低像素开销完成着色器 PSO 与 VBO 首帧驻留。
  const warmTarget = new WebGLRenderTarget(2, 2, {
    colorSpace: SRGBColorSpace, samples: 2, resolveDepthBuffer: false
  })
  warmTarget.depthTexture = new DepthTexture(2, 2)
  const gate = makeGate()
  const studio = createStudio(scene, renderer)
  renderer.setClearColor(0, 0)

  let width = 1, height = 1, narrow = false, disposed = false
  let economy = false, lateFrames = 0
  let prefetchRunning = false, prefetchPaused = false, gateWarmed = false, waitingForLoad = false
  let idleHandle = 0, idleUsesRic = false
  const actors = {}
  let padScreen
  const pending = new Set()
  const loadPromises = new Map()
  const warmed = new Set()
  const loader = new GLTFLoader()
  const controller = new AbortController()

  function waitIdle(timeout = 140) {
    return new Promise((resolve) => {
      if (disposed) return resolve()
      if (typeof window !== 'undefined' && typeof window.requestIdleCallback === 'function') {
        idleUsesRic = true
        idleHandle = window.requestIdleCallback(() => {
          idleHandle = 0
          resolve()
        }, { timeout })
      } else {
        idleUsesRic = false
        idleHandle = setTimeout(() => {
          idleHandle = 0
          resolve()
        }, 20)
      }
    })
  }

  function yieldFrame() {
    return new Promise((resolve) => {
      if (disposed || document.hidden) return setTimeout(resolve, 16)
      requestAnimationFrame(() => resolve())
    })
  }

  async function warmGate() {
    if (disposed || gateWarmed) return
    gateWarmed = true
    try {
      // 主合成阶段将 gate.scene 绘制到默认帧缓冲（samples = 0），编译与 1×1 隐形预热必须匹配 null 目标，避免声波首次出现时重编 D3D11 PSO。
      const prevTarget = renderer.getRenderTarget()
      renderer.setRenderTarget(null)
      const compileTask = renderer.compileAsync(gate.scene, gate.camera)
      renderer.setRenderTarget(prevTarget)
      await compileTask
      if (disposed) return
      await yieldFrame()
      if (disposed) return

      // 在 1×1 裁剪区保持 WriteMask=RGBA 绘制，确保与真实主通道的 D3D11 Blend/PSO 签名完全一致，随后由下一帧正常覆盖。
      const prevWave = gate.wave.visible
      const prevPhase = gate.uniforms.phase.value
      const prevAperture = gate.uniforms.aperture.value
      const prevTravel = gate.uniforms.travel.value
      const prevAutoClear = renderer.autoClear
      const prevScissor = renderer.getScissorTest()
      const curTarget = renderer.getRenderTarget()

      gate.wave.visible = true
      gate.uniforms.phase.value = 0.5
      gate.uniforms.aperture.value = 0.002
      gate.uniforms.travel.value = 64.2
      renderer.autoClear = false
      renderer.setRenderTarget(null)
      renderer.setScissorTest(true)
      renderer.setScissor(0, 0, 1, 1)
      renderer.render(gate.scene, gate.camera)
      renderer.setScissorTest(prevScissor)
      renderer.autoClear = prevAutoClear
      renderer.setRenderTarget(curTarget)
      gate.wave.visible = prevWave
      gate.uniforms.phase.value = prevPhase
      gate.uniforms.aperture.value = prevAperture
      gate.uniforms.travel.value = prevTravel
      invalidate()
    } catch {
      // 预热异常不阻断正常渲染主流程
    }
  }

  async function warmActor(key) {
    const actor = actors[key]
    if (disposed || !actor || warmed.has(key)) return
    warmed.add(key)
    try {
      // 每帧仅预上传 1 张贴图，平滑分散显存上传开销。
      const textures = collectTextures(actor.model)
      for (let i = 0; i < textures.length; i++) {
        if (disposed) return
        renderer.initTexture(textures[i])
        await yieldFrame()
      }
      if (disposed) return
      if (key === 'pen') gate.ink.finish(actor.model)

      const targetRoot = key === 'pen' && actors.keys ? actors.keys.mount : actor.mount
      // 在 warmTarget（与 gate.buffers 同格式）上下文下触发异步并行编译，避免渲染目标切换导致着色器二次重编。
      const prevCompileTarget = renderer.getRenderTarget()
      renderer.setRenderTarget(warmTarget)
      const compileTask = renderer.compileAsync(targetRoot, warmCamera, scene)
      renderer.setRenderTarget(prevCompileTarget)
      await compileTask
      if (disposed) return
      await yieldFrame()
      await yieldFrame()
      if (disposed) return

      const savedVis = new Map()
      for (const item of Object.values(actors)) {
        savedVis.set(item.mount, item.mount.visible)
        item.mount.visible = false
      }
      const prevPos = targetRoot.position.clone()
      const prevRot = targetRoot.rotation.clone()
      const prevScale = targetRoot.scale.clone()
      const prevTarget = renderer.getRenderTarget()

      targetRoot.visible = true
      actor.mixer.setTime(0)
      targetRoot.position.set(0, 0, 0)
      targetRoot.rotation.set(0, 0, 0)
      targetRoot.scale.setScalar(1)
      renderer.setRenderTarget(warmTarget)
      renderer.render(scene, warmCamera)
      renderer.setRenderTarget(prevTarget)

      targetRoot.position.copy(prevPos)
      targetRoot.rotation.copy(prevRot)
      targetRoot.scale.copy(prevScale)
      for (const [mount, vis] of savedVis) mount.visible = vis
    } catch {
      // 预热异常不影响正常绘制
    }
  }

  async function pumpPrefetch() {
    if (prefetchRunning || prefetchPaused || disposed) return
    prefetchRunning = true
    try {
      await waitIdle(120)
      if (!gateWarmed && !prefetchPaused && !disposed) await warmGate()
      for (const key of PREFETCH_ORDER) {
        if (disposed || prefetchPaused) break
        if (!actors[key]) {
          await waitIdle(140)
          if (disposed || prefetchPaused) break
          await load(key)
        }
        if (disposed || prefetchPaused) break
        if (actors[key] && !warmed.has(key)) {
          await waitIdle(100)
          if (disposed || prefetchPaused) break
          await warmActor(key)
        }
      }
    } finally {
      prefetchRunning = false
    }
  }

  function setPreloadPaused(paused) {
    prefetchPaused = Boolean(paused)
    if (!prefetchPaused && actors.fold && !disposed) pumpPrefetch()
  }

  function load(key) {
    if (actors[key]) return Promise.resolve(actors[key])
    if (loadPromises.has(key)) return loadPromises.get(key)
    pending.add(key)
    const task = (async () => {
      try {
        const url = import.meta.env.BASE_URL + 'models/home/' + assets[key] + '.glb'
        const response = await fetch(url, { signal: controller.signal })
        if (!response.ok) throw new Error(url)
        const gltf = await loader.parseAsync(await response.arrayBuffer(), '')
        if (disposed) return release(gltf.scene)
        studio.finish(gltf.scene)
        const actor = makeActor(key, gltf)
        actor.mount.visible = false
        actors[key] = actor
        scene.add(actor.mount)
        if (actors.pen && actors.keys && (key === 'pen' || key === 'keys')) {
          actors.pen.model.getObjectByName('Companion_iPad').visible = false
          actors.keys.model.getObjectByName('Companion_iPad').add(actors.pen.model)
        }
        if (waitingForLoad) invalidate()
        return actor
      } catch (error) {
        if (!disposed) fail()
        return null
      } finally {
        pending.delete(key)
        loadPromises.delete(key)
      }
    })()
    loadPromises.set(key, task)
    return task
  }

  function resize(w, h) {
    width = Math.max(w, 1)
    height = Math.max(h, 1)
    narrow = width / height <= 1.2 || width < 768
    const budget = economy ? 1050000 : 2100000
    const density = Math.min(window.devicePixelRatio, 1.6, Math.sqrt(budget / (width * height)))
    renderer.setSize(Math.round(width * density), Math.round(height * density), false)
    for (const target of gate.buffers) {
      target.setSize(renderer.domElement.width, renderer.domElement.height)
      renderer.initRenderTarget(target)
    }
    gate.uniforms.ratio.value = width / height
    gate.uniforms.pixel.value = 1 / renderer.domElement.height
  }

  function shoot(index, u, px, py, buffer, sweep, hoverWeights) {
    const t = Math.min(100, u)
    const { fold, mi, pad, keys, pen, sony } = actors
    const s = (a, b) => ease(t, a, b)
    for (const actor of Object.values(actors)) actor.mount.visible = false
    const aspect = width / height
    const framing = narrow ? Math.min(.77, aspect * .85) : Math.min(1, aspect / 1.62)
    // 等桌面展示结束再锁定转场边缘，防止窄屏提前放大裁掉两侧图标。
    const lock = s(42.45, 43.8) - s(46.2, 50.24)
    const close = .29 * (1 - s(0, 4)) + s(9.4, 13.3) - s(15.3, 19.35) + s(24.9, 29) - s(31, 34.9)
      + lock + s(78, 80.25) - s(81.9, 85.55)
    const arch = matchArch(t, aspect, sweep)
    const fill = 1 + Math.max(0, aspect - 1.8) * .47 * lock
      + (.15 + Math.max(0, aspect - 1.8) * .42) * arch.lock
    const fit = MathUtils.lerp(framing, 1, close) * fill
    const focus = new Vector3()
    let move
    if (index === 0) move = revealFold(fold, t, focus)
    else if (index === 1) move = followPhone(mi, t, focus)
    else if (index === 2) move = orbitTablet(pad, t, focus, true)
    else if (index === 3) {
      const lift = s(51.8, 54.9), seat = s(55, 57.1)
      const draw = s(55.8, waveTiming.written), tip = s(57, waveTiming.written)
      move = keyboardEntry(keys, t, focus, lift, seat, draw)
      pen.mixer.setTime((64 * s(57.1, 59.35) + 81 * s(59.35, waveTiming.written) + 21 * s(62.82, 64.55)) / 30)
      const point = pen.point('Point')
      if (t >= waveTiming.written) point.lerp(gate.ink.finish(pen.model), s(waveTiming.written, 62.92))
      focus.lerp(point, tip)
      move.zoom *= 3.1 ** tip
      move.center += tip
    } else {
      move = index === 4 ? audioPass(actors, t, focus, aspect) : headphones(sony, t, focus)
      if (u > PARTING_START) move = partLineup(actors, u, focus, narrow, aspect, hoverWeights)
      else if (t > pullbackStart) move = lineup(actors, t, focus, narrow, aspect)
      if (sweep > 0 && sweep < 1) {
        const correction = index === 4 ? Math.max(0, sweep - .5) : Math.min(0, sweep - .5)
        focus.y -= Math.sign(correction) * 2 * arch.bend / move.zoom
      }
    }
    const { zoom, center } = move

    const depth = distance / (fit * zoom)
    const settle = s(89.5, 98.7)
    const freedom = (1 - lock) * (1 - arch.lock)
    const partAmount = ease(u, 100.5, 113.5)
    const exitAmount = ease(u, PARTING_EXIT_START, PARTING_END)
    // 第 8 幕让位展开后适当恢复柔和指针视差；进入退场交接尾段时平滑收敛视差，准备过渡至平面正文区
    const drift = ((1 - .86 * settle) + 0.36 * partAmount) * (1 - 0.72 * exitAmount)
    const orbit = ((move.orbit || 0) + (.095 * Math.sin(t * Math.PI / 12) + px * .24) * drift) * freedom
    const heightAngle = ((move.rise || 0) + (.047 * Math.sin(t * Math.PI / 8) - py * .16) * drift) * freedom
    camera.position.copy(focus).add(new Vector3(orbit / zoom, heightAngle / zoom, 1).normalize().multiplyScalar(depth))
    camera.lookAt(focus)
    const near = index >= 4 ? Math.min(.3 * depth, depth - 2.1) : depth - 2.1
    camera.near = Math.max(.015, near)
    camera.far = depth + 14
    const offset = (narrow ? 0 : .18 * (1 - center)) + arch.shift
    // 横屏第 8 幕退让时将视口垂直偏移回正至视觉中心；竖屏则顺势上托至上半屏 3D 陈列带，平衡上下视觉留白。
    const portraitLift = MathUtils.clamp((1.15 - aspect) / 0.65, 0.5, 1) * 0.088
    const y = (narrow
      ? .025 + .089 * settle + portraitLift * partAmount
      : .025 + .103 * settle * (1 - 0.88 * partAmount)) + lock * (gate.uniforms.seam.value - .525)
    camera.setViewOffset(width, height, -width * offset, height * y, width, height)
    if (buffer === gate.buffers[0]) {
      const { near: cNear, far: cFar } = camera
      const focalDistance = index === 5 ? depth - .072 : depth
      gate.uniforms.focusRatio.value = focalDistance * (1 / cNear - 1 / cFar)
      gate.uniforms.focusBias.value = focalDistance / cFar - 1
      const interval = (a, b, c, d) => s(a, b) - s(c, d)
      const amount = interval(-2, 0, 8, 11.9) + interval(21, 25, 26.5, 27.8)
        + interval(33, 34.8, 38, 40) + interval(55.8, 59.4, 61, 62)
        + interval(68, 71, 77, 78) + interval(78, 79.1, 79.65, 80.3)
        + interval(81.92, 82.8, 83.8, 85.6)
      buffer.resolveDepthBuffer = !economy && amount > 0
      gate.uniforms.aperture.value = economy ? 0 : amount * .0042
    }
    renderer.setRenderTarget(buffer)
    renderer.render(scene, camera)
    if (index === 3 && t >= waveTiming.written && t < waveTiming.free) gate.ink.project(pen.model, camera)
    if (index === 4 && t >= waveTiming.landing && t < waveTiming.end) gate.ink.lid(actors.air, camera)
  }

  function draw(u, shot, px, py, dt, hoverWeights) {
    const t = Math.min(100, u)
    const { from, index } = shot
    const sweep = ease(t, 80.28, 81.92)
    let mix = from === 4 ? sweep : shot.mix
    if (from === 0 || from === 1) mix = ease(t, from === 0 ? 13.2 : 29.08, from === 0 ? 16.7 : 31.45)
    const slide = ease(t, 43.8, 46.2)
    if (from === 2) mix = slide
    if (from === 3 && t < waveTiming.written) mix = 0
    if (from === 3 && t >= waveTiming.end) mix = 1
    gate.wave.visible = from === 3 && mix > 0 && mix < 1
    const first = Math.min(5, mix === 1 ? from + 1 : from)
    const second = mix > 0 && mix < 1 && from < 5
    const needed = t >= pullbackStart ? sets.flat() : [...sets[first], ...(second ? sets[first + 1] : [])]
    for (const key of needed) load(key)
    if (needed.some(key => !actors[key])) {
      waitingForLoad = true
      return false
    }
    waitingForLoad = false
    for (const key of needed) warmed.add(key)
    if (index < 5) sets[index + 1].forEach(load)
    else if (t > 82) sets.flat().forEach(load)
    if (!prefetchRunning && !prefetchPaused) pumpPrefetch()
    if (!economy) {
      lateFrames = !dt ? 0 : Math.max(0, lateFrames + (dt > 26 ? 1 : -2))
      if (lateFrames >= 20) {
        economy = true
        gate.wave.material.uniforms.layers.value = 5
        gate.wave.count = 2 * gate.wave.material.uniforms.layers.value + 1
        resize(width, height)
      }
    }
    // 只在平板正面出镜时合成桌面，全家福和跨章节跳转沿用原壁纸。
    if (first === 2 && t >= 39) {
      padScreen ??= createMatePadScreen(actors.pad.model)
      padScreen.draw(t)
    } else {
      padScreen?.restore()
    }
    gate.uniforms.fieldOpacity.value = shot.field
    gate.uniforms.seam.value = rail(slide, width / height)
    studio.light(t)
    if (!gate.wave.visible || t < waveTiming.free) shoot(first, u, px, py, gate.buffers[0], sweep, hoverWeights)
    else gate.uniforms.aperture.value = 0
    if (second && (!gate.wave.visible || t >= waveTiming.landing)) shoot(first + 1, u, px, py, gate.buffers[1], sweep, hoverWeights)
    gate.uniforms.phase.value = second ? mix : 0
    gate.uniforms.mode.value = first
    gate.uniforms.travel.value = t
    renderer.setRenderTarget(null)
    renderer.render(gate.scene, gate.camera)
    return true
  }

  // 用装壳首帧生成正视图。背屏和按键按同一相机投影，缩放后仍与模型对齐。
  function renderGameShell(canvas) {
    const mi = actors.mi
    const front = new OrthographicCamera(-.043, .043, .086, -.086, .01, 2)
    front.position.z = 1
    const pixel = mi.model.getObjectByName('PixelMode')
    const clock = mi.model.getObjectByName('Clock')
    for (const actor of Object.values(actors)) actor.mount.visible = false
    mi.pose(0, 1)
    pixel.visible = clock.visible = false
    try {
      renderer.setRenderTarget(null)
      renderer.render(scene, front)
      canvas.getContext('2d').drawImage(renderer.domElement, 0, 0, canvas.width, canvas.height)
      function anchor(name) {
        const point = mi.point(name).project(front)
        return { left: (1 + point.x) * 50 + '%', top: (1 - point.y) * 50 + '%' }
      }
      return {
        screen: anchor('PixelMode'),
        keys: Object.fromEntries(['A', 'B', 'X', 'Y'].map(key => [key, anchor('Button_' + key)]))
      }
    } finally {
      pixel.visible = clock.visible = true
      renderer.render(gate.scene, gate.camera)
    }
  }

  function dispose() {
    disposed = true
    prefetchPaused = true
    if (idleHandle) {
      if (idleUsesRic && typeof window !== 'undefined' && typeof window.cancelIdleCallback === 'function') {
        window.cancelIdleCallback(idleHandle)
      } else {
        clearTimeout(idleHandle)
      }
      idleHandle = 0
    }
    controller.abort()
    padScreen?.dispose()
    for (const actor of Object.values(actors)) actor.mixer.stopAllAction()
    release(scene)
    warmTarget.depthTexture?.dispose()
    warmTarget.dispose()
    gate.dispose()
    studio.dispose()
    renderer.dispose()
  }
  return { draw, resize, dispose, setPreloadPaused, renderGameShell }
}
