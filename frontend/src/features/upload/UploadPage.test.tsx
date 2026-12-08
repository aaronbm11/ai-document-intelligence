import { act, fireEvent, screen, waitFor, within } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, test, vi } from 'vitest'
import type { SavedDocument } from '@/api/schemas'
import { contractJson, contractText } from '@/test/contract'
import { fakeApi, heldStream, jsonResponse, type RecordedRequest, streamResponse } from '@/test/fakeApi'
import { currentUrl, renderApp } from '@/test/renderApp'

// pdf.js necesita un navegador: aquí la hoja es siempre la silueta, y lo demás no depende de ella.
vi.mock('@/pdf/usePdf', () => ({ usePdf: () => ({ status: 'failed' }) }))

beforeEach(() => {
  Element.prototype.scrollIntoView = vi.fn()
})

afterEach(() => {
  vi.useRealTimers()
})

function pdfFile(name: string, size = 18_432, options: FilePropertyBag = { type: 'application/pdf' }): File {
  const bytes = new Uint8Array(size)
  bytes.set(new TextEncoder().encode('%PDF-'))
  return new File([bytes], name, options)
}

const uploads = (requests: RecordedRequest[]) => requests.filter(({ method }) => method === 'POST')
const fileInput = () => document.querySelector<HTMLInputElement>('input[type=file]') as HTMLInputElement
const processButton = () => screen.findByRole('button', { name: 'Procesar documento' })
const stepLines = () =>
  within(screen.getByRole('list', { name: 'Pasos del procesado' }))
    .queryAllByRole('listitem')
    .map((line) => line as HTMLElement)
const result = () => screen.findByRole('region', { name: (_, element) => element.matches('[data-slot=result]') })
const plain = (element: Element) => element.textContent.replace(/[  ]/g, ' ')
const header = () => within(screen.getByRole('banner'))
const clock = () => document.querySelector('[data-slot=clock]')
const announcer = () => screen.getByRole('status')

/** Los eventos de un flujo del contrato, cada uno con su línea en blanco. */
const eventsOf = (file: string) =>
  contractText(file)
    .trimEnd()
    .split('\n\n')
    .map((event) => `${event}\n\n`)

/** Abre la subida, elige un PDF y lo envía. */
async function process(path = '/') {
  const app = renderApp(path)
  await app.user.upload(fileInput(), pdfFile('factura.pdf'))
  await app.user.click(await processButton())
  return app
}

/** Deja que React pinte lo que acaba de llegar por el flujo. */
const flush = () => act(async () => void (await new Promise((resolve) => setTimeout(resolve, 0))))

/** Envía un PDF y después controla el reloj. `performance.now()` empieza en 0 con el clic. */
async function processWithClock() {
  const stream = heldStream()
  fakeApi(() => stream.response)
  const { user } = renderApp('/')
  await user.upload(fileInput(), pdfFile('factura.pdf'))
  const button = await processButton()
  vi.useFakeTimers({ toFake: ['performance', 'setInterval', 'clearInterval', 'setTimeout', 'clearTimeout'] })
  act(() => button.click())
  return {
    ...stream,
    wait: (millis: number) => act(() => vi.advanceTimersByTimeAsync(millis)),
  }
}

/** Envía un PDF, con una lista que se puede abrir mientras tanto. */
async function processWithList() {
  const stream = heldStream()
  const signals: (AbortSignal | null | undefined)[] = []
  const api = fakeApi(({ method }) => (method === 'POST' ? stream.response : jsonResponse(contractJson('list.json'))))
  const inner = globalThis.fetch
  vi.stubGlobal('fetch', (input: string, init: RequestInit) => {
    if (init.method === 'POST') {
      signals.push(init.signal)
    }
    return inner(input, init)
  })
  const { user } = await process()
  return { stream, api, user, signals }
}

