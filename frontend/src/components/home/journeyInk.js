import { DataTexture, FloatType, RedFormat, Vector2, Vector3 } from 'three'

// GLB 笔迹由横向递增的双边顶点组成。按局部 X 配对，不依赖导出后的索引顺序。
function centerline(pen) {
  let strip
  pen.traverse(node => {
    if (node.isMesh && node.material.name === 'Ice ink') strip = node
  })
  const points = new Map()
  const position = strip.geometry.attributes.position
  for (let i = 0; i < position.count; i++) {
    const p = new Vector3().fromBufferAttribute(position, i)
    const other = points.get(p.x)
    if (other) other.lerp(p, .5)
    else points.set(p.x, p)
  }
  const path = [...points.values()].sort((a, b) => a.x - b.x)
  return { strip, path, projected: path.map(() => new Vector3()) }
}

export function createInk() {
  const samples = new Float32Array(512)
  const texture = new DataTexture(samples, samples.length, 1, RedFormat, FloatType)
  texture.needsUpdate = true
  const end = new Vector2()
  const left = new Vector2(), right = new Vector2()
  let trace

  // 只在 145 帧写完至抬笔之间读取完整笔迹。先投影到当前机位，再沿水平方向重采样。
  function project(pen, camera) {
    trace ??= centerline(pen)
    const { strip, path, projected } = trace
    for (let i = 0; i < path.length; i++) {
      projected[i].copy(path[i]).applyMatrix4(strip.matrixWorld).project(camera).multiplyScalar(.5).addScalar(.5)
    }
    const last = projected.at(-1)
    end.set(last.x, last.y)
    let j = 1
    for (let i = 0; i < samples.length; i++) {
      const x = i / (samples.length - 1)
      while (j < projected.length - 1 && projected[j].x < x) j++
      const a = projected[j - 1], b = projected[j]
      const dx = x - a.x
      // 末端保留落笔切线，短距离内渐趋水平，避免声波刚出现时折角。
      const slope = (b.y - a.y) / Math.max(.00001, b.x - a.x)
      const reach = .18 / Math.max(1, Math.abs(slope))
      samples[i] = x > last.x
        ? last.y + slope * reach * (1 - Math.exp(-(x - last.x) / reach))
        : a.y + slope * Math.max(0, dx)
    }
    texture.needsUpdate = true
  }

  return {
    uniforms: {
      inkLine: { value: texture }, inkEnd: { value: end },
      lidLeft: { value: left }, lidRight: { value: right }
    },
    // 闭盒时，盖缝与 Case 的局部 X 轴平行；端点取在两侧圆角内。
    lid(air, camera) {
      left.copy(air.point('Case', -.0265, 0, .0108).project(camera)).multiplyScalar(.5).addScalar(.5)
      right.copy(air.point('Case', .0265, 0, .0108).project(camera)).multiplyScalar(.5).addScalar(.5)
    },
    finish(pen) {
      trace ??= centerline(pen)
      return trace.strip.localToWorld(trace.path.at(-1).clone())
    },
    project,
    dispose: () => texture.dispose()
  }
}

export const waveShader = `
  uniform float fieldOpacity;
  vec4 soundBridge(vec4 paper, vec4 earphones) {
    vec2 p = (v - .5) * vec2(ratio,1.);
    float beam = exp(-4. * abs(p.y-.085*sin(6.*p.x-2.*travel)) - .84*p.x*p.x);
    vec3 tint = mix(vec3(.013,.05,.17),vec3(.003,.15,.195),smoothstep(-.8,.8,p.x));
    vec4 field = vec4(vec3(.002,.005,.022) + tint * beam, 1.);
    // 先让笔迹脱离屏幕，再由完全遮住设备的声场引出充电盒。
    return mix(travel < 65. ? paper : earphones, field, fieldOpacity);
  }
`
