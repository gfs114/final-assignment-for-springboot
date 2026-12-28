// 限制首屏点阵按需导入的导出范围，避免将完整的 Three.js 命名空间打入生产包。
export {
  BufferAttribute, BufferGeometry, Color, Float32BufferAttribute, LineBasicMaterial, LineSegments,
  PerspectiveCamera, Points, Scene, ShaderMaterial, Vector2, WebGLRenderer
} from 'three'
