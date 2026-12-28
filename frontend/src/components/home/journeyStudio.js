import { ease } from './journeyTimeline.js'
import {
  BackSide, BoxGeometry, Color, Data3DTexture, DirectionalLight, LinearFilter, LinearMipmapLinearFilter,
  Mesh, PMREMGenerator, RedFormat, RepeatWrapping, Scene, ShaderMaterial
} from 'three'

// 以线性亮度绘制灯箱，预过滤一次即可供不同粗糙度的表面共用。正前方留出暗区以保留镜片层次。
function studioMap(renderer) {
  const room = new Scene()
  const shell = new Mesh(new BoxGeometry(10, 10, 10), new ShaderMaterial({
    side: BackSide,
    vertexShader: `
      varying vec3 direction;
      void main() {
        direction = position;
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.);
      }
    `,
    fragmentShader: `
      varying vec3 direction;
      float panel(vec3 d, vec3 axis, vec2 size, float feather) {
        vec3 n = normalize(axis);
        vec3 u = normalize(cross(n, vec3(0.,1.,0.)));
        vec2 p = vec2(dot(d,u),dot(d,cross(u,n))) / max(.001,dot(d,n));
        vec2 edge = abs(p) - size;
        return step(.0,dot(d,n)) * (1. - smoothstep(-feather,feather,max(edge.x,edge.y)));
      }
      void main() {
        vec3 d = normalize(direction);
        vec3 light = mix(vec3(.025,.031,.045),vec3(.18,.22,.29),smoothstep(-.1,.86,d.y));
        light += vec3(2.7,2.61,2.52) * panel(d,vec3(-.95,.9,.87),vec2(.55,.38),.18);
        light += vec3(3.6,4.32,5.1) * panel(d,vec3(1.,.15,.14),vec2(.105,1.18),.056);
        light += vec3(2.4,2.65,3.1) * panel(d,vec3(-1.,.06,-.27),vec2(.15,1.5),.1);
        light += vec3(3.95,4.1,4.45) * panel(d,vec3(.1,.77,-1.),vec2(1.4,.18),.085);
        light += vec3(.52,.56,.66) * panel(d,vec3(.1,-1.,.45),vec2(1.6,.54),.36);
        light += vec3(1.36,1.53,1.84) * panel(d,vec3(.28,.26,1.),vec2(.52,.058),.05);
        light += vec3(.32,.46,.67) * panel(d,vec3(-.27,.11,1.),vec2(.07,.18),.052);
        gl_FragColor = vec4(light, 1.);
      }
    `
  }))
  room.add(shell)
  const pmrem = new PMREMGenerator(renderer)
  const map = pmrem.fromScene(room)
  pmrem.dispose()
  shell.geometry.dispose()
  shell.material.dispose()
  return map
}

export function createStudio(scene, renderer) {
  const map = studioMap(renderer)
  const grain = makeGrain()
  scene.environment = map.texture
  scene.environmentIntensity = .82
  const key = new DirectionalLight(0xfff1df, 1.48)
  const silver = new Color(0xbddaff), amber = new Color(0xffdeae)
  const rim = new DirectionalLight(silver, 1.1)
  rim.position.set(4, 2, -3)
  scene.add(key, rim)
  // 透射仅留给拆开的镜片，缩小折射缓冲，避免小配件触发一次全尺寸场景重绘。
  renderer.transmissionResolutionScale = .5
  return {
    finish: model => finishModel(model, grain),
    light(t) {
      const pan = Math.sin(t * .18)
      // 开场用侧逆光勾出相机岛，灯箱扫过镜框后再照亮背板。
      const opening = 1 - ease(t, 0, 3.6)
      key.intensity = 1.48 - 1.22 * opening
      rim.intensity = 1.1 + 1.7 * opening
      rim.color.lerpColors(silver, amber, opening)
      scene.environmentIntensity = .82 - .50 * opening
      key.position.set(-3.8 + 1.85 * pan, 3.7, 3.2)
      scene.environmentRotation.set(.08 * Math.sin(t * .23), .34 * pan + .34 * Math.exp(-t * .33) - .46 * opening, -.115)
    },
    dispose() {
      grain.dispose()
      map.dispose()
    }
  }
}

