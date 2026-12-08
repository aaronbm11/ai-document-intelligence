import type { Language } from '@/i18n'
import { formatDecimal } from './numbers'

/** Duración con una décima: `0,8 s`. */
export function formatSeconds(millis: number, language: Language): string {
  return `${formatDecimal((Math.max(0, millis) / 1000).toFixed(1), language)} s`
}

/** Tiempo transcurrido como en un cronómetro: `00:04`. */
export function formatClock(millis: number): string {
  const seconds = Math.floor(Math.max(0, millis) / 1000)
  return [Math.floor(seconds / 60), seconds % 60].map((part) => String(part).padStart(2, '0')).join(':')
}

/** Tamaño de un fichero en KB o MB, como lo enseña el sistema: `18 KB`. */
export function formatSize(bytes: number, language: Language): string {
  const megabytes = bytes >= 1024 * 1024
  const size = bytes / (megabytes ? 1024 * 1024 : 1024)
  return `${formatDecimal(megabytes ? size.toFixed(1) : String(Math.max(1, Math.round(size))), language)} ${megabytes ? 'MB' : 'KB'}`
}
