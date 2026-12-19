/**
 * 2026 年度手机的建模规格，单位毫米。
 *
 * 坐标约定：
 * - 机身以中心为原点，x 向右、y 向上、z 朝屏幕方向。
 * - 背面部件（镜头模组、盖板屏幕）使用「从背面看」的方向：x 向右、y 向上。
 * - 镜头模组的 lenses / flash 等坐标相对模组中心，extras 使用背面绝对坐标。
 * - 折叠机的 panel 为展开顺序下的序号：横向折叠从左到右，竖向折叠从上到下。
 */
export const PHONE_DESIGNS = {
  'huawei-mate-xt-2-ultimate-design': {
    fold: { type: 'tri', panelWidth: 73, height: 156, thickness: 4.3, radius: 7 },
    frame: { color: '#c9a661' },
    back: { color: '#ece7db', finish: 'leather' },
    screen: { a: '#0b0906', b: '#c2923f' },
    bezel: 1.5,
    cover: {
      panel: 0,
      a: '#1a140b',
      b: '#c2923f',
      cutout: { type: 'pill', fromTop: 6.5, width: 12, height: 3.2 }
    },
    innerCutout: { panel: 0, x: 1, y: 69.4, r: 1.6 },
    camera: {
      panel: 1,
      shape: 'octagon',
      x: 0,
      fromTop: 33,
      r: 27,
      trim: 2.6,
      raise: 1.6,
      finish: 'black',
      ring: { color: '#c9a661' },
      lenses: [
        { x: -9, y: 5, r: 5.6 },
        { x: 9, y: 5, r: 5.6 },
        { x: -9, y: -10.4, r: 5.6 },
        { x: 9, y: -10.4, r: 5.6 }
      ],
      flash: { x: 0, y: 0, w: 1.9, h: 8.2 },
      mic: { x: 0, y: -12.6 }
    },
    buttons: [
      { panel: 0, side: 'left', y: 53.7, length: 7.6 },
      { panel: 0, side: 'left', y: 40.3, length: 9 },
      { panel: 0, side: 'left', y: 28.7, length: 9 }
    ],
    ports: { panel: 1, speaker: 'right' }
  },

  'apple-iphone-18-pro-max': {
    body: { width: 78, height: 163.4, thickness: 8.75, radius: 12.5, edge: 'flat' },
    frame: { color: '#7b3b45' },
    back: { color: '#5a1f2b', finish: 'matte' },
    screen: { a: '#2b0c16', b: '#8a3d4d' },
    bezel: 1.4,
    cutout: { type: 'pill', fromTop: 8, width: 12.5, height: 3.7 },
    camera: {
      shape: 'rect',
      x: 0,
      fromTop: 25,
      width: 70,
      height: 38,
      radius: 13,
      raise: 1.8,
      finish: 'back',
      lenses: [
        { x: -19, y: 9.4, r: 8.2 },
        { x: -19, y: -9.4, r: 8.2 },
        { x: -1.5, y: 0, r: 8.2 }
      ],
      flash: { x: 18, y: 10.5, r: 2.2 },
      mic: { x: 24, y: 0 },
      sensors: [{ x: 18, y: -10.5, r: 2.4 }]
    },
    buttons: [
      { side: 'right', y: 22, length: 19 },
      { side: 'right', y: -34, length: 15, flush: true },
      { side: 'left', y: 44, length: 7 },
      { side: 'left', y: 27, length: 12 },
      { side: 'left', y: 13, length: 12 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'huawei-mate-90-rs-ultimate-design': {
    body: { width: 76, height: 163, thickness: 8.4, radius: 9.5, edge: 'flat' },
    frame: { color: '#d2cdc6' },
    back: { color: '#8f1d27', finish: 'ceramic', band: { color: '#efe9e0', height: 30 } },
    screen: { a: '#10060a', b: '#a51f2c' },
    bezel: 1.5,
    cutout: { type: 'triple', fromTop: 8, spread: 7, r: 1.5 },
    camera: {
      shape: 'octagon',
      x: 0,
      fromTop: 31,
      r: 21,
      raise: 1.8,
      finish: 'black',
      ring: { color: '#c4a15f' },
      lenses: [
        { x: -7.6, y: 7.6, r: 5.3 },
        { x: 7.6, y: 7.6, r: 5.3 },
        { x: -7.6, y: -7.6, r: 5.3 },
        { x: 7.6, y: -7.6, r: 5.3 }
      ],
      flash: { x: 0, y: 0, r: 1.7 }
    },
    buttons: [
      { side: 'right', y: 24, length: 17 },
      { side: 'left', y: 30, length: 24 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'samsung-galaxy-s26-ultra': {
    body: { width: 77.6, height: 162.8, thickness: 8.2, radius: 6.5, edge: 'flat' },
    frame: { color: '#8d93a3' },
    back: { color: '#848a9b', finish: 'matte' },
    screen: { a: '#33245f', b: '#b3a4f5' },
    bezel: 1.3,
    cutout: { type: 'punch', fromTop: 7, r: 1.6 },
    camera: {
      shape: 'none',
      x: 0,
      fromTop: 20,
      lenses: [
        { x: -23, y: 0, r: 7, h: 1.7 },
        { x: -23, y: -17.5, r: 7, h: 1.7 },
        { x: -23, y: -35, r: 7, h: 1.7 },
        { x: 13, y: -6, r: 4.2, h: 1.3 },
        { x: 13, y: -24, r: 4.2, h: 1.3 }
      ],
      flash: { x: 13, y: -34, r: 1.9 }
    },
    buttons: [
      { side: 'right', y: 28, length: 21 },
      { side: 'right', y: 7, length: 12 }
    ],
    ports: { usb: true, speaker: 'both' }
  },

  'samsung-galaxy-z-fold-wide': {
    fold: { type: 'book', panelWidth: 73, height: 155, thickness: 4.7, radius: 6.5 },
    frame: { color: '#d9d6e5' },
    back: { color: '#d5d0e6', finish: 'matte' },
    screen: { a: '#3b2a66', b: '#a58af2' },
    bezel: 1.6,
    innerCutout: { panel: 0, x: -26, y: 55, r: 1.6 },
    cover: {
      panel: 0,
      a: '#2b2452',
      b: '#9a84e8',
      cutout: { type: 'punch', fromTop: 7, r: 1.6 }
    },
    camera: {
      panel: 1,
      shape: 'rect',
      x: -22,
      fromTop: 22,
      width: 15,
      height: 36,
      radius: 7.5,
      raise: 1.8,
      finish: 'black',
      lenses: [
        { x: 0, y: 9, r: 5.4 },
        { x: 0, y: -9, r: 5.4 }
      ],
      flash: { x: 0, y: -15.5, r: 1.2 }
    },
    buttons: [
      { panel: 1, side: 'right', y: 26, length: 20 },
      { panel: 1, side: 'right', y: 4, length: 12 }
    ],
    ports: { panel: 1 }
  },

  'apple-iphone-duo': {
    fold: { type: 'book', panelWidth: 72, height: 158, thickness: 4.6, radius: 9 },
    frame: { color: '#d9d4c9' },
    back: { color: '#efeae0', finish: 'matte' },
    screen: { a: '#1f3154', b: '#7b9fc9' },
    bezel: 1.6,
    cover: {
      panel: 0,
      a: '#1d2c47',
      b: '#8fb0dc',
      cutout: { type: 'pill', fromTop: 8, width: 11, height: 3.4 }
    },
    camera: {
      panel: 1,
      shape: 'rect',
      x: -14,
      fromTop: 20,
      width: 40,
      height: 19,
      radius: 9.5,
      raise: 1.7,
      finish: 'back',
      lenses: [
        { x: -9.5, y: 0, r: 6.2 },
        { x: 4, y: 0, r: 6.2 }
      ],
      flash: { x: 15.5, y: 4.5, r: 1.5 },
      mic: { x: 15.5, y: -3 }
    },
    buttons: [
      { panel: 1, side: 'right', y: 22, length: 18 },
      { panel: 0, side: 'left', y: 28, length: 12 },
      { panel: 0, side: 'left', y: 14, length: 12 }
    ],
    ports: { panel: 1 }
  },

  'xiaomi-18-fold': {
    fold: { type: 'book', panelWidth: 72.5, height: 160, thickness: 4.5, radius: 7 },
    frame: { color: '#9c1f2a' },
    back: { color: '#8a1a23', finish: 'leather' },
    screen: { a: '#2a0d10', b: '#b3262f' },
    bezel: 1.6,
    cover: {
      panel: 0,
      a: '#2a0d10',
      b: '#b3262f',
      cutout: { type: 'punch', fromTop: 7, r: 1.6 }
    },
    camera: {
      panel: 1,
      shape: 'rect',
      x: -14.5,
      fromTop: 24,
      width: 38,
      height: 38,
      radius: 9,
      raise: 1.8,
      finish: 'black',
      lenses: [
        { x: -8.5, y: 8.5, r: 6.2 },
        { x: 8.5, y: 8.5, r: 6.2 },
        { x: -8.5, y: -8.5, r: 6.2 }
      ],
      flash: { x: 8.5, y: -8.5, r: 2.4 }
    },
    buttons: [
      { panel: 1, side: 'right', y: 26, length: 20 },
      { panel: 1, side: 'right', y: 5, length: 12 }
    ],
    ports: { panel: 1 }
  },

  'honor-robot-phone': {
    body: { width: 72, height: 156, thickness: 8.6, radius: 11, edge: 'flat' },
    frame: { color: '#c9c9cc' },
    back: { color: '#ececec', finish: 'matte' },
    screen: { a: '#050507', b: '#25272d' },
    bezel: 1.5,
    cutout: { type: 'punch', fromTop: 7, r: 1.7 },
    camera: {
      shape: 'rect',
      x: 0,
      fromTop: 24,
      width: 62,
      height: 38,
      radius: 9,
      raise: 1.6,
      finish: 'black',
      gimbal: { x: -13, y: 0, size: 26 },
      lenses: [
        { x: 13, y: 9, r: 4.8 },
        { x: 13, y: -9, r: 4.8 }
      ],
      flash: { x: 24, y: 9, r: 2.6, ring: true }
    },
    buttons: [
      { side: 'right', y: 38, length: 20 },
      { side: 'right', y: 18, length: 13 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'oppo-find-x9-ultra': {
    body: { width: 77, height: 162, thickness: 8.3, radius: 10.5, edge: 'flat' },
    frame: { color: '#c8a26a' },
    back: { color: '#c0612a', finish: 'glass' },
    screen: { a: '#2a1206', b: '#b4632a' },
    bezel: 1.4,
    cutout: { type: 'punch', fromTop: 7, r: 1.7 },
    camera: {
      shape: 'circle',
      x: 0,
      fromTop: 30,
      r: 24.5,
      raise: 2.2,
      finish: 'black',
      ring: { color: '#d9b27a' },
      lenses: [
        { x: -9, y: 9, r: 5.6 },
        { x: 9, y: 9, r: 5.6 },
        { x: -9, y: -9, r: 5.6 },
        { x: 9, y: -9, r: 5.6 }
      ],
      badge: { x: 0, y: 0, w: 5, h: 5, radius: 1.2, color: '#e9e9ee' },
      extras: [{ kind: 'flash', x: -29, y: 72, r: 2.2, ring: true }]
    },
    buttons: [
      { side: 'right', y: 38, length: 20 },
      { side: 'right', y: 18, length: 13 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'vivo-x300-ultra': {
    body: { width: 75, height: 161, thickness: 8.2, radius: 10, edge: 'flat' },
    frame: { color: '#c9c3b0' },
    back: { color: '#a9b496', finish: 'matte', color2: '#d6dacb' },
    screen: { a: '#0a240c', b: '#5fae34' },
    bezel: 1.4,
    cutout: { type: 'punch', fromTop: 7, r: 1.7 },
    camera: {
      shape: 'circle',
      x: 0,
      fromTop: 31,
      r: 25,
      raise: 2.2,
      finish: 'black',
      ring: { color: '#b9b9bd' },
      lenses: [
        { x: -9.5, y: 8, r: 5.8 },
        { x: 9.5, y: 8, r: 5.8 },
        { x: 0, y: -10.5, r: 6.2 }
      ],
      badge: { x: 15, y: -3, w: 4.5, h: 7, radius: 1, color: '#2a5bd7' },
      extras: [{ kind: 'flash', x: -28, y: 71, r: 2.1, ring: true }]
    },
    buttons: [
      { side: 'right', y: 38, length: 20 },
      { side: 'right', y: 18, length: 13 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'xiaomi-18-pro-max': {
    body: { width: 76, height: 163, thickness: 8.5, radius: 10, edge: 'flat' },
    frame: { color: '#27366f' },
    back: { color: '#22357f', finish: 'glass', color2: '#141d4d' },
    screen: { a: '#0d1a8a', b: '#6a78ff' },
    bezel: 1.4,
    cutout: { type: 'punch', fromTop: 7, r: 1.7 },
    camera: {
      shape: 'rect',
      x: 0,
      fromTop: 26.5,
      width: 68,
      height: 43,
      radius: 8,
      raise: 1.8,
      finish: 'back',
      lenses: [
        { x: -23, y: 10, r: 8 },
        { x: -23, y: -10, r: 8 },
        { x: 24, y: 0, r: 8 }
      ],
      display: { x: 5, y: 0, w: 32, h: 39, radius: 4, a: '#141d78', b: '#7f8cff' },
      pill: { x: -22, y: -29, w: 14, h: 5.6, radius: 2.8 }
    },
    buttons: [
      { side: 'right', y: 38, length: 20 },
      { side: 'right', y: 18, length: 13 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'vivo-x500-pro-max': {
    body: { width: 76, height: 163, thickness: 8.5, radius: 10.5, edge: 'flat' },
    frame: { color: '#b98a62' },
    back: { color: '#c7773f', finish: 'matte' },
    screen: { a: '#2b1502', b: '#d9934c' },
    bezel: 1.4,
    cutout: { type: 'punch', fromTop: 7, r: 1.7 },
    camera: {
      shape: 'circle',
      x: 0,
      fromTop: 31,
      r: 25,
      raise: 2.2,
      finish: 'black',
      ring: { color: '#c9a27e' },
      lenses: [
        { x: -9.5, y: 8, r: 5.8 },
        { x: 9.5, y: 8, r: 5.8 },
        { x: 0, y: -10.5, r: 6.2 }
      ],
      badge: { x: 15, y: -3, w: 4.5, h: 7, radius: 1, color: '#2a5bd7' },
      extras: [{ kind: 'flash', x: -28.5, y: 72, r: 2.1, ring: true }]
    },
    buttons: [
      { side: 'right', y: 38, length: 20 },
      { side: 'right', y: 18, length: 13 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'oneplus-16': {
    body: { width: 76, height: 162, thickness: 8.5, radius: 10, edge: 'flat' },
    frame: { color: '#b98c63' },
    back: { color: '#c08d6c', finish: 'matte' },
    screen: { a: '#0c0b0b', b: '#a8431c' },
    bezel: 1.4,
    cutout: { type: 'punch', fromTop: 7, r: 1.7 },
    camera: {
      shape: 'rect',
      x: -16,
      fromTop: 25,
      width: 38,
      height: 38,
      radius: 9,
      raise: 1.8,
      finish: 'black',
      lenses: [
        { x: -8.5, y: 8.5, r: 6.2 },
        { x: 8.5, y: 8.5, r: 6.2 },
        { x: -8.5, y: -8.5, r: 6.2 }
      ],
      flash: { x: 8.5, y: -8.5, r: 2.6, ring: true }
    },
    buttons: [
      { side: 'right', y: 38, length: 20 },
      { side: 'right', y: 18, length: 13 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'iqoo-16': {
    body: { width: 76, height: 163, thickness: 8.5, radius: 10, edge: 'flat' },
    frame: { color: '#d0c7c8' },
    back: { color: '#e6e4e6', finish: 'matte', color2: '#d8c2c6' },
    screen: { a: '#0d1b4a', b: '#87b6ff' },
    bezel: 1.4,
    cutout: { type: 'punch', fromTop: 7, r: 1.7 },
    camera: {
      shape: 'rect',
      x: -16,
      fromTop: 25,
      width: 38,
      height: 38,
      radius: 9,
      raise: 1.8,
      finish: 'metal',
      color: '#dcdadd',
      lenses: [
        { x: -8.5, y: 8.5, r: 6.2 },
        { x: 8.5, y: 8.5, r: 6.2 },
        { x: -8.5, y: -8.5, r: 6.2 }
      ],
      flash: { x: 8.5, y: -8.5, r: 2.2 }
    },
    buttons: [
      { side: 'right', y: 38, length: 20 },
      { side: 'right', y: 18, length: 13 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'redmagic-12-pro-plus': {
    body: { width: 77, height: 164, thickness: 8.9, radius: 5, edge: 'flat' },
    frame: { color: '#a9adb6' },
    back: { color: '#a3a6ae', finish: 'metal' },
    screen: { a: '#1c2434', b: '#b9c3d6' },
    bezel: 1.5,
    cutout: { type: 'none' },
    camera: {
      shape: 'rect',
      x: -12,
      fromTop: 27,
      width: 50,
      height: 42,
      radius: 5,
      raise: 1.4,
      finish: 'metal',
      color: '#8b8f99',
      lenses: [
        { x: -15, y: 10, r: 7 },
        { x: -15, y: -10, r: 7 }
      ],
      sensors: [
        { x: -2, y: 10, r: 2.6 },
        { x: -2, y: -2, r: 2.2 }
      ],
      window: { x: 12, y: 6, w: 18, h: 13, radius: 2.5, color: '#3a6cff' }
    },
    fanRing: { x: 0, y: -14, r: 26, color: '#2f6bff' },
    buttons: [
      { side: 'right', y: 30, length: 18 },
      { side: 'right', y: 10, length: 11 },
      { side: 'right', y: -28, length: 10 }
    ],
    ports: { usb: true, speaker: 'both' }
  },

  'honor-win2': {
    body: { width: 76, height: 164, thickness: 9.5, radius: 10, edge: 'flat' },
    frame: { color: '#b8b8b8' },
    back: { color: '#ededed', finish: 'matte' },
    screen: { a: '#0b1f4a', b: '#b82028' },
    bezel: 1.4,
    cutout: { type: 'punch', fromTop: 7, r: 1.7 },
    camera: {
      shape: 'rect',
      x: 0,
      fromTop: 25,
      width: 62,
      height: 34,
      radius: 8,
      raise: 1.8,
      finish: 'black',
      ring: { color: '#d5d5d8' },
      lenses: [
        { x: -20, y: 7.5, r: 6 },
        { x: -20, y: -7.5, r: 6 },
        { x: -5, y: 7.5, r: 6 },
        { x: -5, y: -7.5, r: 6 }
      ],
      badge: { x: 17, y: 0, w: 14, h: 5, radius: 1.2, color: '#d2232a' }
    },
    buttons: [
      { side: 'right', y: 38, length: 20 },
      { side: 'right', y: 18, length: 13 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'google-pixel-11-pro': {
    body: { width: 72, height: 152.8, thickness: 8.5, radius: 12, edge: 'round' },
    frame: { color: '#b8bdba' },
    back: { color: '#c3cec4', finish: 'matte' },
    screen: { a: '#2c2f2e', b: '#8c9a95' },
    bezel: 1.6,
    cutout: { type: 'punch', fromTop: 7.5, r: 1.8 },
    camera: {
      shape: 'rect',
      x: 0,
      fromTop: 21,
      width: 62,
      height: 17,
      radius: 8.5,
      raise: 2.4,
      finish: 'black',
      lenses: [
        { x: -19, y: 0, r: 5.4 },
        { x: -6, y: 0, r: 5.4 },
        { x: 7, y: 0, r: 3.6 }
      ],
      flash: { x: 20, y: 2.5, r: 1.8 },
      mic: { x: 20, y: -3 }
    },
    buttons: [
      { side: 'right', y: 32, length: 12 },
      { side: 'right', y: 13, length: 21 }
    ],
    ports: { usb: true, speaker: 'both' }
  },

  'motorola-razr-70-ultra': {
    fold: { type: 'flip', panelWidth: 74, panelHeight: 85.5, thickness: 7.1, radius: 10 },
    frame: { color: '#9b7ea0' },
    back: { color: '#6f4580', finish: 'leather' },
    screen: { a: '#1a0a22', b: '#b067c9' },
    bezel: 1.8,
    innerCutout: { panel: 0, x: 0, y: 36, r: 1.7 },
    cover: {
      panel: 0,
      height: 58,
      a: '#2a1238',
      b: '#c58bd6',
      cutout: { type: 'none' }
    },
    camera: {
      panel: 0,
      shape: 'rect',
      x: -22,
      fromTop: 15,
      width: 24,
      height: 13,
      radius: 6.5,
      raise: 1.6,
      finish: 'black',
      lenses: [
        { x: -6, y: 0, r: 4.6 },
        { x: 6, y: 0, r: 4.6 }
      ]
    },
    buttons: [
      { panel: 1, side: 'right', y: 18, length: 13 },
      { panel: 0, side: 'right', y: -10, length: 20 }
    ],
    ports: { panel: 1 }
  },

  'redmi-k100-pro-max': {
    body: { width: 76, height: 163, thickness: 8.5, radius: 10, edge: 'flat' },
    frame: { color: '#8f3a4b' },
    back: { color: '#7f2338', finish: 'matte' },
    screen: { a: '#2c0b11', b: '#d24d62' },
    bezel: 1.4,
    cutout: { type: 'punch', fromTop: 7, r: 1.7 },
    camera: {
      shape: 'rect',
      x: -11,
      fromTop: 28.5,
      width: 43,
      height: 43,
      radius: 9,
      raise: 1.8,
      finish: 'back',
      lenses: [
        { x: -11, y: 9, r: 7.2 },
        { x: 4, y: 9, r: 7.2 },
        { x: -11, y: -9, r: 7.2 },
        { x: 4, y: -9, r: 7.2 }
      ],
      speaker: { x: 16.5, y: 9.5, r: 4 },
      flash: { x: 16.5, y: -9.5, r: 1.8, ring: true }
    },
    buttons: [
      { side: 'right', y: 38, length: 20 },
      { side: 'right', y: 18, length: 13 }
    ],
    ports: { usb: true, speaker: 'right' }
  },

  'sony-xperia-1-viii': {
    body: { width: 68, height: 156, thickness: 8.2, radius: 4.5, edge: 'flat' },
    frame: { color: '#8d4a5c' },
    back: { color: '#8d3d56', finish: 'matte' },
    screen: { a: '#2a0b15', b: '#a13b58' },
    bezel: 2.6,
    cutout: { type: 'none' },
    camera: {
      shape: 'rect',
      x: -10,
      fromTop: 22,
      width: 42,
      height: 31,
      radius: 4,
      raise: 1.5,
      finish: 'black',
      lenses: [
        { x: -11, y: 6.5, r: 5.6 },
        { x: -11, y: -6.5, r: 5.6 },
        { x: 9, y: -6.5, r: 5.6 }
      ],
      flash: { x: 9, y: 8.5, r: 1.8 }
    },
    buttons: [
      { side: 'right', y: 28, length: 19 },
      { side: 'right', y: 6, length: 12 },
      { side: 'right', y: -48, length: 11 }
    ],
    ports: { usb: true, speaker: 'both' }
  }
}

export function getPhoneDesign(slug) {
  const design = PHONE_DESIGNS[slug]
  if (!design) throw new Error(`缺少 ${slug} 的建模规格`)
  return design
}
