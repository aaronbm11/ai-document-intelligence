import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react'
import { ApiError, type ApiFailure, postJson } from '@/api/client'
import { documentSchema, type Problem, type ReviewDocument } from '@/api/schemas'
import { useI18n } from '@/i18n'
import { analyse, type Analysis, discard, type Draft, MAX_OPERATIONS, omit } from './draft'
import { checkText } from './input'
import { useReviewer } from './ReviewerContext'
import { createReview, type DecisionType, isClosed, receive, type ReviewState, type Sent } from './reviewState'
import { documentPath, documentQuery, useDocument } from './useDocument'

export const MAX_REVIEWER_LENGTH = 80
export const MAX_REASON_LENGTH = 500

/** Error del nombre o del motivo, antes de enviar nada. */
export type TextError = 'required' | 'tooLong' | 'characters'

/** Lo que pasa con los envíos, aparte del estado de la revisión. */
interface Activity {
  phase: 'idle' | 'sending' | 'checking'
  /**
   * Hay que comprobar el documento antes de fiarse de él: no se sabe si un envío se guardó (`unknown`), al comprobarlo aún no
   * estaba (`notSaved`) o ha cambiado y no se ha podido cargar (`stale`).
   */
  check: 'unknown' | 'notSaved' | 'stale' | null
  /** Error que no es de ningún campo. */
  failure: ApiFailure | null
  /** Mensajes de la API por hueco o clave de entrada. */
  fieldErrors: Record<string, string>
  reviewerError: TextError | { message: string } | null
  reasonError: TextError | { message: string } | null
  /** Se acaba de guardar una corrección. */
  saved: boolean
  /** Elemento que tiene que recibir el foco cuando la pantalla se actualice. */
  focus: { selector: string } | null
}

const idle: Activity = {
  phase: 'idle',
  check: null,
  failure: null,
  fieldErrors: {},
  reviewerError: null,
  reasonError: null,
  saved: false,
  focus: null,
}

export const selectors = {
  notices: '[data-slot=review-notices]',
  closed: '[data-slot=review-closed]',
  panel: '[data-slot=review-panel]',
  reviewer: '[data-slot=review-panel] [data-control=reviewer]',
  dialogReviewer: '[role=alertdialog] [data-control=reviewer]',
  reason: '[role=alertdialog] [data-control=reason]',
  invalid: '[data-slot=document-data] [aria-invalid=true]',
  control: (slot: string) => `[data-control=${JSON.stringify(slot)}], [data-entry=${JSON.stringify(slot)}]`,
}

export type Review = NonNullable<ReturnType<typeof useReview>['review']>

