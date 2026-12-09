import type { Language } from '@/i18n'

/**
 * Formato de los números de la API, que son cadenas decimales (`1234.50`). Nunca pasan por `number`: `Intl.NumberFormat`
 * acepta la cadena y no pierde cifras. Se conservan los decimales que tenga el valor.
 */
const locales: Record<Language, string> = { es: 'es-ES', en: 'en-US' }

function format(value: string, language: Language, minDecimals: number, options: Intl.NumberFormatOptions = {}) {
  const decimals = Math.max(minDecimals, value.split('.')[1]?.length ?? 0)
  return new Intl.NumberFormat(locales[language], {
    useGrouping: 'always',
    minimumFractionDigits: decimals,
    maximumFractionDigits: decimals,
    ...options,
  }).format(value as Intl.StringNumericLiteral)
}

/** Cantidad, peso u otro número sin unidad: `100`, `12,5`. */
export function formatDecimal(value: string, language: Language): string {
  return format(value, language, 0)
}

/** Importe, con 2 decimales como mínimo. Sin moneda no lleva símbolo: no se supone que son euros. */
export function formatAmount(value: string, currency: string | null, language: Language): string {
  if (currency === null) {
    return format(value, language, 2)
  }
  // Intl solo admite códigos de 3 letras; cualquier otra cosa se escribe tal cual al lado.
  return /^[A-Z]{3}$/.test(currency)
    ? format(value, language, 2, { style: 'currency', currency })
    : `${format(value, language, 2)} ${currency}`
}

/** Tanto por ciento: `21` es `21 %`. */
export function formatPercentage(value: string, language: Language): string {
  return format(value, language, 0, { style: 'unit', unit: 'percent' })
}

/** Coste estimado de las llamadas al LLM, en dólares y con todos sus decimales. */
export function formatCost(value: string, language: Language): string {
  return formatAmount(value, 'USD', language)
}
