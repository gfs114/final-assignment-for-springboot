import '../../../assets/harmonyos-sans/fonts.css'

export const clockFont = '500 80px "HarmonyOS Sans"'
export const desktopFont = '"HarmonyOS Sans SC"'

// Canvas 不会在字体到达后自动重绘，首次绘制前等待相应字库就绪。
export async function loadHarmonyFont(font = '400 16px ' + desktopFont) {
  try {
    await document.fonts.load(font)
  } catch (error) {
    console.warn('HarmonyOS Sans 加载失败，使用系统字体', error)
  }
}
