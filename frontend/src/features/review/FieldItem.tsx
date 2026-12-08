import { cn } from 'cn'
import { CircleDashed, Eraser, FileWarning, Highlighter, type LucideIcon, PencilLine, Unlink } from 'lucide-react'
import type { Finding } from '@/api/schemas'
import { Quote } from '@/components/Quote'
import { useI18n } from '@/i18n'
import type { EvidenceState, FieldView, Reading } from './documentView'
import { useEvidence } from './EvidenceContext'
import { FindingMessage } from './FindingMessage'
import { targetId } from './targets'
import { useFormats } from './useFormats'

const marks: Record<Exclude<EvidenceState, 'supported' | 'absent'>, { icon: LucideIcon; color: string }> = {
  unsupported: { icon: Unlink, color: 'text-warn' },
  corrected: { icon: PencilLine, color: 'text-info' },
  cleared: { icon: Eraser, color: 'text-info' },
  unrecognised: { icon: FileWarning, color: 'text-destructive' },
}

/**
 * Un campo: nombre, valor, estado de su evidencia y hallazgos. `stacked` pone el nombre encima, para las columnas estrechas
 * de las entradas.
 */
export function FieldItem({ field, currency, stacked = false }: { field: FieldView; currency: string | null; stacked?: boolean }) {
  const { translateLabel } = useFormats()
  const { active } = useEvidence()
  const byHand = field.state === 'corrected' || field.state === 'cleared'
  // En una columna estrecha, la página va junto al nombre: al lado de un importe largo no cabe.
  const beside = stacked && field.state === 'supported'
  return (
    <div
      id={targetId(field.path)}
      data-field={field.path}
      data-state={field.state}
      tabIndex={-1}
      className={cn(
        'relative min-h-11 scroll-my-4 px-4 py-2.5 -outline-offset-2 transition-colors sm:px-5',
        !stacked && '@md:grid @md:grid-cols-[8.5rem_minmax(0,1fr)] @md:gap-x-4',
        active === field.path && 'bg-muted',
        byHand && 'before:absolute before:inset-y-0 before:left-0 before:w-1 before:bg-info',
      )}
    >
      <div className="flex items-start justify-between gap-x-3">
        <p className="type-label pt-px text-muted-foreground">{translateLabel(field.label)}</p>
        {beside && <EvidenceMark field={field} />}
      </div>
      <div className="min-w-0">
        <div className={cn('flex items-start justify-between gap-x-3 gap-y-1', field.state !== 'supported' && 'flex-wrap')}>
          <Value field={field} currency={currency} />
          {!beside && <EvidenceMark field={field} />}
        </div>
        <EvidenceDetail field={field} />
        <Original field={field} currency={currency} />
        <Findings findings={field.findings} />
      </div>
    </div>
  )
}

function Value({ field, currency }: { field: FieldView; currency: string | null }) {
  const { t } = useI18n()
  const { formatValue } = useFormats()
  const { state, value, rawValue, format } = field
  if (state === 'absent') {
    return (
      <span className="inline-flex items-center gap-1.5 text-muted-foreground italic [font-synthesis:style]">
        <CircleDashed aria-hidden className="size-4 shrink-0" />
        {t('evidence.absent')}
      </span>
    )
  }
  if (state === 'cleared') {
    return <span>—</span>
  }
  if (value === null) {
    return <Quote className="text-base">{rawValue ?? ''}</Quote>
  }
  return (
    <bdi
      className={cn(
        'font-[550] wrap-anywhere whitespace-pre-line tabular-nums',
        format === 'taxId' && 'font-mono font-[450]',
        state === 'unsupported' && 'underline decoration-warn decoration-dashed decoration-[1.5px] underline-offset-4',
      )}
    >
      {formatValue(value, format, currency)}
    </bdi>
  )
}

/** Estado de la evidencia, con icono y texto. El rotulador solo marca lo que está en el documento. */
function EvidenceMark({ field }: { field: FieldView }) {
  const { t } = useI18n()
  const { state, page, quote } = field
  if (state === 'absent') {
    return null
  }
  if (state === 'supported') {
    return <EvidenceButton field={field} reading={field} marker />
  }
  const { icon: Icon, color } = marks[state]
  const byHand = state === 'corrected' || state === 'cleared'
  return (
    <span className="flex flex-wrap items-center gap-x-3">
      <span className={cn('inline-flex items-center gap-1.5 text-sm font-[550] whitespace-nowrap', color)}>
        <Icon aria-hidden className="size-4 shrink-0" />
        {t(`evidence.${state}`)}
      </span>
      {!byHand && page !== null && quote !== null && <EvidenceButton field={field} reading={field} />}
    </span>
  )
}

