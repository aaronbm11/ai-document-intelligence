/**
 * Servidor falso de la API de Anthropic para las pruebas de extremo a extremo. Elige la respuesta según el texto del
 * documento, con las mismas salidas grabadas que usan los tests del backend, y tarda lo suficiente para que se vean los
 * pasos del procesado. Solo admite su propia clave y los documentos que conoce.
 *
 * Es un fichero suelto, sin dependencias, porque el contenedor lo ejecuta con Node tal cual.
 */
import { readFileSync } from 'node:fs'
import { createServer, type IncomingMessage, type ServerResponse } from 'node:http'
import { setTimeout as sleep } from 'node:timers/promises'

export const API_KEY = 'sk-ant-falsa-e2e'
/** Lo que responde `/identidad`: así `scripts/e2e.sh` sabe que el backend habla con este servidor y no con el real. */
export const IDENTITY = 'docintel-llm-falso'

interface KnownDocument {
  /** Número que lo identifica. Sin el «Nº» de delante, que el OCR lee de varias formas. */
  number: string
  type: 'INVOICE' | 'DELIVERY_NOTE'
  fixture: string
}

const documents: KnownDocument[] = [
  // Antes que la factura, porque el albarán también cita su número.
  { number: 'ALB-0457', type: 'DELIVERY_NOTE', fixture: 'delivery-note-alb-0457.json' },
  { number: 'F-2026/001', type: 'INVOICE', fixture: 'invoice-f-2026-001.json' },
]

/** Lo que se usa de una petición a `POST /v1/messages`. */
interface MessagesRequest {
  model: string
  messages: unknown
  output_config: { format: { schema: { properties: Record<string, unknown> } } }
}

export function createFakeLlm({ fixtures, delayMillis }: { fixtures: string; delayMillis: number }) {
  return createServer((request, response) => {
    void handle(request, response).catch(() => fail(response, 400, 'invalid_request_error', 'petición ilegible'))
  })

  async function handle(request: IncomingMessage, response: ServerResponse) {
    if (request.method === 'GET' && request.url === '/identidad') {
      response.end(IDENTITY)
      return
    }
    if (request.method !== 'POST' || request.url !== '/v1/messages') {
      fail(response, 404, 'not_found_error', 'ruta desconocida')
      return
    }
    const body = await readBody(request)
    if (request.headers['x-api-key'] !== API_KEY) {
      fail(response, 401, 'authentication_error', 'clave desconocida')
      return
    }
    const { model, messages, output_config } = JSON.parse(body) as MessagesRequest
    // Sin espacios ni mayúsculas: el OCR y PDFBox no separan las palabras igual.
    const text = squash(JSON.stringify(messages))
    const document = documents.find(({ number }) => text.includes(squash(number)))
    if (!document) {
      fail(response, 400, 'invalid_request_error', 'documento desconocido')
      return
    }
    await sleep(delayMillis)
    const classifying = 'candidates' in output_config.format.schema.properties
    const output = classifying
      ? JSON.stringify({ candidates: [document.type], reason: `Contiene el número ${document.number}` })
      : readFileSync(`${fixtures}/${document.fixture}`, 'utf8')
    send(response, 200, {
      id: 'msg_falso',
      type: 'message',
      role: 'assistant',
      model,
      content: [{ type: 'text', text: output }],
      stop_reason: 'end_turn',
      stop_sequence: null,
      usage: classifying ? { input_tokens: 1000, output_tokens: 50 } : { input_tokens: 1200, output_tokens: 350 },
    })
  }
}

function squash(text: string): string {
  // También los saltos de línea ya escritos como \n dentro del JSON.
  return text.replace(/\s|\\[nrt]/g, '').toLowerCase()
}

async function readBody(request: IncomingMessage): Promise<string> {
  const chunks: Buffer[] = []
  for await (const chunk of request) {
    chunks.push(chunk as Buffer)
  }
  return Buffer.concat(chunks).toString('utf8')
}

function fail(response: ServerResponse, status: number, type: string, message: string) {
  send(response, status, { type: 'error', error: { type, message } })
}

function send(response: ServerResponse, status: number, body: unknown) {
  response.writeHead(status, { 'Content-Type': 'application/json' }).end(JSON.stringify(body))
}

if (import.meta.main) {
  createFakeLlm({ fixtures: process.env.FIXTURES ?? '', delayMillis: 1500 }).listen(8080)
}
