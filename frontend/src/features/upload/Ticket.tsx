import { cn } from 'cn'
import { Check, Unplug, X } from 'lucide-react'
import { type ReactNode, type Ref, useId } from 'react'
import { StatusLabel } from '@/components/StatusLabel'
import { useI18n } from '@/i18n'
import { formatSeconds, formatSize } from '@/lib/measures'
import { formatCost } from '@/lib/numbers'
import type { Outcome, StepLine, Upload } from './uploadState'
import { useElapsed } from './useElapsed'
import { useUploadText } from './useUploadText'
import './processing.css'

/**
 * «El tique»: sale en blanco de la ranura e imprime una línea con cada paso que avisa el backend. No hay pasos futuros,
 * porque no se sabe cuáles habrá, ni porcentajes. Al acabar imprime el resultado y se corta.
 */
export function Ticket({ upload, titleRef }: { upload: Upload; titleRef: Ref<HTMLHeadingElement> }) {
  const { t, language } = useI18n()
  const { stepLabel, stepDetails } = useUploadText()
  const { file, lines, outcome, startedAt, sentAt } = upload
  const lastState = outcome ? stateOf(outcome) : 'running'

  return (
    <div>
      <div aria-hidden className="tique-ranura" />
      <div className="tique-salida">
        <div className="tique" data-cut={outcome !== null}>
          {outcome && <Edge />}
          <div className="tique-papel px-4 pt-4 pb-3 font-mono text-sm sm:px-5">
            <div className="flex items-baseline justify-between gap-4 border-b border-dashed border-input pb-3">
              <bdi className="font-[600] wrap-anywhere">{file.name}</bdi>
              <span className="shrink-0">{formatSize(file.size, language)}</span>
            </div>
            <div className="pt-1.5">
              <Line
                state={sentAt === null ? 'running' : lines.length === 0 && lastState !== 'done' ? lastState : 'done'}
                label={t(
                  sentAt === null || (lines.length === 0 && lastState === 'failed')
                    ? 'processing.sending'
                    : 'processing.sent',
                )}
                startedAt={startedAt}
                endedAt={sentAt}
              />
              <ol aria-label={t('processing.steps')}>
                {lines.map((line, index) => (
                  <StepItem
                    key={index}
                    line={line}
                    state={index === lines.length - 1 ? lastState : 'done'}
                    label={stepLabel(line.step)}
                    {...stepDetails(line.step)}
                  />
                ))}
              </ol>
            </div>
            {outcome && <Result upload={upload} outcome={outcome} titleRef={titleRef} />}
          </div>
          <Edge flipped />
        </div>
      </div>
    </div>
  )
}

type LineState = 'running' | 'done' | 'failed' | 'interrupted'

function stateOf(outcome: Outcome): LineState {
  return outcome.kind === 'failed' ? 'failed' : outcome.kind === 'lost' ? 'interrupted' : 'done'
}

function StepItem({
  line,
  state,
  label,
  type,
  model,
}: {
  line: StepLine
  state: LineState
  label: string
  type: string | null
  model: string | null
}) {
  return (
    <li data-step={line.step.step} data-state={state} aria-current={state === 'running' ? 'step' : undefined} className="tique-linea">
      <Line state={state} label={label} startedAt={line.startedAt} endedAt={line.endedAt}>
        {model && (
          <>
            {type && <span className="font-[600]">{type} · </span>}
            <bdi className="inline-block">{model}</bdi>
          </>
        )}
      </Line>
    </li>
  )
}

const marks = {
  done: { icon: Check, color: 'text-ok', text: 'processing.done' },
  failed: { icon: X, color: 'text-destructive', text: 'processing.failed' },
  interrupted: { icon: Unplug, color: 'text-warn', text: 'processing.interrupted' },
} as const

function Line({
  state,
  label,
  startedAt,
  endedAt,
  children,
}: {
  state: LineState
  label: string
  startedAt: number
  endedAt: number | null
  children?: ReactNode
}) {
  const { t } = useI18n()
  const mark = state === 'running' ? null : marks[state]
  // En su propio renglón si hay tipo o modelo; si no, junto al nombre.
  const duration = <Duration startedAt={startedAt} endedAt={endedAt} />
  return (
    <div className="grid grid-cols-[1rem_minmax(0,1fr)] gap-x-2.5">
      <span className="flex h-5 items-center pt-3.5">
        {mark ? (
          <mark.icon aria-hidden className={cn('size-4', mark.color)} />
        ) : (
          <span aria-hidden className="tique-cursor" />
        )}
      </span>
      <div className="py-1.5">
        <div className="flex items-end gap-2">
          <p
            className={cn(
              'min-w-0 font-[550] text-balance',
              state === 'failed' && 'text-destructive',
              state === 'interrupted' && 'underline decoration-dashed underline-offset-4',
            )}
          >
            {label}
            {mark ? (
              <span className="sr-only">. {t(mark.text)}</span>
            ) : (
              // Sin movimiento, la línea en curso se reconoce por este texto.
              <span className="sr-only motion-reduce:not-sr-only"> · {t('processing.running')}</span>
            )}
          </p>
          {!children && <span className="flex shrink-0 grow items-end gap-2 text-muted-foreground">{duration}</span>}
        </div>
        {children && (
          <div className="flex items-end gap-2 text-muted-foreground max-sm:gap-1">
            <span className="min-w-0 wrap-anywhere">{children}</span>
            {duration}
          </div>
        )}
      </div>
    </div>
  )
}