/** Lleva el visor a la cita. Solo existe si hay página y cita: sin una de las dos no hay adónde ir. */
function EvidenceButton({ field, reading, marker = false }: { field: FieldView; reading: Reading; marker?: boolean }) {
  const { t } = useI18n()
  const { formatPathName } = useFieldName()
  const { show } = useEvidence()
  const { page, quote } = reading
  if (page === null || quote === null) {
    return null
  }
  return (
    <button
      type="button"
      aria-label={t('evidence.show', { page: String(page), field: formatPathName(field) })}
      onClick={(event) => show(field.path, { page, quote }, event.currentTarget)}
      className="group -my-3 flex h-11 cursor-pointer items-center rounded-md text-sm -outline-offset-4"
    >
      <span
        className={cn(
          'inline-flex items-center gap-1.5 rounded-sm px-1.5 py-0.5 font-[550] whitespace-nowrap tabular-nums group-hover:underline',
          marker ? 'bg-marker text-marker-foreground' : 'border border-input text-foreground',
        )}
      >
        {marker && <Highlighter aria-hidden className="size-3.5 shrink-0" />}
        {t('evidence.page', { page: String(page) })}
      </span>
    </button>
  )
}

/** Nombre de un campo fuera de su grupo, para quien no ve dónde está el botón. */
function useFieldName() {
  const { translateLabel } = useFormats()
  const { t } = useI18n()
  return {
    formatPathName({ path, label }: FieldView): string {
      const entry = /^(\w+)\[(\d+)\]/.exec(path)
      const name = translateLabel(label)
      if (!entry) {
        return name
      }
      const key = entry[1] === 'lines' ? 'entry.line' : 'entry.tax'
      return `${t(key, { number: String(Number(entry[2]) + 1) })} · ${name}`
    },
  }
}

/** La cita y, si falta la página o la cita, que la IA no dijo dónde lo leyó. */
function EvidenceDetail({ field }: { field: FieldView }) {
  const { t } = useI18n()
  const { state, page, quote } = field
  if (state === 'absent' || state === 'corrected' || state === 'cleared') {
    return null
  }
  const incomplete = state === 'unsupported' && (page === null || quote === null)
  return (
    <>
      {quote !== null && (
        <p className="mt-0.5 leading-snug text-muted-foreground">
          <Quote>{quote}</Quote>
        </p>
      )}
      {incomplete && (
        <p className="mt-0.5 text-sm text-muted-foreground">
          {t('evidence.nowhere')}
          {page !== null && <span className="ml-1.5 tabular-nums">{t('evidence.page', { page: String(page) })}</span>}
        </p>
      )}
    </>
  )
}

/** Lo que extrajo el LLM antes de que una persona lo cambiara, con su propia evidencia. */
function Original({ field, currency }: { field: FieldView; currency: string | null }) {
  const { t } = useI18n()
  const { formatValue } = useFormats()
  const { original, format } = field
  if (!original) {
    return null
  }
  const { value, rawValue, page, quote } = original
  if (value === null && rawValue === null) {
    return <p className="mt-1 text-sm text-muted-foreground">{t('evidence.originalAbsent')}</p>
  }
  return (
    <div data-slot="original" className="mt-1.5 border-l border-input pl-3 text-sm text-muted-foreground">
      <div className="flex flex-wrap items-center justify-between gap-x-3">
        <p>
          {t('evidence.original')}{' '}
          {value === null ? (
            <Quote>{rawValue ?? ''}</Quote>
          ) : (
            <bdi className="wrap-anywhere text-foreground tabular-nums">{formatValue(value, format, currency)}</bdi>
          )}
        </p>
        <EvidenceButton field={field} reading={original} marker />
        {quote === null && page !== null && <span>{t('evidence.page', { page: String(page) })}</span>}
      </div>
      {quote !== null && <Quote>{quote}</Quote>}
    </div>
  )
}

export function Findings({ findings }: { findings: Finding[] }) {
  return findings.length === 0 ? null : (
    <ul className="mt-1.5 flex flex-col gap-1">
      {findings.map((finding, index) => (
        <li key={index}>
          <FindingMessage finding={finding} />
        </li>
      ))}
    </ul>
  )
}
