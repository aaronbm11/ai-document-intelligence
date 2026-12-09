import type { ReviewAction, ReviewDocument } from '@/api/schemas'
import {
  analyse,
  controlOf,
  createDraft,
  type Draft,
  discard,
  type Edit,
  effectOf,
  entryOf,
  listOf,
  newKey,
  omit,
  type Operation,
  pathOf,
  readingOf,
  slotOf,
} from './draft'
import { parsePath, replayList } from './history'
import { sameValue } from './input'

/**
 * Estado de la revisión de un documento: lo que se ve, el borrador y lo que se ha enviado sin saber si llegó. Lo delicado es
 * `receive`, que encaja el borrador en una versión nueva (add-web-ui, decisión 7). Sin React.
 */
export interface ReviewState {
  document: ReviewDocument
  draft: Draft
  /** Peticiones sobre la versión actual que pueden haberse guardado. */
  sent: Sent[]
  /** Diálogo abierto, con la versión que se veía al abrirlo. */
  dialog: { type: DecisionType; version: number } | null
  /** Motivos escritos. Sobreviven al diálogo. */
  reasons: Record<DecisionType, string>
  notices: {
    /** Otra persona ha cambiado el documento y quedan cambios propios. */
    conflict: boolean
    /** Una corrección que se daba por perdida sí se guardó, y la persona había deshecho algo. */
    earlierSaved: boolean
    /** El documento ha cambiado con el diálogo abierto. */
    changed: boolean
    /** La revisión se ha cerrado y quedaba algo sin guardar. */
    closed: boolean
  }
  /** Quién cambió cada hueco desde la versión del borrador. */
  foreign: Record<string, string>
  /** Lo que escribió la persona y ya no tiene sitio: se enseña para copiarlo y no se envía nunca. */
  aside: Aside[]
}

export type DecisionType = 'APPROVAL' | 'REJECTION'

export type Sent = { version: number; reviewer: string } & (
  | { type: 'CORRECTION'; operations: Operation[]; draft: Draft }
  | { type: DecisionType; reason: string | null }
)

/** `path` es la ruta que tenía el campo o la entrada; la de una entrada nueva lleva `[]`. */
export type Aside =
  | { kind: 'edit'; path: string; edit: Edit; gone: boolean }
  | { kind: 'removed' | 'added'; path: string }
  | { kind: 'reason'; text: string }

const noNotices = { conflict: false, earlierSaved: false, changed: false, closed: false }

export function createReview(document: ReviewDocument): ReviewState {
  return {
    document,
    draft: createDraft(document.review.extraction),
    sent: [],
    dialog: null,
    reasons: { APPROVAL: '', REJECTION: '' },
    notices: noNotices,
    foreign: {},
    aside: [],
  }
}

export const isClosed = ({ review }: ReviewDocument) => review.status === 'APPROVED' || review.status === 'REJECTED'

/**
 * Recibe el documento de una carga o de la respuesta a una acción. `own` es la petición a la que responde, si se sabe.
 *
 * Con una versión nueva, primero se mira si la acción siguiente a la del borrador es propia; después, las demás son de otra
 * persona, y el borrador que quede se recoloca según el historial. Nunca se envía nada.
 */
