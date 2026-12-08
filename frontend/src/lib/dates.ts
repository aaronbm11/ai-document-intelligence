import type { Language } from '@/i18n'

/** Fechas con el mes en letra, que no se confunde: `03/11` es marzo o noviembre según quien lo lea. */
const locales: Record<Language, string> = { es: 'es-ES', en: 'en-US' }
const day = { day: 'numeric', month: 'short', year: 'numeric' } as const
const time = { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' } as const

/** Fecha sin hora (`2026-11-27`), en UTC para que la zona horaria no cambie el día. */
export function formatDate(date: string, language: Language): string {
  return new Intl.DateTimeFormat(locales[language], { ...day, timeZone: 'UTC' }).format(new Date(`${date}T00:00:00Z`))
}

/** Día y hora de un instante en la zona horaria del navegador, por separado. */
export function formatInstantParts(instant: string, language: Language): { day: string; time: string } {
  const date = new Date(instant)
  return {
    day: new Intl.DateTimeFormat(locales[language], day).format(date),
    time: new Intl.DateTimeFormat(locales[language], time).format(date),
  }
}

/** Instante en la zona horaria del navegador: `8 dic 2026, 21:30`. */
export function formatInstant(instant: string, language: Language): string {
  return new Intl.DateTimeFormat(locales[language], { ...day, ...time }).format(new Date(instant))
}
