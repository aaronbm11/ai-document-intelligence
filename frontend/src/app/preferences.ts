import type { Language } from '@/i18n'

/**
 * Lo único que la web guarda en el navegador: el idioma, el tema y, si la persona lo pide, su nombre. `public/boot.js` aplica
 * las mismas reglas al idioma y al tema antes del primer pintado. Sin almacenamiento (bloqueado por el navegador), la elección
 * dura lo que la página abierta.
 */
const LANGUAGE_KEY = 'docintel.lang'
const THEME_KEY = 'docintel.theme'
const REVIEWER_KEY = 'docintel.reviewer'

export const themes = ['system', 'light', 'dark'] as const
export type Theme = (typeof themes)[number]

function read(key: string): string | null {
  try {
    return localStorage.getItem(key)
  } catch {
    return null
  }
}

function write(key: string, value: string | null) {
  try {
    if (value === null) {
      localStorage.removeItem(key)
    } else {
      localStorage.setItem(key, value)
    }
  } catch {
    // Sin almacenamiento no se recuerda, pero el cambio se aplica igual.
  }
}

/** El idioma elegido antes o, si no hay, el primero del navegador que sea `es` o `en`; si ninguno lo es, castellano. */
export function initialLanguage(): Language {
  for (const language of [read(LANGUAGE_KEY), ...navigator.languages]) {
    const match = /^(es|en)(-|$)/i.exec(language ?? '')
    if (match) {
      return match[1]?.toLowerCase() === 'en' ? 'en' : 'es'
    }
  }
  return 'es'
}

export function rememberLanguage(language: Language) {
  write(LANGUAGE_KEY, language)
}

export function initialTheme(): Theme {
  const theme = read(THEME_KEY)
  return theme === 'light' || theme === 'dark' ? theme : 'system'
}

/** Aplica el tema a la página y lo recuerda. El del sistema es no tener ninguno. */
export function applyTheme(theme: Theme) {
  if (theme === 'system') {
    delete document.documentElement.dataset.theme
    write(THEME_KEY, null)
  } else {
    document.documentElement.dataset.theme = theme
    write(THEME_KEY, theme)
  }
}

export function rememberedReviewer(): string | null {
  return read(REVIEWER_KEY)
}

/** Recuerda el nombre de quien revisa o, con `null`, lo borra. */
export function rememberReviewer(name: string | null) {
  write(REVIEWER_KEY, name)
}
