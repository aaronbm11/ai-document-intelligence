import { type FieldControl, fields as catalog } from '@/api/catalog'
import type { Extraction, ReviewDocument } from '@/api/schemas'
import type { Language } from '@/i18n'
import { entriesOf, type Reading, readingAt } from './documentView'
import { parsePath } from './history'
import { cleanText, type InputError, type Parsed, parseInput, sameValue } from './input'

/**
 * Borrador de correcciones (add-web-ui, decisión 7), sin React. No guarda operaciones, sino el resultado que quiere la
 * persona. Cada entrada de una lista tiene una clave estable (`lines:3`), así que un cambio no depende de su puesto, que
 * otra persona puede mover.
 */
export interface Draft {
  /** Claves de las entradas del documento, por lista y en su orden actual. */
  entries: Record<string, string[]>
  /** Entradas nuevas, en el orden en que se añadieron. */
  added: string[]
  /** Entradas del documento que se van a borrar. Sus cambios se conservan, por si se deshace. */
  removed: string[]
  /** Cambios por hueco: la ruta de un campo (`total`) o la clave de su entrada y su nombre (`lines:3.amount`). */
  edits: Record<string, Edit>
  nextKey: number
}

/** Lo que la persona quiere en un campo. `language` es el idioma en el que escribió el texto. */
export type Edit =
  | { kind: 'value'; value: string; text: string; language: Language; confirmed?: true }
  | { kind: 'blank' }
  | { kind: 'clear' }
  | { kind: 'error'; error: InputError; text: string; language: Language; confirmed?: true }

/** Operación de la API. `slot` es el hueco, o la clave de la entrada, del que sale. */
export type Operation =
  | { op: 'SET'; path: string; value: string | null; slot: string }
  | { op: 'REMOVE' | 'ADD'; path: string; slot: string }

export const MAX_OPERATIONS = 100

const absent: Reading = { value: null, rawValue: null, page: null, quote: null }

export function createDraft(extraction: Extraction | null): Draft {
  const draft: Draft = { entries: {}, added: [], removed: [], edits: {}, nextKey: 0 }
  if (extraction) {
    for (const list of listsOf(extraction.type)) {
      draft.entries[list] = Array.from({ length: entriesOf(extraction, list) }, () => newKey(draft, list))
    }
  }
  return draft
}

/** Clave nueva. Cambia `draft`, que tiene que ser una copia propia. */
export function newKey(draft: Draft, list: string): string {
  return `${list}:${draft.nextKey++}`
}

export function listsOf(type: Extraction['type']): string[] {
  return [...new Set(Object.keys(catalog[type]).flatMap((path) => (path.includes('[]') ? [path.split('[]')[0] ?? ''] : [])))]
}

export const listOf = (key: string) => key.slice(0, key.indexOf(':'))

/** Clave de la entrada de un hueco, o `null` si el campo no está en una lista. */
export function entryOf(slot: string): string | null {
  return slot.includes(':') ? slot.slice(0, slot.indexOf('.')) : null
}

const leafOf = (slot: string) => slot.slice(slot.indexOf('.') + 1)

/** Hueco de una ruta del documento, o `null` si no es un campo suyo. */
export function slotOf(path: string, entries: Draft['entries']): string | null {
  const parsed = parsePath(path)
  if (!parsed || parsed.index === null) {
    return path
  }
  const key = entries[parsed.root]?.[parsed.index]
  return key && parsed.leaf ? `${key}.${parsed.leaf}` : null
}

/** Ruta actual de un hueco, o `null` si su entrada no está en el documento. */
export function pathOf(slot: string, entries: Draft['entries']): string | null {
  const key = entryOf(slot)
  if (key === null) {
    return slot
  }
  const index = entries[listOf(key)]?.indexOf(key) ?? -1
  return index === -1 ? null : `${listOf(key)}[${index}].${leafOf(slot)}`
}

export function controlOf(type: Extraction['type'], slot: string): FieldControl {
  const key = entryOf(slot)
  const path = key === null ? slot : `${listOf(key)}[].${leafOf(slot)}`
  return (catalog[type] as Record<string, FieldControl>)[path] ?? 'text'
}

/** Valor del documento en un hueco. El de una entrada nueva está ausente. */
export function readingOf(extraction: Extraction, entries: Draft['entries'], slot: string): Reading {
  const path = pathOf(slot, entries)
  return path === null ? absent : readingAt(extraction, path)
}

// --- Lo que hace la persona. Cada función devuelve un borrador nuevo. ---

/** Escribe en un control. `badInput` es una fecha a medias, que el navegador entrega como texto vacío. */
export function write(
  draft: Draft,
  slot: string,
  control: FieldControl,
  { text, badInput = false }: { text: string; badInput?: boolean },
  language: Language,
): Draft {
  const parsed = parseInput(control, text, language)
  const edit: Edit = badInput
    ? { kind: 'error', error: { kind: 'incompleteDate' }, text, language }
    : parsed.kind === 'blank'
      ? parsed
      : { ...parsed, text, language }
  return withEdit(draft, slot, edit)
}

/** «Dejar vacío» y, en la firma de recepción, «No consta»: lo único que envía `null`. */
export function clear(draft: Draft, slot: string): Draft {
  return withEdit(draft, slot, { kind: 'clear' })
}

/**
 * «Confirmar valor»: se envía el mismo valor, que es como la API registra que una persona lo da por bueno. Un texto se convierte
 * antes, como en su control, y si no se puede guardar es el mismo error que al escribirlo.
 */
export function confirm(draft: Draft, slot: string, control: FieldControl, value: string, language: Language): Draft {
  const text = control === 'text' ? cleanText(value) : value
  const parsed: Parsed = control === 'text' ? parseInput(control, text, language) : { kind: 'value', value }
  return withEdit(draft, slot, parsed.kind === 'blank' ? parsed : { ...parsed, text, language, confirmed: true })
}