// 只校准首页使用的材质。保留原始色板、屏幕自发光、编织纹理以及耳垫的法线贴图。
const finishes = {
  'Ceramic white': [0, .145],
  'Tray': [.025, .32],
  'Liquid metal': [.76, .20],
  'Titanium grey': [.58, .33],
  'Silicone blue': [0, .53],
  'Platinum silver': [.07, .47],
  'Memory foam': [0, .59],
  'Brushed champagne': [.84, .29],
  'Glacier blue': [.61, .36],
  'Vitality orange': [.18, .39],
  'Forest glass': [.18, .29],
  'Pine aluminium': [.72, .31],
  'Camera glass': [.24, .105],
  'Multi-coating': [.62, .105],
  'Multi coating': [.62, .105],
  'Optical coating': [.56, .13],
  'Diamond cut': [.94, .18]
}

// 固定的微粒贴图以模型局部米制坐标采样，避免随镜头移动；缩远时由 mipmap 滤除细粒。
function makeGrain() {
  const data = new Uint8Array(64 * 64 * 64)
  let seed = 7963
  for (let i = 0; i < data.length; i++) {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0
    data[i] = seed >>> 24
  }
  const grain = new Data3DTexture(data, 64, 64, 64)
  grain.format = RedFormat
  grain.wrapS = grain.wrapT = grain.wrapR = RepeatWrapping
  grain.magFilter = LinearFilter
  grain.generateMipmaps = true
  grain.minFilter = LinearMipmapLinearFilter
  grain.needsUpdate = true
  return grain
}

const matte = new Set(['Glacier blue', 'Vitality orange', 'Titanium grey', 'Platinum silver',
  'Silicone blue', 'Forest glass', 'Pine aluminium', 'Space black', 'Case • Pro'])

function surface(shader, grain) {
  if (grain) {
    shader.uniforms.grain = { value: grain }
    shader.vertexShader = 'varying vec3 grainUV;\n' + shader.vertexShader.replace('#include <begin_vertex>', `
      #include <begin_vertex>
      grainUV = position * 176.;
    `)
    shader.fragmentShader = 'uniform highp sampler3D grain; varying vec3 grainUV;\n' + shader.fragmentShader.replace(
      '#include <roughnessmap_fragment>', `
        #include <roughnessmap_fragment>
        float fleck = texture(grain, grainUV).r - .5;
        roughnessFactor += .082 * fleck;
        diffuseColor.rgb *= 1. + .125 * fleck;
      `)
  }
  // 离屏缓冲是 8 位，先在写入前柔化高光，避免白色壳体和耳垫一起截成纯白。
  shader.fragmentShader = shader.fragmentShader.replace('#include <opaque_fragment>', `
    vec3 peak = max(outgoingLight - .66, vec3(0.));
    outgoingLight = min(outgoingLight, vec3(.66)) + .34 * peak / (.34 + peak);
    #include <opaque_fragment>
  `)
}

function finishModel(model, grain) {
  const materials = new Set()
  model.traverse(node => {
    if (node.isMesh) for (const mat of [node.material].flat()) materials.add(mat)
  })
  for (const mat of materials) {
    const name = mat.name.replace(/\.\d+$/, '')
    if (mat.isMeshStandardMaterial && !mat.emissiveMap && mat.emissive.getHex() === 0) {
      const texture = matte.has(name) ? grain : null
      mat.onBeforeCompile = shader => surface(shader, texture)
      mat.customProgramCacheKey = () => texture ? 'studio-grain' : 'studio-soft'
    }
    const finish = finishes[name]
    if (finish) {
      mat.metalness = finish[0]
      mat.roughness = finish[1]
    }
    // 白色硅胶耳塞用柔和的漫反射近似，避免全家福为其渲染全部设备的折射。
    if (name === 'Silicone') {
      mat.transmission = 0
      mat.roughness = .57
    }
    if (name === 'Memory foam') mat.normalScale.multiplyScalar(1.35)
  }
}