export function receive(state: ReviewState, next: ReviewDocument, own?: Sent): ReviewState {
  const { version } = state.document.review
  if (next.review.version < version) {
    return state
  }
  if (next.review.version === version) {
    return { ...state, document: next }
  }
  const actions = next.review.history.filter((action) => action.version > version)
  const ownAction = actions.find((action) => action.version === version + 1)
  // La última, si hay varias iguales: es la que más se parece al borrador. Con otra, una línea nueva se guardaría dos veces.
  const mine = own ?? state.sent.findLast((sent) => sent.version === version && ownAction && matches(sent, ownAction))

  let draft = withoutNoops(state.document, state.draft)
  const aside = [...state.aside]
  const notices = { ...noNotices }
  if (mine?.type === 'CORRECTION' && ownAction) {
    const settled = settleOwn(state.document, draft, mine, ownAction)
    draft = settled.draft
    aside.push(...settled.aside)
    notices.earlierSaved = settled.undone
  }
  const foreignActions = mine ? actions.filter((action) => action !== ownAction) : actions
  const moved = followOthers(draft, foreignActions)
  draft = withoutSettled(next, moved.draft)
  aside.push(...moved.aside)

  let { dialog, reasons } = state
  const decided = mine !== undefined && mine.type !== 'CORRECTION'
  if (decided) {
    reasons = { APPROVAL: '', REJECTION: '' }
  } else if (dialog && isClosed(next)) {
    notices.closed = true
    const text = reasons[dialog.type].trim()
    if (text !== '') {
      aside.push({ kind: 'reason', text })
    }
  } else if (dialog) {
    notices.changed = true
  }
  dialog = null

  const pending = analyse(next, draft).count > 0
  if (pending && isClosed(next)) {
    aside.push(...leftovers(next, draft))
    draft = discard(draft)
    notices.closed = true
  } else if (pending && foreignActions.length > 0) {
    notices.conflict = true
  }
  const foreign = omit({ ...state.foreign, ...moved.changed }, (slot) => pathOf(slot, draft.entries) === null)
  return {
    document: next,
    draft,
    // La versión siguiente ya está ocupada: ninguna de las recordadas puede llegar a guardarse.
    sent: [],
    dialog,
    reasons,
    notices,
    foreign: notices.conflict ? foreign : {},
    aside,
  }
}

/** ¿Es esta acción del historial la petición enviada? Los textos se comparan como se enviaron. */
function matches(sent: Sent, action: ReviewAction): boolean {
  if (sent.type !== action.type || sent.reviewer !== action.reviewer) {
    return false
  }
  if (sent.type !== 'CORRECTION') {
    return sent.reason === action.reason
  }
  return (
    sent.operations.length === action.changes.length &&
    sent.operations.every((operation, index) => {
      const change = action.changes[index]
      const value = operation.op === 'SET' ? operation.value : null
      return change?.op === operation.op && change.path === operation.path && change.newValue === value
    })
  )
}

/** Quita los cambios que no cambian nada. Si no, al cambiar otra persona el campo, desharían lo suyo. */
function withoutNoops({ review: { extraction } }: ReviewDocument, draft: Draft): Draft {
  return extraction
    ? {
        ...draft,
        edits: omit(
          draft.edits,
          (slot) =>
            effectOf(draft.edits[slot], readingOf(extraction, draft.entries, slot), controlOf(extraction.type, slot))
              .kind === 'none',
        ),
      }
    : draft
}

/** Quita lo que la versión nueva ya tiene, también un valor confirmado que otra persona ha corregido a ese mismo. */
function withoutSettled(next: ReviewDocument, draft: Draft): Draft {
  const { extraction, correctedPaths } = next.review
  const result = withoutNoops(next, draft)
  return extraction
    ? {
        ...result,
        edits: omit(result.edits, (slot) => {
          const edit = result.edits[slot]
          const path = pathOf(slot, result.entries)
          return (
            edit?.kind === 'value' &&
            path !== null &&
            correctedPaths.includes(path) &&
            sameValue(controlOf(extraction.type, slot), edit.value, readingOf(extraction, result.entries, slot).value)
          )
        }),
      }
    : result
}

type Moved = { draft: Draft; aside: Aside[] }

/**
 * Una corrección propia que se ha guardado: se quita del borrador lo enviado, y cada entrada nueva enviada pasa a ser la del
 * documento, con su misma clave. Lo que la persona cambió después se conserva; lo que deshizo queda como se guardó.
 */
