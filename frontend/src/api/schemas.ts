import * as z from 'zod'
import { enums } from './catalog'

/**
 * Esquemas de las respuestas de la API: de ellos salen los tipos y la comprobación en ejecución. Las claves desconocidas
 * se ignoran; si falta una necesaria, la respuesta no vale. Los importes son cadenas decimales, nunca `number`.
 */
// Sin compilar los esquemas con `new Function`, que la CSP no permite.
z.config({ jitless: true })

const count = z.int().nonnegative()
const decimal = z.string().regex(/^-?\d+(\.\d+)?$/)
const isoDate = z.iso.date()
const instant = z.iso.datetime()

function field<T extends z.ZodType>(value: T) {
  return z.object({ value: value.nullable(), page: z.int().positive().nullable(), quote: z.string().nullable() })
}
const text = field(z.string())
const amount = field(decimal)
const date = field(isoDate)

const formatIssue = z.object({
  path: z.string(),
  rawValue: z.string(),
  page: z.int().nullable(),
  quote: z.string().nullable(),
})

const invoiceParty = z.object({ name: text, taxId: text, address: text })
const taxEntry = z.object({ base: amount, rate: amount, amount })
const invoiceExtraction = z.object({
  type: z.literal('INVOICE'),
  fields: z.object({
    number: text,
    series: text,
    issueDate: date,
    dueDate: date,
    taxableBase: amount,
    total: amount,
    currency: text,
    paymentMethod: text,
    issuer: invoiceParty,
    recipient: invoiceParty,
    lines: z.array(z.object({ description: text, quantity: amount, unitPrice: amount, amount })),
    taxBreakdown: z.array(taxEntry),
    withholding: taxEntry,
  }),
  formatIssues: z.array(formatIssue),
})

const deliveryNoteParty = z.object({ name: text, taxId: text })
const deliveryNoteExtraction = z.object({
  type: z.literal('DELIVERY_NOTE'),
  fields: z.object({
    number: text,
    date,
    deliveryAddress: text,
    orderReference: text,
    relatedInvoiceNumber: text,
    carrier: text,
    packageCount: field(z.int()),
    totalWeight: amount,
    weightUnit: text,
    receiptSignaturePresent: field(z.boolean()),
    total: amount,
    currency: text,
    supplier: deliveryNoteParty,
    customer: deliveryNoteParty,
    lines: z.array(
      z.object({ articleCode: text, description: text, quantity: amount, unit: text, unitPrice: amount, amount }),
    ),
  }),
  formatIssues: z.array(formatIssue),
})

const extraction = z.discriminatedUnion('type', [invoiceExtraction, deliveryNoteExtraction])

const validation = z.object({
  decision: z.enum(enums.ValidationDecision),
  findings: z.array(
    z.object({
      code: z.enum(enums.FindingCode),
      severity: z.enum(enums.Severity),
      path: z.string(),
      message: z.string(),
    }),
  ),
})

const reviewAction = z.object({
  version: count,
  type: z.enum(enums.ReviewActionType),
  reviewer: z.string(),
  reason: z.string().nullable(),
  createdAt: instant,
  changes: z.array(
    z.object({
      op: z.enum(enums.ChangeOperation),
      path: z.string(),
      previousValue: z.string().nullable(),
      newValue: z.string().nullable(),
      removedEntry: z.record(z.string(), z.string().nullable()).nullable(),
    }),
  ),
})

