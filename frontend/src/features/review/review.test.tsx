import { act, createEvent, fireEvent, screen, waitFor, within } from '@testing-library/react'
import { beforeEach, describe, expect, test, vi } from 'vitest'
import type { ReviewAction, ReviewDocument } from '@/api/schemas'
import { contractJson } from '@/test/contract'
import { fakeApi, heldResponse, jsonResponse } from '@/test/fakeApi'
import { currentUrl, renderApp } from '@/test/renderApp'

// El visor de verdad necesita un navegador.
vi.mock('@/pdf/PdfViewer', () => ({ PdfViewer: () => <div data-testid="viewer" /> }))

beforeEach(() => {
  Element.prototype.scrollIntoView = vi.fn()
})

type Change = { op: 'SET' | 'ADD' | 'REMOVE'; path: string; value?: string | null }
type User = ReturnType<typeof renderApp>['user']

const doubtful = () => contractJson<ReviewDocument>('invoice-doubtful.json')
const valid = () => contractJson<ReviewDocument>('invoice-valid.json')
const deliveryNote = () => contractJson<ReviewDocument>('delivery-note.json')
const problem = (name: string) => {
  const body = contractJson<{ status: number }>(`problem-${name}.json`)
  return jsonResponse(body, body.status)
}
const networkError = () => Promise.reject(new TypeError('Failed to fetch'))

/** Nodo del documento en una ruta como `lines[0].amount`. */
function nodeAt(document: ReviewDocument, path: string) {
  let node: unknown = document.review.extraction?.fields
  for (const step of path.split(/[.[\]]+/).filter(Boolean)) {
    node = (node as Record<string, unknown>)[step]
  }
  return node
}

/** El mismo documento tras una acción, como lo devolvería la API. */
function after(previous: ReviewDocument, reviewer: string, action: Change[] | Partial<ReviewAction>): ReviewDocument {
  const next = structuredClone(previous)
  const { review } = next
  review.version++
  const changes = Array.isArray(action) ? action : []
  for (const { op, path, value = null } of changes) {
    const [, list = '', index] = /^(\w+)(?:\[(\d+)\])?/.exec(path) ?? []
    if (op === 'SET') {
      Object.assign(nodeAt(next, path) as object, { value, page: null, quote: null })
      review.correctedPaths.push(path)
    } else if (op === 'REMOVE') {
      ;(nodeAt(next, list) as unknown[]).splice(Number(index), 1)
    } else {
      const names = ['description', 'quantity', 'unitPrice', 'amount']
      const entry = Object.fromEntries(names.map((name) => [name, { value: null, page: null, quote: null }]))
      ;(nodeAt(next, list) as unknown[]).push(entry)
    }
  }
  review.history.push({
    version: review.version,
    type: 'CORRECTION',
    reviewer,
    reason: null,
    createdAt: '2026-12-09T09:30:00Z',
    changes: changes.map(({ op, path, value = null }) => ({
      op,
      path,
      previousValue: null,
      newValue: value,
      removedEntry: null,
    })),
    ...(Array.isArray(action) ? {} : action),
  })
  const last = review.history.at(-1)
  if (last && last.type !== 'CORRECTION') {
    review.status = last.type === 'APPROVAL' ? 'APPROVED' : 'REJECTED'
  }
  return next
}

/** Abre un documento en la web de prueba. Sus cargas devuelven `server.document` y sus acciones, lo que diga `server.post`. */
async function open(document: ReviewDocument, { strict = false } = {}) {
  const server = {
    document,
    post: (): Response | Promise<Response> => expect.unreachable('acción sin respuesta preparada'),
  }
  const api = fakeApi(({ method, path }) => {
    if (method === 'POST') {
      return server.post()
    }
    return path.startsWith('/api/documents?')
      ? jsonResponse(contractJson('list.json'))
      : jsonResponse(server.document)
  })
  const app = renderApp(`/documents/${document.id}`, { strict })
  await screen.findByRole('heading', { level: 1, name: document.processing.fileName ?? '' })
  const posts = () => api.requests.filter(({ method }) => method === 'POST')
  return {
    ...app,
    api,
    server,
    posts,
    /** Cuerpos de las acciones enviadas. */
    bodies: () => posts().map(({ body }) => JSON.parse(String(body)) as Record<string, unknown>),
  }
}

function field(path: string): HTMLElement {
  const element = document.querySelector<HTMLElement>(`[data-field="${path}"]`)
  expect(element, path).not.toBeNull()
  return element as HTMLElement
}

const button = (name: string | RegExp, scope: HTMLElement = document.body) => within(scope).getByRole('button', { name })
const control = (path: string) => field(path).querySelector('[data-control]') as HTMLInputElement
const plain = (element: Element | null) => element?.textContent.replace(/[  ]/g, ' ') ?? ''
const counter = () => screen.queryByText(/cambios? sin guardar$/)?.textContent ?? null
const dialog = () => screen.getByRole('alertdialog')

async function type(user: User, input: HTMLElement, text: string) {
  await user.clear(input)
  if (text) {
    await user.type(input, text)
  }
}

/** Abre un campo, si no lo está, y escribe en él. */
async function correct(user: User, path: string, text: string) {
  if (!control(path)) {
    await user.click(button(/^(Corregir|Correct)/, field(path)))
  }
  await type(user, control(path), text)
}

async function sign(user: User) {
  await type(user, screen.getByRole('textbox', { name: /^(Tu nombre|Your name)$/ }), 'Ana López')
}

async function addLine(user: User, values: Record<string, string>) {
  await user.click(button('Añadir línea'))
  const entry = [...document.querySelectorAll<HTMLElement>('[data-slot=new-entry]')].at(-1) as HTMLElement
  for (const [name, text] of Object.entries(values)) {
    await user.type(within(entry).getByRole('textbox', { name: new RegExp(`${name}$`) }), text)
  }
}

describe('borrador de correcciones', () => {
  // Spec: web-review / Requirement: Borrador de correcciones / Scenario: Varios cambios y deshacer
  test('varios cambios y deshacer', async () => {
    const { user, api } = await open(doubtful())
    expect(counter()).toBeNull()

    await correct(user, 'total', '181,50')
    expect(counter()).toBe('1 cambio sin guardar')
    expect(field('total')).toHaveTextContent('Sin guardar')
    await correct(user, 'currency', 'EUR')
    expect(counter()).toBe('2 cambios sin guardar')
    await correct(user, 'series', 'A')
    expect(counter()).toBe('3 cambios sin guardar')
    await user.click(button('Deshacer Serie'))
    expect(counter()).toBe('2 cambios sin guardar')
    expect(button('Corregir Serie')).toHaveFocus()

    await correct(user, 'total', '180,00')
    expect(counter()).toBe('1 cambio sin guardar')
    expect(api.requests).toHaveLength(1)
  })

  // Spec: web-review / Requirement: Borrador de correcciones / Scenario: Confirmar y vaciar
  test('confirmar y vaciar', async () => {
    const { user, server, bodies } = await open(contractJson<ReviewDocument>('invoice-issues.json'))
    server.post = networkError
    expect(within(field('taxableBase')).queryByRole('button', { name: /Confirmar valor/ })).toBeNull()

    await user.click(button(/Confirmar valor/, field('number')))
    await user.click(button('Corregir Fecha de emisión'))
    await user.click(button(/Dejar vacío/, field('issueDate')))
    expect(field('issueDate')).toHaveTextContent('Se dejará vacío')
    await sign(user)
    await user.click(button('Guardar'))

    expect(bodies()[0]?.changes).toEqual([
      { op: 'SET', path: 'number', value: 'F-2026/001' },
      { op: 'SET', path: 'issueDate', value: null },
    ])
  })

  test('descartar pide confirmación y cierra los controles', async () => {
    const { user } = await open(doubtful())
    await correct(user, 'total', '181,50')

    await user.click(button('Descartar'))
    await user.click(button('Seguir editando', dialog()))
    expect(counter()).toBe('1 cambio sin guardar')
    await user.click(button('Descartar'))
    await user.click(button('Descartar cambios', dialog()))

    expect(counter()).toBeNull()
    expect(control('total')).toBeNull()
    expect(field('total')).toHaveTextContent('180,00')
  })
})

