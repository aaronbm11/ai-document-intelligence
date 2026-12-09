import { type ReactNode, useEffect, useMemo, useRef } from 'react'
import { Link } from 'react-router'
import { PageHeading } from '@/app/PageHeading'
import { Button, buttonVariants } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import { formatClock } from '@/lib/measures'
import { singleClick } from '@/lib/singleClick'
import type { PdfState } from '@/pdf/usePdf'
import { Sheet, type SheetPhase } from './Sheet'
import { Ticket } from './Ticket'
import { useUpload } from './UploadContext'
import { canRetry, type Outcome, type Upload } from './uploadState'
import { useElapsed } from './useElapsed'

/** Lo que tarda en imprimirse el resultado, con margen. */
const PRINT_MILLIS = 260

/** Una subida en curso o terminada: a la izquierda la hoja, a la derecha el tique. Nunca cambia de pantalla sola. */
export function ProcessingView({ upload, pdf }: { upload: Upload; pdf: PdfState }) {
  const { t } = useI18n()
  const { markSeen } = useUpload()
  const { file, lines, outcome } = upload
  const title = useRef<HTMLHeadingElement>(null)
  const actions = useRef<HTMLDivElement>(null)
  const wasRunning = useRef(outcome === null)
  const finished = outcome !== null

  useEffect(() => {
    if (finished) {
      markSeen()
      // Solo si ha terminado delante de la persona: al volver a esta pantalla, el foco va al encabezado.
      if (wasRunning.current) {
        title.current?.focus({ preventScroll: true })
        wasRunning.current = false
        // Con el resultado ya impreso, que en un teléfono queda por debajo de la ventana.
        setTimeout(() => actions.current?.scrollIntoView({ block: 'nearest' }), PRINT_MILLIS)
      }
    }
  }, [finished, markSeen])

  const last = lines.at(-1)?.step
  const detected = lines.map(({ step }) => (step.step === 'EXTRACTION' ? step.documentType : null)).findLast(Boolean)
  const quotes = useMemo(() => (outcome ? firstPageQuotes(outcome) : []), [outcome])

  return (
    <div className="flex flex-col gap-5 sm:gap-7">
      <div className="flex items-baseline justify-between gap-x-4">
        <PageHeading title={finished ? file.name : t('processing.title', { file: file.name })} className="min-w-0 wrap-anywhere max-sm:text-lg">
          {finished ? <bdi>{file.name}</bdi> : t('processing.title', { file: `⁨${file.name}⁩` })}
        </PageHeading>
        <Clock upload={upload} />
      </div>
      <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,27rem)] lg:gap-12">
        <div className="hoja-entra relative mx-auto w-full max-w-96">
          <Sheet
            pdf={pdf}
            page={!finished && last?.step === 'OCR' ? last.page : 1}
            phase={phaseOf(upload)}
            quotes={quotes}
            className="max-lg:max-h-52"
          />
          {detected && (
            <div aria-hidden data-slot="stamp" className="hoja-sello">
              {t(`documentType.${detected}`)}
            </div>
          )}
        </div>
        <div className="flex flex-col gap-5">
          <Ticket upload={upload} titleRef={title} />
          <div ref={actions} className="scroll-mb-4">
            {outcome ? (
              <Actions upload={upload} outcome={outcome} />
            ) : (
              <p className="text-muted-foreground">{t('processing.leave')}</p>
            )}
          </div>
        </div>
      </div>
    </div>
  )
}

function phaseOf({ lines, outcome }: Upload): SheetPhase {
  if (outcome) {
    return outcome.kind === 'failed' ? 'failed' : 'still'
  }
  const step = lines.at(-1)?.step.step
  return step === undefined || step === 'VALIDATION' ? 'still' : step
}

/** Citas de la página 1 que dio el LLM, sin repetir. */
function firstPageQuotes(outcome: Outcome): string[] {
  const quotes = new Set<string>()
  function visit(node: unknown) {
    if (typeof node !== 'object' || node === null) {
      return
    }
    const { page, quote } = node as { page?: unknown; quote?: unknown }
    if (page === 1 && typeof quote === 'string') {
      quotes.add(quote)
    }
    Object.values(node).forEach(visit)
  }
  visit(outcome.kind === 'document' ? outcome.saved.document.extraction?.fields : null)
  return [...quotes]
}

function Clock({ upload: { startedAt, endedAt } }: { upload: Upload }) {
  const { t } = useI18n()
  const elapsed = useElapsed(startedAt, endedAt)
  return (
    <p className="shrink-0 font-mono text-lg tabular-nums sm:text-xl">
      <span className="sr-only">{t('processing.elapsed')}: </span>
      <span data-slot="clock">{formatClock(elapsed)}</span>
    </p>
  )
}

/** Lo que se puede hacer al acabar. Volver a enviar el PDF solo sale de una pulsación, y solo si tiene sentido. */
function Actions({ upload: { file }, outcome }: { upload: Upload; outcome: Outcome }) {
  const { t } = useI18n()
  const { send, reset } = useUpload()
  const list = (
    <Link to="/documents" className={buttonVariants()}>
      {t('result.list')}
    </Link>
  )
  const another = (label: 'result.another' | 'result.choose'): ReactNode => (
    <Button variant="outline" onClick={reset}>
      {t(label)}
    </Button>
  )
  return (
    <div className="flex flex-wrap gap-3 max-sm:*:grow">
      {outcome.kind === 'document' && (
        <>
          <Link to={`/documents/${encodeURIComponent(outcome.saved.document.id)}`} className={buttonVariants()}>
            {t('result.review')}
          </Link>
          {another('result.another')}
        </>
      )}
      {outcome.kind === 'unreadable' && (
        <>
          {list}
          {another('result.another')}
        </>
      )}
      {outcome.kind === 'failed' && (
        <>
          {canRetry(outcome.failure) && <Button onClick={singleClick(() => send(file))}>{t('error.retry')}</Button>}
          {another('result.choose')}
        </>
      )}
      {outcome.kind === 'lost' && (
        <>
          {list}
          <Button variant="outline" onClick={singleClick(() => send(file))}>
            {t('result.resend')}
          </Button>
          {another('result.choose')}
        </>
      )}
    </div>
  )
}
