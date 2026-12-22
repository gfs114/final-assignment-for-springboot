export function correctionLabel(key) {
  return key === 'summary' ? '设备简介' : key.replace(/^specs\./, '')
}