describe('añadir y borrar entradas', () => {
  // Spec: web-review / Requirement: Añadir y borrar entradas en el borrador / Scenario: Corregir, borrar y añadir a la vez
  test('corregir, borrar y añadir a la vez', async () => {
    const { user, server, bodies } = await open(valid())
    server.post = networkError

    await addLine(user, { Descripción: 'Portes', Importe: '10' })
    await user.click(button('Borrar Línea 1'))
    await correct(user, 'lines[1].amount', '60,00')
    await addLine(user, {})
    await user.click(button('Borrar Línea nueva 2'))
    await sign(user)
    await user.click(button('Guardar'))

    expect(bodies()[0]?.changes).toEqual([
      { op: 'SET', path: 'lines[1].amount', value: '60.00' },
      { op: 'REMOVE', path: 'lines[0]' },
      { op: 'ADD', path: 'lines' },
      { op: 'SET', path: 'lines[1].description', value: 'Portes' },
      { op: 'SET', path: 'lines[1].amount', value: '10' },
    ])
  })

  // Spec: web-review / Requirement: Añadir y borrar entradas en el borrador / Scenario: Editar una línea y borrarla después
  test('editar una línea y borrarla después', async () => {
    const { user, server, bodies } = await open(valid())
    server.post = networkError

    await correct(user, 'lines[0].description', 'Tornillos M8')
    expect(counter()).toBe('1 cambio sin guardar')
    await correct(user, 'lines[0].amount', '90')
    expect(counter()).toBe('2 cambios sin guardar')
    await user.click(button('Borrar Línea 1'))
    expect(counter()).toBe('1 cambio sin guardar')
    expect(screen.getByText('Se borrará')).toBeVisible()
    await user.click(button('Deshacer el borrado de Línea 1'))
    expect(counter()).toBe('2 cambios sin guardar')
    expect(control('lines[0].description')).toHaveValue('Tornillos M8')
    await user.click(button('Borrar Línea 1'))
    expect(counter()).toBe('1 cambio sin guardar')
    await sign(user)
    await user.click(button('Guardar'))

    expect(bodies()[0]?.changes).toEqual([{ op: 'REMOVE', path: 'lines[0]' }])
  })

  // Spec: web-review / Requirement: Añadir y borrar entradas en el borrador / Scenario: Demasiados cambios
  test('demasiados cambios', async () => {
    const { user, server, bodies } = await open(valid())
    server.post = networkError
    await sign(user)
    const tooMany = 'Como máximo se pueden guardar 100 cambios a la vez.'
    for (let line = 1; line <= 50; line++) {
      fireEvent.click(button('Añadir línea'))
      fireEvent.change(screen.getByRole('textbox', { name: `Línea nueva ${line} · Descripción` }), {
        target: { value: `Artículo ${line}` },
      })
    }
    expect(screen.queryByText(tooMany)).toBeNull()
    expect(button('Guardar')).toBeEnabled()
    await user.click(button('Guardar'))
    await waitFor(() => expect(bodies()[0]?.changes).toHaveLength(100))
    await screen.findByText('No se sabe si se ha guardado.')

    await user.click(button('Añadir línea'))
    expect(screen.getByText(tooMany)).toBeVisible()
    await user.click(button('Guardar'))
    expect(bodies()).toHaveLength(1)
  }, 30_000)
})

