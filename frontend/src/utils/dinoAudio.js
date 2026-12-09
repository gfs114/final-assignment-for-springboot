export function createDinoAudio(initialMuted = false) {
  let context = null
  let muted = Boolean(initialMuted)

  function ensureContext() {
    if (muted || typeof window === 'undefined') return null
    const AudioCtor = window.AudioContext || window.webkitAudioContext
    if (!AudioCtor) return null
    if (!context) {
      context = new AudioCtor()
    }
    if (context.state === 'suspended') {
      context.resume().catch(() => {})
    }
    return context
  }

  function scheduleTone(ctx, startOffset, duration, startFreq, endFreq, type, peakGain) {
    const now = ctx.currentTime + startOffset
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.type = type
    osc.frequency.setValueAtTime(startFreq, now)
    if (endFreq !== startFreq) {
      osc.frequency.exponentialRampToValueAtTime(endFreq, now + duration)
    }
    gain.gain.setValueAtTime(0.0001, now)
    gain.gain.linearRampToValueAtTime(peakGain, now + 0.008)
    gain.gain.exponentialRampToValueAtTime(0.0001, now + duration)
    osc.connect(gain)
    gain.connect(ctx.destination)
    osc.start(now)
    osc.stop(now + duration + 0.01)
  }

  function playJump() {
    const ctx = ensureContext()
    if (!ctx) return
    scheduleTone(ctx, 0, 0.075, 520, 680, 'square', 0.06)
  }

  function playScore() {
    const ctx = ensureContext()
    if (!ctx) return
    scheduleTone(ctx, 0, 0.07, 988, 988, 'square', 0.055)
    scheduleTone(ctx, 0.085, 0.16, 1318, 1318, 'square', 0.055)
  }

  function playHit() {
    const ctx = ensureContext()
    if (!ctx) return
    scheduleTone(ctx, 0, 0.14, 190, 95, 'sawtooth', 0.085)
    scheduleTone(ctx, 0.03, 0.12, 140, 72, 'square', 0.05)
  }

  function setMuted(value) {
    muted = Boolean(value)
  }

  function isMuted() {
    return muted
  }

  function dispose() {
    if (context) {
      context.close().catch(() => {})
      context = null
    }
  }

  return {
    playJump,
    playScore,
    playHit,
    setMuted,
    isMuted,
    dispose
  }
}
