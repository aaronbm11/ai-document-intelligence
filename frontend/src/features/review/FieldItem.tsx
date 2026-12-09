import { cn } from 'cn'
import {
  Check,
  Circle,
  CircleDashed,
  Eraser,
  FileWarning,
  Highlighter,
  type LucideIcon,
  Pencil,
  PencilLine,
  Undo2,
  Unlink,
  UserPen,
  X,
} from 'lucide-react'
import { useId, useRef, useState } from 'react'
import { flushSync } from 'react-dom'
import type { Finding } from '@/api/schemas'
import { Quote } from '@/components/Quote'
import { Button } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import type { EvidenceState, FieldView, Reading } from './documentView'
import { clear, confirm, controlOf, undoEdit } from './draft'
import { ErrorText } from './ErrorText'
import { useEvidence } from './EvidenceContext'
import { FieldControl } from './FieldControl'
import { FindingMessage } from './FindingMessage'
import { useCurrentReview } from './ReviewContext'
import { targetId } from './targets'
import { useFormats } from './useFormats'
import { useInputText } from './useInputText'

const marks: Record<Exclude<EvidenceState, 'supported' | 'absent'>, { icon: LucideIcon; color: string }> = {
  unsupported: { icon: Unlink, color: 'text-warn' },
  corrected: { icon: PencilLine, color: 'text-info' },
  cleared: { icon: Eraser, color: 'text-info' },
  unrecognised: { icon: FileWarning, color: 'text-destructive' },
}

/**
 * Un campo: nombre, valor, estado de su evidencia y hallazgos. «Corregir» abre su control en el mismo sitio, para que leer no
 * parezca un formulario. `stacked` pone el nombre encima, para las columnas estrechas de las entradas. `isNew` es de una
 * entrada que aún no existe: su control está siempre abierto.
 */
export function FieldItem({
  field,
  slot,
  name,
  currency,
  stacked = false,
  isNew = false,
}: {
  field: FieldView
  slot: string
  /** Nombre completo, para quien no ve en qué entrada está. */
  name: string
  currency: string | null
  stacked?: boolean
  isNew?: boolean
}) {
  const { translateLabel } = useFormats()
  const { active } = useEvidence()
  const { editable, analysis, draft, foreign, activity, round } = useCurrentReview()
  /** Ronda en la que se abrió: al guardar o descartar, los controles abiertos se cierran. */
  const [openedIn, setOpenedIn] = useState<string | null>(null)
  const row = useRef<HTMLDivElement>(null)
  const effect = analysis.effects[slot]
  // Con algo escrito sigue abierto aunque no cambie nada, para no quitar el control a quien está escribiendo.
  const editing = editable && (isNew || openedIn === round || slot in draft.edits)
  const unsaved = effect !== undefined && !isNew
  const byHand = field.state === 'corrected' || field.state === 'cleared'
  // En una columna estrecha, la página va junto al nombre: al lado de un importe largo no cabe.
  const beside = stacked && field.state === 'supported'

  /** Al abrir, el foco va al control; al cerrar, a «Corregir». */
  function toggle(next: boolean) {
    flushSync(() => setOpenedIn(next ? round : null))
    const target = row.current?.querySelector<HTMLElement>(next ? '[data-control]' : '[data-action=correct]')
    target?.focus()
    if (target instanceof HTMLInputElement && target.type === 'text') {
      target.select()
    }
  }

  return (
    <div
      ref={row}
      id={isNew ? undefined : targetId(field.path)}
      data-field={isNew ? undefined : field.path}
      data-state={field.state}
      data-unsaved={unsaved || undefined}
      tabIndex={-1}
      className={cn(
        'relative min-h-11 scroll-my-4 px-4 py-2.5 -outline-offset-2 transition-colors sm:px-5',
        !stacked && '@md:grid @md:grid-cols-[8.5rem_minmax(0,1fr)] @md:gap-x-4',
        active === field.path && !isNew && 'bg-muted',
        (byHand || unsaved) && 'before:absolute before:inset-y-0 before:left-0 before:border-l-4 before:border-info',
        unsaved && 'before:border-dashed',
        stacked && editing && !isNew && 'col-span-full',
      )}
    >
      <div className="flex items-start justify-between gap-x-1">
        <p className={cn('type-label pt-px text-muted-foreground', editing && !stacked && '@md:pt-3')}>
          {translateLabel(field.label)}
        </p>
        {beside && !editing && (
          <span className="flex items-center">
            <EvidenceMark field={field} name={name} />
            {editable && <CorrectButton name={name} onClick={() => toggle(true)} />}
          </span>
        )}
      </div>
      <div className="min-w-0">
        {editing ? (
          <FieldEditor
            field={field}
            slot={slot}
            name={name}
            currency={currency}
            isNew={isNew}
            stacked={stacked}
            onClose={() => toggle(false)}
          />
        ) : (
          <div
            className={cn('flex items-start justify-between gap-x-1 gap-y-1', field.state !== 'supported' && 'flex-wrap')}
          >
            <Value field={field} currency={currency} />
            {!beside && (
              <span className="ml-auto flex items-center">
                <EvidenceMark field={field} name={name} />
                {editable && <CorrectButton name={name} onClick={() => toggle(true)} />}
              </span>
            )}
          </div>
        )}
        {foreign[slot] !== undefined && <ForeignChange field={field} reviewer={foreign[slot]} currency={currency} />}
        {!isNew && (
          <>
            <EvidenceDetail field={field} />
            <Original field={field} name={name} currency={currency} />
            {editable && field.state === 'unsupported' && !editing && (
              <ConfirmButton slot={slot} name={name} value={field.value} row={row} />
            )}
            <Findings findings={field.findings} />
          </>
        )}
        {activity.fieldErrors[slot] !== undefined && !editing && <ErrorText>{activity.fieldErrors[slot]}</ErrorText>}
      </div>
    </div>
  )
}

