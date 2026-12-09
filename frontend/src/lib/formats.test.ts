import { describe, expect, test, vi } from 'vitest'
import { formatDate, formatInstant, formatInstantParts } from './dates'
import { formatFindingMessage } from './findings'
import { formatAmount, formatCost, formatDecimal, formatPercentage } from './numbers'

/** Los espacios U+00A0 y U+202F que pone Intl cuentan como espacios normales. */
const plain = (text: string) => text.replace(/[  ]/g, ' ')

// Spec: web-app / Requirement: Formato de números e importes / Scenario: Importes en los dos idiomas
test.each([
  { value: '1234567890.12', currency: null, es: '1.234.567.890,12', en: '1,234,567,890.12' },
  { value: '1234.5', currency: null, es: '1.234,50', en: '1,234.50' },
  {
    value: '999999999999999.123456',
    currency: null,
    es: '999.999.999.999.999,123456',
    en: '999,999,999,999,999.123456',
  },
  { value: '181.50', currency: 'EUR', es: '181,50 €', en: '€181.50' },
])('importe $value $currency', ({ value, currency, es, en }) => {
  expect(plain(formatAmount(value, currency, 'es'))).toBe(es)
  expect(plain(formatAmount(value, currency, 'en'))).toBe(en)
})

// Spec: web-app / Requirement: Formato de números e importes / Scenario: Cantidades, porcentajes y costes
test('cantidades, porcentajes y costes', () => {
  expect(formatDecimal('100', 'es')).toBe('100')
  expect(formatDecimal('12.5', 'es')).toBe('12,5')
  expect(plain(formatPercentage('21', 'es'))).toBe('21 %')
  expect(plain(formatCost('0.011925', 'es'))).toBe('0,011925 US$')
})

test('una moneda que Intl no admite se escribe al lado del importe', () => {
  expect(formatAmount('5', 'euros', 'es')).toBe('5,00 euros')
})

// Spec: web-app / Requirement: Formato de números e importes / Scenario: Cifras en los mensajes de los hallazgos
describe('cifras en los mensajes de los hallazgos', () => {
  test.each([
    {
      code: 'TOTAL_INCOHERENTE',
      message: 'El total (180.00) no coincide con base + IVA − IRPF (181.50).',
      shown: 'El total (180,00) no coincide con base + IVA − IRPF (181,50).',
    },
    {
      code: 'FORMATO_INVALIDO',
      message: 'Valor con formato no válido: "12.50.1".',
      shown: 'Valor con formato no válido: "12.50.1".',
    },
    {
      code: 'VENCIMIENTO_ANTERIOR_A_EMISION',
      message: 'El vencimiento (2026-10-27) es anterior a la emisión (2026-11-27).',
      shown: 'El vencimiento (27 oct 2026) es anterior a la emisión (27 nov 2026).',
    },
    {
      code: 'CANTIDAD_NO_POSITIVA',
      message: 'La cantidad debe ser mayor que 0: -1.5.',
      shown: 'La cantidad debe ser mayor que 0: -1,5.',
    },
  ] as const)('$code', ({ code, message, shown }) => {
    expect(formatFindingMessage(code, message, 'es')).toBe(shown)
  })
})

// Spec: web-app / Requirement: Formato de fechas / Scenario: Fecha de factura en otra zona horaria
test('fecha de factura en otra zona horaria', () => {
  vi.stubEnv('TZ', 'America/New_York')
  expect(new Intl.DateTimeFormat().resolvedOptions().timeZone).toBe('America/New_York')
  const instant = '2026-12-09T02:30:00.123456Z'

  expect(formatDate('2026-11-27', 'es')).toBe('27 nov 2026')
  expect(formatDate('2026-11-27', 'en')).toBe('Nov 27, 2026')
  expect(formatInstant(instant, 'es')).toBe('8 dic 2026, 21:30')
  expect(formatInstant(instant, 'en')).toBe('Dec 8, 2026, 21:30')
  expect(formatInstantParts(instant, 'es')).toEqual({ day: '8 dic 2026', time: '21:30' })
  expect(formatInstantParts(instant, 'en')).toEqual({ day: 'Dec 8, 2026', time: '21:30' })
})
