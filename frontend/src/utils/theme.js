import { ref } from 'vue'

const STORAGE_KEY = 'color-scheme'
const LEGACY_KEY = 'theme'
const media = window.matchMedia('(prefers-color-scheme: dark)')

function readStoredScheme() {
  try {
    const value = localStorage.getItem(STORAGE_KEY) || localStorage.getItem(LEGACY_KEY)
    return value === 'light' || value === 'dark' ? value : null
  } catch {
    return null
  }
}

function writeStoredScheme(value) {
  try {
    localStorage.removeItem(LEGACY_KEY)
    if (value === 'light' || value === 'dark') {
      localStorage.setItem(STORAGE_KEY, value)
    } else {
      localStorage.removeItem(STORAGE_KEY)
    }
  } catch {
  }
}

function resolveTheme(stored) {
  return stored || (media.matches ? 'dark' : 'light')
}

export const theme = ref(resolveTheme(readStoredScheme()))
let initialized = false

function applyScheme(stored) {
  const mode = stored || 'light dark'
  const meta = document.querySelector('meta[name="color-scheme"]')
  if (meta) {
    meta.content = mode
  }
  const rendered = resolveTheme(stored)
  theme.value = rendered
  document.documentElement.setAttribute('data-theme', rendered)
  document.documentElement.classList.toggle('dark', rendered === 'dark')
}

export function setTheme(value) {
  const system = media.matches ? 'dark' : 'light'
  const nextStored = value === 'light' || value === 'dark'
    ? (value === system ? null : value)
    : null
  writeStoredScheme(nextStored)
  applyScheme(nextStored)
}

export function toggleTheme() {
  const target = theme.value === 'dark' ? 'light' : 'dark'
  setTheme(target)
}

export function initTheme() {
  const stored = readStoredScheme()
  if (stored) {
    try {
      if (!localStorage.getItem(STORAGE_KEY)) {
        writeStoredScheme(stored)
      }
    } catch {
    }
  }
  applyScheme(stored)
  if (initialized) return
  initialized = true
  media.addEventListener('change', () => {
    if (!readStoredScheme()) {
      applyScheme(null)
    }
  })
  window.addEventListener('storage', (event) => {
    if (!event.key || event.key === STORAGE_KEY || event.key === LEGACY_KEY) {
      applyScheme(readStoredScheme())
    }
  })
}