function CorrectButton({ name, onClick }: { name: string; onClick: () => void }) {
  const { t } = useI18n()
  const label = t('edit.correct', { field: name })
  return (
    <Button
      variant="ghost"
      size="icon"
      data-action="correct"
      aria-label={label}
      title={label}
      onClick={onClick}
      className="-my-3 -mr-3 text-muted-foreground hover:text-foreground"
    >
      <Pencil aria-hidden />
    </Button>
  )
}

/** Da por bueno un valor que la IA no supo respaldar. */
function ConfirmButton({
  slot,
  name,
  value,
  row,
}: {
  slot: string
  name: string
  value: string | null
  row: React.RefObject<HTMLElement | null>
}) {
  const { t, language } = useI18n()
  const { document, edit } = useCurrentReview()
  const control = controlOf(document.review.extraction?.type ?? 'INVOICE', slot)
  if (value === null) {
    return null
  }
  return (
    <Button
      variant="outline"
      aria-label={`${t('edit.confirm')}: ${name}`}
      className="mt-2"
      onClick={() => {
        flushSync(() => edit((draft) => confirm(draft, slot, control, value, language), slot))
        // Si no se puede guardar, queda abierto su control.
        row.current?.querySelector<HTMLElement>('[data-control], [data-action=undo]')?.focus()
      }}
    >
      <Check aria-hidden />
      {t('edit.confirm')}
    </Button>
  )
}

/** Un campo abierto: su control, cómo se ha entendido lo escrito y lo que se puede hacer con él. */
function FieldEditor({
  field,
  slot,
  name,
  currency,
  isNew,
  stacked,
  onClose,
}: {
  field: FieldView
  slot: string
  name: string
  currency: string | null
  isNew: boolean
  stacked: boolean
  onClose: () => void
}) {
  const { t } = useI18n()
  const { formatValue } = useFormats()
  const { editErrorText } = useInputText()
  const { document, analysis, draft, activity, edit: change } = useCurrentReview()
  const id = useId()
  const edit = draft.edits[slot]
  const effect = analysis.effects[slot]
  const control = controlOf(document.review.extraction?.type ?? 'INVOICE', slot)
  const apiError = activity.fieldErrors[slot]
  const error = effect?.kind === 'error' ? editErrorText(edit, effect.error) : apiError
  const confirming = edit?.kind === 'value' && edit.confirmed
  // Un texto ya se ve en su control. Al confirmarlo no hay control, y puede no ser idéntico al del documento.
  const explained = control === 'text' ? confirming && edit.value !== field.value : control !== 'affirmative'
  const understood =
    effect?.kind === 'set' && effect.value !== null && explained
      ? t('edit.willSave', { value: formatValue(effect.value, field.format, currency) })
      : null
  const clearing = effect?.kind === 'set' && effect.value === null && control !== 'affirmative'
  const hasValue = field.value !== null || field.rawValue !== null

  return (
    <div className={cn('mt-1.5 flex flex-col gap-1.5', !stacked && '@md:mt-0')}>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
        {clearing || confirming ? (
          <p className="flex min-h-11 grow flex-wrap items-center gap-x-2 font-[550]">
            {confirming && <Value field={field} currency={currency} />}
            <span className="text-info">{t(clearing ? 'edit.cleared' : 'edit.confirmed')}</span>
          </p>
        ) : (
          <div className="min-w-32 grow basis-0">
            <FieldControl
              slot={slot}
              control={control}
              name={name}
              value={field.value}
              unrecognised={field.rawValue !== null}
              edit={edit}
              invalid={error !== undefined}
              describedBy={error !== undefined || understood !== null ? id : undefined}
            />
          </div>
        )}
        {!isNew && effect && (
          <span className="inline-flex items-center gap-1.5 text-sm font-[550] whitespace-nowrap text-info">
            <Circle aria-hidden className="size-2.5 fill-current" />
            {t('evidence.unsaved')}
          </span>
        )}
      </div>
      {error !== undefined ? (
        <ErrorText id={id}>{error}</ErrorText>
      ) : (
        understood !== null && (
          <p id={id} className="text-sm text-muted-foreground tabular-nums">
            {understood}
          </p>
        )
      )}
      {!isNew && (
        <div className="-ml-3 flex flex-wrap items-center">
          {hasValue && !clearing && !confirming && control !== 'affirmative' && (
            <Button
              variant="ghost"
              className="px-3 text-sm"
              aria-label={`${t('edit.clear')}: ${name}`}
              onClick={(event) => {
                const row = event.currentTarget.closest('[data-field]')
                flushSync(() => change((current) => clear(current, slot), slot))
                row?.querySelector<HTMLElement>('[data-action=undo]')?.focus()
              }}
            >
              <Eraser aria-hidden />
              {t('edit.clear')}
            </Button>
          )}
          <Button
            variant="ghost"
            className="px-3 text-sm"
            data-action="undo"
            aria-label={effect ? t('edit.undoField', { field: name }) : `${t('edit.close')}: ${name}`}
            onClick={() => {
              change((current) => undoEdit(current, slot), slot)
              onClose()
            }}
          >
            {effect ? <Undo2 aria-hidden /> : <X aria-hidden />}
            {t(effect ? 'edit.undo' : 'edit.close')}
          </Button>
          {field.page !== null && (
            <EvidenceButton field={field} reading={field} name={name} marker={field.state === 'supported'} />
          )}
        </div>
      )}
    </div>
  )
}

