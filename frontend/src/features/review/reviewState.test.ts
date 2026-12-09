/* oxlint-disable typescript/no-non-null-assertion -- el modelo sabe qué existe; si se equivoca, el test tiene que fallar. */
import { describe, expect, test } from 'vitest'
import type { ReviewAction, ReviewDocument } from '@/api/schemas'
import { contractJson } from '@/test/contract'
import { addEntry, analyse, clear, confirm, removeEntry, undoEdit, undoRemove, write } from './draft'
import { createReview, receive, type ReviewState, type Sent } from './reviewState'

/**
 * Modelo del servidor para probar que ningún cambio acaba donde no debe. No comparte código con la implementación: cada línea
 * es un objeto con su identidad (`uid`), y lo que quiere la persona se apunta sobre esa identidad, nunca sobre un puesto.
 */
interface Row {
  uid: string
  values: Record<string, string | null>
  corrected: Set<string>
}

type Change = { op: 'SET' | 'ADD' | 'REMOVE'; path: string; value?: string | null }

const lists = ['lines', 'taxBreakdown'] as const
const leaves = {
  lines: ['description', 'quantity', 'unitPrice', 'amount'],
  taxBreakdown: ['base', 'rate', 'amount'],
}
const scalars = ['total', 'taxableBase', 'paymentMethod']

class Server {
  version = 0
  closed = false
  history: ReviewAction[] = []
  root: Row = { uid: 'root', values: { total: '1', taxableBase: '2', paymentMethod: null }, corrected: new Set() }
  rows: Record<(typeof lists)[number], Row[]> = { lines: [], taxBreakdown: [] }
  #uids = 0

  constructor(lineCount: number, taxCount: number) {
    for (const [list, count] of [['lines', lineCount], ['taxBreakdown', taxCount]] as const) {
      for (let i = 0; i < count; i++) {
        this.#add(list)
        this.rows[list].at(-1)!.values[leaves[list].at(-1)!] = String(i + 1)
      }
    }
  }

  #add(list: (typeof lists)[number]) {
    const values = Object.fromEntries(leaves[list].map((leaf) => [leaf, null]))
    this.rows[list].push({ uid: `u${this.#uids++}`, values, corrected: new Set() })
  }

  apply(reviewer: string, changes: Change[]) {
    const applied = changes.map(({ op, path, value = null }) => {
      const [, name = '', index, leaf] = /^([a-zA-Z]+)(?:\[(\d+)\])?(?:\.(\w+))?$/.exec(path) ?? []
      const rows = this.rows[name as 'lines']
      if (op === 'ADD') {
        this.#add(name as 'lines')
      } else if (op === 'REMOVE') {
        expect(rows[Number(index)], path).toBeDefined()
        rows.splice(Number(index), 1)
      } else {
        const row = index === undefined ? this.root : rows[Number(index)]
        const field = leaf ?? name
        expect(row?.values, path).toHaveProperty(field)
        row!.values[field] = value
        row!.corrected.add(field)
      }
      return { op, path, previousValue: null, newValue: value, removedEntry: null }
    })
    this.version++
    this.history.push({
      version: this.version,
      type: 'CORRECTION',
      reviewer,
      reason: null,
      createdAt: '2026-12-09T09:30:00Z',
      changes: applied,
    })
  }

  /** Documento de la API, con las rutas que tienen ahora los campos. */
  document(): ReviewDocument {
    const document = contractJson<ReviewDocument>('invoice-valid.json')
    const fields = document.review.extraction!.fields as unknown as Record<string, unknown>
    const correctedPaths: string[] = scalars.filter((name) => this.root.corrected.has(name))
    for (const name of scalars) {
      fields[name] = field(this.root.values[name] ?? null)
    }
    for (const list of lists) {
      fields[list] = this.rows[list].map((row, index) => {
        correctedPaths.push(...[...row.corrected].map((leaf) => `${list}[${index}].${leaf}`))
        return Object.fromEntries(Object.entries(row.values).map(([leaf, value]) => [leaf, field(value)]))
      })
    }
    Object.assign(document.review, {
      version: this.version,
      status: this.closed ? 'APPROVED' : 'PENDING',
      correctedPaths,
      history: structuredClone(this.history),
    })
    return document
  }

  copy(): Server {
    const copy = new Server(0, 0)
    copy.version = this.version
    copy.#uids = this.#uids
    copy.root = structuredClone(this.root)
    copy.rows = structuredClone(this.rows)
    return copy
  }
}

