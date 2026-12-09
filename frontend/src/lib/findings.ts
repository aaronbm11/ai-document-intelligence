import type { FindingCode } from '@/api/catalog'
import type { Language } from '@/i18n'
import { formatDate } from './dates'
import { formatDecimal } from './numbers'

/** Hallazgos cuyos argumentos son siempre cifras o fechas. Los demás pueden citar el documento y no se tocan. */
const numericFindings: ReadonlySet<FindingCode> = new Set<FindingCode>([
  'SUMA_LINEAS_INCOHERENTE',
  'TOTAL_INCOHERENTE',
  'CUOTA_IVA_INCOHERENTE',
  'VENCIMIENTO_ANTERIOR_A_EMISION',
  'CANTIDAD_NO_POSITIVA',
])

/** Mensaje de un hallazgo, con las cifras (`180.00`) y las fechas (`2026-11-27`) de la API en el formato del idioma. */
export function formatFindingMessage(code: FindingCode, message: string, language: Language): string {
  if (!numericFindings.has(code)) {
    return message
  }
  return message.replace(/(\d{4}-\d{2}-\d{2})|-?\d+\.\d+/g, (match, date?: string) =>
    date ? formatDate(date, language) : formatDecimal(match, language),
  )
}
