import { describe, expect, test } from 'vitest'
import { type MessageKey, tables, translate, translatePlural } from './translate'

const parameters = (text: string) => [...text.matchAll(/\{(\w+)\}/g)].map((match) => match[1]).toSorted()

// Spec: web-app / Requirement: Tablas de textos de la interfaz / Scenario: Mismas claves y parámetros
describe('tablas de textos', () => {
  test('mismas claves', () => {
    expect(Object.keys(tables.en).toSorted()).toEqual(Object.keys(tables.es).toSorted())
  })

  test.each(Object.keys(tables.es) as MessageKey[])('%s', (key) => {
    expect(tables.es[key].trim()).not.toBe('')
    expect(tables.en[key].trim()).not.toBe('')
    expect(parameters(tables.en[key])).toEqual(parameters(tables.es[key]))
  })
})

test('los parámetros se ponen tal cual, sin interpretarlos', () => {
  expect(translate('es', 'list.pagination.position', { page: '{total}', total: '$&' })).toBe('{total} de $&')
})

test.each([
  { count: 0, es: '0 documentos', en: '0 documents' },
  { count: 1, es: '1 documento', en: '1 document' },
  { count: 1234, es: '1.234 documentos', en: '1,234 documents' },
  { count: 1_000_000, es: '1.000.000 documentos', en: '1,000,000 documents' },
])('plural de $count', ({ count, es, en }) => {
  expect(translatePlural('es', 'list.count', count)).toBe(es)
  expect(translatePlural('en', 'list.count', count)).toBe(en)
})
