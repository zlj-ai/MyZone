const KEY = 'myzone_theme'
const DARK_QUERY = '(prefers-color-scheme: dark)'

export function isDark(): boolean {
  return document.documentElement.classList.contains('dark')
}

function systemPrefersDark(): boolean {
  return typeof window.matchMedia === 'function' && window.matchMedia(DARK_QUERY).matches
}

/** 是否已手动选择过主题(否则跟随系统)。 */
export function hasExplicitTheme(): boolean {
  const v = localStorage.getItem(KEY)
  return v === 'dark' || v === 'light'
}

export function setDark(v: boolean) {
  document.documentElement.classList.toggle('dark', v)
  localStorage.setItem(KEY, v ? 'dark' : 'light')
}

export function toggleDark() {
  setDark(!isDark())
}

/**
 * 应用启动时恢复主题:有手动选择则沿用,否则跟随系统;
 * 之后系统主题切换时,仅未手动选择的用户跟随变化。
 */
export function initTheme() {
  if (hasExplicitTheme()) {
    document.documentElement.classList.toggle('dark', localStorage.getItem(KEY) === 'dark')
    return
  }
  document.documentElement.classList.toggle('dark', systemPrefersDark())
  if (typeof window.matchMedia === 'function') {
    window.matchMedia(DARK_QUERY).addEventListener('change', (e) => {
      if (!hasExplicitTheme()) {
        document.documentElement.classList.toggle('dark', e.matches)
      }
    })
  }
}
