import { type FieldControl, fields as catalog } from '@/api/catalog'
import type { Extraction, Finding, ReviewDocument } from '@/api/schemas'
import type { MessageKey } from '@/i18n'
import { type FieldDefinition, fieldGroups } from './fieldGroups'
import { originalIndexes, parsePath } from './history'

/**
 * Lo que enseña la pantalla de un documento, calculado a partir de la respuesta de la API y sin React: los campos actuales
 * por grupos, con el estado de su evidencia, lo que extrajo el LLM si una persona lo cambió, y los hallazgos en su sitio.
 */
export interface DocumentView {
  currency: string | null
  groups: GroupView[]
  findings: PlacedFinding[]
}

export interface GroupView {
  id: string
  label: MessageKey
  /** Campos, si no es una lista. */
  fields: FieldView[]
  entries: EntryView[] | null
  findings: Finding[]
}

export interface EntryView {
  path: string
  label: 'entry.line' | 'entry.tax'
  number: number
  addedByHand: boolean
  fields: FieldView[]
  findings: Finding[]
}

export type EvidenceState = 'supported' | 'unsupported' | 'corrected' | 'cleared' | 'absent' | 'unrecognised'

/** Un valor del documento, como cadena canónica, o el texto que la API no supo interpretar (`rawValue`). */
export interface Reading {
  value: string | null
  rawValue: string | null
  page: number | null
  quote: string | null
}

export interface FieldView extends Reading {
  path: string
  label: MessageKey
  format: ValueFormat
  state: EvidenceState
  /** Lo que extrajo el LLM, si una persona lo ha cambiado y la entrada no es nueva. */
  original: Reading | null
  findings: Finding[]
}

/** Un hallazgo y el sitio de la pantalla donde también se ve, o `null` si su ruta no se reconoce. */
export interface PlacedFinding {
  finding: Finding
  target: string | null
}

/** Cómo se escribe un valor: el control de su campo, con los números separados por lo que significan. */
export type ValueFormat = Exclude<FieldControl, 'decimal'> | 'amount' | 'quantity' | 'percentage'

export function buildDocumentView(document: ReviewDocument): DocumentView | null {
  return document.review.extraction && buildView(document, document.review.extraction)
}

function buildView(document: ReviewDocument, extraction: Extraction): DocumentView {
  const { validation, correctedPaths, history } = document.review
  const findings = validation?.findings ?? []
  const findingsAt = (path: string | null) => findings.filter((finding) => finding.path === path)
  const placed = new Set<string>()

  function buildField({ name, label }: FieldDefinition, parent: string, originalParent: string | null): FieldView {
    const path = join(parent, name)
    placed.add(path)
    const current = readingAt(extraction, path)
    const ownFindings = findingsAt(path)
    const corrected = correctedPaths.includes(path)
    return {
      ...current,
      path,
      label,
      format: formatOf(extraction.type, path),
      state: stateOf(current, corrected, ownFindings),
      original:
        corrected && document.extraction && originalParent !== null
          ? readingAt(document.extraction, join(originalParent, name))
          : null,
      findings: ownFindings,
    }
  }

  const groups = fieldGroups[extraction.type].map(({ label, path, entry, fields }): GroupView => {
    if (path !== null) {
      placed.add(path)
    }
    const base = { id: path ?? label, label, findings: findingsAt(path) }
    if (!entry || path === null) {
      return { ...base, fields: fields.map((field) => buildField(field, path ?? '', path ?? '')), entries: null }
    }
    const origins = originalIndexes(path, entriesOf(document.extraction, path), history)
    const entries = Array.from({ length: entriesOf(extraction, path) }, (_, position): EntryView => {
      const entryPath = `${path}[${position}]`
      const origin = origins[position] ?? null
      placed.add(entryPath)
      return {
        path: entryPath,
        label: entry,
        number: position + 1,
        addedByHand: origin === null,
        fields: fields.map((field) => buildField(field, entryPath, origin === null ? null : `${path}[${origin}]`)),
        findings: findingsAt(entryPath),
      }
    })
    return { ...base, fields: [], entries }
  })

  return {
    currency: readingAt(extraction, 'currency').value,
    groups,
    findings: findings.map((finding) => ({ finding, target: placed.has(finding.path) ? finding.path : null })),
  }
}

