import { describe, expect, test } from 'vitest'
import { contractText } from '@/test/contract'
import { readUploadEvents, type UploadEvent } from './eventStream'

/** Flujo con esos bytes, en trozos de `size`. */
function streamOf(text: string, size = Number.POSITIVE_INFINITY): ReadableStream<Uint8Array> {
  const bytes = new TextEncoder().encode(text)
  return new ReadableStream({
    start(controller) {
      for (let at = 0; at < bytes.length; at += size) {
        controller.enqueue(bytes.slice(at, at + size))
      }
      controller.close()
    },
  })
}

async function read(stream: ReadableStream<Uint8Array>): Promise<UploadEvent[]> {
  const events: UploadEvent[] = []
  for await (const event of readUploadEvents(stream)) {
    events.push(event)
  }
  return events
}

// Spec: web-upload / Requirement: Lectura del flujo de eventos / Scenario: Fragmentos de un byte
test('fragmentos de un byte', async () => {
  const text = contractText('stream-invoice.txt')

  const whole = await read(streamOf(text))

  expect(whole.map(({ type }) => type)).toEqual(['step', 'step', 'step', 'step', 'document'])
  expect(JSON.stringify(whole.at(-1))).toContain('"FACTURA Nº F-2026/001"')
  expect(await read(streamOf(text, 1))).toEqual(whole)
  expect(await read(streamOf(text, 7))).toEqual(whole)
})

// Spec: web-upload / Requirement: Lectura del flujo de eventos / Scenario: Cosas desconocidas
test('cosas desconocidas', async () => {
  const text = [
    ': latido\n\n',
    'event: aviso\ndata: x\n\n',
    'event: step\ndata: {"step": "TRANSLATION"}\n\n',
    'event: step\ndata: {"step": "PDF_READING", "futuro": 1}\n\n',
    contractText('stream-duplicate.txt'),
  ].join('')

  const events = await read(streamOf(text))

  expect(events).toHaveLength(2)
  expect(events[0]).toEqual({ type: 'step', step: { step: 'PDF_READING' } })
  expect(events[1]).toMatchObject({ type: 'document', saved: { created: false } })
})

// Spec: web-upload / Requirement: Lectura del flujo de eventos / Scenario: Otros finales de línea
describe('otros finales de línea', () => {
  const lines = ['event: step', 'data: {"step":', 'data: "PDF_READING"}', '', '']
  const expected = [{ type: 'step', step: { step: 'PDF_READING' } }]

  test('\\r\\n, cortado entre los dos', async () => {
    // Con trozos de un byte, todos los cortes caen también entre \r y \n.
    expect(await read(streamOf(lines.join('\r\n'), 1))).toEqual(expected)
    expect(await read(streamOf(lines.join('\r\n')))).toEqual(expected)
  })

  test('\\r', async () => {
    expect(await read(streamOf(lines.join('\r')))).toEqual(expected)
  })
})

test('un evento sin su línea en blanco final está a medias y no se entrega', async () => {
  expect(await read(streamOf('event: step\ndata: {"step": "PDF_READING"}\n'))).toEqual([])
})

test('un evento final fuera del contrato se entrega sin datos', async () => {
  expect(await read(streamOf('event: document\ndata: {"created": true}\n\n'))).toEqual([
    { type: 'document', saved: null },
  ])
  expect(await read(streamOf('event: error\ndata: <html>\n\n'))).toEqual([{ type: 'error', problem: null }])
})
