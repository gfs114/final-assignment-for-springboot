import {
  AnimationMixer, DepthTexture, Group, MathUtils, Mesh, OrthographicCamera,
  PerspectiveCamera, PlaneGeometry, Scene, ShaderMaterial, SRGBColorSpace,
  Vector3, WebGLRenderTarget
} from 'three'
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js'
import { followPhone, keyboardEntry, orbitTablet, rail, revealFold, slope } from './journeyDevices.js'
import { createStudio } from './journeyStudio.js'
import { audioPass, clipPivot, headphones, matchArch } from './journeyAudio.js'
import { lineup, pullbackStart } from './journeyFinale.js'
import { createWave, waveTiming } from './journeyWave.js'
import { createInk, waveShader } from './journeyInk.js'
import { ease } from './journeyTimeline.js'

const assets = {
  fold: 'huawei-pura-x-max', mi: 'xiaomi-17-pro-max', pad: 'huawei-matepad-pro-max',
  keys: 'apple-magic-keyboard-13-m5', pen: 'apple-pencil-pro', air: 'apple-airpods-pro-3',
  clip: 'huawei-freeclip-2', buds: 'huawei-freebuds-pro-5', sony: 'sony-wh-1000xm6'
}
const sets = [['fold'], ['mi'], ['pad'], ['keys', 'pen'], ['air', 'clip', 'buds'], ['sony']]
const rad = MathUtils.degToRad
const distance = 1 / Math.tan(rad(13))

