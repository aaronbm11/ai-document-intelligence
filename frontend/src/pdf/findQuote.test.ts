import { expect, test } from 'vitest'
import { findQuote } from './findQuote'

// Spec: web-review / Requirement: Ir a la evidencia / Scenario: Cita repartida en varios trozos
test('cita repartida en varios trozos', () => {
  const texts = ['Tornillos  M6', ' ', '100', '1,00', '100,00']

  expect(findQuote(texts, 'TORNILLOS M6 100 1,00')).toEqual([
    [
      { index: 0, start: 0, end: 13 },
      { index: 2, start: 0, end: 3 },
      { index: 3, start: 0, end: 4 },
    ],
  ])
})

test('todas las apariciones, también dentro de un texto más largo', () => {
  expect(findQuote(['IVA 21% e IVA 21%'], 'iva 21%')).toEqual([
    [{ index: 0, start: 0, end: 7 }],
    [{ index: 0, start: 10, end: 17 }],
  ])
})

test('un carácter que ocupa más en minúsculas no descoloca los siguientes', () => {
  expect(findQuote(['İzmir 𝐀 TOTAL'], 'total')).toEqual([[{ index: 0, start: 9, end: 14 }]])
})

test('sin resultado si la cita no está o está en blanco', () => {
  expect(findQuote(['TOTAL 181,50'], 'TOTAL 180,00')).toEqual([])
  expect(findQuote([], 'TOTAL')).toEqual([])
  expect(findQuote(['TOTAL'], '  ')).toEqual([])
})
