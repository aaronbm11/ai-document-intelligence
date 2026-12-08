import { screen, waitFor, within } from '@testing-library/react'
import { beforeEach, describe, expect, test, vi } from 'vitest'
import { fields as catalog } from '@/api/catalog'
import type { Finding, ReviewDocument } from '@/api/schemas'
import { contractJson } from '@/test/contract'
import { fakeApi, jsonResponse } from '@/test/fakeApi'
import { currentUrl, renderApp } from '@/test/renderApp'

const viewer = vi.hoisted(() => vi.fn())

// El visor de verdad necesita un navegador: aquí solo se anota lo que recibe.
vi.mock('@/pdf/PdfViewer', () => ({
  PdfViewer: (props: unknown) => {
    viewer(props)
    return <div data-testid="viewer" />
  },
}))

beforeEach(() => {
  viewer.mockClear()
  Element.prototype.scrollIntoView = vi.fn()
})

type Fields = Record<string, { value: unknown; page: number | null; quote: string | null }>

const load = (file: string) => contractJson<ReviewDocument>(file)
const fieldsOf = (document: ReviewDocument) => document.review.extraction?.fields as unknown as Fields

/** Abre un documento en la web de prueba y espera a verlo. */
async function open(document: ReviewDocument) {
  const api = fakeApi(() => jsonResponse(document))
  const app = renderApp(`/documents/${document.id}`)
  await screen.findByRole('heading', { level: 1, name: document.processing.fileName ?? 'Sin nombre' })
  return { api, ...app }
}

function field(path: string): HTMLElement {
  const element = document.querySelector<HTMLElement>(`[data-field="${path}"]`)
  expect(element, path).not.toBeNull()
  return element as HTMLElement
}

const target = (path: string) => document.getElementById(`campo-${path}`)
const plain = (element: Element | null) => element?.textContent.replace(/[  ]/g, ' ') ?? ''
const summary = () => screen.getByRole('region', { name: 'Incidencias' })

/** Rutas hoja de unos campos: los objetos con `value`. */
function leaves(node: unknown, path = ''): string[] {
  if (Array.isArray(node)) {
    return node.flatMap((item, index) => leaves(item, `${path}[${index}]`))
  }
  const object = node as Record<string, unknown>
  return 'value' in object
    ? [path]
    : Object.entries(object).flatMap(([key, value]) => leaves(value, path ? `${path}.${key}` : key))
}

// Spec: web-review / Requirement: Todos los campos del documento / Scenario: Factura y albarán completos
describe('factura y albarán completos', () => {
  test.each([
    { file: 'invoice-valid.json', type: 'INVOICE' },
    { file: 'delivery-note.json', type: 'DELIVERY_NOTE' },
  ] as const)('$file tiene un campo por cada ruta', async ({ file, type }) => {
    const document = load(file)
    await open(document)

    const shown = [...window.document.querySelectorAll('[data-field]')].map((element) =>
      element.getAttribute('data-field'),
    )

    expect(shown.toSorted()).toEqual(leaves(fieldsOf(document)).toSorted())
    expect(new Set(shown.map((path) => path?.replace(/\[\d+\]/, '[]')))).toEqual(new Set(Object.keys(catalog[type])))
  })

  test('valores de la factura', async () => {
    await open(load('invoice-valid.json'))

    expect(field('issueDate')).toHaveTextContent('27 nov 2026')
    expect(field('total')).toHaveTextContent('181,50')
    expect(plain(field('taxBreakdown[0].rate'))).toContain('21 %')
    expect(screen.getByRole('heading', { name: 'Línea 1' })).toBeVisible()
    expect(screen.getByRole('heading', { name: 'Línea 2' })).toBeVisible()
  })

  test('valores del albarán', async () => {
    await open(load('delivery-note.json'))

    expect(within(field('packageCount')).getByText('3')).toBeVisible()
    expect(within(field('totalWeight')).getByText('12,5')).toBeVisible()
    expect(within(field('receiptSignaturePresent')).getByText('Sí')).toBeVisible()
  })
})