/** `GET /api/documents/{id}`, las acciones de revisión y el documento del evento final de una subida. */
export const documentSchema = z.object({
  id: z.string(),
  status: z.enum(enums.DocumentStatus),
  outcome: z.enum(enums.PipelineOutcome),
  documentType: z.enum(enums.DocumentType).nullable(),
  classification: z.object({ candidates: z.array(z.enum(enums.DocumentType)), reason: z.string() }).nullable(),
  extraction: extraction.nullable(),
  validation: validation.nullable(),
  processing: z.object({
    fileName: z.string().nullable(),
    sizeBytes: count,
    pageCount: count,
    ocrPages: z.array(z.int()),
    pages: z.array(z.object({ number: z.int(), source: z.enum(enums.TextSource), ocrDpi: z.int().nullable() })),
    warnings: z.array(
      z.object({ code: z.enum(enums.WarningCode), page: z.int().nullable(), message: z.string() }),
    ),
    durationMillis: count,
  }),
  llm: z.object({
    calls: z.array(
      z.object({
        stage: z.enum(enums.PipelineStage),
        provider: z.string(),
        model: z.string(),
        promptVersion: z.string(),
        inputTokens: count,
        outputTokens: count,
        latencyMillis: count,
        estimatedCostUsd: decimal.nullable(),
      }),
    ),
    totalInputTokens: count,
    totalOutputTokens: count,
    totalLatencyMillis: count,
    totalEstimatedCostUsd: decimal.nullable(),
  }),
  review: z.object({
    status: z.enum(enums.ReviewStatus),
    version: count,
    correctedPaths: z.array(z.string()),
    extraction: extraction.nullable(),
    validation: validation.nullable(),
    history: z.array(reviewAction),
  }),
})

export type ReviewDocument = z.infer<typeof documentSchema>
export type Extraction = z.infer<typeof extraction>
export type ExtractionType = Extraction['type']
export type Finding = z.infer<typeof validation>['findings'][number]
export type ReviewAction = z.infer<typeof reviewAction>

/** `GET /api/documents`. */
export const documentListSchema = z.object({
  items: z.array(
    z.object({
      id: z.string(),
      fileName: z.string().nullable(),
      createdAt: instant,
      pageCount: count,
      status: z.enum(enums.DocumentStatus),
      outcome: z.enum(enums.PipelineOutcome),
      documentType: z.enum(enums.DocumentType).nullable(),
      reviewStatus: z.enum(enums.ReviewStatus),
      llm: z.object({
        calls: z.array(z.object({ stage: z.enum(enums.PipelineStage), provider: z.string(), model: z.string() })),
      }),
    }),
  ),
  page: count,
  size: count,
  totalItems: count,
})
export type DocumentList = z.infer<typeof documentListSchema>
export type DocumentListItem = DocumentList['items'][number]

/** Problem Details (RFC 9457) de la API, también en el evento `error` de una subida. */
export const problemSchema = z.object({
  type: z.string(),
  title: z.string(),
  status: z.int(),
  detail: z.string(),
  instance: z.string(),
  code: z.enum(enums.RejectionCode).optional(),
  stage: z.enum(enums.PipelineStage).optional(),
  reason: z.enum(enums.ExtractionFailureReason).optional(),
  retryable: z.boolean().optional(),
  errors: z
    .array(z.object({ field: z.string(), code: z.enum(enums.ReviewErrorCode), message: z.string() }))
    .optional(),
})
export type Problem = z.infer<typeof problemSchema>

const llmModel = { provider: z.string().nullable(), model: z.string().nullable() }

/** Datos del evento `step` de una subida. */
export const stepSchema = z.discriminatedUnion('step', [
  z.object({ step: z.literal('PDF_READING') }),
  z.object({ step: z.literal('OCR'), page: z.int(), pageCount: z.int() }),
  z.object({ step: z.literal('CLASSIFICATION'), ...llmModel }),
  z.object({ step: z.literal('EXTRACTION'), documentType: z.enum(enums.DocumentType), ...llmModel }),
  z.object({ step: z.literal('VALIDATION') }),
])

export type Step = z.infer<typeof stepSchema>

/** Datos del evento `document` de una subida. */
export const savedDocumentSchema = z.object({
  created: z.boolean(),
  location: z.string().nullable(),
  document: documentSchema,
})
export type SavedDocument = z.infer<typeof savedDocumentSchema>