// 仅交接时绘制相邻两组。用预乘透明度混合整幅画面，避免透明外壳露出内部网格。
function makeGate() {
  const scene = new Scene()
  const camera = new OrthographicCamera(-1, 1, 1, -1, 0, 1)
  const buffers = [0, 1].map(() => new WebGLRenderTarget(1, 1, {
    colorSpace: SRGBColorSpace, samples: 2, resolveDepthBuffer: false
  }))
  // 只使用主场景的深度，交接区在进入双画面之前收光圈。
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

      // 屏幕和镜组交接时，两台设备的光心已经投影到相同位置。
      vec4 transition(vec4 a, vec4 b) {
        float pulse = sin(3.14159 * phase);
        vec4 col = a;
        if (mode == 3.) {
          col = soundBridge(a,b);
        } else if (mode == 2.) {
          // 以投影后的边框为界，上方是 MatePad，下方是键盘，窄高光覆盖金属接缝。
          float edge = seam + slope * ratio * (v.x - .5) - v.y;
          float light = .70*exp(-abs(edge)*185.) + .30*exp(-abs(edge)*21.);
          col = mix(a,b,smoothstep(-.009,.009,edge));
          col = mix(col,vec4(.79,.91,1.,1.),pulse*light);
        } else if (mode == 4.) {
          // 反光沿弧面法线移动，限于模型的有效像素，背景保留原有的明暗过渡。
          float x = (v.x-.5)*ratio;
          float edge = (phase*1.28 - .14 - v.x)*ratio + x*(v.y-.525)*.24;
          // 竖屏限制光带宽度，确保切入双场景和切回单场景时接缝已经在画幅外。
          edge /= min(1., ratio / 1.4);
          float sheen = (.37*exp(-abs(edge)*35.) + .23*exp(-edge*edge*86.)) * pulse;
          col = mix(a,b,smoothstep(-.105,.105,edge));
          col.rgb = mix(col.rgb, vec3(.91,.96,1.)*col.a, sheen);
        } else {
          bool iris = mode == 0.;
          float r = length((v - vec2(.5,.525)) * vec2(ratio, 1.));
          float opening = phase;
          float edge = opening * (length(vec2(.5*ratio,.525))+.23) - .115 - r;
          // 在光圈边缘折射两侧画面，中心保持锁定。微距时用窄光带衔接两枚镜片的镀膜。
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
      // 透视深度的倒数是深度纹理的线性函数。焦平面附近保持原样，前后景仅在同侧取样。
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
  // 机械动作保留原始关键帧。手机的展示转台改由本场镜头驱动。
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

export function createJourney(renderer, invalidate, fail) {
  const scene = new Scene()
  const camera = new PerspectiveCamera(26, 1, .02, 12)
  const gate = makeGate()
  const studio = createStudio(scene, renderer)
  renderer.setClearColor(0, 0)

  let width = 1, height = 1, narrow = false, disposed = false
  let economy = false, lateFrames = 0
  const actors = {}
  const pending = new Set()
  const loader = new GLTFLoader()
  const controller = new AbortController()

  async function load(key) {
    if (actors[key] || pending.has(key)) return
    pending.add(key)
    try {
      const url = import.meta.env.BASE_URL + 'models/home/' + assets[key] + '.glb'
      const response = await fetch(url, { signal: controller.signal })
      if (!response.ok) throw new Error(url)
      const gltf = await loader.parseAsync(await response.arrayBuffer(), '')
      if (disposed) return release(gltf.scene)
      studio.finish(gltf.scene)
      const actor = makeActor(key, gltf)
      actors[key] = actor
      scene.add(actor.mount)
      if (actors.pen && actors.keys && (key === 'pen' || key === 'keys')) {
        // 书写动作和墨迹都以平板局部坐标记录，随同一个磁吸支架运动。
        actors.pen.model.getObjectByName('Companion_iPad').visible = false
        actors.keys.model.getObjectByName('Companion_iPad').add(actors.pen.model)
      }
      invalidate()
    } catch (error) {
      if (!disposed) fail()
    }
  }

  function resize(w, h) {
    width = Math.max(w, 1)
    height = Math.max(h, 1)
    narrow = width / height <= 1.2 || width < 768
    const budget = economy ? 1050000 : 2100000
    const density = Math.min(window.devicePixelRatio, 1.6, Math.sqrt(budget / (width * height)))
    renderer.setSize(Math.round(width * density), Math.round(height * density), false)
    // 声场中段会跳过模型绘制，缩放后须先重建深度和颜色附件，再交给合成着色器采样。
    for (const target of gate.buffers) {
      target.setSize(renderer.domElement.width, renderer.domElement.height)
      renderer.initRenderTarget(target)
    }
    gate.uniforms.ratio.value = width / height
    gate.uniforms.pixel.value = 1 / renderer.domElement.height
  }

  function shoot(index, t, px, py, buffer, sweep) {
    const { fold, mi, pad, keys, pen, sony } = actors
    const s = (a, b) => ease(t, a, b)
    for (const actor of Object.values(actors)) actor.mount.visible = false
    const aspect = width / height
    const framing = narrow ? Math.min(.77, aspect * .85) : Math.min(1, aspect / 1.62)
    // 全景按机宽取景，匹配特写逐渐按画高取景，避免竖屏看到转场两边的机框。
    const lock = s(41.8, 43.8) - s(46.2, 50.24)
    const close = .29 * (1 - s(0, 4)) + s(9.4, 13.3) - s(15.3, 19.35) + s(24.9, 29) - s(31, 34.9)
      + lock + s(78, 80.25) - s(81.9, 85.55)
    // 超宽屏沿横向补足特写放大倍率，避免扫光先于机身边缘到达画面两角。
    const arch = matchArch(t, aspect, sweep)
    const fill = 1 + Math.max(0, aspect - 1.8) * .47 * lock
      + (.15 + Math.max(0, aspect - 1.8) * .42) * arch.lock
    const fit = MathUtils.lerp(framing, 1, close) * fill
    const focus = new Vector3()
    let move
    if (index === 0) move = revealFold(fold, t, focus)
    else if (index === 1) move = followPhone(mi, t, focus)
    else if (index === 2) move = orbitTablet(pad, t, focus)
    else if (index === 3) {
      const lift = s(51.8, 54.9), seat = s(55, 57.1)
      const draw = s(55.8, waveTiming.written), tip = s(57, waveTiming.written)
      move = keyboardEntry(keys, t, focus, lift, seat, draw)
      // 配件吸附完毕再取笔。笔尖离屏后焦点停在最后的墨迹上。
      pen.mixer.setTime((64 * s(57.1, 59.35) + 81 * s(59.35, waveTiming.written) + 21 * s(62.82, 64.55)) / 30)
      const point = pen.point('Point')
      if (t >= waveTiming.written) point.lerp(gate.ink.finish(pen.model), s(waveTiming.written, 62.92))
      focus.lerp(point, tip)
      move.zoom *= 3.1 ** tip
      move.center += tip
    } else {
      move = index === 4 ? audioPass(actors, t, focus, aspect) : headphones(sony, t, focus)
      if (t > pullbackStart) move = lineup(actors, t, focus, narrow, aspect)
      if (sweep > 0 && sweep < 1) {
        const correction = index === 4 ? Math.max(0, sweep - .5) : Math.min(0, sweep - .5)
        focus.y -= Math.sign(correction) * 2 * arch.bend / move.zoom
      }
    }
    const { zoom, center } = move

    // 先锁定局部光学中心，再沿视线推近。移轴构图为文案留白，不改变铰链或配件坐标。
    const depth = distance / (fit * zoom)
    // 缓慢侧移的摄影机穿过各个对焦点。指针仅提供小幅视差，特写时减弱偏移。
    const settle = s(89.5, 98.7)
    // 边框相接时归零视差，使触控和指针偏移都不会破坏接缝对齐。
    const freedom = (1 - lock) * (1 - arch.lock)
    const drift = 1 - .86 * settle
    const orbit = ((move.orbit || 0) + (.095 * Math.sin(t * Math.PI / 12) + px * .24) * drift) * freedom
    const heightAngle = ((move.rise || 0) + (.047 * Math.sin(t * Math.PI / 8) - py * .16) * drift) * freedom
    camera.position.copy(focus).add(new Vector3(orbit / zoom, heightAngle / zoom, 1).normalize().multiplyScalar(depth))
    camera.lookAt(focus)
    // 耳机穿行及全景后撤时，为前排盒盖保留近裁剪面余量。
    const near = index >= 4 ? Math.min(.3 * depth, depth - 2.1) : depth - 2.1
    camera.near = Math.max(.015, near)
    camera.far = depth + 12
    const offset = (narrow ? 0 : .18 * (1 - center)) + arch.shift
    const y = .025 + (narrow ? .089 : .103) * settle + lock * (gate.uniforms.seam.value - .525)
    camera.setViewOffset(width, height, -width * offset, height * y, width, height)
    if (buffer === gate.buffers[0]) {
      const { near, far } = camera
      // 头梁的原点在弧心一侧，将焦点前移到靠近镜头的软垫面上。
      const focalDistance = index === 5 ? depth - .072 : depth
      gate.uniforms.focusRatio.value = focalDistance * (1 / near - 1 / far)
      gate.uniforms.focusBias.value = focalDistance / far - 1
      // 镜片、笔尖和夹桥特写使用浅景深。书写收尾、转场和全家福保留清晰轮廓。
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

  function draw(t, shot, px, py, dt) {
    const { from, index } = shot
    // 背景缓慢过渡，双场景渲染仅覆盖实际扫光的时段。
    const sweep = ease(t, 80.28, 81.92)
    let mix = from === 4 ? sweep : shot.mix
    // 光圈完全闭合或完全打开时无需绘制被遮住的场景，背景色仍按原来节奏过渡。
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
    if (needed.some(key => !actors[key])) return false
    if (index < 5) sets[index + 1].forEach(load)
    else if (t > 82) sets.flat().forEach(load)
    // 仅统计连续播放或滚动的帧间隔。持续低帧率时本次漫游只降档一次，避免反复重建缓冲区。
    if (!economy) {
      lateFrames = !dt ? 0 : Math.max(0, lateFrames + (dt > 26 ? 1 : -2))
      if (lateFrames >= 20) {
        economy = true
        gate.wave.material.uniforms.layers.value = 5
        gate.wave.count = 2 * gate.wave.material.uniforms.layers.value + 1
        resize(width, height)
      }
    }
    gate.uniforms.fieldOpacity.value = shot.field
    gate.uniforms.seam.value = rail(slide, width / height)
    studio.light(t)
    // 声波占满画面时省去被遮挡的绘制，只在首尾投影笔迹和盒缝所需的场景。
    if (!gate.wave.visible || t < waveTiming.free) shoot(first, t, px, py, gate.buffers[0], sweep)
    else gate.uniforms.aperture.value = 0
    if (second && (!gate.wave.visible || t >= waveTiming.landing)) shoot(first + 1, t, px, py, gate.buffers[1], sweep)
    gate.uniforms.phase.value = second ? mix : 0
    gate.uniforms.mode.value = first
    gate.uniforms.travel.value = t
    renderer.setRenderTarget(null)
    renderer.render(gate.scene, gate.camera)
    return true
  }

  function dispose() {
    disposed = true
    controller.abort()
    for (const actor of Object.values(actors)) actor.mixer.stopAllAction()
    release(scene)
    gate.dispose()
    studio.dispose()
    renderer.dispose()
  }
  return { draw, resize, dispose }
}