// Spec: web-review / Requirement: Estado de la evidencia / Scenario: Los estados de un vistazo
test('los estados de un vistazo', async () => {
  const document = load('invoice-issues.json')
  fieldsOf(document).paymentMethod = { value: 'Transferencia', page: null, quote: null }
  document.review.correctedPaths = ['paymentMethod', 'dueDate']
  await open(document)

  expect(field('taxableBase')).toHaveTextContent('pág. 1')
  expect(field('taxableBase')).toHaveTextContent('«Base imponible 150,00»')
  expect(field('number')).toHaveTextContent('Sin respaldo')
  expect(field('number')).toHaveTextContent('«FACTURA Nº F-2026/999»')
  expect(field('paymentMethod')).toHaveTextContent('Transferencia')
  expect(field('paymentMethod')).toHaveTextContent('Corregido a mano')
  expect(field('paymentMethod')).not.toHaveTextContent('pág.')
  expect(field('dueDate')).toHaveTextContent('Vaciado a mano')
  expect(field('series')).toHaveTextContent('No consta')
  expect(field('issueDate')).toHaveTextContent('Formato no reconocido')
  expect(field('issueDate')).toHaveTextContent('«31/02/2026»')
  const icons = ['taxableBase', 'number', 'paymentMethod', 'dueDate', 'series', 'issueDate'].map(
    (path) => field(path).querySelector('svg')?.innerHTML,
  )
  expect(icons).not.toContain(undefined)
  expect(new Set(icons).size).toBe(6)
})

// Spec: web-review / Requirement: Valor sin página o sin cita / Scenario: Evidencia incompleta
test('evidencia incompleta', async () => {
  const document = load('invoice-valid.json')
  fieldsOf(document).total = { value: '181.50', page: null, quote: 'TOTAL 181,50' }
  fieldsOf(document).number = { value: 'F-2026/001', page: 1, quote: null }
  addFindings(document, ['total', 'number'], 'SIN_RESPALDO')
  await open(document)

  for (const path of ['total', 'number']) {
    expect(field(path)).toHaveTextContent('Sin respaldo')
    expect(field(path)).toHaveTextContent('La IA no indicó dónde lo leyó.')
    expect(within(field(path)).queryByRole('button', { name: /PDF/ })).toBeNull()
  }
  expect(field('total')).toHaveTextContent('«TOTAL 181,50»')
  expect(field('number')).toHaveTextContent('pág. 1')
})

test('la evidencia elegida llega al visor con su página y su cita', async () => {
  const { user } = await open(load('invoice-valid.json'))

  await user.click(screen.getByRole('button', { name: 'pág. 1, ver Total en el PDF' }))

  expect(viewer).toHaveBeenLastCalledWith(expect.objectContaining({ evidence: { page: 1, quote: 'TOTAL 181,50' } }))
})

function addFindings(document: ReviewDocument, paths: string[], code: Finding['code']) {
  const findings = paths.map((path): Finding => ({ code, severity: 'ERROR', path, message: `Mensaje de ${path}` }))
  document.review.validation = { decision: 'NEEDS_REVIEW', findings }
}

describe('incidencias', () => {
  // Spec: web-review / Requirement: Incidencias / Scenario: Del resumen al campo
  test('del resumen al campo', async () => {
    const { user } = await open(load('invoice-doubtful.json'))
    const message = 'El total (180,00) no coincide con base + IVA − IRPF (181,50).'
    expect(within(summary()).getByText('1 incidencia')).toBeVisible()
    expect(summary()).toHaveTextContent(`Error`)
    expect(within(summary()).getByText(message)).toBeVisible()
    expect(within(field('total')).getByText(message)).toBeVisible()

    await user.click(within(summary()).getByRole('button'))

    expect(field('total')).toHaveFocus()
  })

  // Spec: web-review / Requirement: Incidencias / Scenario: Hallazgo de una lista y aviso del PDF
  test('hallazgo de una lista y aviso del PDF', async () => {
    const document = load('delivery-note.json')
    ;(fieldsOf(document) as unknown as { lines: unknown[] }).lines = []
    addFindings(document, ['lines'], 'SIN_LINEAS')
    document.processing.warnings = [{ code: 'OCR_FAILED', page: 2, message: 'El OCR falló en la página 2.' }]
    await open(document)

    expect(within(screen.getByRole('region', { name: 'Líneas' })).getByText('Mensaje de lines')).toBeVisible()
    expect(screen.getByText('El OCR falló en la página 2.')).toBeVisible()
  })

  // Spec: web-review / Requirement: Incidencias / Scenario: Hallazgos de un grupo, de una entrada y de una ruta desconocida
  test('hallazgos de un grupo, de una entrada y de una ruta desconocida', async () => {
    const document = load('invoice-valid.json')
    addFindings(document, ['issuer', 'lines[0]', 'futuro'], 'FORMATO_INVALIDO')
    const { user } = await open(document)
    expect(within(summary()).getByText('3 incidencias')).toBeVisible()
    const [issuer, line, ...others] = within(summary()).getAllByRole('button')
    expect(others).toEqual([])

    await user.click(issuer as HTMLElement)
    expect(target('issuer')).toHaveFocus()
    expect(target('issuer')).toHaveTextContent('Emisor')
    expect(target('issuer')).toHaveTextContent('Mensaje de issuer')

    await user.click(line as HTMLElement)
    expect(target('lines[0]')).toHaveFocus()
    expect(target('lines[0]')).toHaveTextContent('Línea 1')
    expect(target('lines[0]')).toHaveTextContent('Mensaje de lines[0]')

    expect(screen.getAllByText('Mensaje de futuro')).toHaveLength(1)
    expect(within(summary()).getByText('Mensaje de futuro')).toBeVisible()
  })
})

