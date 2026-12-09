import { describe, expect, test } from 'vitest'
import type { FieldControl } from '@/api/catalog'
import type { Language } from '@/i18n'
import { checkText, cleanText, parseInput, sameValue, toInputText } from './input'

const valueOf = (control: FieldControl, text: string, language: Language = 'es') => {
  const parsed = parseInput(control, text, language)
  return parsed.kind === 'value' ? parsed.value : parsed
}

describe('números escritos a mano', () => {
  // Spec: web-review / Requirement: Números escritos a mano / Scenario: Números en castellano
  test.each([
    ['181,5', '181.5'],
    ['1,234', '1.234'],
    ['1.234,50', '1234.50'],
    ['1.234.567', '1234567'],
    ['1 234,50', '1234.50'],
    ['1,234.50', '1234.50'],
    ['181.50', '181.50'],
    ['0.125', '0.125'],
    ['1234.567', '1234.567'],
    ['0150', '150'],
    ['−5', '-5'],
    ['-0,00', '0.00'],
    ['-1.234,5', '-1234.5'],
    ['999999999999999,123456', '999999999999999.123456'],
  ])('en castellano, %s es %s', (text, value) => {
    expect(valueOf('decimal', text, 'es')).toBe(value)
  })

  // Spec: web-review / Requirement: Números escritos a mano / Scenario: Números en inglés
  test.each([
    ['181.5', '181.5'],
    ['1,234.50', '1234.50'],
    ['1,234,567', '1234567'],
    ['1 234.50', '1234.50'],
    ['1.234,50', '1234.50'],
    ['1.234', '1.234'],
    ['181,50', '181.50'],
  ])('en inglés, %s es %s', (text, value) => {
    expect(valueOf('decimal', text, 'en')).toBe(value)
  })

  test.each(['1 234,50', '1 234,50', '  1 234,50  '])('espacios: %j', (text) => {
    expect(valueOf('decimal', text)).toBe('1234.50')
  })

  // Spec: web-review / Requirement: Números escritos a mano / Scenario: Números rechazados
  test.each([
    ...['1.234', '-1.234', ',5', '5,', '1,2,3', '1e3', '12 €', '1234567890123456', '0,1234567'].map(
      (text) => ['es', text] as const,
    ),
    ...['1,234', '.5', '5.'].map((text) => ['en', text] as const),
  ])('en %s se rechaza %s', (language, text) => {
    expect(parseInput('decimal', text, language).kind).toBe('error')
  })

  test.each([
    ['es', '1.234', '1234', '1.234'],
    ['es', '-1.234', '-1234', '-1.234'],
    ['en', '1,234', '1234', '1.234'],
  ] as const)('en %s, %s propone sus dos lecturas', (language, text, whole, decimal) => {
    expect(parseInput('decimal', text, language)).toEqual({ kind: 'error', error: { kind: 'ambiguous', whole, decimal } })
  })

  test('lo que enseña un control se lee igual', () => {
    for (const language of ['es', 'en'] as const) {
      for (const value of ['0', '1.234', '-1234.50', '1234567', '999999999999999.123456', '0.001']) {
        expect(valueOf('decimal', toInputText('decimal', value, language), language)).toBe(value)
      }
    }
  })
})

test.each([
  ['integer', '04', '4'],
  ['integer', '0', '0'],
  ['currency', ' eur ', 'EUR'],
  ['taxId', 'b-12.345 674', 'B12345674'],
  ['text', '  Transferencia ', 'Transferencia'],
  ['text', '😀'.repeat(500), '😀'.repeat(500)],
] as const)('%s: %s', (control, text, value) => {
  expect(valueOf(control, text)).toBe(value)
})

test.each([
  ['integer', '2,5'],
  ['integer', '1234567890'],
  ['integer', '-1'],
  ['currency', 'EURO'],
  ['currency', 'ßa'],
  ['taxId', '-'],
  ['taxId', 'B1234567Ñ'],
  ['date', '12026-01-01'],
  ['text', 'a'.repeat(501)],
  ['text', 'a‮b'],
  ['text', 'a\nb'],
] as const)('%s rechaza %j', (control, text) => {
  expect(parseInput(control, text, 'es').kind).toBe('error')
})

test('en blanco no es un valor', () => {
  for (const control of ['decimal', 'text', 'date', 'integer', 'currency', 'taxId'] as const) {
    expect(parseInput(control, '  ', 'es')).toEqual({ kind: 'blank' })
  }
})

test('los ceros finales no cambian un número', () => {
  expect(sameValue('decimal', '180', '180.00')).toBe(true)
  expect(sameValue('decimal', '100', '1')).toBe(false)
  expect(sameValue('decimal', '1.10', '1.1')).toBe(true)
  expect(sameValue('text', '1.0', '1')).toBe(false)
  expect(sameValue('decimal', null, '0')).toBe(false)
})

describe('textos extraídos', () => {
  test.each([
    ['C/ Mayor 1\n28001 Madrid', 'C/ Mayor 1 28001 Madrid'],
    ['C/ Mayor 1 \r\n 28001\tMad­rid', 'C/ Mayor 1 28001 Madrid'],
    ['a \n\n b', 'a b'],
    ['a b c\u0085d\u0000e', 'a b c d e'],
    ['﻿a​\n​b\uD800', 'a b'],
    // Los espacios que no rodean un salto no cambian.
    ['a  b c', 'a  b c'],
    ['\n a \t', 'a'],
    ['​\n', ''],
    ['Café 😀', 'Café 😀'],
  ])('%j queda en %j', (value, expected) => {
    expect(cleanText(value)).toBe(expected)
    expect(toInputText('text', value, 'es')).toBe(expected)
    expect(sameValue('text', expected, value)).toBe(true)
    expect(checkText(cleanText(value), 500)).toBeNull()
  })

  test('lo que escribe la persona no se convierte', () => {
    expect(parseInput('text', 'Mad­rid', 'es')).toEqual({ kind: 'error', error: { kind: 'characters' } })
  })
})