describe('elegir un PDF', () => {
  // Spec: web-upload / Requirement: Elegir un PDF / Scenario: Elegir y procesar
  test('elegir y procesar', async () => {
    const api = fakeApi(() => streamResponse(contractText('stream-invoice.txt')))
    const { user } = renderApp('/')
    const file = pdfFile('factura.pdf')

    await user.upload(fileInput(), file)

    const button = await processButton()
    expect(screen.getByText('factura.pdf')).toBeVisible()
    expect(screen.getByText(/18 KB/)).toBeVisible()
    expect(api.requests).toEqual([])
    // Una pulsación de más en el diálogo del sistema no debe enviar nada.
    expect(button).not.toHaveFocus()

    await user.click(button)

    await result()
    expect(api.requests).toHaveLength(1)
    const [request] = api.requests
    expect(request).toMatchObject({ method: 'POST', path: '/api/documents' })
    expect(request?.headers.get('Accept')).toBe('text/event-stream')
    expect(request?.headers.get('Accept-Language')).toBe('es')
    expect(request?.body).toBeInstanceOf(FormData)
    const parts = Array.from(request?.body as FormData)
    expect(parts).toEqual([['file', expect.objectContaining({ name: 'factura.pdf', size: file.size })]])
  })

  // Spec: web-upload / Requirement: Elegir un PDF / Scenario: Varios ficheros
  test('varios ficheros', async () => {
    const api = fakeApi()
    renderApp('/')

    fireEvent.drop(screen.getByText('Arrastra aquí un PDF'), {
      dataTransfer: { files: [pdfFile('a.pdf'), pdfFile('b.pdf')] },
    })

    expect(await screen.findByText('Sube los PDF de uno en uno.')).toBeVisible()
    expect(screen.queryByText(/[ab]\.pdf/)).toBeNull()
    expect(screen.queryByRole('button', { name: 'Procesar documento' })).toBeNull()
    expect(api.requests).toEqual([])
  })

  test('soltar un PDF lo elige, sin enviarlo', async () => {
    const api = fakeApi()
    renderApp('/')

    fireEvent.drop(screen.getByText('Arrastra aquí un PDF'), { dataTransfer: { files: [pdfFile('factura.pdf')] } })

    expect(await processButton()).toBeEnabled()
    expect(api.requests).toEqual([])
  })
})

// Spec: web-upload / Requirement: Comprobación previa del fichero / Scenario: Ficheros no válidos
test.each([
  {
    file: () => new File(['PK\u0003\u0004'], 'factura.pdf', { type: 'application/pdf' }),
    message: 'Este fichero no es un PDF.',
  },
  { file: () => new File([], 'vacio.pdf', { type: 'application/pdf' }), message: 'Este fichero no es un PDF.' },
  { file: () => pdfFile('grande.pdf', 10_485_761), message: 'El PDF supera los 10 MB.' },
])('fichero no válido: $message', async ({ file, message }) => {
  const api = fakeApi()
  const { user } = renderApp('/')

  await user.upload(fileInput(), file())

  expect(await screen.findByText(message)).toBeVisible()
  expect(screen.queryByRole('button', { name: 'Procesar documento' })).toBeNull()
  expect(api.requests).toEqual([])
})

// Spec: web-upload / Requirement: Comprobación previa del fichero / Scenario: Ficheros en el límite
test.each([
  { name: 'limite.pdf', file: () => pdfFile('limite.pdf', 10_485_760) },
  { name: 'escaneo', file: () => pdfFile('escaneo', 100, {}) },
])('fichero en el límite: $name', async ({ file }) => {
  fakeApi()
  const { user } = renderApp('/')

  await user.upload(fileInput(), file())

  expect(await processButton()).toBeEnabled()
})

// Spec: web-upload / Requirement: Aviso de coste / Scenario: Aviso visible en los dos idiomas
test('aviso de coste visible en los dos idiomas', async () => {
  fakeApi()
  const { user } = renderApp('/')
  const es = 'Un documento nuevo usa la API de Claude y cuesta dinero.'
  const en = 'A new document uses the Claude API and costs money.'

  expect(screen.getByText(es)).toBeVisible()
  await user.click(screen.getByRole('button', { name: 'English (EN)' }))
  expect(screen.getByText(en)).toBeVisible()
  await user.upload(fileInput(), pdfFile('factura.pdf'))
  await screen.findByRole('button', { name: 'Process document' })
  expect(screen.getByText(en)).toBeVisible()
  await user.click(screen.getByRole('button', { name: 'Español (ES)' }))
  expect(screen.getByText(es)).toBeVisible()
})

