import type { FieldControl } from '@/api/catalog'
import type { Language } from '@/i18n'

/**
 * Conversión de lo que escribe una persona al formato canónico de la API (add-web-ui, decisión 6). Un número nunca pasa por
 * `number`, y un texto con dos lecturas posibles es un error, no una suposición.
 */
export type InputError =
  | { kind: 'blank' }
  | { kind: 'incompleteDate' }
  /** Las dos lecturas, en formato canónico. */
  | { kind: 'ambiguous'; whole: string; decimal: string }
  | { kind: 'number' | 'digits' | 'integer' | 'date' | 'currency' | 'taxId' | 'tooLong' | 'characters' }

export type Parsed = { kind: 'value'; value: string } | { kind: 'blank' } | { kind: 'error'; error: InputError }

export const MAX_TEXT_LENGTH = 500

const decimalSeparators: Record<Language, string> = { es: ',', en: '.' }

const accept = (value: string): Parsed => ({ kind: 'value', value })
const reject = (kind: Exclude<InputError['kind'], 'ambiguous'>): Parsed => ({ kind: 'error', error: { kind } })

/** Interpreta el contenido de un control. En blanco no es un valor ni un error: depende de lo que tuviera el campo. */
export function parseInput(control: FieldControl, text: string, language: Language): Parsed {
  const trimmed = text.trim()
  if (trimmed === '') {
    return { kind: 'blank' }
  }
  switch (control) {
    case 'decimal':
      return parseDecimal(trimmed, language)
    case 'integer':
      return /^[0-9]{1,9}$/.test(trimmed) ? accept(withoutLeadingZeros(trimmed)) : reject('integer')
    case 'date':
      return /^[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(trimmed) ? accept(trimmed) : reject('date')
    case 'currency':
      return /^[a-z]{3}$/i.test(trimmed) ? accept(trimmed.toUpperCase()) : reject('currency')
    case 'taxId': {
      const compact = trimmed.replace(/[\s.-]/g, '')
      return /^[a-z0-9]{1,20}$/i.test(compact) ? accept(compact.toUpperCase()) : reject('taxId')
    }
    case 'affirmative':
      return accept('true')
    case 'text': {
      const problem = checkText(trimmed, MAX_TEXT_LENGTH)
      return problem ? reject(problem) : accept(trimmed)
    }
  }
}

/** Las reglas de texto de la API para un valor, un nombre o un motivo, ya sin espacios exteriores. */
export function checkText(text: string, maxLength: number): 'tooLong' | 'characters' | null {
  if (/[\p{Cc}\p{Cf}\p{Cs}\p{Zl}\p{Zp}]/u.test(text)) {
    return 'characters'
  }
  // En puntos de código, como los cuenta la API.
  return [...text].length > maxLength ? 'tooLong' : null
}

/** `D` es el separador decimal del idioma y `O`, el otro. Vale la primera regla que encaje. */
function parseDecimal(text: string, language: Language): Parsed {
  const negative = /^[-−]/.test(text)
  const digits = negative ? text.slice(1) : text
  const D = language === 'es' ? ',' : String.raw`\.`
  const O = language === 'es' ? String.raw`\.` : ','
  const other = language === 'es' ? '.' : ','
  const own = decimalSeparators[language]
  const matches = (pattern: string) => new RegExp(`^(?:${pattern})$`).test(digits)
  const read = (thousands: RegExp | string, decimal: string) =>
    canonical(negative, digits.replaceAll(thousands, '').replace(decimal, '.'))

  // 1. Decimal normal.
  if (matches(`[0-9]+(${D}[0-9]+)?`)) {
    return read(other, own)
  }
  // 2. El otro separa miles.
  if (matches(`[1-9][0-9]{0,2}(${O}[0-9]{3})+${D}[0-9]+|[1-9][0-9]{0,2}(${O}[0-9]{3}){2,}`)) {
    return read(other, own)
  }
  // 3. El espacio separa miles.
  if (matches(`[1-9][0-9]{0,2}([   ][0-9]{3})+(${D}[0-9]+)?`)) {
    return read(/[   ]/g, own)
  }
  // 4. Un solo separador, que no es el decimal, y tres cifras: 1.234 puede ser mil doscientos o uno con doscientos.
  if (matches(`[1-9][0-9]{0,2}${O}[0-9]{3}`)) {
    const sign = negative ? '-' : ''
    return {
      kind: 'error',
      error: {
        kind: 'ambiguous',
        whole: sign + digits.replace(other, ''),
        decimal: sign + digits.replace(other, '.'),
      },
    }
  }
  // 5. El otro es el decimal, como en el teclado numérico.
  if (matches(`[0-9]+${O}[0-9]+`)) {
    return read(own, other)
  }
  // 6. El del idioma separa miles: no hay otra lectura.
  if (matches(`[1-9][0-9]{0,2}(${D}[0-9]{3})+${O}[0-9]+|[1-9][0-9]{0,2}(${D}[0-9]{3}){2,}`)) {
    return read(own, other)
  }
  // 7. Cualquier otra cosa.
  return reject('number')
}

function canonical(negative: boolean, unsigned: string): Parsed {
  const [integer = '', decimals] = unsigned.split('.')
  const whole = withoutLeadingZeros(integer)
  if (whole.length > 15 || (decimals?.length ?? 0) > 6) {
    return reject('digits')
  }
  const value = decimals === undefined ? whole : `${whole}.${decimals}`
  // Como el backend: un cero no lleva signo.
  return accept(negative && /[1-9]/.test(value) ? `-${value}` : value)
}

function withoutLeadingZeros(digits: string): string {
  return digits.replace(/^0+(?=[0-9])/, '')
}

/**
 * Un texto del documento, como se puede enviar. El LLM puede devolver saltos de línea y caracteres que la API no admite en una
 * corrección, y un control de una línea borra los saltos sin dejar un espacio: «Mayor 1» y «28001» serían «Mayor 128001».
 */
export function cleanText(value: string): string {
  return value
    .replace(/[\p{Cf}\p{Cs}]/gu, '')
    .replace(/\p{Zs}*[\p{Cc}\p{Zl}\p{Zp}][\p{Cc}\p{Zl}\p{Zp}\p{Zs}]*/gu, ' ')
    .trim()
}

/** Un valor del documento, como se escribe en su control. */
export function toInputText(control: FieldControl, value: string, language: Language): string {
  switch (control) {
    case 'decimal':
      return value.replace('.', decimalSeparators[language])
    case 'text':
      return cleanText(value)
    default:
      return value
  }
}

/**
 * ¿Es el mismo valor? En un número, los ceros finales no cuentan: 180 y 180.00. En un texto, tampoco lo que cambia al pasarlo a
 * su control.
 */
export function sameValue(control: FieldControl, a: string | null, b: string | null): boolean {
  if (control === 'decimal' && a !== null && b !== null) {
    return withoutTrailingZeros(a) === withoutTrailingZeros(b)
  }
  if (control === 'text' && a !== null && b !== null) {
    return cleanText(a) === cleanText(b)
  }
  return a === b
}

function withoutTrailingZeros(value: string): string {
  return value.includes('.') ? value.replace(/\.?0+$/, '') : value
}
