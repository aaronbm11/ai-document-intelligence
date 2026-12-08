import type { ExtractionType } from '@/api/schemas'
import { useI18n } from '@/i18n'
import { formatDate } from '@/lib/dates'
import { formatAmount, formatDecimal, formatPercentage } from '@/lib/numbers'
import { namePath, type ValueFormat } from './documentView'

/** Valores y nombres de los campos en el idioma actual. */
export function useFormats() {
  const { language, t } = useI18n()

  /** Un valor canónico de la API. Sin `currency`, un importe no lleva símbolo. */
  function formatValue(value: string, format: ValueFormat, currency: string | null): string {
    switch (format) {
      case 'amount':
        return formatAmount(value, currency, language)
      case 'quantity':
      case 'integer':
        return formatDecimal(value, language)
      case 'percentage':
        return formatPercentage(value, language)
      case 'date':
        return formatDate(value, language)
      case 'affirmative':
        return t(value === 'true' ? 'value.yes' : 'value.no')
      default:
        return value
    }
  }

  /** Nombre de una ruta, como `Línea 1 · Importe`, o `null` si no se reconoce. */
  function formatPath(type: ExtractionType, path: string): string | null {
    const name = namePath(type, path)
    return (
      name
        ?.map((part) => ('number' in part ? t(part.key, { number: String(part.number) }) : translateLabel(part.key)))
        .join(' · ') ?? null
    )
  }

  /** Los nombres de grupos y campos no llevan parámetros. */
  function translateLabel(key: Parameters<typeof t>[0]): string {
    return (t as (key: string) => string)(key)
  }

  return { formatValue, formatPath, translateLabel }
}