// Spec: web-upload / Requirement: Un clic, una sola petición / Scenario: Doble pulsación en los tres botones
test('doble pulsación en los tres botones', async () => {
  const cut = eventsOf('stream-invoice.txt').slice(0, 2).join('')
  const replies = [contractText('stream-timeout.txt'), cut, contractText('stream-invoice.txt')]
  const api = fakeApi(() => streamResponse(replies[api.requests.length - 1] ?? ''))
  const { user } = renderApp('/', { strict: true })
  await user.upload(fileInput(), pdfFile('factura.pdf'))

  for (const [index, name] of ['Procesar documento', 'Reintentar', 'Volver a enviar'].entries()) {
    const button = await screen.findByRole('button', { name })
    // Las dos pulsaciones llegan al mismo botón antes de que React vuelva a pintar.
    act(() => {
      button.click()
      button.click()
    })
    await result()
    expect(uploads(api.requests)).toHaveLength(index + 1)
  }
  expect(await result()).toHaveTextContent('Datos coherentes')
})

test('un doble clic es una sola petición aunque la primera falle al instante', async () => {
  const api = fakeApi(() => new Response('', { status: 502 }))
  const { user } = await process()
  const retry = await screen.findByRole('button', { name: 'Reintentar' })
  expect(uploads(api.requests)).toHaveLength(1)

  await user.click(retry)
  // La segunda pulsación llega cuando el primer reintento ya ha fallado, y el botón es otro en el mismo sitio.
  await waitFor(() => expect(screen.getByRole('button', { name: 'Reintentar' })).not.toBe(retry))
  fireEvent.click(screen.getByRole('button', { name: 'Reintentar' }), { detail: 2 })
  await flush()

  expect(uploads(api.requests)).toHaveLength(2)
})

describe('pasos reales en el tique', () => {
  // Spec: web-upload / Requirement: Pasos reales en el tique / Scenario: Factura paso a paso
  test('factura paso a paso', async () => {
    const stream = heldStream()
    fakeApi(() => stream.response)
    await process()
    expect(stepLines()).toHaveLength(0)
    expect(document.body).not.toHaveTextContent('%')

    const expected = [
      ['Leyendo el PDF'],
      ['Decidiendo qué documento es', 'claude-haiku-5-5'],
      ['Extrayendo los datos', 'Factura', 'claude-opus-5-5'],
      ['Comprobando sumas, fechas y citas'],
    ]
    for (const [index, event] of eventsOf('stream-invoice.txt').slice(0, 4).entries()) {
      stream.send(event)
      await waitFor(() => expect(stepLines()).toHaveLength(index + 1))
      stepLines().forEach((line, position) => {
        expected[position]?.forEach((text) => expect(line).toHaveTextContent(text))
        expect(line.getAttribute('aria-current')).toBe(position === index ? 'step' : null)
      })
      expect(stepLines().at(-1)).toHaveTextContent('En curso')
      expect(document.body).not.toHaveTextContent('%')
    }
  })

  // Spec: web-upload / Requirement: Pasos reales en el tique / Scenario: OCR y modelo desconocido
  test('OCR y modelo desconocido', async () => {
    const stream = heldStream()
    fakeApi(() => stream.response)
    await process()

    stream.sendEvent('step', { step: 'OCR', page: 1, pageCount: 3 })
    await waitFor(() => expect(stepLines()[0]).toHaveTextContent('Reconociendo texto · página 1 de 3'))
    stream.sendEvent('step', { step: 'OCR', page: 2, pageCount: 3 })
    await waitFor(() => expect(stepLines()[0]).toHaveTextContent('Reconociendo texto · página 2 de 3'))
    expect(stepLines()).toHaveLength(1)

    stream.sendEvent('step', { step: 'CLASSIFICATION', provider: null, model: null })
    await waitFor(() => expect(stepLines()).toHaveLength(2))
    expect(stepLines()[1]).toHaveTextContent('Modelo no indicado')
  })
})