/** Carga un documento y lleva su revisión: borrador, envíos y lo que llega de otras personas. */
export function useReview(id: string) {
  const query = useDocument(id)
  const queryClient = useQueryClient()
  const { language } = useI18n()
  const { name } = useReviewer()
  const [state, setState] = useState<ReviewState | null>(null)
  const [activity, setActivity] = useState(idle)
  const [discards, setDiscards] = useState(0)
  // Los envíos terminan mucho después de la pulsación: necesitan el estado de ese momento.
  const latest = useRef<ReviewState | null>(null)
  const busy = useRef(false)

  function update(change: (current: ReviewState) => ReviewState) {
    if (latest.current) {
      latest.current = change(latest.current)
      setState(latest.current)
    }
  }
  const patch = (changes: Partial<Activity>) => setActivity((current) => ({ ...current, ...changes }))

  const { data } = query
  useLayoutEffect(() => {
    if (data) {
      const before = latest.current
      latest.current = before ? receive(before, data) : createReview(data)
      setState(latest.current)
      if (before && before.document.review.version !== latest.current.document.review.version) {
        // Ya se sabe qué pasó con lo enviado.
        setActivity((current) => ({ ...current, check: null }))
      }
    }
  }, [data])

  const { focus } = activity
  useEffect(() => {
    const target = focus && document.querySelector<HTMLElement>(focus.selector)
    if (target) {
      target.focus({ preventScroll: true })
      // Centrado si es un control, para ver también su error.
      target.scrollIntoView({ block: target instanceof HTMLInputElement ? 'center' : 'nearest' })
    }
  }, [focus])

  const analysis = useMemo<Analysis | null>(() => state && analyse(state.document, state.draft), [state])

  /** Pide el documento actual y encaja en él el borrador. Dice si había una versión nueva. */
  async function load(): Promise<boolean> {
    const before = latest.current?.document.review.version
    const current = await queryClient.fetchQuery({ ...documentQuery(id, language), staleTime: 0 })
    update((previous) => receive(previous, current))
    return latest.current?.document.review.version !== before
  }

  /** Envía una acción, una sola vez. Se recuerda desde antes de salir, porque puede guardarse sin que llegue la respuesta. */
  async function act(sent: Sent, action: 'corrections' | 'approval' | 'rejection', body: object) {
    if (busy.current) {
      return
    }
    busy.current = true
    setActivity({ ...idle, phase: 'sending' })
    update((current) => ({ ...current, sent: [...current.sent, sent] }))
    const forget = () => update((current) => ({ ...current, sent: current.sent.filter((other) => other !== sent) }))
    let result: Partial<Activity>
    try {
      // Una carga anterior a esta acción traería el documento de antes.
      await queryClient.cancelQueries({ queryKey: ['document', id] })
      const current = await postJson(`${documentPath(id)}/review/${action}`, documentSchema, body, language)
      update((previous) => receive(previous, current, sent))
      queryClient.setQueryData(documentQuery(id, language).queryKey, current)
      // En otro idioma puede quedar una versión anterior.
      void queryClient.invalidateQueries({
        queryKey: ['document', id],
        predicate: ({ queryKey }) => queryKey[2] !== language,
      })
      result = sent.type === 'CORRECTION' ? { saved: true, focus: { selector: selectors.panel } } : {}
    } catch (error) {
      const failure: ApiFailure = error instanceof ApiError ? error.failure : { kind: 'unexpected' }
      const problem = failure.kind === 'problem' ? failure.problem : null
      if (!problem || problem.status >= 500) {
        // Puede haberse guardado, así que se sigue recordando, salvo que otra carga ya lo haya aclarado.
        result = latest.current?.sent.includes(sent) ? { check: 'unknown' } : {}
      } else if (problem.status === 409) {
        result = await resolveConflict(failure, forget)
      } else {
        forget()
        result = fieldErrorsOf(problem, sent)
      }
    }
    busy.current = false
    setActivity({ ...idle, ...result })
    void queryClient.invalidateQueries({ queryKey: ['documents'] })
    // Si la acción ha cancelado la primera carga en este idioma, los mensajes siguen en el otro.
    if (!queryClient.getQueryData(documentQuery(id, language).queryKey)) {
      void queryClient.refetchQueries({ queryKey: ['document', id], type: 'active' })
    }
  }

  async function resolveConflict(failure: ApiFailure, forget: () => void): Promise<Partial<Activity>> {
    try {
      if (await load()) {
        return afterNewVersion()
      }
      forget()
      return { failure }
    } catch {
      return { failure, check: 'stale' }
    }
  }

  const afterNewVersion = (): Partial<Activity> => {
    const current = latest.current
    const hasNotices = current && (Object.values(current.notices).some(Boolean) || current.aside.length > 0)
    return { focus: { selector: hasNotices ? selectors.notices : selectors.panel } }
  }

  /** «Comprobar»: mira si lo enviado se guardó. Nunca lo envía otra vez. */
  async function check() {
    if (busy.current) {
      return
    }
    busy.current = true
    patch({ phase: 'checking', failure: null })
    let result: Partial<Activity>
    try {
      result = (await load()) ? { ...idle, ...afterNewVersion() } : { check: 'notSaved' }
    } catch (error) {
      result = { failure: error instanceof ApiError ? error.failure : { kind: 'unexpected' } }
    }
    busy.current = false
    patch({ phase: 'idle', ...result })
  }

  const reviewer = name.trim()
  const reviewerError = textError(reviewer, MAX_REVIEWER_LENGTH, true)

  function save() {
    const current = latest.current
    if (!current || busy.current || isClosed(current.document)) {
      return
    }
    const { operations, hasErrors } = analyse(current.document, current.draft)
    if (hasErrors) {
      patch({ focus: { selector: selectors.invalid } })
    } else if (reviewerError) {
      patch({ reviewerError, focus: { selector: selectors.reviewer } })
    } else if (operations.length > 0 && operations.length <= MAX_OPERATIONS) {
      const { version } = current.document.review
      const changes = operations.map((operation) =>
        operation.op === 'SET'
          ? { op: operation.op, path: operation.path, value: operation.value }
          : { op: operation.op, path: operation.path },
      )
      const sent: Sent = { type: 'CORRECTION', version, reviewer, operations, draft: current.draft }
      void act(sent, 'corrections', { version, reviewer, changes })
    }
  }

  /** Aprueba o rechaza la versión que se veía al abrir el diálogo. */
  function decide() {
    const current = latest.current
    if (!current?.dialog || busy.current) {
      return
    }
    const { type, version } = current.dialog
    const reason = current.reasons[type].trim()
    const reasonError = textError(reason, MAX_REASON_LENGTH, isReasonRequired(current.document, type))
    if (reviewerError || reasonError) {
      const selector = reasonError ? selectors.reason : selectors.dialogReviewer
      patch({ reviewerError, reasonError, focus: { selector } })
      return
    }
    const sent: Sent = { type, version, reviewer, reason: reason || null }
    const body = { version, reviewer, ...(reason && { reason }) }
    void act(sent, type === 'APPROVAL' ? 'approval' : 'rejection', body)
  }

  return {
    query,
    review: state &&
      analysis && {
        ...state,
        activity,
        analysis,
        /** Cambia al guardar, al descartar y al recibir otra versión. */
        round: `${state.document.review.version}/${discards}`,
        editable: state.document.review.extraction !== null && !isClosed(state.document),
        /** Cambia el borrador. `slot` es el hueco tocado, cuyo error de la API ya no vale. */
        edit(change: (draft: Draft) => Draft, slot?: string) {
          update((current) => ({ ...current, draft: change(current.draft) }))
          setActivity((current) => ({
            ...current,
            saved: false,
            fieldErrors: omit(current.fieldErrors, (candidate) => candidate === slot),
          }))
        },
        focus: (selector: string) => patch({ focus: { selector } }),
        discard() {
          setDiscards((count) => count + 1)
          update((current) => ({
            ...current,
            draft: discard(current.draft),
            foreign: {},
            notices: { ...current.notices, conflict: false },
          }))
          patch({ failure: null, fieldErrors: {}, focus: { selector: selectors.panel } })
        },
        save,
        check: () => void check(),
        openDialog(type: DecisionType) {
          update((current) => ({ ...current, dialog: { type, version: current.document.review.version } }))
          patch({ saved: false, failure: null, reviewerError: null, reasonError: null })
        },
        closeDialog() {
          if (!busy.current) {
            update((current) => ({ ...current, dialog: null }))
            patch({ failure: null, reviewerError: null, reasonError: null })
          }
        },
        setReason(type: DecisionType, text: string) {
          update((current) => ({ ...current, reasons: { ...current.reasons, [type]: text } }))
          patch({ reasonError: null })
        },
        forgetReviewerError: () => patch({ reviewerError: null }),
        decide,
        dismissNotices() {
          update((current) => ({
            ...current,
            notices: { conflict: false, earlierSaved: false, changed: false, closed: false },
            aside: [],
          }))
          patch({ focus: { selector: selectors.panel } })
        },
      },
  }
}

