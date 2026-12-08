import type { MessageKey } from '@/i18n'
import type { ExtractionType } from '@/api/schemas'

/** Un campo de la pantalla, con su ruta dentro del grupo. */
export interface FieldDefinition {
  name: string
  label: MessageKey
}

/**
 * Grupo de campos, en el orden de la pantalla. `path` es la ruta del grupo en la API: un objeto (`issuer`) o una lista
 * (`lines`), y `null` si solo existe en la pantalla. `entry` es el nombre de cada entrada de una lista.
 */
export interface GroupDefinition {
  label: MessageKey
  path: string | null
  entry?: 'entry.line' | 'entry.tax'
  fields: FieldDefinition[]
}

const define = (...names: FieldName[]): FieldDefinition[] => names.map((name) => ({ name, label: `field.${name}` }))
type FieldName = Extract<MessageKey, `field.${string}`> extends `field.${infer Name}` ? Name : never

const taxFields: FieldDefinition[] = [...define('base', 'rate'), { name: 'amount', label: 'field.taxAmount' }]

export const fieldGroups: Record<ExtractionType, GroupDefinition[]> = {
  INVOICE: [
    {
      label: 'group.document',
      path: null,
      fields: define('number', 'series', 'issueDate', 'dueDate', 'paymentMethod'),
    },
    { label: 'group.issuer', path: 'issuer', fields: define('name', 'taxId', 'address') },
    { label: 'group.customer', path: 'recipient', fields: define('name', 'taxId', 'address') },
    { label: 'group.amounts', path: null, fields: define('taxableBase', 'total', 'currency') },
    { label: 'group.tax', path: 'taxBreakdown', entry: 'entry.tax', fields: taxFields },
    { label: 'group.withholding', path: 'withholding', fields: taxFields },
    {
      label: 'group.lines',
      path: 'lines',
      entry: 'entry.line',
      fields: define('description', 'quantity', 'unitPrice', 'amount'),
    },
  ],
  DELIVERY_NOTE: [
    {
      label: 'group.document',
      path: null,
      fields: define('number', 'date', 'orderReference', 'relatedInvoiceNumber'),
    },
    { label: 'group.supplier', path: 'supplier', fields: define('name', 'taxId') },
    { label: 'group.customer', path: 'customer', fields: define('name', 'taxId') },
    {
      label: 'group.delivery',
      path: null,
      fields: define(
        'deliveryAddress',
        'carrier',
        'packageCount',
        'totalWeight',
        'weightUnit',
        'receiptSignaturePresent',
      ),
    },
    { label: 'group.amounts', path: null, fields: define('total', 'currency') },
    {
      label: 'group.lines',
      path: 'lines',
      entry: 'entry.line',
      fields: define('description', 'articleCode', 'quantity', 'unit', 'unitPrice', 'amount'),
    },
  ],
}