// Spec: web-review / Requirement: Valor original y valor corregido / Scenario: Línea que ha cambiado de puesto
test('línea que ha cambiado de puesto', async () => {
  const document = load('invoice-valid.json')
  const lines = (fieldsOf(document) as unknown as { lines: Fields[] }).lines
  const absent = { value: null, page: null, quote: null }
  lines.shift()
  lines.push({ description: absent, quantity: absent, unitPrice: absent, amount: absent })
  Object.assign(lines[0] as Fields, { description: { value: 'Tuercas M6 zincadas', page: null, quote: null } })
  document.review.correctedPaths = ['lines[0].description']
  const change = { previousValue: null, newValue: null, removedEntry: null }
  document.review.history = [
    {
      version: 1,
      type: 'CORRECTION',
      reviewer: 'Ana López',
      reason: null,
      createdAt: '2026-12-09T09:30:00Z',
      changes: [
        { ...change, op: 'REMOVE', path: 'lines[0]', removedEntry: { description: 'Tornillos M6' } },
        { ...change, op: 'ADD', path: 'lines' },
        {
          ...change,
          op: 'SET',
          path: 'lines[0].description',
          previousValue: 'Tuercas M6',
          newValue: 'Tuercas M6 zincadas',
        },
      ],
    },
  ]
  await open(document)

  const description = field('lines[0].description')
  expect(description).toHaveTextContent('Tuercas M6 zincadas')
  const original = description.querySelector('[data-slot=original]')
  expect(original).toHaveTextContent('La IA leyó Tuercas M6')
  expect(original).toHaveTextContent('pág. 1')
  expect(original).toHaveTextContent('«Tuercas M6»')
  expect(description).not.toHaveTextContent('Tornillos M6')
  expect(target('lines[0]')).not.toHaveTextContent('Añadida a mano')
  expect(target('lines[1]')).toHaveTextContent('Añadida a mano')
  expect(field('lines[1].description')).not.toHaveTextContent('La IA')
})

// Spec: web-review / Requirement: Historial de la revisión / Scenario: Corrección y aprobación
test('corrección y aprobación en el historial', async () => {
  const { user } = await open(load('invoice-reviewed.json'))

  await user.click(screen.getByText('Historial'))

  const history = screen.getByRole('list', { name: 'Historial' })
  const [approval, correction, ...others] = [...history.children] as HTMLElement[]
  expect(others).toEqual([])
  expect(approval).toHaveTextContent('Aprobación · Ana López')
  expect(approval).toHaveTextContent('Motivo: El papel está mal sumado')
  expect(correction).toHaveTextContent('Corrección · Ana López')
  expect(correction).toHaveTextContent('Total: antes 180,00 ahora 181,50')
  expect(correction).toHaveTextContent('Línea 1, borrada · Tornillos M6 · 100 · 1,00 · 100,00')
  expect(correction).toHaveTextContent('Línea añadida')
  expect(screen.getByText('Nadie comprueba este nombre: no es una firma.')).toBeVisible()
})

