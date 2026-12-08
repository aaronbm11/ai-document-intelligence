import { ChevronLeft, ChevronRight, CornerUpLeft, ExternalLink, MoveHorizontal, SearchX, ZoomIn, ZoomOut } from 'lucide-react'
import { type ReactNode, useCallback, useMemo, useRef, useState } from 'react'
import { Quote } from '@/components/Quote'
import { Button, buttonVariants } from '@/components/ui/button'
import { Skeleton } from '@/components/ui/skeleton'
import { useI18n } from '@/i18n'
import { useElementWidth } from '@/lib/useElementWidth'
import { type Highlight, PdfPage } from './PdfPage'
import { usePdf } from './usePdf'

/** Evidencia que hay que enseñar. Cada objeto nuevo es una petición nueva, aunque sea la misma cita. */
export interface Evidence {
  page: number
  quote: string
}

const zooms = [0.5, 0.75, 1, 1.25, 1.5, 2, 3]
const FIT = 1
const noQuotes: string[] = []

/**
 * El PDF original, una página cada vez. Al recibir una evidencia va a su página y señala la cita; si no puede, lo dice y no
 * señala otra cosa. `onBack`, en pantallas estrechas, vuelve al campo del que se venía.
 */
export function PdfViewer(props: { url: string; evidence: Evidence | null; onBack?: (() => void) | undefined }) {
  const [attempt, setAttempt] = useState(0)
  return <Viewer key={`${props.url} ${attempt}`} {...props} onRetry={() => setAttempt(attempt + 1)} />
}