describe('lo que se escribe', () => {
  // Spec: web-review / Requirement: Números escritos a mano / Scenario: Interpretación a la vista
  test('interpretación a la vista', async () => {
    const { user, posts } = await open(doubtful())
    await sign(user)

    await correct(user, 'total', '1234.5')
    expect(control('total')).toHaveAccessibleDescription('Se guardará 1.234,50')

    await correct(user, 'total', '1.234')
    expect(control('total')).toBeInvalid()
    expect(control('total')).toHaveAccessibleDescription(
      'Escribe 1234 o 1,234: así no se sabe si el punto separa miles.',
    )
    await user.click(button('Guardar'))
    expect(posts()).toHaveLength(0)
    expect(control('total')).toHaveFocus()
  })

  // Spec: web-review / Requirement: Números escritos a mano / Scenario: Números rechazados
  test('el error de un número ambiguo propone las dos lecturas', async () => {
    const { user } = await open(doubtful())
    await correct(user, 'total', '-1.234')
    expect(field('total')).toHaveTextContent('Escribe -1234 o -1,234: así no se sabe si el punto separa miles.')

    await user.click(button('EN, English'))
    await correct(user, 'total', '1,234')
    expect(field('total')).toHaveTextContent(
      'Write 1234 or 1.234: it is unclear whether the comma separates thousands.',
    )
  })

  // Spec: web-review / Requirement: Fechas y otros campos escritos a mano / Scenario: Conversión de cada tipo
  test('conversión de cada tipo', async () => {
    // La factura completa ya tiene ese NIF, y dejar el valor actual no es un cambio: aquí empieza con otro.
    const document = valid()
    Object.assign(nodeAt(document, 'issuer.taxId') as object, { value: 'B00000000' })
    const invoice = await open(document)
    invoice.server.post = networkError
    await sign(invoice.user)
    await correct(invoice.user, 'issueDate', '2026-12-01')
    await correct(invoice.user, 'currency', 'eur')
    await correct(invoice.user, 'issuer.taxId', 'b-12.345.674')
    await correct(invoice.user, 'paymentMethod', '  Transferencia ')
    await invoice.user.click(button('Guardar'))
    expect(invoice.bodies()[0]?.changes).toEqual([
      { op: 'SET', path: 'issueDate', value: '2026-12-01' },
      { op: 'SET', path: 'currency', value: 'EUR' },
      { op: 'SET', path: 'paymentMethod', value: 'Transferencia' },
      { op: 'SET', path: 'issuer.taxId', value: 'B12345674' },
    ])
  })

  // Spec: web-review / Requirement: Fechas y otros campos escritos a mano / Scenario: Conversión de cada tipo
  test('conversión de los campos del albarán', async () => {
    const { user, server, bodies } = await open(deliveryNote())
    server.post = networkError
    await sign(user)
    await correct(user, 'packageCount', '4')
    await user.click(button('Corregir Firma de recepción'))
    await user.click(within(field('receiptSignaturePresent')).getByRole('radio', { name: 'No consta' }))
    await user.click(button('Guardar'))
    expect(bodies()[0]?.changes).toEqual([
      { op: 'SET', path: 'packageCount', value: '4' },
      { op: 'SET', path: 'receiptSignaturePresent', value: null },
    ])
  })

  // Spec: web-review / Requirement: Fechas y otros campos escritos a mano / Scenario: Valores que no se pueden guardar
  test.each([
    { load: valid, path: 'currency', text: 'EURO', message: 'Escribe un código de 3 letras, como EUR.' },
    { load: valid, path: 'issuer.name', text: 'x'.repeat(501), message: 'Como máximo, 500 caracteres.' },
    {
      load: deliveryNote,
      path: 'packageCount',
      text: '2,5',
      message: 'Escribe un número entero, sin separadores y de 9 cifras como máximo.',
    },
  ])('$path no admite cualquier valor', async ({ load, path, text, message }) => {
    const { user, posts } = await open(load())
    await sign(user)
    await user.click(button(/^Corregir/, field(path)))
    fireEvent.change(control(path), { target: { value: text } })
    expect(control(path)).toHaveAccessibleDescription(message)
    await user.click(button('Guardar'))
    expect(posts()).toHaveLength(0)
  })

  const twoLines = (value: string) => {
    const document = valid()
    Object.assign(nodeAt(document, 'issuer.address') as object, { value })
    return document
  }
  const unsupported = (value: string) => {
    const document = twoLines(value)
    const message = 'La cita no aparece en la página.'
    document.review.validation = {
      decision: 'NEEDS_REVIEW',
      findings: [{ code: 'SIN_RESPALDO', severity: 'ERROR', path: 'issuer.address', message }],
    }
    return document
  }

  // Spec: web-review / Requirement: Textos extraídos de varios renglones / Scenario: Corregir una dirección de dos renglones
  test('corregir una dirección de dos renglones', async () => {
    const { user, server, bodies } = await open(twoLines('C/ Mayor 1\n28001 Madrid'))
    server.post = networkError
    await sign(user)
    await user.click(button('Corregir Dirección', field('issuer.address')))
    expect(control('issuer.address')).toHaveValue('C/ Mayor 1 28001 Madrid')
    expect(counter()).toBeNull()

    await user.type(control('issuer.address'), ' (España)', { initialSelectionStart: 99 })
    await user.click(button('Guardar'))
    expect(bodies()[0]?.changes).toEqual([
      { op: 'SET', path: 'issuer.address', value: 'C/ Mayor 1 28001 Madrid (España)' },
    ])
  })

  test('volver a dejar el texto convertido no es un cambio', async () => {
    const { user } = await open(twoLines('C/ Mayor 1\n28001 Madrid'))
    await correct(user, 'issuer.address', 'Otra')
    expect(counter()).toBe('1 cambio sin guardar')
    await correct(user, 'issuer.address', 'C/ Mayor 1 28001 Madrid')
    expect(counter()).toBeNull()
  })

  test('un texto demasiado largo del documento se puede dejar como estaba', async () => {
    const { user } = await open(twoLines('x'.repeat(501)))
    await user.click(button('Corregir Dirección', field('issuer.address')))
    fireEvent.change(control('issuer.address'), { target: { value: 'x'.repeat(502) } })
    expect(counter()).toBe('1 cambio sin guardar')
    fireEvent.change(control('issuer.address'), { target: { value: 'x'.repeat(501) } })
    expect(counter()).toBeNull()
  })

  // Spec: web-review / Requirement: Textos extraídos de varios renglones / Scenario: Confirmar un valor con caracteres de control
  test('confirmar un valor con caracteres de control', async () => {
    const { user, server, bodies } = await open(unsupported('C/ Mayor 1 \r\n 28001\tMad­rid'))
    server.post = networkError
    await sign(user)
    await user.click(button(/Confirmar valor/, field('issuer.address')))
    expect(screen.getByText('Se guardará C/ Mayor 1 28001 Madrid')).toBeVisible()
    await user.click(button('Guardar'))
    expect(bodies()[0]?.changes).toEqual([{ op: 'SET', path: 'issuer.address', value: 'C/ Mayor 1 28001 Madrid' }])
  })

  test.each([
    { value: 'x'.repeat(501), message: 'Como máximo, 500 caracteres.', shown: 'x'.repeat(501) },
    { value: '​\n', message: 'Escribe un valor o pulsa «Dejar vacío».', shown: '' },
  ])('confirmar un texto que no se puede guardar es un error: $message', async ({ value, message, shown }) => {
    const { user, posts } = await open(unsupported(value))
    await sign(user)
    await user.click(button(/Confirmar valor/, field('issuer.address')))
    expect(control('issuer.address')).toHaveValue(shown)
    expect(control('issuer.address')).toHaveAccessibleDescription(message)
    expect(control('issuer.address')).toHaveFocus()
    await user.click(button('Guardar'))
    expect(posts()).toHaveLength(0)
  })

  // Spec: web-review / Requirement: Firma con formato no reconocido / Scenario: Aclarar que la firma no consta
  test('aclarar que la firma no consta', async () => {
    const document = deliveryNote()
    const path = 'receiptSignaturePresent'
    Object.assign(nodeAt(document, path) as object, { value: null, page: null, quote: null })
    document.review.extraction?.formatIssues.push({ path, rawValue: 'false', page: 1, quote: 'Recibí conforme' })
    document.review.validation = {
      decision: 'NEEDS_REVIEW',
      findings: [{ code: 'FORMATO_INVALIDO', severity: 'ERROR', path, message: 'Formato no reconocido.' }],
    }
    const { user, server, bodies } = await open(document)
    server.post = networkError
    await sign(user)
    await user.click(button('Corregir Firma de recepción'))
    const [yes, absent] = within(field(path)).getAllByRole('radio')
    expect(yes).not.toBeChecked()
    expect(absent).not.toBeChecked()
    expect(yes).toHaveFocus()
    expect(counter()).toBeNull()

    await user.click(within(field(path)).getByRole('radio', { name: 'No consta' }))
    expect(absent).toBeChecked()
    await user.click(button('Guardar'))
    expect(bodies()[0]?.changes).toEqual([{ op: 'SET', path, value: null }])
  })

  // Spec: web-review / Requirement: Dejar un campo vacío / Scenario: Borrar el texto no vacía el campo
  test('borrar el texto no vacía el campo', async () => {
    const { user, server, posts, bodies } = await open(valid())
    server.post = networkError
    await sign(user)
    await correct(user, 'total', '')
    await correct(user, 'issueDate', '')
    await user.click(button('Guardar'))
    for (const path of ['total', 'issueDate']) {
      expect(control(path)).toHaveAccessibleDescription('Escribe un valor o pulsa «Dejar vacío».')
    }
    expect(posts()).toHaveLength(0)

    await user.click(button('Dejar vacío: Total'))
    await user.click(button('Dejar vacío: Fecha de emisión'))
    await user.click(button('Guardar'))
    expect(bodies()[0]?.changes).toEqual([
      { op: 'SET', path: 'issueDate', value: null },
      { op: 'SET', path: 'total', value: null },
    ])
  })

  // Spec: web-review / Requirement: Dejar un campo vacío / Scenario: Campos que ya estaban vacíos
  test('campos que ya estaban vacíos', async () => {
    const { user, server, posts, bodies } = await open(valid())
    server.post = networkError
    await sign(user)
    await correct(user, 'series', 'A')
    await correct(user, 'series', '')
    expect(counter()).toBeNull()
    expect(control('series')).not.toBeInvalid()
    await addLine(user, {})

    await user.click(button('Corregir Vencimiento'))
    // jsdom no tiene fechas a medias: el navegador las entrega así, sin evento de cambio.
    let badInput = true
    Object.defineProperty(control('dueDate'), 'validity', { get: () => ({ badInput }) })
    fireEvent.keyUp(control('dueDate'))
    expect(control('dueDate')).toHaveAccessibleDescription('La fecha está incompleta.')
    await user.click(button('Guardar'))
    expect(posts()).toHaveLength(0)

    badInput = false
    fireEvent.change(control('dueDate'), { target: { value: '2026-12-27' } })
    await user.click(button('Guardar'))
    expect(bodies()[0]?.changes).toEqual([
      { op: 'SET', path: 'dueDate', value: '2026-12-27' },
      { op: 'ADD', path: 'lines' },
    ])
  })
})