/** Otra persona ha cambiado este campo desde que se empezó el borrador. */
function ForeignChange({ field, reviewer, currency }: { field: FieldView; reviewer: string; currency: string | null }) {
  const { t } = useI18n()
  const { formatValue } = useFormats()
  return (
    <p className="mt-1.5 bg-info-surface px-2.5 py-1.5 text-sm wrap-anywhere text-info">
      <UserPen aria-hidden className="mr-1.5 inline size-4 align-[-0.2em]" />
      <span className="font-[600]">
        {field.value === null
          ? t('evidence.foreignEmpty')
          : t('evidence.foreign', { value: `⁨${formatValue(field.value, field.format, currency)}⁩` })}
      </span>
      {'. '}
      {t('evidence.foreignBy', { reviewer: `⁨${reviewer}⁩` })}
    </p>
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
function EvidenceMark({ field, name }: { field: FieldView; name: string }) {
  const { t } = useI18n()
  const { state, page, quote } = field
  if (state === 'absent') {
    return null
  }
  if (state === 'supported') {
    return <EvidenceButton field={field} reading={field} name={name} marker />
  }
  const { icon: Icon, color } = marks[state]
  const byHand = state === 'corrected' || state === 'cleared'
  return (
    <span className="flex flex-wrap items-center gap-x-3">
      <span className={cn('inline-flex items-center gap-1.5 text-sm font-[550] whitespace-nowrap', color)}>
        <Icon aria-hidden className="size-4 shrink-0" />
        {t(`evidence.${state}`)}
      </span>
      {!byHand && page !== null && quote !== null && <EvidenceButton field={field} reading={field} name={name} />}
    </span>
  )
}

/** Lleva el visor a la cita. Solo existe si hay página y cita: sin una de las dos no hay adónde ir. */
function EvidenceButton({
  field,
  reading,
  name,
  marker = false,
}: {
  field: FieldView
  reading: Reading
  name: string
  marker?: boolean
}) {
  const { t } = useI18n()
  const { show } = useEvidence()
  const { page, quote } = reading
  if (page === null || quote === null) {
    return null
  }
  return (
    <button
      type="button"
      aria-label={t('evidence.show', { page: String(page), field: name })}
      onClick={(event) => show(field.path, { page, quote }, event.currentTarget)}
      className="group -my-3 flex h-11 cursor-pointer items-center rounded-md text-sm -outline-offset-4"
    >
      <span
        className={cn(
          'inline-flex items-center gap-1.5 rounded-sm px-1.5 py-0.5 font-[550] whitespace-nowrap tabular-nums group-hover:underline',
          marker ? 'border border-marker-edge bg-marker text-marker-foreground' : 'border border-input text-foreground',
        )}
      >
        {marker && <Highlighter aria-hidden className="size-3.5 shrink-0" />}
        {t('evidence.page', { page: String(page) })}
      </span>
    </button>
  )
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
function Original({ field, name, currency }: { field: FieldView; name: string; currency: string | null }) {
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
        <EvidenceButton field={field} reading={original} name={name} marker />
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
