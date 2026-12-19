import { Box3, Mesh, PlaneGeometry, Vector2, Vector3 } from 'three'

// 屏面与铰链轴之间有间距。按实际半径补一段圆弧，跟随半角旋转的护盖。
function createBend(spine, screen, bounds, vertical, seam) {
  const radius = bounds.min.z - spine.getWorldPosition(new Vector3()).z
  const length = bounds.getSize(new Vector3())[vertical ? 'x' : 'y']
  const segments = 12
  const geometry = new PlaneGeometry(1, length, segments, 1)
  const { position, normal, uv } = geometry.attributes
  const strip = new Mesh(geometry, screen)
  strip.name = 'OLED bend'
  if (vertical) strip.rotation.z = Math.PI / 2
  strip.visible = false
  spine.add(strip)
  let previous
  function update(radians) {
    if (previous === radians) return
    previous = radians
    strip.visible = radians > 0.001
    for (let i = 0; i < position.count; i++) {
      const u = (i % (segments + 1)) / segments
      const a = (0.5 - u) * radians
      const x = Math.sin(a)
      const z = Math.cos(a)
      position.setXYZ(i, radius * x, position.getY(i), radius * z)
      normal.setXYZ(i, -x, 0, -z)
      // 只延展接缝处的纹素，避免重复两侧的文字和图标。
      const along = i <= segments ? 0 : 1
      const across = seam - 0.00016 * x
      if (vertical) uv.setXY(i, along, across)
      else uv.setXY(i, across, along)
    }
    position.needsUpdate = normal.needsUpdate = uv.needsUpdate = true
    geometry.computeBoundingSphere()
    geometry.computeBoundingBox()
  }
  update(0)
  return update
}

// 在内屏材质上叠加玻璃弯曲的光照，保留原来的桌面过渡和熄屏逻辑。
export function bindFoldCreases(scene, axis, inner, outer) {
  const triple = Boolean(outer)
  const angles = new Vector2()
  const materials = new Set()
  const bounds = new Box3()
  const point = new Vector3()
  scene.updateMatrixWorld(true)
  scene.traverse(part => {
    if (part.material?.name !== (triple ? 'silk' : 'Interior')) return
    materials.add(part.material)
    // 和 mateXtDisplay 的图集分区一致，测量时排除与外翼共用网格的外屏。
    const { position, normal } = part.geometry.attributes
    for (let i = 0; i < position.count; i++) {
      if (triple && normal.getZ(i) > 0) continue
      bounds.expandByPoint(point.fromBufferAttribute(position, i).applyMatrix4(part.matrixWorld))
    }
  })
  const [screen] = materials
  if (!screen || bounds.isEmpty()) return () => {}
  const innerBend = createBend(inner, screen, bounds, axis === 'y', 0.5)
  const outerBend = triple && createBend(outer, screen, bounds, false, 0.25)
  for (const material of materials) {
    const compile = material.onBeforeCompile
    const key = material.customProgramCacheKey()
    material.customProgramCacheKey = () => `${key}-crease-${axis}-${triple}`
    material.onBeforeCompile = function (shader, renderer) {
      compile.call(this, shader, renderer)
      shader.uniforms.creaseAngles = { value: angles }
      shader.fragmentShader = 'uniform vec2 creaseAngles;\n' + shader.fragmentShader
        .replace('#include <normal_fragment_maps>', `#include <normal_fragment_maps>
          vec2 foldUV = vEmissiveMapUv.${axis === 'y' ? 'yx' : 'xy'};
          ${triple ? `
          // XT2 图集从左到右为外翼、中板、内翼、独立外屏。
          bool outerJoint = foldUV.x < 0.375;
          float hingeAngle = outerJoint ? creaseAngles.y : creaseAngles.x;
          float offsetMM = (foldUV.x - (outerJoint ? 0.25 : 0.5)) * 288.0;` : `
          float hingeAngle = creaseAngles.x;
          float offsetMM = (foldUV.x - 0.5) * 164.0;`}
          float creaseShade = 0.0;
          float creaseLight = 0.0;
          // 在分支外取导数。沿屏幕自身的横截面计算视角，整机转向后折痕也随之转动。
          vec2 dx = dFdx(foldUV), dy = dFdy(foldUV);
          vec3 tangent = dx.y * dFdy(vViewPosition) - dy.y * dFdx(vViewPosition);
          float pixelMM = fwidth(offsetMM);
          if (abs(offsetMM) < 7.0) {
            tangent *= sign(dx.x * dy.y - dy.x * dx.y) / max(length(tangent), 1e-9);
            vec3 view = normalize(vViewPosition);
            float azimuth = dot(tangent, view);
            float grazing = 1.0 - clamp(dot(normal, view), 0.0, 1.0);
            float bend = smoothstep(0.0, 105.0, hingeAngle);
            float strength = (0.085 + 0.40 * grazing + 0.86 * bend)
              * (1.0 - smoothstep(145.0, 180.0, hingeAngle));
            // 浅凹槽向两侧平滑过渡，极斜视角下抑制亚像素闪烁。
            float widthMM = mix(1.65, 2.85, bend);
            float u = offsetMM / widthMM;
            float valley = exp(-u * u);
            float slope = 2.33 * u * valley;
            strength *= (1.0 - smoothstep(5.0, 7.0, abs(offsetMM)))
              * (1.0 - smoothstep(0.65, 2.0, pixelMM / widthMM));
            normal = normalize(normal - tangent * (0.46 * strength * slope));
            float side = 0.72 * azimuth + 0.20;
            float glint = (u - 0.88 + side * 0.45) / (0.39 + 0.15 * grazing);
            float sheen = (u + 0.93 + side * 0.33) / 0.55;
            creaseShade = strength * (0.45 * valley + 0.13 * slope * side);
            creaseLight = strength * (0.14 * exp(-glint * glint) * (1.0 - side)
              + 0.075 * exp(-sheen * sheen) * (1.0 + side));
          }`)
        .replace('#include <opaque_fragment>', `
          outgoingLight *= 1.0 - creaseShade;
          outgoingLight += vec3(0.87, 0.93, 1.0) * creaseLight;
          #include <opaque_fragment>`)
    }
  }
  return (innerAngle, outerAngle = 0) => {
    angles.set(innerAngle, outerAngle)
    innerBend(innerAngle * Math.PI / 180)
    if (triple) outerBend(outerAngle * Math.PI / 180)
  }
}