describe('guardar', () => {
  // Spec: web-review / Requirement: Guardar las correcciones / Scenario: Corregir el total
  test.each([{ strict: false }, { strict: true }])('corregir el total (StrictMode: $strict)', async ({ strict }) => {
    const { user, server, posts, bodies } = await open(doubtful(), { strict })
    const held = heldResponse()
    server.post = () => held.promise
    await correct(user, 'total', '181,50')
    await sign(user)
    await user.dblClick(button('Guardar'))
    await user.click(button('Guardando…'))

    expect(posts().map(({ path }) => path)).toEqual([
      '/api/documents/3f2b8c1e-0000-4000-8000-000000000002/review/corrections',
    ])
    expect(bodies()).toEqual([
      { version: 0, reviewer: 'Ana López', changes: [{ op: 'SET', path: 'total', value: '181.50' }] },
    ])

    const saved = after(doubtful(), 'Ana López', [{ op: 'SET', path: 'total', value: '181.50' }])
    saved.review.validation = { decision: 'VALID', findings: [] }
    held.release(jsonResponse(saved))
    await waitFor(() => expect(field('total')).toHaveTextContent('Corregido a mano'))
    expect(field('total')).toHaveTextContent('181,50')
    expect(screen.queryByText('1 incidencia')).toBeNull()
    expect(counter()).toBeNull()
    expect(screen.getByRole('main')).toHaveTextContent('Pendiente')
    expect(screen.getByText('Cambios guardados.')).toBeVisible()
  })

  test('un doble clic envía una sola petición aunque falle al instante', async () => {
    const { user, server, posts } = await open(doubtful())
    server.post = networkError
    await correct(user, 'total', '181,50')
    await sign(user)
    await user.dblClick(button('Guardar'))
    await screen.findByText('No se sabe si se ha guardado.')
    expect(posts()).toHaveLength(1)
  })

  // Spec: web-review / Requirement: Guardar las correcciones / Scenario: Falta el nombre
  test('falta el nombre', async () => {
    const { user, posts } = await open(doubtful())
    await correct(user, 'total', '181,50')
    await user.click(button('Guardar'))
    const name = screen.getByRole('textbox', { name: 'Tu nombre' })
    expect(posts()).toHaveLength(0)
    expect(name).toHaveFocus()
    expect(name).toBeInvalid()
    expect(name).toHaveAccessibleDescription(/^Escribe tu nombre\./)
  })

  // Spec: web-review / Requirement: Errores de validación de la API en su campo / Scenario: Error en el segundo cambio
  test('error en el segundo cambio', async () => {
    const { user, server, bodies } = await open(valid())
    server.post = () => problem('invalid-review')
    await correct(user, 'total', '190,00')
    await correct(user, 'currency', 'EUX')
    await sign(user)
    await user.click(button('Guardar'))
    // `changes[1]` es la moneda: los cambios van en el orden de los campos.
    expect(bodies()[0]?.changes).toMatchObject([{ path: 'total' }, { path: 'currency' }])
    await waitFor(() => expect(control('currency')).toHaveFocus())
    expect(control('currency')).toHaveAccessibleDescription(/^Formato no válido\. Usa 180\.00/)
    expect(control('total')).not.toBeInvalid()
    expect(counter()).toBe('2 cambios sin guardar')
  })

  // Spec: web-review / Requirement: Errores de validación de la API en su campo / Scenario: Petición rechazada entera
  test('petición rechazada entera', async () => {
    const { user, server } = await open(doubtful())
    server.post = () =>
      jsonResponse(
        { type: 'urn:docintel:problem:invalid-json', status: 400, title: 'Cuerpo no válido', detail: 'No es JSON.', instance: '/api' },
        400,
      )
    await correct(user, 'total', '181,50')
    await sign(user)
    await user.click(button('Guardar'))
    const bar = screen.getByRole('region', { name: 'Cambios sin guardar' })
    expect(await within(bar).findByText('Cuerpo no válido')).toBeVisible()
    expect(counter()).toBe('1 cambio sin guardar')
    expect(control('total')).toHaveValue('181,50')
  })
})

const conflictText =
  'Otra persona ha revisado este documento. Tus cambios siguen aquí: compruébalos y guarda otra vez.'
const uncertainText = 'No se sabe si se ha guardado.'

