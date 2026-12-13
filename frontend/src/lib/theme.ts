import type { Theme } from '../types'

const KEY = 'chaitalk.theme'
const media = window.matchMedia('(prefers-color-scheme: dark)')
let pref: Theme = (localStorage.getItem(KEY) as Theme) || 'system'

function paint() {
  const dark = pref === 'dark' || (pref === 'system' && media.matches)
  document.documentElement.dataset.theme = dark ? 'dark' : 'light'
}

export function applyTheme(t: Theme) {
  pref = t
  localStorage.setItem(KEY, t)
  paint()
}

/** Call once at startup, before first render, so there is no light-mode flash. */
export function initTheme() {
  paint()
  media.addEventListener('change', paint) // "system" follows the OS live
}
