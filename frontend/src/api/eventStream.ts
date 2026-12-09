import { type Problem, problemSchema, type SavedDocument, savedDocumentSchema, type Step, stepSchema } from './schemas'

/**
 * Lector de los eventos de una subida (Server-Sent Events). `EventSource` solo hace `GET`, así que se lee el cuerpo de
 * `fetch`. Sin React.
 */
export interface RawEvent {
  name: string
  data: string
}

/**
 * Analizador de `text/event-stream`. Cada llamada recibe el trozo de texto siguiente, cortado por cualquier sitio, y devuelve
 * los eventos que se han completado.
 */
export function createEventParser(): (chunk: string) => RawEvent[] {
  let pending = ''
  let afterReturn = false
  let name = ''
  let data: string[] = []

  function readLine(line: string, events: RawEvent[]) {
    if (line === '') {
      if (data.length > 0) {
        events.push({ name: name || 'message', data: data.join('\n') })
      }
      name = ''
      data = []
      return
    }
    const colon = line.indexOf(':')
    const key = colon === -1 ? line : line.slice(0, colon)
    const value = colon === -1 ? '' : line.slice(colon + 1).replace(/^ /, '')
    if (key === 'event') {
      name = value
    } else if (key === 'data') {
      data.push(value)
    }
    // Los comentarios (clave vacía) y los campos `id` y `retry` no se usan.
  }

  return (chunk) => {
    const events: RawEvent[] = []
    for (const character of chunk) {
      // Un \r ya ha terminado la línea: el \n que lo sigue, aunque llegue en otro trozo, es parte del mismo final.
      const skip = afterReturn && character === '\n'
      afterReturn = character === '\r'
      if (skip) {
        continue
      }
      if (character === '\r' || character === '\n') {
        readLine(pending, events)
        pending = ''
      } else {
        pending += character
      }
    }
    return events
  }
}

/** Evento de una subida ya validado. `document` y `error` son finales; con `null`, sus datos no cumplen el contrato. */
export type UploadEvent =
  | { type: 'step'; step: Step }
  | { type: 'document'; saved: SavedDocument | null }
  | { type: 'error'; problem: Problem | null }

/** Valida un evento. Los eventos y pasos desconocidos, y los pasos con datos no válidos, se ignoran. */
export function interpretEvent({ name, data }: RawEvent): UploadEvent | null {
  switch (name) {
    case 'step': {
      const step = stepSchema.safeParse(parse(data))
      return step.success ? { type: 'step', step: step.data } : null
    }
    case 'document':
      return { type: 'document', saved: savedDocumentSchema.safeParse(parse(data)).data ?? null }
    case 'error':
      return { type: 'error', problem: problemSchema.safeParse(parse(data)).data ?? null }
    default:
      return null
  }
}

function parse(data: string): unknown {
  try {
    return JSON.parse(data)
  } catch {
    return undefined
  }
}

/**
 * Entrega los eventos de una subida según llegan y termina con el primero que sea final. Si el flujo acaba sin él, termina
 * igual; si la lectura falla, lanza el error.
 */
export async function* readUploadEvents(body: ReadableStream<Uint8Array>): AsyncGenerator<UploadEvent, void, void> {
  const reader = body.getReader()
  // `stream: true` guarda los caracteres de varios bytes que llegan cortados.
  const decoder = new TextDecoder()
  const parseEvents = createEventParser()
  try {
    for (;;) {
      const { done, value } = await reader.read()
      if (done) {
        return
      }
      for (const raw of parseEvents(decoder.decode(value, { stream: true }))) {
        const event = interpretEvent(raw)
        if (event) {
          yield event
          if (event.type !== 'step') {
            return
          }
        }
      }
    }
  } finally {
    reader.releaseLock()
  }
}