describe('conflicto con otra revisión', () => {
  // Spec: web-review / Requirement: Conflicto con otra revisión / Scenario: Otra persona ha borrado una línea anterior
  test('otra persona ha borrado una línea anterior', async () => {
    const { user, server, posts, bodies } = await open(doubtful())
    server.post = () => problem('version-conflict')
    await correct(user, 'total', '181,50')
    await correct(user, 'lines[1].description', 'Tuercas M6 zincadas')
    await sign(user)
    server.document = after(doubtful(), 'Luis Gil', [{ op: 'REMOVE', path: 'lines[0]' }])
    await user.click(button('Guardar'))

    expect(await screen.findByText(conflictText)).toBeVisible()
    expect(screen.getByRole('region', { name: 'Avisos de la revisión' })).toHaveFocus()
    expect(counter()).toBe('2 cambios sin guardar')
    expect(posts()).toHaveLength(1)

    await user.click(button('Guardar'))
    expect(bodies()[1]).toEqual({
      version: 1,
      reviewer: 'Ana López',
      changes: [
        { op: 'SET', path: 'total', value: '181.50' },
        { op: 'SET', path: 'lines[0].description', value: 'Tuercas M6 zincadas' },
      ],
    })
  })

  // Spec: web-review / Requirement: Conflicto con otra revisión / Scenario: El mismo campo y una línea que ya no existe
  test('el mismo campo y una línea que ya no existe', async () => {
    const { user, server, bodies } = await open(doubtful())
    server.post = () => problem('version-conflict')
    await correct(user, 'total', '181,50')
    await correct(user, 'lines[0].amount', '90,00')
    await sign(user)
    server.document = after(doubtful(), 'Luis Gil', [
      { op: 'SET', path: 'total', value: '200.00' },
      { op: 'REMOVE', path: 'lines[0]' },
    ])
    await user.click(button('Guardar'))

    const notices = await screen.findByRole('region', { name: 'Avisos de la revisión' })
    expect(control('total')).toHaveValue('181,50')
    expect(field('total')).toHaveTextContent('Sin guardar')
    expect(plain(field('total')).replace(/[⁨⁩]/g, '')).toContain('Ahora vale 200,00')
    expect(plain(notices)).toContain('Línea 1 · Importe: 90,00 · Esta línea ya no existe')

    await user.click(button('Guardar'))
    expect(bodies()[1]?.changes).toEqual([{ op: 'SET', path: 'total', value: '181.50' }])
  })

  // Spec: web-review / Requirement: Conflicto con otra revisión / Scenario: El documento ya está cerrado
  test('el documento ya está cerrado', async () => {
    const { user, server } = await open(doubtful())
    server.post = () => problem('review-closed')
    await correct(user, 'total', '181,50')
    await sign(user)
    server.document = after(doubtful(), 'Luis Gil', { type: 'APPROVAL', reason: 'Correcto' })
    await user.click(button('Guardar'))

    const notices = await screen.findByRole('region', { name: 'Avisos de la revisión' })
    expect(within(notices).getByText('Revisión cerrada')).toBeVisible()
    expect(plain(notices)).toContain('Total: 181,50')
    expect(screen.getAllByText('Aprobado')[0]).toBeVisible()
    expect(screen.queryByRole('button', { name: /^(Guardar|Aprobar|Rechazar|Corregir.*)$/ })).toBeNull()
  })

  test('si el documento actual no se puede cargar, no se pierde nada y se puede comprobar', async () => {
    const { user, server, api } = await open(doubtful())
    await correct(user, 'total', '181,50')
    await sign(user)
    api.respond(({ method }) => (method === 'POST' ? problem('version-conflict') : networkError()))
    await user.click(button('Guardar'))
    expect(await screen.findByText('No se ha podido cargar la versión actual.')).toBeVisible()
    expect(counter()).toBe('1 cambio sin guardar')

    server.document = after(doubtful(), 'Luis Gil', [{ op: 'SET', path: 'currency', value: 'EUR' }])
    api.respond(() => jsonResponse(server.document))
    await user.click(button('Comprobar'))
    expect(await screen.findByText(conflictText)).toBeVisible()
    expect(counter()).toBe('1 cambio sin guardar')
  })
})

function expectSavedOnce() {
  expect(counter()).toBeNull()
  const descriptions = [...document.querySelectorAll('[data-field$=".description"]')].map(plain)
  expect(descriptions.filter((text) => text.includes('Portes'))).toHaveLength(1)
  expect(document.querySelector('[data-slot=new-entry]')).toBeNull()
  expect(screen.queryByText(conflictText)).toBeNull()
  expect(document.body).not.toHaveTextContent('Esta línea ya no existe')
}

describe('respuesta perdida al guardar', () => {
  const ownChanges: Change[] = [
    { op: 'SET', path: 'total', value: '181.50' },
    { op: 'REMOVE', path: 'lines[0]' },
    { op: 'ADD', path: 'lines' },
    { op: 'SET', path: 'lines[1].description', value: 'Portes' },
    { op: 'SET', path: 'lines[1].amount', value: '10' },
  ]
  const saved = () => after(doubtful(), 'Ana López', ownChanges)

  /** Guarda el borrador de los escenarios y pierde la respuesta. */
  async function lose() {
    const page = await open(doubtful())
    const { user, server, bodies } = page
    await correct(user, 'total', '181,50')
    await user.click(button('Borrar Línea 1'))
    await addLine(user, { Descripción: 'Portes', Importe: '10' })
    await sign(user)
    server.post = networkError
    await user.click(button('Guardar'))
    expect(await screen.findByText(uncertainText)).toBeVisible()
    expect(counter()).toBe('3 cambios sin guardar')
    expect(bodies()[0]?.changes).toEqual(ownChanges)
    return page
  }


  // Spec: web-review / Requirement: Respuesta perdida al guardar / Scenario: La corrección sí se había guardado
  test('la corrección sí se había guardado', async () => {
    const { user, server, posts } = await lose()
    server.document = saved()
    await user.click(button('Comprobar'))
    await waitFor(() => expect(field('total')).toHaveTextContent('Corregido a mano'))
    expectSavedOnce()
    expect(screen.queryByText(uncertainText)).toBeNull()
    expect(posts()).toHaveLength(1)
  })

  // Spec: web-review / Requirement: Respuesta perdida al guardar / Scenario: Se guarda otra vez sin comprobar
  test('se guarda otra vez sin comprobar', async () => {
    const { user, server } = await lose()
    server.document = after(saved(), 'Luis Gil', [{ op: 'SET', path: 'currency', value: 'EUR' }])
    server.post = () => problem('version-conflict')
    await user.click(button('Guardar'))
    await waitFor(() => expect(within(field('currency')).getByText('EUR')).toBeVisible())
    expectSavedOnce()
  })

  // Spec: web-review / Requirement: Respuesta perdida al guardar / Scenario: No se había guardado
  test('no se había guardado', async () => {
    const { user, posts } = await lose()
    await user.click(button('Comprobar'))
    expect(await screen.findByText(/De momento no se ha guardado/)).toBeVisible()
    expect(counter()).toBe('3 cambios sin guardar')
    await user.click(button('Guardar'))
    await waitFor(() => expect(posts()).toHaveLength(2))
    expect(posts()[1]?.body).toBe(posts()[0]?.body)
  })

  // Spec: web-review / Requirement: Respuesta perdida al guardar / Scenario: Seguir editando antes de comprobar
  test('seguir editando antes de comprobar', async () => {
    const { user, server, bodies } = await lose()
    await type(user, screen.getByRole('textbox', { name: 'Línea nueva 1 · Importe' }), '12')
    await correct(user, 'currency', 'EUR')
    server.document = saved()
    await user.click(button('Comprobar'))
    await waitFor(() => expect(counter()).toBe('2 cambios sin guardar'))
    expect(screen.queryByText(conflictText)).toBeNull()
    await user.click(button('Guardar'))
    expect(bodies()[1]).toEqual({
      version: 1,
      reviewer: 'Ana López',
      changes: [
        { op: 'SET', path: 'currency', value: 'EUR' },
        { op: 'SET', path: 'lines[1].amount', value: '12' },
      ],
    })
  })

  // Spec: web-review / Requirement: Respuesta perdida al guardar / Scenario: Deshacer antes de comprobar algo que sí se guardó
  test.each([
    { language: 'es', message: 'Tu corrección anterior sí se guardó.', check: 'Comprobar' },
    { language: 'en', message: 'Your earlier correction was saved.', check: 'Check' },
  ])('deshacer antes de comprobar algo que sí se guardó ($language)', async ({ language, message, check }) => {
    const { user, server } = await lose()
    await user.click(button('Deshacer Total'))
    await user.click(button('Deshacer el borrado de Línea 1'))
    await correct(user, 'lines[0].description', 'Tornillos M8')
    if (language === 'en') {
      await user.click(button('EN, English'))
      await screen.findByRole('button', { name: 'Check' })
    }
    server.document = saved()
    await user.click(button(check))

    expect(await screen.findByText(message)).toBeVisible()
    const notices = document.querySelector('[data-slot=review-notices]')
    expect(notices).not.toHaveTextContent(/Otra persona|Someone else/)
    expect(field('total')).toHaveTextContent(language === 'es' ? '181,50' : '181.50')
    expect(notices).toHaveTextContent('Tornillos M8')
    expect(notices).toHaveTextContent(language === 'es' ? 'Esta línea ya no existe' : 'This line no longer exists')
    expect(document.querySelector('[data-slot=draft-bar]')).toBeNull()
  })

  test('se reconoce un texto que se envió convertido', async () => {
    const document = doubtful()
    Object.assign(nodeAt(document, 'issuer.address') as object, { value: 'C/ Mayor 1\n28001 Madrid' })
    const message = 'La cita no aparece en la página.'
    document.review.validation = {
      decision: 'NEEDS_REVIEW',
      findings: [{ code: 'SIN_RESPALDO', severity: 'ERROR', path: 'issuer.address', message }],
    }
    const { user, server } = await open(document)
    server.post = networkError
    await user.click(button(/Confirmar valor/, field('issuer.address')))
    await sign(user)
    await user.click(button('Guardar'))
    const value = 'C/ Mayor 1 28001 Madrid'
    server.document = after(document, 'Ana López', [{ op: 'SET', path: 'issuer.address', value }])
    await user.click(await screen.findByRole('button', { name: 'Comprobar' }))

    await waitFor(() => expect(field('issuer.address')).toHaveTextContent('Corregido a mano'))
    expect(counter()).toBeNull()
    expect(screen.queryByText(conflictText)).toBeNull()
  })

  // Spec: web-review / Requirement: Respuesta perdida al guardar / Scenario: La versión siguiente es de otra persona
  test('la versión siguiente es de otra persona', async () => {
    const { user, server } = await open(doubtful())
    server.post = networkError
    await correct(user, 'total', '181,50')
    await sign(user)
    await user.click(button('Guardar'))
    server.document = after(doubtful(), 'Luis Gil', [{ op: 'SET', path: 'total', value: '200.00' }])
    await user.click(await screen.findByRole('button', { name: 'Comprobar' }))

    expect(await screen.findByText(conflictText)).toBeVisible()
    expect(control('total')).toHaveValue('181,50')
    expect(field('total')).toHaveTextContent('Sin guardar')
    expect(plain(field('total')).replace(/[⁨⁩]/g, '')).toContain('Ahora vale 200,00')
  })
})

