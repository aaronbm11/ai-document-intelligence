import { expect, vi } from 'vitest'

/** Petición que ha hecho la web, con la ruta y sus parámetros. */
export interface RecordedRequest {
  method: string
  path: string
  headers: Headers
  body: BodyInit | null
  signal: AbortSignal | null
}

type Handler = (request: RecordedRequest) => Response | Promise<Response>

/**
 * `fetch` simulado de la web de prueba: anota cada petición y responde lo que diga el test. Una petición sin respuesta
 * preparada hace fallar el test. Nunca sale nada a la red.
 */
export function fakeApi(handler?: Handler) {
  const requests: RecordedRequest[] = []
  let current = handler
  const fetchMock = vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
    const request = {
      method: init.method ?? 'GET',
      path: String(input),
      headers: new Headers(init.headers),
      body: init.body ?? null,
      signal: init.signal ?? null,
    }
    requests.push(request)
    if (!current) {
      expect.unreachable(`petición sin respuesta preparada: ${request.method} ${request.path}`)
    }
    const response = await current(request)
    init.signal?.throwIfAborted()
    return response
  })
  vi.stubGlobal('fetch', fetchMock)
  return {
    requests,
    /** Cambia la respuesta a partir de ahora. */
    respond(next: Handler) {
      current = next
    },
  }
}

export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
}

/** Respuesta que llega cuando el test quiere. */
export function heldResponse() {
  const { promise, resolve } = Promise.withResolvers<Response>()
  return { promise, release: resolve }
}

/** Respuesta con un flujo de eventos que el test entrega trozo a trozo. */
export function heldStream() {
  const encoder = new TextEncoder()
  let controller: ReadableStreamDefaultController<Uint8Array> | undefined
  const body = new ReadableStream<Uint8Array>({
    start(created) {
      controller = created
    },
  })
  return {
    response: new Response(body, { headers: { 'Content-Type': 'text/event-stream' } }),
    send: (text: string) => controller?.enqueue(encoder.encode(text)),
    sendEvent: (name: string, data: unknown) =>
      controller?.enqueue(encoder.encode(`event: ${name}\ndata: ${JSON.stringify(data)}\n\n`)),
    close: () => controller?.close(),
    /** Corta la conexión a mitad. */
    fail: () => controller?.error(new TypeError('network error')),
  }
}

/** Respuesta con un flujo completo. */
export function streamResponse(text: string): Response {
  return new Response(text, { headers: { 'Content-Type': 'text/event-stream' } })
}