/** Lo que quiere la persona, por identidad. Una entrada nueva usa la clave del borrador hasta que existe. */
interface Wishes {
  values: Map<string, string | null>
  removed: Set<string>
  added: string[]
}

const copyWishes = ({ values, removed, added }: Wishes): Wishes => ({
  values: new Map(values),
  removed: new Set(removed),
  added: [...added],
})

/** Generador con semilla (mulberry32): un fallo se repite siempre. */
function random(seed: number) {
  let state = seed
  const next = () => {
    state = (state + 0x6d2b79f5) | 0
    let t = Math.imul(state ^ (state >>> 15), 1 | state)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
  const below = (limit: number) => Math.floor(next() * limit)
  return { below, pick: <T>(items: readonly T[]) => items[below(items.length)] as T, chance: (p: number) => next() < p }
}

const field = (value: string | null) => ({ value, page: null, quote: null })
const contentOf = (sent: Sent) =>
  sent.type === 'CORRECTION' && JSON.stringify(sent.operations.map((operation) => ({ ...operation, slot: '' })))
const isText = (leaf: string) => leaf === 'description' || leaf === 'paymentMethod'
const everyRow = (server: Server) => lists.flatMap((list) => server.rows[list].map((row) => ({ list, row })))

/** Una persona que revisa con la web y otra que cambia lo mismo entretanto. Tras cada paso se comprueba lo que se guardaría. */
function play(seed: number) {
  const { below, pick, chance } = random(seed)
  const server = new Server(1 + below(4), below(3))
  let state = createReview(server.document())
  let wishes: Wishes = { values: new Map(), removed: new Set(), added: [] }
  /** Lo que la persona ve: los valores de la última versión recibida, por identidad. */
  let seen = server.copy()
  /** Identidad de cada clave del borrador. */
  const uidOf = new Map<string, string>()
  const gone: string[] = []
  const pendingWishes = new Map<Sent, { wishes: Wishes; created: Map<string, string> | null }>()
  const learnKeys = () => {
    for (const list of lists) {
      state.draft.entries[list]?.forEach((key, index) => uidOf.set(key, seen.rows[list][index]!.uid))
    }
  }
  learnKeys()

  const seenValue = (uid: string, leaf: string) =>
    uid === 'root'
      ? (seen.root.values[leaf] ?? null)
      : (everyRow(seen).find(({ row }) => row.uid === uid)?.row.values[leaf] ?? null)

  function edit() {
    const action = below(10)
    const existing = lists.flatMap((list) => (state.draft.entries[list] ?? []).map((key) => ({ list, key })))
    const fresh = state.draft.added.map((key) => ({ list: key.split(':')[0] as (typeof lists)[number], key }))
    if (action < 6) {
      const target = chance(0.3) ? null : pick([...existing, ...fresh])
      if (target && state.draft.removed.includes(target.key)) {
        return
      }
      const leaf = target ? pick(leaves[target.list]) : pick(scalars)
      const slot = target ? `${target.key}.${leaf}` : leaf
      const uid = target ? (uidOf.get(target.key) ?? target.key) : 'root'
      const wish = `${uid} ${leaf}`
      const base = seenValue(uid, leaf)
      if (chance(0.15)) {
        state = { ...state, draft: undoEdit(state.draft, slot) }
        wishes.values.delete(wish)
      } else if (chance(0.2)) {
        state = { ...state, draft: clear(state.draft, slot) }
        if (base === null) {
          wishes.values.delete(wish)
        } else {
          wishes.values.set(wish, null)
        }
      } else {
        const value = String(1 + below(4))
        state = { ...state, draft: write(state.draft, slot, isText(leaf) ? 'text' : 'decimal', { text: value }, 'es') }
        if (base === value) {
          wishes.values.delete(wish)
        } else {
          wishes.values.set(wish, value)
        }
      }
    } else if (action < 8 && existing.length + fresh.length > 0) {
      const { key } = pick([...existing, ...fresh])
      const uid = uidOf.get(key) ?? key
      if (state.draft.added.includes(key)) {
        state = { ...state, draft: removeEntry(state.draft, key) }
        wishes.added = wishes.added.filter((candidate) => candidate !== key)
        for (const wish of [...wishes.values.keys()].filter((candidate) => candidate.startsWith(`${key} `))) {
          wishes.values.delete(wish)
        }
      } else if (state.draft.removed.includes(key)) {
        state = { ...state, draft: undoRemove(state.draft, key) }
        wishes.removed.delete(uid)
      } else {
        state = { ...state, draft: removeEntry(state.draft, key) }
        wishes.removed.add(uid)
      }
    } else {
      state = { ...state, draft: addEntry(state.draft, pick(lists)) }
      wishes.added.push(state.draft.added.at(-1)!)
    }
  }

  function interfere() {
    const changes: Change[] = []
    const lengths = { lines: server.rows.lines.length, taxBreakdown: server.rows.taxBreakdown.length }
    for (let i = 0; i <= below(4); i++) {
      const list = pick(lists)
      const kind = below(4)
      if (kind === 0) {
        changes.push({ op: 'ADD', path: list })
        lengths[list]++
      } else if (kind === 1 && lengths[list] > 0) {
        changes.push({ op: 'REMOVE', path: `${list}[${below(lengths[list])}]` })
        lengths[list]--
      } else if (kind === 2 && lengths[list] > 0) {
        const value = chance(0.2) ? null : String(1 + below(4))
        changes.push({ op: 'SET', path: `${list}[${below(lengths[list])}].${pick(leaves[list])}`, value })
      } else {
        changes.push({ op: 'SET', path: pick(scalars), value: String(1 + below(4)) })
      }
    }
    server.apply('Luis Gil', changes)
  }

  /** Aplica al modelo lo que la persona quería al enviar, por identidad, cuando el servidor lo guarda. */
  function commit(sent: Extract<Sent, { type: 'CORRECTION' }>) {
    const before = new Set(everyRow(server).map(({ row }) => row.uid))
    server.apply(
      'Ana López',
      sent.operations.map((operation) => ({
        op: operation.op,
        path: operation.path,
        ...(operation.op === 'SET' ? { value: operation.value } : {}),
      })),
    )
    const created = new Map<string, string>()
    for (const list of lists) {
      const uids = server.rows[list].map(({ uid }) => uid).filter((uid) => !before.has(uid))
      pendingWishes
        .get(sent)!
        .wishes.added.filter((key) => key.startsWith(list))
        .forEach((key, index) => created.set(key, uids[index]!))
    }
    pendingWishes.get(sent)!.created = created
  }

  function send() {
    const { operations, hasErrors } = analyse(state.document, state.draft)
    if (operations.length === 0 || hasErrors) {
      return
    }
    const { version } = state.document.review
    const sent: Extract<Sent, { type: 'CORRECTION' }> = {
      type: 'CORRECTION',
      version,
      reviewer: 'Ana López',
      operations,
      draft: state.draft,
    }
    pendingWishes.set(sent, { wishes: copyWishes(wishes), created: null })
    const accepted = server.version === version
    const fate = below(3)
    // Se recuerda desde que se envía, también si la respuesta es un 409.
    state = { ...state, sent: [...state.sent, sent] }
    if (fate === 0) {
      // No ha llegado.
      return
    }
    if (!accepted) {
      load()
    } else {
      commit(sent)
      // Con 2 se ha guardado, pero la respuesta se ha perdido.
      if (fate === 1) {
        load(sent)
      }
    }
  }

  function load(own?: Sent) {
    const before = state
    const next = server.document()
    state = receive(state, next, own)
    if (next.review.version === before.document.review.version) {
      expect(state.draft).toBe(before.draft)
      return
    }
    // Cada petición guardada se descuenta de lo que quería la persona.
    const requests = [...pendingWishes]
    const arrived = requests.find(([, { created }]) => created !== null)
    if (arrived) {
      // Dos peticiones iguales no se distinguen: lo que cuenta es lo que quería la persona en la última.
      const saved = requests.findLast(([sent]) => contentOf(sent) === contentOf(arrived[0]))![1]
      const uids = [...arrived[1].created!.values()]
      const created = new Map(
        lists.flatMap((list) => saved.wishes.added.filter((key) => key.startsWith(list))).map((key, i) => [key, uids[i]!]),
      )
      const rename = (wish: string) => {
        const [id = '', leaf] = wish.split(' ')
        return `${created.get(id) ?? id} ${leaf}`
      }
      const savedValues = new Map([...saved.wishes.values].map(([wish, value]) => [rename(wish), value]))
      wishes = {
        values: new Map(
          [...wishes.values].map(([wish, value]) => [rename(wish), value] as const).filter(
            // Lo enviado bajo un borrado no se envió de verdad, pero la entrada ya no está.
            ([wish, value]) => !(savedValues.has(wish) && savedValues.get(wish) === value && !saved.wishes.removed.has(wish.split(' ')[0]!)),
          ),
        ),
        removed: new Set([...wishes.removed].filter((uid) => !saved.wishes.removed.has(uid))),
        added: wishes.added.filter((key) => !created.has(key)),
      }
      for (const uid of saved.wishes.removed) {
        // Borrado también ahora en el borrador: sus cambios no interesan a nadie.
        if (before.draft.removed.some((key) => uidOf.get(key) === uid)) {
          dropWishes(uid)
        }
      }
    }
    pendingWishes.clear()
    seen = server.copy()
    learnKeys()
    const alive = new Set(['root', ...wishes.added, ...everyRow(server).map(({ row }) => row.uid)])
    for (const uid of [...wishes.removed].filter((candidate) => !alive.has(candidate))) {
      wishes.removed.delete(uid)
      dropWishes(uid)
    }
    for (const [wish, value] of wishes.values) {
      const [uid = '', leaf = ''] = wish.split(' ')
      if (!alive.has(uid)) {
        gone.push(`${leaf}=${value}`)
        wishes.values.delete(wish)
      } else if (!wishes.added.includes(uid) && seenValue(uid, leaf) === value) {
        wishes.values.delete(wish)
      }
    }
  }

  function dropWishes(uid: string) {
    for (const wish of [...wishes.values.keys()].filter((candidate) => candidate.startsWith(`${uid} `))) {
      wishes.values.delete(wish)
    }
  }

  /** Guardar ahora deja exactamente lo que se ve más lo que quiere la persona, en las mismas líneas. */
  function check() {
    const { operations, count } = analyse(state.document, state.draft)
    const actual = seen.copy()
    actual.apply('Ana López', operations)
    const expected = seen.copy()
    const set = (row: Row, id: string) => {
      for (const [wish, value] of wishes.values) {
        const [uid, leaf = ''] = wish.split(' ')
        if (uid === id) {
          row.values[leaf] = value
          row.corrected.add(leaf)
        }
      }
    }
    set(expected.root, 'root')
    for (const list of lists) {
      expected.rows[list] = expected.rows[list].filter(({ uid }) => !wishes.removed.has(uid))
      expected.rows[list].forEach((row) => set(row, row.uid))
      for (const key of wishes.added.filter((candidate) => candidate.startsWith(list))) {
        const row: Row = {
          uid: key,
          values: Object.fromEntries(leaves[list].map((leaf) => [leaf, null])),
          corrected: new Set(),
        }
        set(row, key)
        expected.rows[list].push(row)
      }
    }
    const known = new Set(everyRow(seen).map(({ row }) => row.uid))
    const contents = ({ root, rows }: Server) => ({
      root: [root.values, [...root.corrected].toSorted()],
      rows: lists.map((list) =>
        rows[list].map(({ uid, values, corrected }) => [known.has(uid) ? uid : 'nueva', values, [...corrected].toSorted()]),
      ),
    })
    expect(contents(actual), `semilla ${seed}`).toEqual(contents(expected))
    const ignored = [...wishes.values.keys()].filter((wish) => {
      const uid = wish.split(' ')[0] ?? ''
      return wishes.removed.has(uid) || wishes.added.includes(uid)
    })
    expect(count, `semilla ${seed}`).toBe(
      wishes.values.size - ignored.length + wishes.removed.size + wishes.added.length,
    )
    // Lo que se queda sin sitio se enseña: ni se pierde ni se repite.
    const shown = state.aside.map((item) => {
      expect(item.kind).toBe('edit')
      return item.kind === 'edit'
        ? `${item.path.split('.')[1]}=${item.edit.kind === 'value' ? item.edit.value : null}`
        : ''
    })
    expect(shown.toSorted(), `semilla ${seed}`).toEqual(gone.toSorted())
  }

  const stats = { conflicts: 0, earlierSaved: 0, gone: 0 }
  for (let step = 0; step < 40; step++) {
    const kind = below(10)
    if (kind < 6) {
      edit()
    } else if (kind < 7) {
      interfere()
    } else if (kind < 9) {
      send()
    } else {
      load()
    }
    check()
    stats.conflicts += Number(state.notices.conflict)
    stats.earlierSaved += Number(state.notices.earlierSaved)
  }
  stats.gone = gone.length
  return stats
}

test('en secuencias aleatorias, ningún cambio acaba en otra línea, se duplica ni se pierde', () => {
  const total = { conflicts: 0, earlierSaved: 0, gone: 0 }
  for (let seed = 1; seed <= 600; seed++) {
    const stats = play(seed)
    total.conflicts += stats.conflicts
    total.earlierSaved += stats.earlierSaved
    total.gone += stats.gone
  }
  // Las secuencias pasan de verdad por los casos difíciles.
  expect(total.conflicts).toBeGreaterThan(500)
  expect(total.earlierSaved).toBeGreaterThan(100)
  expect(total.gone).toBeGreaterThan(100)
}, 30_000)

const start = (edit: (state: ReviewState) => ReviewState['draft']) => {
  const server = new Server(2, 1)
  const state = createReview(server.document())
  return { server, state: { ...state, draft: edit(state) } }
}

/** La misma petición perdida en todos: la persona añade una línea y cambia el importe de la primera. */
function lost() {
  const { server, state } = start(({ draft }) =>
    write(addEntry(draft, 'lines'), `${draft.entries.lines?.[0]}.amount`, 'decimal', { text: '3' }, 'es'),
  )
  const { operations } = analyse(state.document, state.draft)
  const sent: Sent = { type: 'CORRECTION', version: 0, reviewer: 'Ana López', operations, draft: state.draft }
  return { server, changes: operations as Change[], state: { ...state, sent: [sent] } }
}

describe('casos concretos', () => {
  test('de dos peticiones perdidas iguales se reconoce la última, y la línea no se duplica', () => {
    const server = new Server(1, 0)
    let state = createReview(server.document())
    for (let i = 0; i < 2; i++) {
      const [previous] = state.draft.added
      const draft = addEntry(previous ? removeEntry(state.draft, previous) : state.draft, 'lines')
      const { operations } = analyse(state.document, draft)
      const sent: Sent = { type: 'CORRECTION', version: 0, reviewer: 'Ana López', operations, draft }
      state = { ...state, draft, sent: [...state.sent, sent] }
    }
    server.apply('Ana López', [{ op: 'ADD', path: 'lines' }])

    const next = receive(state, server.document())

    expect(analyse(next.document, next.draft).count).toBe(0)
    expect(next.notices.earlierSaved).toBe(false)
  })

  test('volver al valor de antes no deshace lo que corrige otra persona', () => {
    const { server, state } = start(({ draft }) => write(draft, 'total', 'decimal', { text: '1,00' }, 'es'))
    server.apply('Luis Gil', [{ op: 'SET', path: 'total', value: '3' }])

    const next = receive(state, server.document())

    expect(analyse(next.document, next.draft).count).toBe(0)
    expect(next.notices.conflict).toBe(false)
  })

  test('un valor confirmado se quita si otra persona ya lo ha corregido a ese mismo', () => {
    const { server, state } = start(({ draft }) => confirm(draft, 'total', 'decimal', '1', 'es'))
    expect(analyse(state.document, state.draft).operations).toMatchObject([{ op: 'SET', path: 'total', value: '1' }])

    server.apply('Luis Gil', [{ op: 'SET', path: 'taxableBase', value: '3' }])
    const unrelated = receive(state, server.document())
    expect(analyse(unrelated.document, unrelated.draft).count).toBe(1)

    server.apply('Luis Gil', [{ op: 'SET', path: 'total', value: '1.00' }])
    const settled = receive(unrelated, server.document())
    expect(analyse(settled.document, settled.draft).count).toBe(0)
  })

  test('una corrección idéntica de otra persona no se toma como propia', () => {
    const { server, changes, state } = lost()
    server.apply('Luis Gil', changes)

    const next = receive(state, server.document())

    // La línea de Luis no es la de Ana, que sigue pendiente. El importe ya es el que quería.
    expect(analyse(next.document, next.draft).operations).toMatchObject([{ op: 'ADD', path: 'lines' }])
    expect(next.notices).toMatchObject({ conflict: true, earlierSaved: false })
  })

  test('si la entrada se iba a borrar entera, no se avisa de lo que se deshizo en ella', () => {
    const { server, changes, state } = lost()
    const key = state.draft.entries.lines?.[0] ?? ''
    const undone = undoEdit(state.draft, `${key}.amount`)
    server.apply('Ana López', changes)

    expect(receive({ ...state, draft: undone }, server.document()).notices.earlierSaved).toBe(true)
    const next = receive({ ...state, draft: removeEntry(undone, key) }, server.document())
    expect(next.notices).toMatchObject({ conflict: false, earlierSaved: false })
    expect(analyse(next.document, next.draft).operations).toMatchObject([{ op: 'REMOVE', path: 'lines[0]' }])
  })

  test.each([
    { name: 'el mismo motivo', reason: 'Correcta', own: true },
    { name: 'otro motivo', reason: 'Revisada', own: false },
    { name: 'sin motivo', reason: null, own: false },
  ])('una decisión se reconoce por su motivo: $name', ({ reason, own }) => {
    const { server, state } = start(({ draft }) => draft)
    const sent: Sent = { type: 'APPROVAL', version: 0, reviewer: 'Ana López', reason: 'Correcta' }
    server.apply('Ana López', [])
    Object.assign(server.history[0]!, { type: 'APPROVAL', reason })
    server.closed = true

    const next = receive(
      {
        ...state,
        sent: [sent],
        dialog: { type: 'APPROVAL', version: 0 },
        reasons: { APPROVAL: 'Correcta', REJECTION: '' },
      },
      server.document(),
    )

    expect(next.dialog).toBeNull()
    expect(next.notices.closed).toBe(!own)
    expect(next.aside).toEqual(own ? [] : [{ kind: 'reason', text: 'Correcta' }])
  })

  test('una versión menor se descarta', () => {
    const { server, state } = start(({ draft }) => draft)
    const old = server.document()
    server.apply('Luis Gil', [{ op: 'SET', path: 'total', value: '3' }])
    const current = receive(state, server.document())

    expect(receive(current, old)).toBe(current)
  })

  test('el borrador de un documento que se cierra se aparta entero', () => {
    const { server, state } = start(({ draft, document }) => {
      expect(document.review.version).toBe(0)
      let next = write(draft, 'total', 'decimal', { text: '1.234' }, 'es')
      next = removeEntry(next, next.entries.lines?.[0] ?? '')
      next = addEntry(next, 'lines')
      return write(next, `${next.added[0]}.description`, 'text', { text: 'Portes' }, 'es')
    })
    server.apply('Luis Gil', [])
    server.closed = true

    const next = receive(state, server.document())

    expect(next.notices).toMatchObject({ closed: true, conflict: false })
    expect(analyse(next.document, next.draft).count).toBe(0)
    expect(next.aside).toMatchObject([
      { kind: 'removed', path: 'lines[0]' },
      { kind: 'added', path: 'lines' },
      { kind: 'edit', path: 'total', edit: { text: '1.234' } },
      { kind: 'edit', path: 'lines[].description', edit: { value: 'Portes' } },
    ])
  })
})