describe('respuesta perdida al cerrar la revisión', () => {
  // Spec: web-review / Requirement: Respuesta perdida al cerrar la revisión / Scenario: La aprobación sí se había guardado
  test.each(['Comprobar', 'Aprobar'])('la aprobación sí se había guardado, y se pulsa «%s»', async (next) => {
    const { user, server } = await open(valid())
    server.post = networkError
    await sign(user)
    await user.click(button('Aprobar'))
    await user.click(button('Aprobar', dialog()))
    expect(await within(dialog()).findByText(uncertainText)).toBeVisible()

    server.document = after(valid(), 'Ana López', { type: 'APPROVAL' })
    server.post = () => problem('review-closed')
    await user.click(button(next, dialog()))

    await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())
    expect(screen.getByRole('region', { name: 'Aprobado' })).toHaveTextContent('Ana López')
    expect(screen.queryByText('Revisión cerrada')).toBeNull()
    expect(screen.queryByText(conflictText)).toBeNull()
  })

  // Spec: web-review / Requirement: Respuesta perdida al cerrar la revisión / Scenario: El rechazo no se había guardado
  test('el rechazo no se había guardado', async () => {
    const { user, server, bodies } = await open(valid())
    server.post = () =>
      new Response('<html>502 Bad Gateway</html>', { status: 502, headers: { 'Content-Type': 'text/html' } })
    await sign(user)
    await user.click(button('Rechazar'))
    await user.type(within(dialog()).getByRole('textbox', { name: 'Motivo' }), 'Duplicada')
    await user.click(button('Rechazar', dialog()))
    await user.click(await within(dialog()).findByRole('button', { name: 'Comprobar' }))

    expect(await within(dialog()).findByText(/De momento no se ha guardado/)).toBeVisible()
    expect(within(dialog()).getByRole('textbox', { name: 'Motivo' })).toHaveValue('Duplicada')
    await user.click(button('Rechazar', dialog()))
    await waitFor(() => expect(bodies()).toHaveLength(2))
    expect(bodies()[1]).toEqual({ version: 0, reviewer: 'Ana López', reason: 'Duplicada' })
  })
})

/** Dos pulsaciones sin `detail`, como las del teclado, antes de que la pantalla cambie. */
const pressTwice = (target: HTMLElement) =>
  act(async () => {
    target.click()
    target.click()
  })

describe('envíos', () => {
  test('guardar cancela la carga en curso del documento', async () => {
    const { user, api, posts } = await open(doubtful())
    await correct(user, 'total', '181,50')
    await sign(user)
    api.respond(() => heldResponse().promise)
    await user.click(button('EN, English'))
    const load = api.requests.at(-1)
    expect(load).toMatchObject({ method: 'GET', signal: { aborted: false } })

    await user.click(button('Save'))
    await waitFor(() => expect(posts()).toHaveLength(1))
    expect(load?.signal?.aborted).toBe(true)
  })

  test('con un envío en curso no sale otro', async () => {
    const { user, server, posts } = await open(valid())
    server.post = () => heldResponse().promise
    await sign(user)
    await user.click(button('Aprobar'))
    await pressTwice(button('Aprobar', dialog()))
    expect(posts()).toHaveLength(1)
  })

  test('con un guardado en curso no sale otro', async () => {
    const { user, server, posts } = await open(doubtful())
    server.post = () => heldResponse().promise
    await correct(user, 'total', '181,50')
    await sign(user)
    await pressTwice(button('Guardar'))
    expect(posts()).toHaveLength(1)
  })

  test.each([
    { name: '422', first: 'invalid-review' },
    { name: '409 sin versión nueva', first: 'version-conflict' },
  ])('una corrección que la API no guardó no se reconoce después como propia ($name)', async ({ first }) => {
    const { user, server, posts } = await open(doubtful())
    server.post = () => problem(first)
    await correct(user, 'total', '181,50')
    await sign(user)
    await user.click(button('Guardar'))
    await waitFor(() => expect(button('Guardar')).toBeEnabled())
    expect(posts()).toHaveLength(1)

    await user.click(button('Deshacer Total'))
    await correct(user, 'currency', 'EUR')
    // Otra persona con el mismo nombre hace justo la corrección que se rechazó.
    server.document = after(doubtful(), 'Ana López', [{ op: 'SET', path: 'total', value: '181.50' }])
    server.post = () => problem('version-conflict')
    await user.click(button('Guardar'))

    expect(await screen.findByText(conflictText)).toBeVisible()
    expect(screen.queryByText('Tu corrección anterior sí se guardó.')).toBeNull()
  })
})

const isUnloadBlocked = () => !fireEvent(window, createEvent('beforeunload', window, { cancelable: true }))

const listLink = () => screen.getByRole('navigation', { name: 'Principal' }).querySelector('a[href="/documents"]') as HTMLElement

