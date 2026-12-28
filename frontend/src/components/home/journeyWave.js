import { DoubleSide, InstancedMesh, PlaneGeometry, ShaderMaterial } from 'three'

// 对应落笔完成、脱离纸面、开始收束和盖缝高光消失四个时点。
export const waveTiming = { written: 62.75, free: 64.67, landing: 65.28, end: 67.75 }

// 复用一条细带绘制整个波束。以画高为单位在相机空间构造螺旋截面，
// 投影后沿曲线法线扩宽，保持远端细线在竖屏也有足够的像素覆盖。
export function createWave(uniforms) {
  const layers = { value: 10 }
  const material = new ShaderMaterial({
    uniforms: { ...uniforms, layers }, transparent: true, depthWrite: false, depthTest: false, side: DoubleSide,
    vertexShader: `
      uniform float travel, ratio, pixel;
      uniform int layers;
      uniform vec2 inkEnd, lidLeft, lidRight;
      uniform sampler2D inkLine;
      varying vec4 shade;
      varying vec2 line;
      float trace(float u) {
        int last = textureSize(inkLine,0).x - 1;
        float x = clamp(u,0.,1.) * float(last);
        int i = min(int(x),last-1);
        return mix(texelFetch(inkLine,ivec2(i,0),0).r,texelFetch(inkLine,ivec2(i+1,0),0).r,x-float(i));
      }
      // 两端分别锁定真实笔迹和闭盒前沿。只在两者之间推近、掠过波峰、转回正面。
      vec3 projectWave(float u, float k, float lift, float land, float fly) {
        float phase = (travel - 63.6) * 2.8;
        float x = (u-.5) * mix(1.45,2.55,smoothstep(.45,1.9,ratio));
        float a = x*8.2 - phase;
        float twist = 5.7*x - phase*.66 + 1.25*k;
        float falloff = .32 + .68*exp(-2.8*x*x);
        float y = .125*sin(a+.76*k) + .042*sin(2.*a-.55*k);
        vec3 p = vec3(x, y*falloff, .12*cos(a));
        p.yz += k * vec2(.15*cos(twist),.235*sin(twist)) * (1.-.65*smoothstep(.58,1.18,abs(x)));
        float yaw = .77 * fly;
        float c = cos(yaw), s = sin(yaw);
        p.xz = mat2(c,-s,s,c) * p.xz;
        p.y += .11 * fly * p.x;
        float size = 1. / (1.25 - .36*fly - .49*p.z);
        // 远端沿视线继续延伸，使波束的两端都能越过画幅。
        p.x += fly * smoothstep(.1,1.27,x) * .94;
        vec2 wave = vec2(.5) + p.xy * size / vec2(min(ratio,1.73),1.);
        vec2 point = mix(vec2(u,trace(u)),wave,lift);
        point = mix(point,mix(lidLeft,lidRight,u),land);
        return vec3(point, mix(1.,size,lift*(1.-land)));
      }
      void main() {
        float u = uv.x;
        float lift = smoothstep(63.32,${waveTiming.free},travel);
        float land = smoothstep(${waveTiming.landing},66.65,travel);
        float fly = smoothstep(63.65,65.23,travel) * (1.-smoothstep(65.23,66.8,travel));
        float spread = lift * (1.-land);
        float k = float(gl_InstanceID - layers) / float(layers);
        bool core = gl_InstanceID == layers;
        vec3 p = projectWave(u,k,lift,land,fly);
        vec2 tangent = projectWave(u+.0008,k,lift,land,fly).xy - p.xy;
        vec2 normal = normalize(vec2(-tangent.y,tangent.x*ratio)+vec2(.0000001,0.));
        float width = max(pixel * .75, (core ? .00165 : .00078) * p.z);
        float side = uv.y*2.-1.;
        float extent = core ? .047 : width * 5.;
        gl_Position = vec4((p.xy + normal*side*extent/vec2(ratio,1.))*2.-1.,0.,1.);
        float reach = smoothstep(${waveTiming.written},63.89,travel);
        float head = mix(inkEnd.x,1.07,reach);
        float mask = (1.-smoothstep(head-.038,head,u)) * smoothstep(inkEnd.x-1.2*reach-.06,inkEnd.x-1.2*reach,u);
        float fade = smoothstep(${waveTiming.written},63.38,travel) * (1.-smoothstep(67.02,${waveTiming.end},travel));
        mask *= mix(1.,smoothstep(0.,.048,min(u,1.-u)),lift);
        float strength = core ? 1. : spread * (.36+.30*(1.-abs(k))) * min(p.z,1.52);
        vec3 color = mix(vec3(.24,.39,1.),vec3(.03,1.,.86),smoothstep(.03,.98,u+.16*k));
        // 同一道高光从笔尖传至波峰，再沿闭合的盖缝掠过。
        float spark = exp(-abs(u-head+.038)*78.) + spread*exp(-abs(u-(travel-63.76)*.39+.16*k)*22.);
        spark += land * exp(-abs(u-(travel-66.34)*.9)*30.);
        strength *= 1. + spark*.36;
        shade = vec4(mix(color,vec3(.94,1.,1.),min(1.,spark+.19*float(core))),min(1.,mask*fade*strength));
        line = vec2(side*extent/width, float(core));
      }
    `,
    fragmentShader: `
      varying vec4 shade;
      varying vec2 line;
      void main() {
        float d = abs(line.x);
        float thread = 1.-smoothstep(.25,1.65,d);
        float glow = line.y * (.44*exp(-d*.32) + .14*exp(-d*.12));
        gl_FragColor = vec4(mix(shade.rgb,vec3(.86,1.,1.),thread*line.y*.72),
          shade.a * min(1.,thread+glow));
      }
    `
  })
  material.forceSinglePass = true
  const wave = new InstancedMesh(new PlaneGeometry(1, 1, 384, 1), material, 2 * layers.value + 1)
  wave.frustumCulled = false
  return wave
}