function settleOwn(
  before: ReviewDocument,
  draft: Draft,
  sent: Extract<Sent, { type: 'CORRECTION' }>,
  action: ReviewAction,
): Moved & { undone: boolean } {
  const type = before.review.extraction?.type ?? 'INVOICE'
  const sentValues = new Map(
    sent.operations.flatMap((operation) =>
      operation.op === 'SET' ? [[operation.slot, operation.value] as const] : [],
    ),
  )
  const sentRemovals = sent.draft.removed
  const sentAdditions = sent.draft.added
  const undone =
    sentRemovals.some((key) => !draft.removed.includes(key)) ||
    sentAdditions.some((key) => !draft.added.includes(key)) ||
    // Si después decidió borrar la entrada entera, no ha deshecho nada.
    [...sentValues.keys()].some((slot) => !(slot in draft.edits) && !draft.removed.includes(entryOf(slot) ?? ''))

  const aside: Aside[] = []
  const edits = omit(draft.edits, (slot) => {
    const edit = draft.edits[slot]
    const key = entryOf(slot)
    if (edit && key !== null && sentRemovals.includes(key)) {
      if (!draft.removed.includes(key)) {
        aside.push({ kind: 'edit', path: pathOf(slot, draft.entries) ?? slot, edit, gone: true })
      }
      return true
    }
    const wanted = edit?.kind === 'clear' ? null : edit?.kind === 'value' ? edit.value : undefined
    const saved = sentValues.get(slot)
    return wanted !== undefined && saved !== undefined && sameValue(controlOf(type, slot), wanted, saved)
  })
  const entries = Object.fromEntries(
    Object.entries(draft.entries).map(([list, keys]) => {
      const additions = sentAdditions.filter((key) => listOf(key) === list)
      return [list, replayList(keys, list, [action], () => additions.shift() ?? '')]
    }),
  )
  return {
    draft: {
      ...draft,
      entries,
      edits,
      added: draft.added.filter((key) => !sentAdditions.includes(key)),
      removed: draft.removed.filter((key) => !sentRemovals.includes(key)),
    },
    aside,
    undone,
  }
}

/** Sigue las acciones de otras personas: dónde acaba cada entrada, qué campos cambiaron y qué cambios se quedan sin sitio. */
function followOthers(draft: Draft, actions: ReviewAction[]): Moved & { changed: Record<string, string> } {
  const next = { ...draft }
  let changed: Record<string, string> = {}
  const aside: Aside[] = []
  for (const { changes, reviewer } of actions) {
    for (const change of changes) {
      const target = parsePath(change.path)
      if (!target) {
        continue
      }
      if (change.op === 'SET') {
        const slot = slotOf(change.path, next.entries)
        if (slot !== null) {
          changed = { ...changed, [slot]: reviewer }
        }
        continue
      }
      const keys = next.entries[target.root]
      const gone = change.op === 'REMOVE' && target.index !== null ? keys?.[target.index] : undefined
      if (gone !== undefined) {
        for (const [slot, edit] of Object.entries(next.edits)) {
          // Si la persona también iba a borrarla, no se pierde nada.
          if (entryOf(slot) === gone && !next.removed.includes(gone)) {
            aside.push({ kind: 'edit', path: pathOf(slot, next.entries) ?? slot, edit, gone: true })
          }
        }
        next.edits = omit(next.edits, (slot) => entryOf(slot) === gone)
        next.removed = next.removed.filter((key) => key !== gone)
        changed = omit(changed, (slot) => entryOf(slot) === gone)
      }
      if (keys) {
        next.entries = {
          ...next.entries,
          [target.root]: replayList(keys, target.root, [{ changes: [change] }], () => newKey(next, target.root)),
        }
      }
    }
  }
  return { draft: next, aside, changed }
}

/** Todo lo que queda en el borrador de un documento que ya no admite cambios. */
function leftovers(document: ReviewDocument, draft: Draft): Aside[] {
  const { operations, effects } = analyse(document, draft)
  const items: Aside[] = operations.flatMap((operation): Aside[] => {
    if (operation.op === 'REMOVE') {
      return [{ kind: 'removed', path: operation.path }]
    }
    return operation.op === 'ADD' ? [{ kind: 'added', path: operation.path }] : []
  })
  for (const slot of Object.keys(effects)) {
    const edit = draft.edits[slot]
    const key = entryOf(slot)
    if (edit) {
      const path = pathOf(slot, draft.entries) ?? slot.replace(key ?? '', `${listOf(key ?? '')}[]`)
      items.push({ kind: 'edit', path, edit, gone: false })
    }
  }
  return items
}