export function undoEdit(draft: Draft, slot: string): Draft {
  return { ...draft, edits: omit(draft.edits, (candidate) => candidate === slot) }
}

export function addEntry(draft: Draft, list: string): Draft {
  const next = { ...draft }
  next.added = [...draft.added, newKey(next, list)]
  return next
}

/** Borra una entrada: una nueva desaparece sin más y una del documento queda marcada. */
export function removeEntry(draft: Draft, key: string): Draft {
  if (draft.added.includes(key)) {
    return {
      ...draft,
      added: draft.added.filter((candidate) => candidate !== key),
      edits: omit(draft.edits, (slot) => entryOf(slot) === key),
    }
  }
  return draft.removed.includes(key) ? draft : { ...draft, removed: [...draft.removed, key] }
}

export function undoRemove(draft: Draft, key: string): Draft {
  return { ...draft, removed: draft.removed.filter((candidate) => candidate !== key) }
}

/** Sin cambios, sobre el mismo documento. Las claves siguen: puede haber una petición perdida que las use. */
export function discard(draft: Draft): Draft {
  return { ...draft, added: [], removed: [], edits: {} }
}

function withEdit(draft: Draft, slot: string, edit: Edit): Draft {
  return { ...draft, edits: { ...draft.edits, [slot]: edit } }
}

export function omit<T>(record: Record<string, T>, drop: (key: string) => boolean): Record<string, T> {
  return Object.fromEntries(Object.entries(record).filter(([key]) => !drop(key)))
}

// --- Lo que sale del borrador ---

/** Efecto de un cambio sobre un valor: ninguno, un valor que se enviará (`null` lo vacía) o un error que impide guardar. */
export type Effect = { kind: 'none' } | { kind: 'set'; value: string | null } | { kind: 'error'; error: InputError }

export function effectOf(edit: Edit | undefined, reading: Reading, control: FieldControl): Effect {
  const empty = reading.value === null && reading.rawValue === null
  switch (edit?.kind) {
    case undefined:
      return { kind: 'none' }
    case 'error': {
      // Un texto demasiado largo del documento, vuelto a dejar como estaba.
      const untouched =
        control === 'text' && !edit.confirmed && reading.value !== null && edit.text.trim() === cleanText(reading.value)
      return untouched ? { kind: 'none' } : { kind: 'error', error: edit.error }
    }
    case 'blank':
      // Borrar el texto no vacía el campo.
      return empty ? { kind: 'none' } : { kind: 'error', error: { kind: 'blank' } }
    case 'clear':
      return empty ? { kind: 'none' } : { kind: 'set', value: null }
    case 'value':
      return !edit.confirmed && sameValue(control, edit.value, reading.value)
        ? { kind: 'none' }
        : { kind: 'set', value: edit.value }
  }
}

export interface Analysis {
  /** Un cambio por campo de lo que ya existía, por entrada borrada y por entrada nueva. */
  count: number
  operations: Operation[]
  /** Efecto de cada hueco que tiene alguno, sin los de las entradas que se van a borrar. */
  effects: Record<string, Effect>
  hasErrors: boolean
}

/**
 * Operaciones de un borrador: los `SET` sobre lo que existe, con sus índices actuales; los `REMOVE`, de mayor a menor
 * índice; y cada entrada nueva con sus `SET`, en el puesto que tendrá. Así ninguna depende de un índice que otra mueve.
 */
export function analyse(document: ReviewDocument, draft: Draft): Analysis {
  const result: Analysis = { count: 0, operations: [], effects: {}, hasErrors: false }
  const extraction = document.review.extraction
  if (!extraction) {
    return result
  }
  const { type } = extraction
  const { entries, added, removed, edits } = draft
  const names = Object.keys(catalog[type])

  /** Anota el efecto de un hueco y, si lo hay, su `SET` en `path`. Devuelve si cambia algo. */
  function visit(slot: string, path: string): boolean {
    const effect = effectOf(edits[slot], readingOf(extraction as Extraction, entries, slot), controlOf(type, slot))
    if (effect.kind === 'none') {
      return false
    }
    result.effects[slot] = effect
    if (effect.kind === 'error') {
      result.hasErrors = true
    } else {
      result.operations.push({ op: 'SET', path, value: effect.value, slot })
    }
    return true
  }
  const leaves = (list: string) => names.filter((name) => name.startsWith(`${list}[].`)).map((name) => leafOf(name))

  for (const name of names.filter((candidate) => !candidate.includes('[]'))) {
    result.count += Number(visit(name, name))
  }
  for (const list of listsOf(type)) {
    entries[list]?.forEach((key, index) => {
      if (!removed.includes(key)) {
        for (const leaf of leaves(list)) {
          result.count += Number(visit(`${key}.${leaf}`, `${list}[${index}].${leaf}`))
        }
      }
    })
  }
  const lengths: Record<string, number> = {}
  for (const list of listsOf(type)) {
    const keys = entries[list] ?? []
    lengths[list] = keys.length
    for (const [index, key] of [...keys.entries()].toReversed()) {
      if (removed.includes(key)) {
        result.operations.push({ op: 'REMOVE', path: `${list}[${index}]`, slot: key })
        result.count++
        lengths[list]--
      }
    }
  }
  for (const key of added) {
    const list = listOf(key)
    const index = lengths[list] ?? 0
    lengths[list] = index + 1
    result.operations.push({ op: 'ADD', path: list, slot: key })
    result.count++
    for (const leaf of leaves(list)) {
      visit(`${key}.${leaf}`, `${list}[${index}].${leaf}`)
    }
  }
  return result
}
