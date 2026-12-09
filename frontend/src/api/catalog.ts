/**
 * Enumerados, campos y límites que la API y la web conocen igual. `contract/catalog.json`, que genera el backend, es la
 * referencia: un test comprueba que no se separan.
 */
export const enums = {
  DocumentStatus: ['VALID', 'NEEDS_REVIEW', 'UNSUPPORTED'],
  PipelineOutcome: ['EXTRACTED', 'UNSUPPORTED', 'AMBIGUOUS', 'NO_TEXT'],
  DocumentType: ['INVOICE', 'DELIVERY_NOTE', 'UNSUPPORTED'],
  PipelineStage: ['CLASSIFICATION', 'EXTRACTION'],
  TextSource: ['NATIVE', 'OCR', 'EMPTY'],
  WarningCode: [
    'OCR_UNAVAILABLE',
    'OCR_FAILED',
    'OCR_TIMEOUT',
    'OCR_NO_TEXT',
    'OCR_PAGE_TOO_LARGE',
    'NO_TEXT_IN_DOCUMENT',
  ],
  RejectionCode: ['TOO_LARGE', 'NOT_A_PDF', 'ENCRYPTED', 'UNREADABLE', 'NO_PAGES', 'TOO_MANY_PAGES'],
  ExtractionFailureReason: [
    'NOT_CONFIGURED',
    'AUTHENTICATION_FAILED',
    'REQUEST_REJECTED',
    'RATE_LIMITED',
    'PROVIDER_UNAVAILABLE',
    'TIMEOUT',
    'TRUNCATED',
    'REFUSED',
    'EMPTY_RESPONSE',
    'INVALID_RESPONSE',
  ],
  ValidationDecision: ['VALID', 'NEEDS_REVIEW'],
  Severity: ['ERROR', 'WARNING'],
  FindingCode: [
    'CAMPO_OBLIGATORIO_AUSENTE',
    'FORMATO_INVALIDO',
    'SIN_RESPALDO',
    'NIF_INVALIDO',
    'SUMA_LINEAS_INCOHERENTE',
    'TOTAL_INCOHERENTE',
    'CUOTA_IVA_INCOHERENTE',
    'VENCIMIENTO_ANTERIOR_A_EMISION',
    'SIN_LINEAS',
    'CANTIDAD_NO_POSITIVA',
    'REGLA_NO_EVALUABLE',
  ],
  ReviewStatus: ['NOT_REQUIRED', 'PENDING', 'APPROVED', 'REJECTED'],
  ReviewActionType: ['CORRECTION', 'APPROVAL', 'REJECTION'],
  ChangeOperation: ['SET', 'ADD', 'REMOVE'],
  ReviewErrorCode: ['REQUIRED', 'TOO_LONG', 'TOO_MANY', 'INVALID_CHARACTERS', 'UNKNOWN_PATH', 'INVALID_FORMAT'],
  ProcessingStep: ['PDF_READING', 'OCR', 'CLASSIFICATION', 'EXTRACTION', 'VALIDATION'],
} as const

type Enums = typeof enums
export type DocumentStatus = Enums['DocumentStatus'][number]
export type DocumentType = Enums['DocumentType'][number]
export type FindingCode = Enums['FindingCode'][number]
export type ReviewStatus = Enums['ReviewStatus'][number]

/** Control con el que se escribe un campo. `affirmative` es «sí o ausente»: la API no admite un «no». */
export type FieldControl = 'decimal' | 'date' | 'integer' | 'affirmative' | 'currency' | 'taxId' | 'text'

/** Campos de cada tipo, en el orden de la API, con `[]` en las listas. */
export const fields = {
  INVOICE: {
    number: 'text',
    series: 'text',
    issueDate: 'date',
    dueDate: 'date',
    taxableBase: 'decimal',
    total: 'decimal',
    currency: 'currency',
    paymentMethod: 'text',
    'issuer.name': 'text',
    'issuer.taxId': 'taxId',
    'issuer.address': 'text',
    'recipient.name': 'text',
    'recipient.taxId': 'taxId',
    'recipient.address': 'text',
    'lines[].description': 'text',
    'lines[].quantity': 'decimal',
    'lines[].unitPrice': 'decimal',
    'lines[].amount': 'decimal',
    'taxBreakdown[].base': 'decimal',
    'taxBreakdown[].rate': 'decimal',
    'taxBreakdown[].amount': 'decimal',
    'withholding.base': 'decimal',
    'withholding.rate': 'decimal',
    'withholding.amount': 'decimal',
  },
  DELIVERY_NOTE: {
    number: 'text',
    date: 'date',
    deliveryAddress: 'text',
    orderReference: 'text',
    relatedInvoiceNumber: 'text',
    carrier: 'text',
    packageCount: 'integer',
    totalWeight: 'decimal',
    weightUnit: 'text',
    receiptSignaturePresent: 'affirmative',
    total: 'decimal',
    currency: 'currency',
    'supplier.name': 'text',
    'supplier.taxId': 'taxId',
    'customer.name': 'text',
    'customer.taxId': 'taxId',
    'lines[].articleCode': 'text',
    'lines[].description': 'text',
    'lines[].quantity': 'decimal',
    'lines[].unit': 'text',
    'lines[].unitPrice': 'decimal',
    'lines[].amount': 'decimal',
  },
} as const satisfies Record<string, Record<string, FieldControl>>

export const MAX_FILE_SIZE_BYTES = 10_485_760
export const MAX_PDF_PAGES = 50
