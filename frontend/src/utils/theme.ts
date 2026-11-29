const KEY = 'myzone_theme'

export function isDark(): boolean {
  return document.documentElement.classList.contains('dark')
}

export function setDark(v: boolean) {
  document.documentElement.classList.toggle('dark', v)
  localStorage.setItem(KEY, v ? 'dark' : 'light')
}

export function toggleDark() {
  setDark(!isDark())
}

/** 应用启动时恢复主题选择(默认浅色)。 */
export function initTheme() {
  setDark(localStorage.getItem(KEY) === 'dark')
}
