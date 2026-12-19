// 只在分钟变化时重绘桌面。折叠时由显卡采样纹理的低分辨率层，固定半屏始终清晰。
export function bindHandoff(material, cover, vertical = false) {
  const angle = { value: 0 }
  material.customProgramCacheKey = () => ['fold', cover, vertical].join('-')
  material.onBeforeCompile = shader => {
    shader.uniforms.foldAngle = angle
    const transition = cover
      ? `float opening = ${vertical ? 'min(foldAngle, 180.0 - foldAngle)' : '180.0 - foldAngle'};
         float delay = (1.0 - positionOnPage) * 24.0;
         float blur = smoothstep(delay, delay + 24.0, opening);
         float light = 1.0 - smoothstep(5.0, 67.0, opening);`
      : `float movingPage = 1.0 - step(0.5, positionOnPage);
         float delay = (0.5 - positionOnPage) * 27.0;
         float blur = movingPage * smoothstep(delay, delay + 35.0, foldAngle);
         float light = 1.0 - movingPage * smoothstep(33.0, 100.0, foldAngle);`
    shader.fragmentShader = 'uniform float foldAngle;\n' + shader.fragmentShader.replace(
      '#include <emissivemap_fragment>',
      `vec2 uv = vEmissiveMapUv;
      float positionOnPage = uv.${vertical ? 'y' : 'x'};
      ${transition}
      vec3 color = texture2D(emissiveMap, uv).rgb;
      if (blur > 0.0) {
        vec3 soft = textureLod(emissiveMap, uv, 2.0 + blur * 3.7).rgb;
        color = mix(color, soft, blur);
      }
      totalEmissiveRadiance *= color * light;`
    )
  }
  return angle
}