/** Rechazar siempre pide un motivo; aprobar, solo si quedan errores. */
export function isReasonRequired({ review }: ReviewDocument, type: DecisionType): boolean {
  return type === 'REJECTION' || review.validation?.decision !== 'VALID'
}

function textError(text: string, maxLength: number, required: boolean): TextError | null {
  return text === '' ? (required ? 'required' : null) : checkText(text, maxLength)
}

/** Lleva cada error de un 422 al campo que lo causó. Lo que no es de ninguno conocido va junto a los botones. */
function fieldErrorsOf(problem: Problem, sent: Sent): Partial<Activity> {
  const result = { fieldErrors: {} as Record<string, string> } as Partial<Activity> & Pick<Activity, 'fieldErrors'>
  let unplaced = !problem.errors?.length
  let first: string | null = null
  for (const { field, message } of problem.errors ?? []) {
    const index = /^changes\[(\d+)\]/.exec(field)?.[1]
    const slot = sent.type === 'CORRECTION' && index !== undefined ? sent.operations[Number(index)]?.slot : undefined
    if (slot !== undefined) {
      result.fieldErrors[slot] = message
      first ??= selectors.control(slot)
    } else if (field === 'reviewer') {
      result.reviewerError = { message }
      first ??= sent.type === 'CORRECTION' ? selectors.reviewer : selectors.dialogReviewer
    } else if (field === 'reason' && sent.type !== 'CORRECTION') {
      result.reasonError = { message }
      first ??= selectors.reason
    } else {
      unplaced = true
    }
  }
  if (unplaced) {
    result.failure = { kind: 'problem', problem }
  }
  return { ...result, focus: first === null ? null : { selector: first } }
}
