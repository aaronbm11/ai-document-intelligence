import type { ApiFailure } from '@/api/client'
import type { UploadEvent } from '@/api/eventStream'
import type { SavedDocument, Step } from '@/api/schemas'

/** Una línea del tique: un paso que ha llegado de verdad. Los tiempos son de `performance.now()`. */
export interface StepLine {
  step: Step
  startedAt: number
  endedAt: number | null
}

/**
 * Cómo ha acabado una subida:
 * - `document`: guardado, o ya lo estaba;
 * - `unreadable`: guardado, pero el evento final no cumple el contrato;
 * - `failed`: error de la API, antes o durante el flujo, o un servidor que no responde;
 * - `lost`: el flujo se ha cortado, así que no se sabe.
 */
export type Outcome =
  | { kind: 'document'; saved: SavedDocument }
  | { kind: 'unreadable' }
  | { kind: 'failed'; failure: ApiFailure }
  | { kind: 'lost' }

export interface Upload {
  file: File
  startedAt: number
  /** Cuándo ha llegado el primer evento, o ha fallado el envío. */
  sentAt: number | null
  lines: StepLine[]
  endedAt: number | null
  outcome: Outcome | null
  /** El final ya se ha visto en la pantalla de subida: la cabecera no tiene que avisar más. */
  seen: boolean
}

export function startUpload(file: File, now: number): Upload {
  return { file, startedAt: now, sentAt: null, lines: [], endedAt: null, outcome: null, seen: false }
}

/** Añade la línea de un paso y da por terminada la anterior. Las páginas del OCR comparten línea. */
export function addStep(upload: Upload, step: Step, now: number): Upload {
  const last = upload.lines.at(-1)
  const lines =
    last?.step.step === 'OCR' && step.step === 'OCR'
      ? [...upload.lines.slice(0, -1), { ...last, step }]
      : [...endLast(upload.lines, now), { step, startedAt: now, endedAt: null }]
  return { ...upload, sentAt: upload.sentAt ?? now, lines }
}

export function finish(upload: Upload, outcome: Outcome, now: number): Upload {
  return { ...upload, sentAt: upload.sentAt ?? now, lines: endLast(upload.lines, now), endedAt: now, outcome }
}

function endLast(lines: StepLine[], now: number): StepLine[] {
  return lines.map((line) => (line.endedAt === null ? { ...line, endedAt: now } : line))
}

export function applyEvent(upload: Upload, event: UploadEvent, now: number): Upload {
  switch (event.type) {
    case 'step':
      return addStep(upload, event.step, now)
    case 'document':
      return finish(upload, event.saved ? { kind: 'document', saved: event.saved } : { kind: 'unreadable' }, now)
    case 'error':
      return finish(
        upload,
        {
          kind: 'failed',
          failure: event.problem ? { kind: 'problem', problem: event.problem } : { kind: 'unexpected' },
        },
        now,
      )
  }
}

/** ¿Se puede ofrecer reintentar con el mismo fichero? Nunca si la respuesta no se entiende: pudo procesarse. */
export function canRetry(failure: ApiFailure): boolean {
  return (
    failure.kind === 'unreachable' ||
    (failure.kind === 'problem' && (failure.problem.retryable === true || failure.problem.status === 500))
  )
}