describe('aviso antes de perder el borrador', () => {
  // Spec: web-review / Requirement: Aviso antes de perder el borrador / Scenario: Salir con cambios
  test('salir con cambios', async () => {
    const { user } = await open(doubtful())
    expect(isUnloadBlocked()).toBe(false)
    await correct(user, 'total', '181,50')
    expect(isUnloadBlocked()).toBe(true)

    await user.click(listLink())
    await user.click(button('Seguir aquí', dialog()))
    expect(currentUrl()).toContain('/documents/3f2b8c1e')
    expect(counter()).toBe('1 cambio sin guardar')

    await user.click(listLink())
    await user.click(button('Salir sin guardar', dialog()))
    expect(await screen.findByRole('heading', { level: 1, name: 'Documentos' })).toBeVisible()
    expect(isUnloadBlocked()).toBe(false)
  })

  // Spec: web-review / Requirement: Aviso antes de perder el borrador / Scenario: Salir con cambios
  test('sin cambios no pregunta', async () => {
    const { user } = await open(doubtful())
    await correct(user, 'total', '180,00')
    await user.click(listLink())
    expect(await screen.findByRole('heading', { level: 1, name: 'Documentos' })).toBeVisible()
  })

  // Spec: web-review / Requirement: Aviso antes de perder el borrador / Scenario: Cambiar de idioma con un borrador
  test('cambiar de idioma con un borrador', async () => {
    const { user, server, posts, bodies } = await open(doubtful())
    server.post = networkError
    await sign(user)
    await correct(user, 'total', '1234,50')
    await correct(user, 'taxableBase', '1.234')
    await user.click(button('EN, English'))

    expect(control('total')).toHaveValue('1234.50')
    expect(control('taxableBase')).toHaveValue('1.234')
    expect(field('total')).toHaveTextContent('Unsaved')
    expect(field('taxableBase')).toHaveTextContent('Unsaved')
    expect(control('taxableBase')).toHaveAccessibleDescription(
      'Type it again: 1234 or 1.234. It was unclear in the other language.',
    )
    await user.click(button('Save'))
    expect(posts()).toHaveLength(0)

    await correct(user, 'taxableBase', '1234')
    await user.click(button('Save'))
    expect(bodies()[0]?.changes).toEqual([
      { op: 'SET', path: 'taxableBase', value: '1234' },
      { op: 'SET', path: 'total', value: '1234.50' },
    ])
  })
})

describe('aprobar', () => {
  // Spec: web-review / Requirement: Aprobar / Scenario: Aprobar con errores
  test('aprobar con errores', async () => {
    const { user, server, posts, bodies } = await open(doubtful())
    const reason = 'El papel está mal sumado'
    server.post = () => jsonResponse(after(doubtful(), 'Ana López', { type: 'APPROVAL', reason }))
    await sign(user)
    await user.click(button('Aprobar'))
    expect(dialog()).toHaveTextContent('No se puede deshacer.')
    expect(dialog()).toHaveTextContent('El total (180,00) no coincide con base + IVA − IRPF (181,50).')

    await user.click(button('Aprobar', dialog()))
    const input = within(dialog()).getByRole('textbox', { name: 'Motivo' })
    expect(posts()).toHaveLength(0)
    expect(input).toHaveFocus()
    expect(input).toHaveAccessibleDescription('Escribe el motivo.')

    await user.type(input, reason)
    await user.dblClick(button('Aprobar', dialog()))
    expect(posts().map(({ path }) => path)).toEqual([
      '/api/documents/3f2b8c1e-0000-4000-8000-000000000002/review/approval',
    ])
    expect(bodies()).toEqual([{ version: 0, reviewer: 'Ana López', reason }])
    expect(await screen.findByRole('region', { name: 'Aprobado' })).toHaveTextContent(reason)
  })

  // Spec: web-review / Requirement: Aprobar / Scenario: Aprobar sin errores
  test('aprobar sin errores', async () => {
    const { user, server, posts, bodies } = await open(valid())
    server.post = () => jsonResponse(after(valid(), 'Ana López', { type: 'APPROVAL' }))
    await sign(user)
    await user.click(button('Aprobar'))
    await user.click(button('Cancelar', dialog()))
    expect(posts()).toHaveLength(0)
    await waitFor(() => expect(button('Aprobar')).toHaveFocus())

    await user.click(button('Aprobar'))
    await user.click(button('Aprobar', dialog()))
    expect(await screen.findByRole('region', { name: 'Aprobado' })).toBeVisible()
    expect(bodies()).toEqual([{ version: 0, reviewer: 'Ana López' }])
  })

  // Spec: web-review / Requirement: Aprobar / Scenario: Con cambios sin guardar
  test('con cambios sin guardar', async () => {
    const { user } = await open(doubtful())
    await correct(user, 'total', '181,50')
    for (const name of ['Aprobar', 'Rechazar']) {
      await user.click(button(name))
      expect(screen.queryByRole('alertdialog')).toBeNull()
      expect(button(name)).toHaveAccessibleDescription(
        'Guarda o descarta los cambios antes de cerrar la revisión.',
      )
    }
    expect(screen.getByText('Guarda o descarta los cambios antes de cerrar la revisión.')).toBeVisible()
  })

  // Spec: web-review / Requirement: Cerrar solo la versión que se ha visto / Scenario: Versión nueva con el diálogo abierto
  test('versión nueva con el diálogo abierto', async () => {
    const { user, api, posts, bodies } = await open(doubtful())
    await sign(user)
    const held = heldResponse()
    api.respond(() => held.promise)
    await user.click(button('EN, English'))
    await user.click(button('Approve'))
    await user.type(within(dialog()).getByRole('textbox', { name: 'Reason' }), 'Checked')
    const next = after(doubtful(), 'Luis Gil', [{ op: 'SET', path: 'total', value: '200.00' }])
    await act(async () => held.release(jsonResponse(next)))

    expect(
      await screen.findByText('The document changed while you were deciding. Check it before closing the review.'),
    ).toBeVisible()
    await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())
    expect(posts()).toHaveLength(0)

    api.respond(networkError)
    await user.click(button('Approve'))
    expect(within(dialog()).getByRole('textbox', { name: 'Reason' })).toHaveValue('Checked')
    await user.click(button('Approve', dialog()))
    expect(bodies()).toEqual([{ version: 1, reviewer: 'Ana López', reason: 'Checked' }])
  })
})

const comeBack = async () => {
  const visibility = vi.spyOn(document, 'visibilityState', 'get')
  for (const state of ['hidden', 'visible'] as const) {
    visibility.mockReturnValue(state)
    fireEvent(window, new Event('visibilitychange'))
  }
  await act(() => new Promise((resolve) => setTimeout(resolve, 20)))
}

