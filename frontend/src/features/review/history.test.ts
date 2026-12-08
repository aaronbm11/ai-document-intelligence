import { expect, test } from 'vitest'
import type { ReviewAction } from '@/api/schemas'
import { originalIndexes, parsePath } from './history'

const change = (op: 'SET' | 'ADD' | 'REMOVE', path: string) => ({
  op,
  path,
  previousValue: null,
  newValue: null,
  removedEntry: null,
})

const action = (version: number, changes: ReviewAction['changes']): ReviewAction => ({
  version,
  type: 'CORRECTION',
  reviewer: 'Ana López',
  reason: null,
  createdAt: '2026-12-09T09:30:00Z',
  changes,
})

test('cada entrada actual recuerda su puesto original tras varios borrados y altas', () => {
  const history = [
    action(1, [change('REMOVE', 'lines[0]'), change('ADD', 'lines'), change('SET', 'lines[2].amount')]),
    action(2, [change('REMOVE', 'taxBreakdown[0]'), change('REMOVE', 'lines[1]'), change('ADD', 'lines')]),
  ]

  expect(originalIndexes('lines', 3, history)).toEqual([1, null, null])
  expect(originalIndexes('taxBreakdown', 2, history)).toEqual([1])
  expect(originalIndexes('lines', 2, [])).toEqual([0, 1])
})

test('trozos de una ruta', () => {
  expect(parsePath('total')).toEqual({ root: 'total', index: null, leaf: null })
  expect(parsePath('issuer.taxId')).toEqual({ root: 'issuer', index: null, leaf: 'taxId' })
  expect(parsePath('lines[12].amount')).toEqual({ root: 'lines', index: 12, leaf: 'amount' })
  expect(parsePath('lines[0]')).toEqual({ root: 'lines', index: 0, leaf: null })
  expect(parsePath('a b')).toBeNull()
})