/** Campos de una entrada que aún no existe, todos ausentes. */
export function newEntryFields(type: Extraction['type'], list: string): FieldView[] {
  const group = fieldGroups[type].find(({ path }) => path === list)
  return (group?.fields ?? []).map(({ name, label }) => ({
    path: `${list}[].${name}`,
    label,
    format: formatOf(type, `${list}[].${name}`),
    state: 'absent',
    original: null,
    findings: [],
    value: null,
    rawValue: null,
    page: null,
    quote: null,
  }))
}

function join(parent: string, name: string): string {
  return parent === '' ? name : `${parent}.${name}`
}

function stateOf({ value, rawValue, page, quote }: Reading, corrected: boolean, findings: Finding[]): EvidenceState {
  if (corrected) {
    return value === null ? 'cleared' : 'corrected'
  }
  if (rawValue !== null) {
    return 'unrecognised'
  }
  if (value === null) {
    return 'absent'
  }
  const unsupported = page === null || quote === null || findings.some(({ code }) => code === 'SIN_RESPALDO')
  return unsupported ? 'unsupported' : 'supported'
}

/** Valor de una ruta. Los que tienen un formato no reconocido están aparte, en `formatIssues`. */
export function readingAt(extraction: Extraction, path: string): Reading {
  const issue = extraction.formatIssues.find((candidate) => candidate.path === path)
  if (issue) {
    return { value: null, rawValue: issue.rawValue, page: issue.page, quote: issue.quote }
  }
  const field = path
    .split(/[.[\]]+/)
    .filter(Boolean)
    .reduce<unknown>((node, key) => (node as Record<string, unknown> | undefined)?.[key], extraction.fields) as
    | { value: string | number | boolean | null; page: number | null; quote: string | null }
    | undefined
  return {
    value: field?.value === null || field?.value === undefined ? null : String(field.value),
    rawValue: null,
    page: field?.page ?? null,
    quote: field?.quote ?? null,
  }
}

export function entriesOf(extraction: Extraction | null, list: string): number {
  const entries = (extraction?.fields as Record<string, unknown> | undefined)?.[list]
  return Array.isArray(entries) ? entries.length : 0
}

/** Formato de un campo del catálogo. Una ruta desconocida se escribe tal cual. */
export function formatOf(type: Extraction['type'], path: string): ValueFormat {
  const control = (catalog[type] as Record<string, FieldControl>)[path.replace(/\[\d+\]/g, '[]')]
  if (control !== 'decimal') {
    return control ?? 'text'
  }
  switch (path.split('.').at(-1)) {
    case 'rate':
      return 'percentage'
    case 'quantity':
    case 'totalWeight':
      return 'quantity'
    default:
      return 'amount'
  }
}

/** Nombre de una ruta, en trozos que se traducen por separado: grupo o entrada y, si lo hay, campo. */
export type PathName = ({ key: MessageKey } | { key: 'entry.line' | 'entry.tax'; number: number })[]

export function namePath(type: Extraction['type'], path: string): PathName | null {
  const parsed = parsePath(path)
  if (!parsed) {
    return null
  }
  const { root, index, leaf } = parsed
  const group = fieldGroups[type].find((candidate) => candidate.path === root)
  if (!group) {
    const field = fieldGroups[type]
      .filter((candidate) => candidate.path === null)
      .flatMap((candidate) => candidate.fields)
      .find(({ name }) => name === path)
    return field ? [{ key: field.label }] : null
  }
  // En una lista, un campo está siempre dentro de una entrada; en un objeto no hay entradas.
  if (group.entry ? index === null && leaf !== null : index !== null) {
    return null
  }
  const name: PathName =
    index !== null && group.entry ? [{ key: group.entry, number: index + 1 }] : [{ key: group.label }]
  if (leaf === null) {
    return name
  }
  const field = group.fields.find((candidate) => candidate.name === leaf)
  return field ? [...name, { key: field.label }] : null
}