describe('peticiones sin Internet y sin repeticiones', () => {
  // Spec: web-review / Requirement: Peticiones sin Internet y sin repeticiones / Scenario: Navegador sin conexión
  test('navegador sin conexión', async () => {
    vi.spyOn(navigator, 'onLine', 'get').mockReturnValue(false)
    const { user, api, server } = await open(valid())
    server.post = () =>
      jsonResponse(
        { type: 'urn:docintel:problem:internal-error', status: 500, title: 'Error interno', detail: 'Ha fallado.', instance: '/api' },
        500,
      )
    await sign(user)
    await user.click(button('Aprobar'))
    vi.useFakeTimers({ shouldAdvanceTime: true })
    try {
      fireEvent.click(button('Aprobar', dialog()))
      await act(() => vi.advanceTimersByTimeAsync(60_000))
    } finally {
      vi.useRealTimers()
    }
    expect(within(dialog()).getByText(uncertainText)).toBeVisible()
    const path = '/api/documents/3f2b8c1e-0000-4000-8000-000000000001'
    expect(api.requests.map((request) => `${request.method} ${request.path}`)).toEqual([
      `GET ${path}`,
      `POST ${path}/review/approval`,
    ])
  })

  // Spec: web-review / Requirement: Peticiones sin Internet y sin repeticiones / Scenario: Volver a la ventana
  test('volver a la ventana', async () => {
    const detail = await open(valid())
    await comeBack()
    expect(detail.api.requests).toHaveLength(1)
    detail.unmount()

    const api = fakeApi(() => jsonResponse(contractJson('list.json')))
    renderApp('/documents')
    await waitFor(() => expect(api.requests).toHaveLength(1))
    await screen.findAllByRole('link', { name: /pdf/ })
    await comeBack()
    expect(api.requests).toHaveLength(2)
  })
})

describe('rechazar', () => {
  // Spec: web-review / Requirement: Rechazar / Scenario: Rechazar una factura válida
  test('rechazar una factura válida', async () => {
    const { user, server, posts, bodies } = await open(valid())
    const reason = 'Factura de otra empresa'
    server.post = () => jsonResponse(after(valid(), 'Ana López', { type: 'REJECTION', reason }))
    await sign(user)
    await user.click(button('Rechazar'))
    expect(dialog()).toHaveTextContent('No se puede deshacer.')
    const input = within(dialog()).getByRole('textbox', { name: 'Motivo' })
    await user.type(input, '   ')
    await user.click(button('Rechazar', dialog()))
    expect(posts()).toHaveLength(0)
    expect(input).toHaveAccessibleDescription('Escribe el motivo.')

    await type(user, input, reason)
    await user.dblClick(button('Rechazar', dialog()))
    expect(await screen.findByRole('region', { name: 'Rechazado' })).toHaveTextContent(reason)
    expect(posts().map(({ path }) => path)).toEqual([
      '/api/documents/3f2b8c1e-0000-4000-8000-000000000001/review/rejection',
    ])
    expect(bodies()).toEqual([{ version: 0, reviewer: 'Ana López', reason }])
  })

  // Spec: web-review / Requirement: Rechazar / Scenario: Conflicto al rechazar
  test('conflicto al rechazar', async () => {
    const { user, server, posts, bodies } = await open(valid())
    server.post = () => problem('version-conflict')
    await sign(user)
    await user.click(button('Rechazar'))
    await user.type(within(dialog()).getByRole('textbox', { name: 'Motivo' }), 'Duplicada')
    server.document = after(valid(), 'Luis Gil', [{ op: 'SET', path: 'currency', value: 'EUR' }])
    await user.click(button('Rechazar', dialog()))

    expect(
      await screen.findByText('El documento ha cambiado mientras decidías. Compruébalo antes de cerrar la revisión.'),
    ).toBeVisible()
    await waitFor(() => expect(screen.queryByRole('alertdialog')).toBeNull())
    await waitFor(() => expect(screen.getByRole('region', { name: 'Avisos de la revisión' })).toHaveFocus())
    expect(within(field('currency')).getByText('EUR')).toBeVisible()
    expect(posts()).toHaveLength(1)

    await user.click(button('Rechazar'))
    expect(within(dialog()).getByRole('textbox', { name: 'Motivo' })).toHaveValue('Duplicada')
    await user.click(button('Rechazar', dialog()))
    expect(bodies()[1]).toEqual({ version: 1, reviewer: 'Ana López', reason: 'Duplicada' })
  })

  test('si otra persona cierra la revisión antes, se ve el motivo escrito para copiarlo', async () => {
    const { user, server, posts } = await open(valid())
    server.post = () => problem('review-closed')
    await sign(user)
    await user.click(button('Rechazar'))
    await user.type(within(dialog()).getByRole('textbox', { name: 'Motivo' }), 'Duplicada')
    server.document = after(valid(), 'Luis Gil', { type: 'APPROVAL' })
    await user.click(button('Rechazar', dialog()))

    const notices = await screen.findByText('Revisión cerrada')
    expect(notices.closest('section')).toHaveTextContent('Motivo: Duplicada')
    expect(screen.getByRole('region', { name: 'Aprobado' })).toHaveTextContent('Luis Gil')
    expect(posts()).toHaveLength(1)
  })
})

// Spec: web-review / Requirement: Documento sin extracción / Scenario: Los tres casos
test.each(['unsupported.json', 'ambiguous.json', 'no-text.json'])('sin extracción: %s', async (file) => {
  const document = contractJson<ReviewDocument>(file)
  await open(document)
  expect(button('Rechazar')).toBeEnabled()
  expect(screen.queryByRole('button', { name: /^(Aprobar|Guardar|Corregir.*)$/ })).toBeNull()
  const { classification } = document
  expect(screen.getByRole('main')).toHaveTextContent(classification?.reason ?? 'El PDF no tiene texto que leer')
  expect(classification === null).toBe(file === 'no-text.json')
  expect(screen.getByText(/No hay datos que corregir ni aprobar/)).toBeVisible()
})

// Spec: web-review / Requirement: Documento cerrado / Scenario: Factura aprobada
test('documento cerrado', async () => {
  await open(contractJson<ReviewDocument>('invoice-reviewed.json'))
  const closed = screen.getByRole('region', { name: 'Aprobado' })
  expect(closed).toHaveTextContent('Ana López')
  expect(closed).toHaveTextContent('El papel está mal sumado')
  expect(closed.querySelector('time')).toHaveAttribute('datetime', '2026-12-09T09:30:00.123456Z')
  expect(
    screen.queryByRole('button', { name: /^(Corregir|Aprobar|Rechazar|Borrar|Añadir|Confirmar valor|Guardar)/ }),
  ).toBeNull()
  expect(screen.queryByRole('textbox')).toBeNull()
})

const remember = () => screen.getByRole('checkbox', { name: 'Recordar mi nombre en este navegador' })

// Spec: web-review / Requirement: Nombre de quien revisa / Scenario: Recordar y olvidar
test('recordar y olvidar el nombre', async () => {
  const first = await open(doubtful())
  const { user, server } = first
  server.post = () => jsonResponse(after(doubtful(), 'Ana López', [{ op: 'SET', path: 'total', value: '181.50' }]))
  await correct(user, 'total', '181,50')
  await sign(user)
  await user.click(button('Guardar'))
  await screen.findByText('Cambios guardados.')
  expect(localStorage.getItem('docintel.reviewer')).toBeNull()
  await user.click(remember())
  expect(localStorage.getItem('docintel.reviewer')).toBe('Ana López')
  first.unmount()

  const second = await open(doubtful())
  expect(screen.getByRole('textbox', { name: 'Tu nombre' })).toHaveValue('Ana López')
  expect(remember()).toBeChecked()
  await second.user.click(remember())
  expect(localStorage.getItem('docintel.reviewer')).toBeNull()
})
