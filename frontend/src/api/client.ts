import type { z } from 'zod'
import type { Language } from '@/i18n'
import { type Problem, problemSchema } from './schemas'

/**
 * Motivo por el que una petición no ha dado datos:
 * - `problem`: la API ha respondido con Problem Details, en el idioma de la petición;
 * - `unreachable`: no ha respondido la API (error de red, o un error de otro servidor, como el 502 de nginx);
 * - `unexpected`: ha respondido bien, pero algo que no cumple el contrato.
 *
 * Nunca lleva el cuerpo recibido: puede ser HTML o una traza.
 */
export type ApiFailure = { kind: 'problem'; problem: Problem } | { kind: 'unreachable' } | { kind: 'unexpected' }

export class ApiError extends Error {
  readonly failure: ApiFailure

  constructor(failure: ApiFailure) {
    super(failure.kind === 'problem' ? failure.problem.type : failure.kind)
    this.name = 'ApiError'
    this.failure = failure
  }
}

/** Pide un JSON a la API y lo valida con su esquema. Lanza `ApiError`, o el `AbortError` si se cancela. */
export async function getJson<T extends z.ZodType>(
  path: string,
  schema: T,
  { language, signal }: { language: Language; signal: AbortSignal },
): Promise<z.output<T>> {
  return requestJson(path, schema, { headers: { 'Accept-Language': language }, signal })
}

/** Envía una acción en JSON y devuelve la respuesta validada. No se cancela ni se repite sola. */
export async function postJson<T extends z.ZodType>(
  path: string,
  schema: T,
  body: unknown,
  language: Language,
): Promise<z.output<T>> {
  return requestJson(path, schema, {
    method: 'POST',
    headers: { 'Accept-Language': language, 'Content-Type': 'application/json' },
    body: JSON.stringify(body),
  })
}

async function requestJson<T extends z.ZodType>(
  path: string,
  schema: T,
  init: RequestInit & { headers: Record<string, string> },
): Promise<z.output<T>> {
  let response: Response
  let body: unknown
  try {
    response = await fetch(path, { ...init, headers: { Accept: 'application/json', ...init.headers } })
    body = parseJson(await response.text())
  } catch {
    init.signal?.throwIfAborted()
    throw new ApiError({ kind: 'unreachable' })
  }
  if (!response.ok) {
    throw new ApiError(failureOf(body))
  }
  const result = schema.safeParse(body)
  if (!result.success) {
    throw new ApiError({ kind: 'unexpected' })
  }
  return result.data
}

/** Motivo de una respuesta de error, según su cuerpo. */
function failureOf(body: unknown): ApiFailure {
  const problem = problemSchema.safeParse(body)
  return problem.success ? { kind: 'problem', problem: problem.data } : { kind: 'unreachable' }
}

/**
 * Envía un PDF y devuelve el flujo con los eventos de su procesado. Cada llamada puede costar dinero: no se cancela ni se
 * repite sola. Lanza `ApiError` si no se llega a procesar.
 */
export async function uploadPdf(file: File, language: Language): Promise<ReadableStream<Uint8Array>> {
  const form = new FormData()
  form.append('file', file)
  let response: Response
  let text = ''
  try {
    response = await fetch('/api/documents', {
      method: 'POST',
      headers: { Accept: 'text/event-stream', 'Accept-Language': language },
      body: form,
    })
    if (!response.ok) {
      text = await response.text()
    }
  } catch {
    throw new ApiError({ kind: 'unreachable' })
  }
  if (!response.ok) {
    throw new ApiError(failureOf(parseJson(text)))
  }
  // Sin cuerpo no hay evento final, como en una conexión cortada.
  return response.body ?? new ReadableStream({ start: (controller) => controller.close() })
}

/** El JSON, o `undefined` si no lo es: ningún esquema lo acepta. */
function parseJson(text: string): unknown {
  try {
    return JSON.parse(text)
  } catch {
    return undefined
  }
}
