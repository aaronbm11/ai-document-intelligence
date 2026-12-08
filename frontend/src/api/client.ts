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
  let response: Response
  let body: unknown
  try {
    response = await fetch(path, { headers: { Accept: 'application/json', 'Accept-Language': language }, signal })
    body = parseJson(await response.text())
  } catch {
    signal.throwIfAborted()
    throw new ApiError({ kind: 'unreachable' })
  }
  if (!response.ok) {
    const problem = problemSchema.safeParse(body)
    throw new ApiError(problem.success ? { kind: 'problem', problem: problem.data } : { kind: 'unreachable' })
  }
  const result = schema.safeParse(body)
  if (!result.success) {
    throw new ApiError({ kind: 'unexpected' })
  }
  return result.data
}

/** El JSON, o `undefined` si no lo es: ningún esquema lo acepta. */
function parseJson(text: string): unknown {
  try {
    return JSON.parse(text)
  } catch {
    return undefined
  }
}