describe('datos de la IA', () => {
  // Spec: web-review / Requirement: Datos del LLM / Scenario: Dos llamadas, una sin precio
  test('dos llamadas, una sin precio', async () => {
    const document = load('invoice-valid.json')
    Object.assign(document.llm.calls[1] as object, { estimatedCostUsd: null })
    document.llm.totalEstimatedCostUsd = null
    const { user } = await open(document)

    await user.click(screen.getByText('Datos de la IA'))

    const table = screen.getByRole('table', { name: 'Datos de la IA' })
    const column = (index: number) =>
      within(table)
        .getAllByRole('row')
        .map((row) => plain(row.children[index] ?? null))
    expect(column(1)).toEqual([
      'Clasificación',
      'anthropic',
      'claude-haiku-5-5',
      'classification/v1',
      '1.000',
      '50',
      '0,8 s',
      '0,000125 US$',
    ])
    expect(column(2).at(-1)).toBe('Coste desconocido')
    expect(column(3)).toEqual(['Total', '', '', '', '2.200', '400', '3,1 s', 'Coste desconocido'])
  })

  // Spec: web-review / Requirement: Datos del LLM / Scenario: Sin llamadas
  test('sin llamadas', async () => {
    const { user } = await open(load('no-text.json'))

    await user.click(screen.getByText('Datos de la IA'))

    expect(screen.getByText('La IA no se ha usado')).toBeVisible()
    expect(screen.queryByRole('table')).toBeNull()
  })
})

describe('errores', () => {
  // Spec: web-app / Requirement: Errores de la API / Scenario: Problem Details
  test('Problem Details', async () => {
    fakeApi(() => jsonResponse(contractJson('problem-document-not-found.json'), 404))

    renderApp('/documents/3f2b8c1e-0000-4000-8000-000000000000')

    expect(await screen.findByText('Documento no encontrado')).toBeVisible()
    expect(screen.getByText('No existe ningún documento con ese identificador.')).toBeVisible()
    expect(screen.getByRole('link', { name: 'Ver los documentos' })).toHaveAttribute('href', '/documents')
  })

  // Spec: web-app / Requirement: Errores de la API / Scenario: Respuesta fuera del contrato
  test('respuesta fuera del contrato', async () => {
    const { review: _, ...document } = load('invoice-valid.json')
    fakeApi(() => jsonResponse(document))

    renderApp(`/documents/${document.id}`)

    expect(await screen.findByText('El servidor ha respondido algo que esta página no entiende.')).toBeVisible()
    expect(screen.queryByText('F-2026/001')).toBeNull()
  })

  // Spec: web-app / Requirement: Errores de la API / Scenario: Claves que aún no conoce
  test('claves que aún no conoce', async () => {
    await open({ ...load('invoice-valid.json'), futuro: { a: 1 } } as ReviewDocument)

    expect(within(field('number')).getByText('F-2026/001')).toBeVisible()
  })
})

// Spec: web-app / Requirement: Idioma de la interfaz / Scenario: Cambiar de idioma en un documento
test('cambiar de idioma en un documento', async () => {
  const english = 'The total (180.00) does not match base + VAT − withholding (181.50).'
  const api = fakeApi(({ headers }) => {
    const document = load('invoice-doubtful.json')
    const [finding] = document.review.validation?.findings ?? []
    if (headers.get('Accept-Language') === 'en') {
      Object.assign(finding as Finding, { message: english })
    }
    return jsonResponse(document)
  })
  const path = `/documents/${load('invoice-doubtful.json').id}`
  const { user, unmount } = renderApp(path)
  await screen.findByText('1 incidencia')
  expect(api.requests).toHaveLength(1)

  await user.click(screen.getByRole('button', { name: 'EN, English' }))

  expect(await screen.findAllByText(english)).toHaveLength(2)
  expect(api.requests).toHaveLength(2)
  expect(api.requests[1]).toMatchObject({ method: 'GET', path: `/api${path}` })
  expect(api.requests[1]?.headers.get('Accept-Language')).toBe('en')
  unmount()
  renderApp(path)
  expect(await screen.findByText('1 issue')).toBeVisible()
  expect(document.documentElement.lang).toBe('en')
})

// Spec: web-document-list / Requirement: Abrir un documento / Scenario: Ida y vuelta
test('ida y vuelta desde la lista', async () => {
  const list = { ...contractJson<object>('list.json'), totalItems: 45 }
  const item = contractJson<{ items: { id: string; fileName: string }[] }>('list.json').items[0]
  fakeApi(({ path }) => jsonResponse(path.startsWith('/api/documents?') ? list : load('no-text.json')))
  const listUrl = '/documents?reviewStatus=PENDING&page=2'
  const { user } = renderApp(listUrl)

  await user.click(await screen.findByRole('link', { name: item?.fileName ?? '' }))

  expect(currentUrl()).toBe(`/documents/${item?.id}`)
  expect(await screen.findByRole('link', { name: 'Documentos', current: false })).toHaveAttribute('href', listUrl)
  window.history.back()
  await waitFor(() => expect(currentUrl()).toBe(listUrl))
  expect(await screen.findByRole('heading', { level: 1, name: 'Documentos' })).toBeVisible()
})