function Viewer({
  url,
  evidence,
  onBack,
  onRetry,
}: {
  url: string
  evidence: Evidence | null
  onBack?: (() => void) | undefined
  onRetry: () => void
}) {
  const { t } = useI18n()
  const load = useCallback((signal: AbortSignal) => download(url, signal), [url])
  const state = usePdf(load)
  const pdf = state.status === 'ready' ? state.pdf : null
  const pageCount = pdf?.numPages ?? 0

  const [page, setPage] = useState(1)
  const [zoom, setZoom] = useState(FIT)
  const [shown, setShown] = useState<Evidence | null>(null)
  const [located, setLocated] = useState<{ evidence: Evidence; found: boolean } | null>(null)
  const [available, measure] = useElementWidth<HTMLDivElement>()
  const area = useRef<HTMLDivElement>(null)

  // Una evidencia nueva manda sobre la página actual. Si su página no existe, el visor se queda donde está.
  if (pdf && evidence && evidence !== shown) {
    setShown(evidence)
    if (evidence.page <= pageCount) {
      setPage(evidence.page)
    }
  }

  const target = shown?.page === page ? shown : null
  const quotes = useMemo(() => (target ? [target.quote] : noQuotes), [target])

  function goTo(next: number) {
    setPage(next)
    area.current?.scrollTo(0, 0)
  }

  function onReady(highlights: Highlight[]) {
    if (target && located?.evidence !== target) {
      setLocated({ evidence: target, found: highlights.length > 0 })
      area.current?.querySelector('[data-slot=highlight]')?.scrollIntoView({
        block: 'center',
        inline: 'center',
        behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth',
      })
    }
  }

  const zoomIndex = zooms.indexOf(zoom)
  const toolbar = (
    <div className="flex items-center gap-0 border-b bg-card px-1 lg:gap-1 lg:px-2">
      <IconButton label={t('viewer.previous')} disabled={page <= 1} onClick={() => goTo(page - 1)}>
        <ChevronLeft aria-hidden />
      </IconButton>
      <p aria-live="polite" className="min-w-13 text-center tabular-nums">
        {pdf ? t('viewer.position', { page: String(page), total: String(pageCount) }) : '–'}
      </p>
      <IconButton label={t('viewer.next')} disabled={page >= pageCount} onClick={() => goTo(page + 1)}>
        <ChevronRight aria-hidden />
      </IconButton>
      <span className="ml-auto" />
      <IconButton
        label={t('viewer.zoomOut')}
        disabled={!pdf || zoomIndex === 0}
        onClick={() => setZoom(zooms[zoomIndex - 1] ?? zoom)}
      >
        <ZoomOut aria-hidden />
      </IconButton>
      <IconButton label={t('viewer.fit')} disabled={!pdf || zoom === FIT} onClick={() => setZoom(FIT)}>
        <MoveHorizontal aria-hidden />
      </IconButton>
      <IconButton
        label={t('viewer.zoomIn')}
        disabled={!pdf || zoomIndex === zooms.length - 1}
        onClick={() => setZoom(zooms[zoomIndex + 1] ?? zoom)}
      >
        <ZoomIn aria-hidden />
      </IconButton>
      <a
        href={url}
        target="_blank"
        rel="noreferrer"
        aria-label={t('viewer.open')}
        title={t('viewer.open')}
        className={buttonVariants({ variant: 'ghost', size: 'icon' })}
      >
        <ExternalLink aria-hidden />
      </a>
    </div>
  )

  return (
    <section aria-label={t('viewer.label')} className="sheet relative flex flex-col lg:h-full lg:min-h-0">
      {toolbar}
      {shown && shown.page > pageCount && (
        <Message title={t('viewer.noPage', { page: String(shown.page) })} quote={shown.quote} />
      )}
      {target && located?.evidence === target && !located.found && (
        <Message title={t('viewer.notLocated')} quote={target.quote} />
      )}
      {state.status === 'failed' ? (
        <div role="alert" className="flex grow flex-col items-start gap-4 px-5 py-8">
          <div>
            <p className="type-title text-lg">{t('viewer.failed.title')}</p>
            <p className="mt-1.5 text-muted-foreground">{t('viewer.failed.detail')}</p>
          </div>
          <Button onClick={onRetry}>{t('error.retry')}</Button>
        </div>
      ) : (
        <div
          ref={area}
          role="region"
          aria-label={t('viewer.page')}
          // oxlint-disable-next-line jsx-a11y/no-noninteractive-tabindex -- para desplazarla con el teclado.
          tabIndex={0}
          className="min-h-0 grow overflow-auto bg-muted p-3 -outline-offset-2 lg:p-5"
        >
          {/* Mide lo disponible y no la página, que con la ampliación puede ser más ancha. */}
          <div ref={measure} />
          {pdf && available > 0 ? (
            <PdfPage
              pdf={pdf}
              number={page}
              width={Math.floor(available * zoom)}
              quotes={quotes}
              onReady={onReady}
              className="mx-auto shadow-sheet"
              highlightClassName="pdf-stroke"
            />
          ) : (
            <div role="status">
              <span className="sr-only">{t('viewer.loading')}</span>
              <Skeleton className="aspect-[1/1.414] w-full bg-card" />
            </div>
          )}
        </div>
      )}
      {onBack && (
        <div className="sticky bottom-0 border-t bg-card p-3">
          <Button variant="outline" className="w-full" onClick={onBack} ref={focusOnMount}>
            <CornerUpLeft aria-hidden />
            {t('viewer.back')}
          </Button>
        </div>
      )}
    </section>
  )
}

/** Al venir de un campo, el botón pulsado ya no se ve: el foco pasa al que permite volver. */
function focusOnMount(element: HTMLElement | null) {
  element?.focus({ preventScroll: true })
}

async function download(url: string, signal: AbortSignal): Promise<ArrayBuffer> {
  const response = await fetch(url, { signal })
  if (!response.ok) {
    throw new Error(`PDF: ${response.status}`)
  }
  return response.arrayBuffer()
}

function IconButton({
  label,
  disabled,
  onClick,
  children,
}: {
  label: string
  disabled: boolean
  onClick: () => void
  children: ReactNode
}) {
  return (
    <Button
      variant="ghost"
      size="icon"
      aria-label={label}
      title={label}
      disabled={disabled}
      focusableWhenDisabled
      onClick={onClick}
      className="aria-disabled:text-input"
    >
      {children}
    </Button>
  )
}

/** Por qué no hay nada señalado, con la cita para buscarla a ojo. */
function Message({ title, quote }: { title: string; quote: string }) {
  return (
    <div role="status" className="flex gap-2.5 border-b bg-info-surface px-4 py-3 text-info">
      <SearchX aria-hidden className="mt-0.5 size-4 shrink-0" />
      <div>
        <p className="font-[550]">{title}</p>
        <Quote className="text-foreground">{quote}</Quote>
      </div>
    </div>
  )
}
