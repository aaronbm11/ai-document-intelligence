import { describe, expect, test } from 'vitest'
import type { z } from 'zod'
import { contractFiles, contractJson, contractText } from '@/test/contract'
import { enums, type FieldControl, fields, MAX_FILE_SIZE_BYTES, MAX_PDF_PAGES } from './catalog'
import { createEventParser } from './eventStream'
import { documentListSchema, documentSchema, problemSchema, savedDocumentSchema, stepSchema } from './schemas'

function schemaOf(file: string): z.ZodType {
  if (file === 'list.json') {
    return documentListSchema
  }
  return file.startsWith('problem-') ? problemSchema : documentSchema
}

const eventSchemas: Record<string, z.ZodType> = {
  step: stepSchema,
  document: savedDocumentSchema,
  error: problemSchema,
}

// Spec: web-app / Requirement: Contrato con la API / Scenario: Esquemas que aceptan las respuestas reales
describe('esquemas que aceptan las respuestas reales', () => {
  const jsonFiles = contractFiles.filter((file) => file.endsWith('.json') && file !== 'catalog.json')
  const streams = contractFiles.filter((file) => file.endsWith('.txt'))

  test('hay respuestas y flujos que comprobar', () => {
    expect(jsonFiles).toHaveLength(16)
    expect(streams).toHaveLength(4)
  })

  test.each(jsonFiles)('%s', (file) => {
    const original = contractJson(file)

    expect(schemaOf(file).parse(original)).toStrictEqual(original)
  })

  test.each(streams)('%s', (file) => {
    const events = createEventParser()(contractText(file))
    expect(events.length).toBeGreaterThan(0)
    for (const { name, data } of events) {
      const original = JSON.parse(data) as unknown
      const schema = eventSchemas[name]
      expect(schema, name).toBeDefined()
      expect(schema?.parse(original)).toStrictEqual(original)
    }
  })
})

interface Catalog {
  enums: Record<string, string[]>
  fields: Record<string, Record<string, string>>
  maxFileSizeBytes: number
  maxPages: number
}

/** Control de un campo según su tipo Java y su nombre, como decide `ValueFormat` en el backend. */
function controlOf(path: string, javaType: string | undefined): FieldControl | undefined {
  const name = path.split('.').at(-1)
  switch (javaType) {
    case 'BigDecimal':
      return 'decimal'
    case 'LocalDate':
      return 'date'
    case 'Integer':
      return 'integer'
    case 'Boolean':
      return 'affirmative'
    case 'String':
      return name === 'currency' || name === 'taxId' ? name : 'text'
    default:
      return undefined
  }
}

// Spec: web-app / Requirement: Contrato con la API / Scenario: Catálogo igual en los dos lados
describe('catálogo igual en los dos lados', () => {
  const catalog = contractJson<Catalog>('catalog.json')

  test('enumerados', () => {
    expect(enums).toStrictEqual(catalog.enums)
  })

  test('campos, en el mismo orden y con el control de su tipo', () => {
    const expected = Object.fromEntries(
      Object.entries(catalog.fields).map(([type, paths]) => [
        type,
        Object.entries(paths).map(([path, javaType]) => [path, controlOf(path, javaType)]),
      ]),
    )

    expect({
      INVOICE: Object.entries(fields.INVOICE),
      DELIVERY_NOTE: Object.entries(fields.DELIVERY_NOTE),
    }).toStrictEqual(expected)
  })

  test('tamaño y páginas máximos', () => {
    expect(MAX_FILE_SIZE_BYTES).toBe(10485760)
    expect(MAX_PDF_PAGES).toBe(50)
    expect(catalog).toMatchObject({ maxFileSizeBytes: MAX_FILE_SIZE_BYTES, maxPages: MAX_PDF_PAGES })
  })
})
