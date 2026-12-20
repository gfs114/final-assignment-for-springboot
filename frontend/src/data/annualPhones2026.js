/**
 * 2026 年度手机精选（编辑视角的 20 部年度之选）
 * 规格与价格来自站内 2026 年手机收录数据；奖项、导语与配色为本页的编辑策划内容。
 */
export const annualPhones2026 = [
  {
    rank: 1,
    award: '年度机皇',
    brand: 'HUAWEI',
    name: '华为 Mate XT 2 非凡大师',
    slug: 'huawei-mate-xt-2-ultimate-design',
    model: { motion: 'fold', yaw: Math.PI - 0.08, pitch: 0.035, fov: 23 },
    released: '2026.09',
    price: '¥19,999 起',
    processor: '华为 麒麟 9050 Pro',
    display: '10.2 英寸',
    memory: '16GB / 256GB–2TB',
    battery: '5600mAh / 66W 有线 + 50W 无线',
    tagline: '两道折痕把一块平板大小的屏幕，收进了口袋。',
    description: '华为 Mate XT 2 非凡大师用 10.2 英寸三折大屏、麒麟 9050 Pro 与最高 2TB 存储，把平板级的视野和旗舰级的性能放进口袋。5600mAh 电池支持 66W 有线和 50W 无线快充，是 2026 年折叠形态最极致的一次展开。',
    highlights: [
      { label: '三折屏', value: '10.2 英寸' },
      { label: '处理器', value: '麒麟 9050 Pro' },
      { label: '最高存储', value: '2 TB' }
    ],
    form: { panels: 3, axis: 'x' },
    camera: 'octagon',
    image: 'images/phones/huawei-mate-xt-2-ultimate-design.jpg',
    palette: {
      frame: '#c9a661',
      back: '#17181d',
      camera: '#0c0d11',
      screenA: '#0c0a07',
      screenB: '#3a2a12',
      accent: '#e2ba6c',
      ink: '#fff3df'
    }
  },
  {
    rank: 2,
    award: '年度全能旗舰',
    showcase: 'flagship',
    brand: 'Apple',
    name: 'Apple iPhone 18 Pro Max',
    slug: 'apple-iphone-18-pro-max',
    model: { yaw: -0.31, pitch: 0.035, fov: 18 },
    released: '2026.09',
    price: '¥10,999 起',
    processor: 'Apple A20 Pro',
    display: '6.9 英寸 120Hz',
    memory: '12GB / 2048GB',
    battery: '5391mAh',
    tagline: '从拍摄到剪辑，大屏、芯片和存储都为移动创作留足余量。',
    description: '6.9 英寸 120Hz 屏幕、A20 Pro 芯片与 12GB 内存，让 iPhone 18 Pro Max 在性能和显示上都站稳年度第一梯队。5391mAh 电池和最高 2TB 存储，兼顾重度使用与创作空间。',
    highlights: [
      { label: '处理器', value: 'A20 Pro' },
      { label: '屏幕', value: '6.9 英寸' },
      { label: '电池容量', value: '5391 mAh' }
    ],
    camera: 'iphone',
    image: 'images/phones/apple-iphone-18-pro-max.jpg',
    palette: {
      frame: '#b9a99a',
      back: '#5a1f2b',
      camera: '#3b3d40',
      screenA: '#2b0c16',
      screenB: '#7a3343',
      accent: '#d3a0a8',
      ink: '#ffe9ee'
    }
  },
  {
    rank: 3,
    award: '年度设计旗舰',
    showcase: 'design',
    brand: 'HUAWEI',
    name: '华为 Mate 90 RS 非凡大师',
    slug: 'huawei-mate-90-rs-ultimate-design',
    model: { yaw: -0.7, pitch: 0, fov: 17 },
    released: '2026.10',
    price: '¥12,999 起',
    processor: '华为 麒麟 9050 Pro',
    display: '6.9 英寸 120Hz',
    memory: '16GB / 512GB–2TB',
    battery: '6800mAh',
    tagline: '棱角分明的镜头模组，让人一眼就能认出这台非凡大师。',
    description: '华为 Mate 90 RS 非凡大师用 6.9 英寸 120Hz 屏幕、麒麟 9050 Pro 与 6800mAh 大电池，把 RS 系列一贯的设计锋芒和旗舰堆料融为一体。16GB 内存搭配最高 2TB 存储，面向对质感与性能都不妥协的用户。',
    highlights: [
      { label: '处理器', value: '麒麟 9050 Pro' },
      { label: '电池容量', value: '6800 mAh' },
      { label: '运行内存', value: '16 GB' }
    ],
    camera: 'octagon',
    image: 'images/phones/huawei-mate-90-rs-ultimate-design.jpg',
    palette: {
      frame: '#e7e4e0',
      back: '#a52b38',
      camera: '#0e0e10',
      screenA: '#120609',
      screenB: '#3c0c12',
      accent: '#d7b26d',
      ink: '#ffe8d6'
    }
  },
  {
    rank: 4,
    award: '年度安卓旗舰',
    showcase: 'flagship',
    brand: 'SAMSUNG',
    name: '三星 Galaxy S26 Ultra',
    slug: 'samsung-galaxy-s26-ultra',
    model: { yaw: -0.32, pitch: 0.055, fov: 18 },
    released: '2026.02',
    price: '¥9,999 起',
    processor: '高通 骁龙 8 Elite Gen 5 for Galaxy',
    display: '6.9 英寸 120Hz',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '5000mAh',
    tagline: '定制芯片配上大尺寸屏幕，兼顾高负载游戏和日常阅读。',
    description: '三星 Galaxy S26 Ultra 搭载骁龙 8 Elite Gen 5 for Galaxy，配合 6.9 英寸 120Hz 屏幕与最高 16GB 内存，构成 2026 年安卓阵营的性能标杆。5000mAh 电池和最高 1TB 存储，让它适合作为长期主力旗舰。',
    highlights: [
      { label: '屏幕', value: '6.9 英寸' },
      { label: '刷新率', value: '120 Hz' },
      { label: '最高存储', value: '1 TB' }
    ],
    camera: 'pill',
    image: 'images/phones/samsung-galaxy-s26-ultra.jpg',
    palette: {
      frame: '#7f8a9e',
      back: '#7c86a0',
      camera: '#3b3c45',
      screenA: '#3b2a6f',
      screenB: '#b3a4f5',
      accent: '#b8a7ff',
      ink: '#f3efff'
    }
  },
  {
    rank: 5,
    award: '年度大折叠',
    brand: 'SAMSUNG',
    name: '三星 Galaxy Z Fold Wide',
    slug: 'samsung-galaxy-z-fold-wide',
    model: { motion: 'fold', yaw: Math.PI - 0.1, pitch: 0.03, fov: 23 },
    released: '2026.07',
    price: '¥12,999 起',
    processor: '高通 骁龙 8 Elite Gen 5',
    display: '7.6 英寸',
    memory: '16GB / 1024GB',
    battery: '4800mAh',
    tagline: '展开后的宽屏，让两份文档可以舒展地并排阅读。',
    description: '7.6 英寸内屏、骁龙 8 Elite Gen 5 与 16GB 内存，让三星 Galaxy Z Fold Wide 在大屏多任务和影音体验上更有底气。4800mAh 电池与 1TB 存储组合，是 2026 年大折叠阵营的代表作。',
    highlights: [
      { label: '内屏', value: '7.6 英寸' },
      { label: '运行内存', value: '16 GB' },
      { label: '机身存储', value: '1 TB' }
    ],
    form: { panels: 2, axis: 'x' },
    camera: 'pill',
    image: 'images/phones/samsung-galaxy-z-fold-wide.jpg',
    palette: {
      frame: '#d9d6e5',
      back: '#d7d2e8',
      camera: '#2a2a31',
      screenA: '#e9c4d6',
      screenB: '#a58af2',
      accent: '#f1b7d6',
      ink: '#352a5c'
    }
  },
  {
    rank: 6,
    award: '年度折叠新物种',
    brand: 'Apple',
    name: 'Apple iPhone Duo',
    slug: 'apple-iphone-duo',
    model: { motion: 'fold', yaw: Math.PI - 0.1, pitch: 0.03, fov: 23, startFolded: true, openDuration: 3.1 },
    released: '2026.09',
    price: '¥15,999 起',
    processor: 'Apple A20 Pro',
    display: '7.6 英寸内屏 / 5.4 英寸外屏 120Hz',
    memory: '12GB / 256GB–2TB',
    battery: '4883mAh（双电芯 / MagSafe）',
    tagline: '合上单手回消息，展开看长文，内外两块屏幕都支持高刷。',
    description: 'iPhone Duo 以 7.6 英寸内屏和 5.4 英寸外屏组成双屏形态，两块屏幕均支持 120Hz。A20 Pro、12GB 内存、最高 2TB 存储与 4883mAh 双电芯电池，构成了苹果对折叠形态的完整回应。',
    highlights: [
      { label: '内屏', value: '7.6 英寸' },
      { label: '外屏', value: '5.4 英寸' },
      { label: '双电芯电池', value: '4883 mAh' }
    ],
    form: { panels: 2, axis: 'x' },
    camera: 'iphone',
    image: 'images/phones/apple-iphone-duo.jpg',
    palette: {
      frame: '#d9d4c9',
      back: '#efeae0',
      camera: '#3a3a3c',
      screenA: '#c7d4e8',
      screenB: '#7b9fc9',
      accent: '#f0e6c8',
      ink: '#1e2c3c'
    }
  },
  {
    rank: 7,
    award: '年度均衡折叠',
    brand: 'Xiaomi',
    name: '小米 18 Fold',
    slug: 'xiaomi-18-fold',
    model: { motion: 'fold', yaw: Math.PI - 0.07, pitch: 0.035, fov: 20, startFolded: true, openDuration: 1.52, coverZoom: 1.11 },
    released: '2026.09',
    price: '¥10,999 起',
    processor: 'XRing O3',
    display: '7.58 英寸 120Hz',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '6000mAh / 67W 有线 + 50W 无线',
    tagline: '在折叠机身里，同时装下自研芯片和大容量电池。',
    description: '小米 18 Fold 用自研 XRing O3 芯片、7.58 英寸 120Hz 内屏与 6000mAh 电池，回应了折叠屏最受关注的性能与续航问题。67W 有线与 50W 无线充电，也让它的日常体验更加完整。',
    highlights: [
      { label: '处理器', value: 'XRing O3' },
      { label: '电池容量', value: '6000 mAh' },
      { label: '折叠内屏', value: '7.58 英寸' }
    ],
    form: { panels: 2, axis: 'x' },
    camera: 'square',
    image: 'images/phones/xiaomi-18-fold.jpg',
    palette: {
      frame: '#1b1b1f',
      back: '#5e1218',
      camera: '#0d0d10',
      screenA: '#1d1112',
      screenB: '#6f1a22',
      accent: '#e07b7b',
      ink: '#ffe4dd'
    }
  },
  {
    rank: 8,
    award: '年度形态创新',
    brand: 'HONOR',
    name: '荣耀 Robot Phone',
    slug: 'honor-robot-phone',
    model: { motion: 'gimbal', yaw: 0.29, pitch: 0.045, fov: 25 },
    released: '2026.08',
    price: '¥9,999 起',
    processor: '高通 骁龙 8 Elite Gen5',
    display: '6.31 英寸 120Hz',
    memory: '12GB–16GB / 512GB–1TB',
    battery: '7060mAh / 120W 快充',
    tagline: '藏在机身里的云台镜头，可以转向你，也可以看向远处。',
    description: '荣耀 Robot Phone 是 2026 年辨识度最高的形态实验之一，6.31 英寸 120Hz 小屏与骁龙 8 Elite Gen5 让它保持旗舰性能。7060mAh 电池和 120W 快充，则说明它并不只是概念展示。',
    highlights: [
      { label: '屏幕', value: '6.31 英寸' },
      { label: '电池容量', value: '7060 mAh' },
      { label: '有线快充', value: '120 W' }
    ],
    camera: 'gimbal',
    image: 'images/phones/honor-robot-phone.jpg',
    palette: {
      frame: '#c9c9cc',
      back: '#ececec',
      camera: '#17181b',
      screenA: '#0b0b0d',
      screenB: '#2a2c31',
      accent: '#ffb45c',
      ink: '#f2efe6'
    }
  },
  {
    rank: 9,
    award: '年度影像旗舰',
    showcase: 'camera',
    brand: 'OPPO',
    name: 'OPPO Find X9 Ultra',
    slug: 'oppo-find-x9-ultra',
    model: {
      yaw: -0.36, pitch: 0.025, fov: 17,
      finishes: [
        { node: 'Tundra', label: '大地苔原', color: '#403d3b' },
        { node: 'Canyon', label: '绒砂峡谷', color: '#ef9156' }
      ]
    },
    released: '2026.04',
    price: '¥7,499 起',
    processor: '高通 骁龙 8 Elite Gen 5',
    display: '6.82 英寸 144Hz',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '7050mAh / 100W 有线 + 50W 无线',
    tagline: '大电池配上快充，让长时间外拍少一份电量顾虑。',
    description: 'OPPO Find X9 Ultra 采用 6.82 英寸 144Hz 屏幕，搭载骁龙 8 Elite Gen 5 与最高 16GB 内存。7050mAh 电池配合 100W 有线与 50W 无线闪充，为长时间拍摄和重度使用提供充足续航。',
    highlights: [
      { label: '刷新率', value: '144 Hz' },
      { label: '电池容量', value: '7050 mAh' },
      { label: '有线快充', value: '100 W' }
    ],
    camera: 'circle',
    image: 'images/phones/oppo-find-x9-ultra.jpg',
    palette: {
      frame: '#958e88',
      back: '#393533',
      camera: '#0e0e10',
      screenA: '#2a1206',
      screenB: '#a9581e',
      accent: '#e5a86b',
      ink: '#fff2e4'
    }
  },
  {
    rank: 10,
    award: '年度影像创作旗舰',
    showcase: 'camera',
    brand: 'vivo',
    name: 'vivo X300 Ultra',
    slug: 'vivo-x300-ultra',
    model: { yaw: -0.29, pitch: 0.035, fov: 18 },
    released: '2026.03',
    price: '¥6,999 起',
    processor: '高通 骁龙 8 Elite Gen 5',
    display: '6.82 英寸 120Hz',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '6600mAh / 100W 有线 + 40W 无线',
    tagline: '从取景到回看，大屏和充足的电量让创作更从容。',
    description: 'vivo X300 Ultra 以 6.82 英寸 120Hz 屏幕、骁龙 8 Elite Gen 5 和最高 16GB 内存为核心，6600mAh 电池支持 100W 有线与 40W 无线充电。它是 2026 年影像创作取向的代表作之一。',
    highlights: [
      { label: '屏幕', value: '6.82 英寸' },
      { label: '电池容量', value: '6600 mAh' },
      { label: '有线快充', value: '100 W' }
    ],
    camera: 'circle',
    image: 'images/phones/vivo-x300-ultra.jpg',
    palette: {
      frame: '#c9c3b0',
      back: '#a9b496',
      camera: '#121316',
      screenA: '#0a240c',
      screenB: '#5fae34',
      accent: '#b9ff7c',
      ink: '#f7ffe9'
    }
  },
  {
    rank: 11,
    award: '年度性能旗舰',
    showcase: 'speed',
    brand: 'Xiaomi',
    name: '小米 18 Pro Max',
    slug: 'xiaomi-18-pro-max',
    model: { yaw: -0.29, pitch: 0.04, fov: 18 },
    released: '2026.09',
    price: '¥6,999 起',
    processor: '高通 骁龙 8 Elite Extreme Gen 6',
    display: '6.9 英寸 120Hz',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '8500mAh / 100W 有线 + 50W 无线',
    tagline: '旗舰芯片之外，大容量电池也为持续高负载留足余量。',
    description: '小米 18 Pro Max 搭载骁龙 8 Elite Extreme Gen 6，配合 6.9 英寸 120Hz 屏幕与 12GB 起的内存，性能释放足够激进。8500mAh 电池和 100W 有线 + 50W 无线充电，让高性能不再以续航为代价。',
    highlights: [
      { label: '电池容量', value: '8500 mAh' },
      { label: '有线快充', value: '100 W' },
      { label: '无线快充', value: '50 W' }
    ],
    camera: 'square',
    image: 'images/phones/xiaomi-18-pro-max.jpg',
    palette: {
      frame: '#27366f',
      back: '#22357f',
      camera: '#101116',
      screenA: '#0d1a8a',
      screenB: '#6a78ff',
      accent: '#aab4ff',
      ink: '#ffffff'
    }
  },
  {
    rank: 12,
    award: '年度续航旗舰',
    showcase: 'battery',
    brand: 'vivo',
    name: 'vivo X500 Pro Max',
    slug: 'vivo-x500-pro-max',
    model: { yaw: 0.31, pitch: 0.035, fov: 18 },
    released: '2026.09',
    price: '¥6,999 起',
    processor: '联发科 天玑 9600 Pro',
    display: '6.85 英寸 2K 144Hz LTPO 直屏',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '8000mAh（典型值）/ 90W 有线 + 40W 无线',
    tagline: '兼顾高分辨率和高刷新率，还装下了一块大容量电池。',
    description: 'vivo X500 Pro Max 将 8000mAh 电池装入 6.85 英寸 2K 144Hz LTPO 直屏机身，搭载联发科天玑 9600 Pro。90W 有线和 40W 无线充电兼顾补能效率，是 2026 年续航旗舰的代表。',
    highlights: [
      { label: '电池容量', value: '8000 mAh' },
      { label: '屏幕分辨率', value: '2K' },
      { label: '刷新率', value: '144 Hz' }
    ],
    camera: 'circle',
    image: 'images/phones/vivo-x500-pro-max.jpg',
    palette: {
      frame: '#b98a62',
      back: '#c7773f',
      camera: '#111214',
      screenA: '#2b1502',
      screenB: '#d9934c',
      accent: '#f2c178',
      ink: '#fff4e7'
    }
  },
  {
    rank: 13,
    award: '年度性能性价比',
    showcase: 'speed',
    brand: 'OnePlus',
    name: '一加 16',
    slug: 'oneplus-16',
    model: {
      yaw: -0.3, pitch: 0.04, fov: 18,
      finishes: [
        { node: 'Mars', label: '火星杰作', color: '#d68b72' },
        { node: 'Starlight', label: '明日星光', color: '#bdbfcc' }
      ]
    },
    released: '2026.10',
    price: '¥5,999 起',
    processor: '高通 骁龙 8 Elite Extreme Gen 6',
    display: '6.78 英寸 165Hz',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '9000mAh / 100W 有线 + 50W 无线',
    tagline: '同一档预算里，高帧游戏和长续航可以兼得。',
    description: '一加 16 搭载骁龙 8 Elite Extreme Gen 6 与 6.78 英寸 165Hz 屏幕，性能与高刷体验都拉满。9000mAh 电池配合 100W 有线与 50W 无线充电，在 5999 元起的价位提供了极具冲击力的组合。',
    highlights: [
      { label: '电池容量', value: '9000 mAh' },
      { label: '刷新率', value: '165 Hz' },
      { label: '有线快充', value: '100 W' }
    ],
    camera: 'pill',
    image: 'images/phones/oneplus-16.jpg',
    palette: {
      frame: '#b98c63',
      back: '#b3703a',
      camera: '#111114',
      screenA: '#0c0b0b',
      screenB: '#7c2b12',
      accent: '#f08a4c',
      ink: '#fff1e2'
    }
  },
  {
    rank: 14,
    award: '年度电竞旗舰',
    showcase: 'gaming',
    brand: 'iQOO',
    name: 'iQOO 16',
    slug: 'iqoo-16',
    model: { yaw: -0.32, pitch: 0.035, fov: 18 },
    released: '2026.09',
    price: '¥5,999 起',
    processor: '高通 骁龙 8 Elite Extreme Gen 6',
    display: '6.85 英寸 165Hz',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '8400mAh / 100W 有线 + 40W 无线',
    tagline: '高刷屏与旗舰芯片搭档，为快节奏对战而生。',
    description: 'iQOO 16 搭载骁龙 8 Elite Extreme Gen 6、6.85 英寸 165Hz 屏幕和最高 16GB 内存，为高帧游戏准备充足性能。8400mAh 电池配合 100W 有线与 40W 无线充电，让电竞旗舰也能有长续航。',
    highlights: [
      { label: '刷新率', value: '165 Hz' },
      { label: '电池容量', value: '8400 mAh' },
      { label: '最高内存', value: '16 GB' }
    ],
    camera: 'square',
    image: 'images/phones/iqoo-16.jpg',
    palette: {
      frame: '#d0c7c8',
      back: '#d6b6b6',
      camera: '#14151a',
      screenA: '#0d1b4a',
      screenB: '#87b6ff',
      accent: '#a8d0ff',
      ink: '#f2f7ff'
    }
  },
  {
    rank: 15,
    award: '年度硬核游戏手机',
    showcase: 'gaming',
    brand: 'REDMAGIC',
    name: '红魔 12 Pro+',
    slug: 'redmagic-12-pro-plus',
    model: { yaw: 0.31, pitch: 0.035, fov: 18 },
    released: '2026.10',
    price: '¥6,999 起',
    processor: '高通 骁龙 8 Elite Extreme Gen 6',
    display: '6.85 英寸 185Hz',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '8400mAh / 120W 有线 + 80W 无线',
    tagline: '从高刷屏到有线和无线快充，每个选择都围绕游戏体验。',
    description: '红魔 12 Pro+ 采用 6.85 英寸 185Hz 屏幕、骁龙 8 Elite Extreme Gen 6 与最高 16GB 内存，把电竞手机的刷新率与性能推到新高度。8400mAh 电池支持 120W 有线与 80W 无线快充，持续高负载也更有底气。',
    highlights: [
      { label: '刷新率', value: '185 Hz' },
      { label: '电池容量', value: '8400 mAh' },
      { label: '有线快充', value: '120 W' }
    ],
    camera: 'pill',
    image: 'images/phones/redmagic-12-pro-plus.jpg',
    palette: {
      frame: '#a9adb6',
      back: '#9da0a8',
      camera: '#0b0d12',
      screenA: '#0f1320',
      screenB: '#243459',
      accent: '#6ca8ff',
      ink: '#eaf2ff'
    }
  },
  {
    rank: 16,
    award: '年度续航怪兽',
    showcase: 'battery',
    brand: 'HONOR',
    name: '荣耀 WIN2',
    slug: 'honor-win2',
    model: {
      yaw: -0.38, pitch: 0.05, fov: 18,
      finishes: [
        { node: 'Snow', label: '指定赢', color: '#e4e5ea' },
        { node: 'Rush', label: '红蓝 Buff', color: 'linear-gradient(135deg, #597cc0, #f4f5fa 48%, #ed4a57)' }
      ]
    },
    released: '2026.10',
    price: '¥5,499 起',
    processor: '高通 骁龙 8 Elite Gen6',
    display: '6.89 英寸 185Hz',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '10100mAh / 100W 快充',
    tagline: '电池容量突破一万毫安时，依然保留了高刷电竞屏。',
    description: '荣耀 WIN2 把 10100mAh 的超大电池、6.89 英寸 185Hz 屏幕和骁龙 8 Elite Gen6 芯片放进同一台手机。100W 快充让补能效率不必等待，它就是 2026 年最具冲击力的续航怪兽。',
    highlights: [
      { label: '电池容量', value: '10100 mAh' },
      { label: '刷新率', value: '185 Hz' },
      { label: '有线快充', value: '100 W' }
    ],
    camera: 'square',
    image: 'images/phones/honor-win2.jpg',
    palette: {
      frame: '#b8b8b8',
      back: '#ededed',
      camera: '#17181c',
      screenA: '#0b1f4a',
      screenB: '#b82028',
      accent: '#ff7d7d',
      ink: '#f7f7ff'
    }
  },
  {
    rank: 17,
    award: '年度 AI 旗舰',
    showcase: 'ai',
    brand: 'Google',
    name: 'Google Pixel 11 Pro',
    slug: 'google-pixel-11-pro',
    model: { yaw: 0.26, pitch: 0.04, fov: 18 },
    released: '2026.08',
    price: '¥5,999 起',
    processor: 'Google Tensor G6',
    display: '6.3 英寸',
    memory: '16GB / 1024GB',
    battery: '4850mAh',
    tagline: '小巧机身里的自研芯片，为本地智能处理提供算力。',
    description: 'Google Pixel 11 Pro 搭载自研 Tensor G6，配备 16GB 内存与 6.3 英寸屏幕，硬件组合明显偏向端侧智能体验。4850mAh 电池和最高 1TB 存储，也让它成为 2026 年最具代表性的 AI 旗舰之一。',
    highlights: [
      { label: '处理器', value: 'Tensor G6' },
      { label: '运行内存', value: '16 GB' },
      { label: '最高存储', value: '1 TB' }
    ],
    camera: 'bar',
    image: 'images/phones/google-pixel-11-pro.jpg',
    palette: {
      frame: '#b8bdba',
      back: '#cad4c9',
      camera: '#202124',
      screenA: '#2c2f2e',
      screenB: '#8c9a95',
      accent: '#d4ded8',
      ink: '#f1f7f5'
    }
  },
  {
    rank: 18,
    award: '年度最佳小折叠',
    brand: 'motorola',
    name: '摩托罗拉 Razr 70 Ultra',
    slug: 'motorola-razr-70-ultra',
    model: { motion: 'fold', yaw: Math.PI - 0.1, pitch: 0.035, fov: 23 },
    released: '2026.05',
    price: '¥7,499 起',
    processor: '高通 骁龙 8 Elite Gen4',
    display: '6.96 英寸 165Hz',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '5000mAh / 68W 有线 + 30W 无线',
    tagline: '竖向对折，让一块接近七英寸的大屏也能轻松放进口袋。',
    description: '摩托罗拉 Razr 70 Ultra 用 6.96 英寸 165Hz 屏幕和骁龙 8 Elite Gen4 延续小折叠的旗舰定位，5000mAh 电池配合 68W 有线与 30W 无线充电。它是 2026 年竖向折叠阵营里完成度最高的一款。',
    highlights: [
      { label: '屏幕', value: '6.96 英寸' },
      { label: '刷新率', value: '165 Hz' },
      { label: '有线快充', value: '68 W' }
    ],
    form: { panels: 2, axis: 'y' },
    camera: 'pill',
    image: 'images/phones/motorola-razr-70-ultra.jpg',
    palette: {
      frame: '#9b7ea0',
      back: '#7f4c86',
      camera: '#121014',
      screenA: '#1a0a22',
      screenB: '#b067c9',
      accent: '#efb3ff',
      ink: '#fff1ff'
    }
  },
  {
    rank: 19,
    award: '年度国民旗舰',
    showcase: 'flagship',
    brand: 'Redmi',
    name: 'Redmi K100 Pro Max',
    slug: 'redmi-k100-pro-max',
    model: { yaw: -0.34, pitch: 0.045, fov: 19 },
    released: '2026.08',
    price: '¥4,199 起',
    processor: '高通 骁龙 8 Elite Gen 5',
    display: '6.9 英寸 1.5K 185Hz AMOLED 直屏',
    memory: '12GB–16GB / 256GB–1TB',
    battery: '9070mAh / 100W 有线 + 无线',
    tagline: '把高刷直屏和大容量电池，带到四千元价位。',
    description: 'Redmi K100 Pro Max 以 6.9 英寸 1.5K 185Hz AMOLED 直屏、骁龙 8 Elite Gen 5 和最高 16GB 内存为核心。9070mAh 电池支持 100W 有线与无线充电，把旗舰配置带到了 4199 元起的价位。',
    highlights: [
      { label: '刷新率', value: '185 Hz' },
      { label: '屏幕分辨率', value: '1.5K' },
      { label: '电池容量', value: '9070 mAh' }
    ],
    camera: 'square',
    image: 'images/phones/redmi-k100-pro-max.jpg',
    palette: {
      frame: '#8f3a4b',
      back: '#7f2338',
      camera: '#121014',
      screenA: '#2c0b11',
      screenB: '#d24d62',
      accent: '#ff9eae',
      ink: '#fff0f2'
    }
  },
  {
    rank: 20,
    award: '年度影音旗舰',
    showcase: 'cinema',
    brand: 'Sony',
    name: '索尼 Xperia 1 VIII',
    slug: 'sony-xperia-1-viii',
    model: { yaw: 0.32, pitch: 0.035, fov: 18 },
    released: '2026.05',
    price: '¥9,999 起',
    processor: '高通 骁龙 8 Elite Gen 5',
    display: '6.5 英寸',
    memory: '12GB–16GB / 256GB–512GB',
    battery: '5000mAh',
    tagline: '延续修长的机身和横向握持体验，专注于拍摄与观影。',
    description: '索尼 Xperia 1 VIII 搭载骁龙 8 Elite Gen 5、6.5 英寸屏幕与最高 16GB 内存，延续 Xperia 1 系列对影音体验的专注。5000mAh 电池和最高 512GB 存储，为 2026 年的影音旗舰提供了一个独特选择。',
    highlights: [
      { label: '屏幕', value: '6.5 英寸' },
      { label: '运行内存', value: '16 GB' },
      { label: '最高存储', value: '512 GB' }
    ],
    camera: 'pill',
    image: 'images/phones/sony-xperia-1-viii.jpg',
    palette: {
      frame: '#b58d78',
      back: '#8d3d56',
      camera: '#121014',
      screenA: '#2a0b15',
      screenB: '#a13b58',
      accent: '#e690a7',
      ink: '#fff0f5'
    }
  }
]