/**
 * Lo que ha durado una línea, o los segundos que lleva. Mientras está en curso, la impresora marca un punto por segundo: en una
 * espera larga se ve pasar el tiempo, sin prometer cuánto falta.
 */
function Duration({ startedAt, endedAt }: { startedAt: number; endedAt: number | null }) {
  const { language } = useI18n()
  const elapsed = useElapsed(startedAt, endedAt)
  const seconds = Math.floor(elapsed / 1000)
  return (
    <>
      <span aria-hidden className="h-5 min-w-4 grow max-sm:min-w-1 basis-0 overflow-hidden tracking-[-0.28em] wrap-anywhere">
        {endedAt === null && '.'.repeat(Math.min(seconds, 60))}
      </span>
      <span className="shrink-0 tabular-nums">
        {endedAt === null ? `${seconds} s` : formatSeconds(elapsed, language)}
      </span>
    </>
  )
}

/** Borde dentado de papel cortado. */
function Edge({ flipped = false }: { flipped?: boolean }) {
  const id = useId()
  return (
    <svg aria-hidden className={cn('tique-borde', flipped && '-scale-y-100')}>
      <pattern id={id} width="10" height="7" patternUnits="userSpaceOnUse">
        <path d="M0 8V6.5L5 .7L10 6.5V8" strokeLinejoin="round" />
      </pattern>
      <rect width="100%" height="7" fill={`url(#${id})`} stroke="none" />
    </svg>
  )
}

/** El final: qué es, cómo está y lo que ha costado, o qué ha fallado. */
function Result({ upload, outcome, titleRef }: { upload: Upload; outcome: Outcome; titleRef: Ref<HTMLHeadingElement> }) {
  const { t, language } = useI18n()
  const { outcomeText } = useUploadText()
  const { title, detail } = outcomeText(outcome)
  const saved = outcome.kind === 'document' ? outcome.saved : null
  return (
    <section aria-labelledby="resultado" data-slot="result" className="tique-linea mt-1.5">
      <div className="-mx-1 px-1">
        <div className="border-t border-dashed border-input pt-4 pb-1">
          {saved && !saved.created && <p className="mb-3 font-sans text-base">{t('result.duplicate')}</p>}
          <h2
            ref={titleRef}
            id="resultado"
            tabIndex={-1}
            className="type-title rounded-sm font-sans text-xl wrap-anywhere -outline-offset-2"
          >
            {title}
          </h2>
          {saved?.document.outcome === 'EXTRACTED' && (
            <p className="mt-1.5 font-sans text-base font-[550]">
              <StatusLabel status={saved.document.status} />
            </p>
          )}
          {detail !== null && (
            <p className="mt-1.5 font-sans text-base wrap-anywhere text-muted-foreground">
              <bdi>{detail}</bdi>
            </p>
          )}
          {outcome.kind === 'lost' && <p className="mt-2 font-sans text-base font-[550]">{t('result.lost.cost')}</p>}
          {saved && (
            <dl className="mt-4 flex flex-col gap-1 border-t border-dashed border-input pt-3">
              {saved.created ? (
                <Row label={t('result.time')}>{formatSeconds((upload.endedAt ?? 0) - upload.startedAt, language)}</Row>
              ) : (
                <div className="type-label font-sans text-muted-foreground">
                  <dt>{t('result.original')}</dt>
                </div>
              )}
              <Usage llm={saved.document.llm} />
            </dl>
          )}
        </div>
      </div>
    </section>
  )
}

function Usage({ llm }: { llm: { calls: unknown[]; totalInputTokens: number; totalOutputTokens: number; totalEstimatedCostUsd: string | null } }) {
  const { t, tn, language } = useI18n()
  if (llm.calls.length === 0) {
    return <Row label={t('result.usage')}>{t('llm.unused')}</Row>
  }
  return (
    <>
      <Row label={t('result.usage')}>{tn('result.tokens', llm.totalInputTokens + llm.totalOutputTokens)}</Row>
      <Row label={t('result.cost')}>
        {llm.totalEstimatedCostUsd === null ? t('llm.unknownCost') : formatCost(llm.totalEstimatedCostUsd, language)}
      </Row>
    </>
  )
}

function Row({ label, children }: { label: string; children: string }) {
  return (
    <div className="flex justify-between gap-4">
      <dt>{label}</dt>
      <dd className="text-right font-[600] tabular-nums">{children}</dd>
    </div>
  )
}