describe('con un reloj controlado', () => {
  // Spec: web-upload / Requirement: Tiempo transcurrido / Scenario: Contadores
  test('contadores', async () => {
    const { send, wait } = await processWithClock()
    const [reading, classification, , , saved] = eventsOf('stream-invoice.txt')

    await wait(1000)
    send(reading ?? '')
    await wait(200)
    send(classification ?? '')
    await wait(3000)
    expect(stepLines()[1]).toHaveTextContent('3 s')
    expect(clock()).toHaveTextContent('00:04')
    await wait(500)
    send(saved ?? '')
    await wait(10_000)

    expect(stepLines()[0]).toHaveTextContent('0,2 s')
    expect(stepLines()[1]).toHaveTextContent('3,5 s')
    expect(clock()).toHaveTextContent('00:04')
  })

  // Spec: web-upload / Requirement: Anuncios del procesado / Scenario: Región activa
  test('región activa', async () => {
    const { send, wait } = await processWithClock()
    const [, classification, , , saved] = eventsOf('stream-invoice.txt')
    const region = announcer()

    send(classification ?? '')
    await wait(10)
    expect(region).toHaveTextContent('Decidiendo qué documento es, claude-haiku-5-5')
    const changes = vi.fn()
    const observer = new MutationObserver(changes)
    observer.observe(region, { childList: true, characterData: true, subtree: true })
    await wait(5000)
    expect(changes).not.toHaveBeenCalled()
    observer.disconnect()

    send(saved ?? '')
    await wait(10)
    expect(announcer()).toBe(region)
    expect(region).toHaveTextContent('Factura. Datos coherentes')
  })
})

