import type { ReviewAction } from '@/api/schemas'

/** Trozos de una ruta: `lines[0].amount` es la lista `lines`, la entrada 0 y el campo `amount`. */
export interface ParsedPath {
  root: string
  index: number | null
  leaf: string | null
}

export function parsePath(path: string): ParsedPath | null {
  const match = /^(\w+)(?:\[(\d+)\])?(?:\.(\w+))?$/.exec(path)
  return match?.[1]
    ? { root: match[1], index: match[2] === undefined ? null : Number(match[2]), leaf: match[3] ?? null }
    : null
}

/**
 * Aplica a una lista los `ADD` y `REMOVE` del historial, en orden: un `REMOVE` adelanta las entradas siguientes y un `ADD`
 * pone `added()` al final. Así se sabe dónde ha acabado cada entrada.
 */
export function replayList<T>(
  entries: readonly T[],
  list: string,
  history: readonly Pick<ReviewAction, 'changes'>[],
  added: () => T,
): T[] {
  const result = [...entries]
  for (const { changes } of history) {
    for (const { op, path } of changes) {
      if (op === 'ADD' && path === list) {
        result.push(added())
      } else if (op === 'REMOVE') {
        const parsed = parsePath(path)
        if (parsed?.root === list && parsed.index !== null) {
          result.splice(parsed.index, 1)
        }
      }
    }
  }
  return result
}

/** Por cada entrada actual de una lista, su puesto en lo que extrajo el LLM, o `null` si la añadió una persona. */
export function originalIndexes(list: string, originalCount: number, history: readonly ReviewAction[]): (number | null)[] {
  return replayList<number | null>([...Array(originalCount).keys()], list, history, () => null)
}