describe('resultado del procesado', () => {
  // Spec: web-upload / Requirement: Resultado del procesado / Scenario: Factura nueva
  test('factura nueva', async () => {
    fakeApi(() => streamResponse(contractText('stream-invoice.txt')))
    await process()

    const section = await result()
    const title = within(section).getByRole('heading', { name: 'Factura' })
    expect(section).toHaveTextContent('Datos coherentes')
    expect(plain(section)).toContain('2.600 tokens')
    expect(plain(section)).toContain('0,011925 US$')
    expect(screen.getByRole('link', { name: 'Revisar documento' })).toHaveAttribute(
      'href',
      '/documents/3f2b8c1e-0000-4000-8000-000000000001',
    )
    expect(currentUrl()).toBe('/')
    await waitFor(() => expect(title).toHaveFocus())
  })

  // Spec: web-upload / Requirement: Resultado del procesado / Scenario: Duplicado
  test('duplicado', async () => {
    fakeApi(() => streamResponse(contractText('stream-duplicate.txt')))
    await process()

    const section = await result()
    expect(stepLines()).toHaveLength(0)
    expect(within(section).getByText('Ya estaba guardado. No se ha vuelto a usar la IA.')).toBeVisible()
    expect(plain(section)).toMatch(/Procesado original.*2\.600 tokens.*0,011925 US\$/)
    expect(screen.getByRole('link', { name: 'Revisar documento' })).toHaveAttribute(
      'href',
      '/documents/3f2b8c1e-0000-4000-8000-000000000001',
    )
  })

  // Spec: web-upload / Requirement: Resultado del procesado / Scenario: Documentos sin extracción
  test.each([
    {
      file: 'unsupported.json',
      title: 'No es una factura ni un albarán',
      detail: 'Contrato de arrendamiento, no es factura ni albarán',
    },
    {
      file: 'ambiguous.json',
      title: 'Puede ser una factura o un albarán',
      detail: "Se titula 'ALBARÁN-FACTURA Nº 77'",
    },
    { file: 'no-text.json', title: 'El PDF no tiene texto que leer', detail: 'La IA no se ha usado' },
  ])('sin extracción: $file', async ({ file, title, detail }) => {
    const saved = { created: true, location: null, document: contractJson(file) }
    fakeApi(() => streamResponse(`event: document\ndata: ${JSON.stringify(saved)}\n\n`))
    await process()

    const section = await result()
    expect(within(section).getByRole('heading', { name: title })).toBeVisible()
    expect(section).toHaveTextContent(detail)
    expect(document.querySelector('[data-slot=sheet]')).toHaveAttribute('data-phase', 'still')
    expect(screen.queryByText(/Ha fallado/)).toBeNull()
    expect(screen.queryByRole('alert')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Reintentar' })).toBeNull()
  })
})

describe('errores del procesado', () => {
  // Spec: web-upload / Requirement: Errores del procesado / Scenario: Error que se puede reintentar
  test('error que se puede reintentar', async () => {
    const replies = ['stream-timeout.txt', 'stream-invoice.txt']
    const api = fakeApi(() => streamResponse(contractText(replies[api.requests.length - 1] ?? '')))
    await process()
    expect(await result()).toHaveTextContent('Tiempo agotado con el proveedor de LLM')
    expect(stepLines().at(-1)).toHaveTextContent('Extrayendo los datos. Ha fallado')
    expect(stepLines()).toHaveLength(3)

    vi.useFakeTimers()
    await act(() => vi.advanceTimersByTimeAsync(60_000))
    vi.useRealTimers()
    expect(uploads(api.requests)).toHaveLength(1)
    act(() => screen.getByRole('button', { name: 'Reintentar' }).click())

    await waitFor(async () => expect(await result()).toHaveTextContent('Datos coherentes'))
    const sent = uploads(api.requests).map(({ body }) => (body as FormData).get('file') as File)
    expect(sent).toHaveLength(2)
    expect(sent[1]).toMatchObject({ name: 'factura.pdf', size: sent[0]?.size })
  })

  // Spec: web-upload / Requirement: Errores del procesado / Scenario: Error que no se puede reintentar
  test('error que no se puede reintentar', async () => {
    const problem = JSON.stringify(contractJson('problem-llm-not-configured.json'))
    fakeApi(() => streamResponse(`event: error\ndata: ${problem}\n\n`))
    await process()

    expect(await result()).toHaveTextContent('Proveedor de LLM no configurado')
    expect(screen.getByRole('button', { name: 'Elegir otro PDF' })).toBeVisible()
    expect(screen.queryByRole('button', { name: 'Reintentar' })).toBeNull()
  })

  // Spec: web-upload / Requirement: Errores del procesado / Scenario: Error antes del flujo
  test('error antes del flujo', async () => {
    const api = fakeApi(() => jsonResponse(contractJson('problem-file-too-large.json'), 413))
    const { user } = await process()
    expect(await result()).toHaveTextContent('Fichero demasiado grande')
    expect(screen.queryByRole('button', { name: 'Reintentar' })).toBeNull()

    api.respond(() => new Response('<html><h1>502 Bad Gateway</h1></html>', { status: 502 }))
    await user.click(screen.getByRole('button', { name: 'Elegir otro PDF' }))
    await user.upload(fileInput(), pdfFile('factura.pdf'))
    await user.click(await processButton())

    expect(await result()).toHaveTextContent('No se puede contactar con el servidor.')
    expect(document.body).not.toHaveTextContent('Bad Gateway')
    expect(screen.getByRole('button', { name: 'Reintentar' })).toBeVisible()
  })

  test('un 500 se puede reintentar aunque no lo diga', async () => {
    const problem = { ...contractJson<object>('problem-file-too-large.json'), status: 500 }
    fakeApi(() => jsonResponse(problem, 500))
    await process()

    expect(await screen.findByRole('button', { name: 'Reintentar' })).toBeVisible()
  })
})

// Spec: web-upload / Requirement: Evento final fuera del contrato / Scenario: Evento final incompleto
test('evento final incompleto', async () => {
  const api = fakeApi(() => streamResponse('event: document\ndata: {"created": true, "location": null}\n\n'))
  const { user } = await process()
  const resend = { name: /Reintentar|Volver a enviar/ }
  expect(await result()).toHaveTextContent(
    'El documento se ha guardado, pero esta página no entiende la respuesta.',
  )
  expect(screen.getByRole('link', { name: 'Ver la lista' })).toHaveAttribute('href', '/documents')
  expect(screen.queryByRole('button', resend)).toBeNull()

  api.respond(() => streamResponse('event: error\ndata: {"a": 1}\n\n'))
  await user.click(screen.getByRole('button', { name: 'Subir otro PDF' }))
  await user.upload(fileInput(), pdfFile('factura.pdf'))
  await user.click(await processButton())

  expect(await result()).toHaveTextContent('El servidor ha respondido algo que esta página no entiende.')
  expect(screen.queryByRole('button', resend)).toBeNull()
})

// Spec: web-upload / Requirement: Conexión cortada / Scenario: Flujo sin evento final
test.each(['close', 'fail'] as const)('flujo sin evento final: %s', async (ending) => {
  const stream = heldStream()
  const api = fakeApi(() => stream.response)
  await process()
  eventsOf('stream-invoice.txt').slice(0, 2).forEach(stream.send)
  await waitFor(() => expect(stepLines()).toHaveLength(2))

  stream[ending]()

  const section = await result()
  expect(within(section).getByRole('heading', { name: 'Se ha perdido la conexión' })).toBeVisible()
  expect(section).toHaveTextContent('volver a enviarlo puede costar dinero otra vez')
  expect(stepLines().at(-1)).toHaveTextContent('Interrumpido')
  expect(screen.getByRole('link', { name: 'Ver la lista' })).toHaveAttribute('href', '/documents')
  expect(screen.getByRole('button', { name: 'Volver a enviar' })).toBeVisible()
  await flush()
  expect(api.requests).toHaveLength(1)
})

describe('salir durante el procesado', () => {
  // Spec: web-upload / Requirement: Salir durante el procesado / Scenario: Ir a la lista y volver
  test('ir a la lista y volver', async () => {
    const { stream, api, user, signals } = await processWithList()
    const [reading, classification, extraction, validation, saved] = eventsOf('stream-invoice.txt') as string[]
    stream.send(`${reading}${classification}`)
    await waitFor(() => expect(stepLines()).toHaveLength(2))
    expect(screen.getByText(/^Puedes salir/)).toBeVisible()

    await user.click(header().getByRole('link', { name: 'Documentos' }))

    expect(await screen.findByText('blanco.pdf')).toBeVisible()
    expect(header().getByRole('link', { name: 'Decidiendo qué documento es' })).toBeVisible()
    stream.send(extraction ?? '')
    expect(await header().findByRole('link', { name: 'Extrayendo los datos' })).toBeVisible()
    const lists = () => api.requests.filter(({ method }) => method === 'GET').length
    expect(lists()).toBe(1)
    stream.send(`${validation}${saved}`)
    const indicator = await header().findByRole('link', { name: 'Documento listo' })
    await waitFor(() => expect(lists()).toBe(2))

    await user.click(indicator)

    expect(currentUrl()).toBe('/')
    expect(plain(await result())).toContain('2.600 tokens')
    expect(stepLines()).toHaveLength(4)
    expect(uploads(api.requests)).toHaveLength(1)
    // Sin señal, nada puede cancelar la subida.
    expect(signals).toEqual([undefined])
  })

  // Spec: web-upload / Requirement: Una subida cada vez / Scenario: Volver a la subida
  test('volver a la subida', async () => {
    const { stream, user } = await processWithList()
    stream.send(eventsOf('stream-invoice.txt')[0] ?? '')
    await waitFor(() => expect(stepLines()).toHaveLength(1))

    await user.click(header().getByRole('link', { name: 'Documentos' }))
    await screen.findByText('blanco.pdf')
    await user.click(header().getByRole('link', { name: 'Subir' }))

    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Procesando')
    expect(stepLines()).toHaveLength(1)
    expect(fileInput()).toBeNull()
    expect(screen.queryByRole('button', { name: /fichero|PDF/ })).toBeNull()
    fireEvent.drop(document.body, { dataTransfer: { files: [pdfFile('otro.pdf')] } })

    stream.sendEvent('document', {
      created: true,
      location: null,
      document: contractJson('invoice-valid.json'),
    } satisfies Record<keyof SavedDocument, unknown>)
    await user.click(await screen.findByRole('button', { name: 'Subir otro PDF' }))

    expect(screen.getByRole('heading', { level: 1, name: 'Sube una factura o un albarán' })).toHaveFocus()
    expect(screen.getByRole('button', { name: 'Elegir fichero' })).toBeVisible()
    expect(screen.queryByText(/\.pdf/)).toBeNull()
  })
})
