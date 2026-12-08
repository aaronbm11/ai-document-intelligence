import { cn } from 'cn'
import { type CSSProperties, useCallback, useRef } from 'react'
import { useElementWidth } from '@/lib/useElementWidth'
import { PdfPage } from '@/pdf/PdfPage'
import type { PdfState } from '@/pdf/usePdf'
import './processing.css'

/** Lo que le pasa a la hoja: el paso en curso, o cómo ha acabado. `still` es una hoja quieta. */
export type SheetPhase = 'still' | 'PDF_READING' | 'OCR' | 'CLASSIFICATION' | 'EXTRACTION' | 'failed'

const noQuotes: string[] = []
/** Subrayar todas las citas no tarda más que esto, por muchas que haya. */
const MAX_STROKES_MILLIS = 800

/**
 * «La hoja»: una página del propio PDF, dibujada en el navegador, con el efecto del paso en curso encima. Los efectos no
 * señalan ningún texto concreto; los subrayados llegan al final y son citas reales. Es decorativa: todo lo que cuenta está en
 * el tique.
 */
export function Sheet({
  pdf,
  page = 1,
  phase = 'still',
  quotes = noQuotes,
  className,
}: {
  pdf: PdfState
  page?: number
  phase?: SheetPhase
  quotes?: readonly string[]
  className?: string
}) {
  const [width, measure] = useElementWidth<HTMLDivElement>()
  const turning = useRef<HTMLDivElement>(null)
  const drawn = useRef(page)

  const onReady = useCallback(() => {
    if (drawn.current !== page) {
      drawn.current = page
      turnPage(turning.current)
    }
  }, [page])

  return (
    <div
      ref={measure}
      aria-hidden
      data-slot="sheet"
      data-phase={phase}
      data-pdf={pdf.status}
      className={cn('hoja border border-border shadow-sheet', className)}
    >
      <div ref={turning}>
        {pdf.status === 'ready' && width > 0 ? (
          <PdfPage
            pdf={pdf.pdf}
            number={Math.min(page, pdf.pdf.numPages)}
            width={width}
            quotes={quotes}
            onReady={onReady}
            highlightClassName="pdf-stroke hoja-trazo"
            highlightStyle={strokeDelay}
          />
        ) : (
          <Silhouette empty={pdf.status === 'loading'} />
        )}
      </div>
      <div className="hoja-efecto hoja-luz" data-active={phase === 'PDF_READING'} />
      <div className="hoja-efecto hoja-trama" data-active={phase === 'OCR'} />
      <div className="hoja-efecto hoja-encuadre" data-active={phase === 'CLASSIFICATION'}>
        <span />
        <span />
      </div>
      <div className="hoja-efecto hoja-rotulador" data-active={phase === 'EXTRACTION'} />
    </div>
  )
}

function strokeDelay(index: number, count: number): CSSProperties {
  return { animationDelay: `${Math.round(index * Math.min(40, MAX_STROKES_MILLIS / count))}ms` }
}

/** Giro de 200 ms, cuando la página nueva ya está dibujada. */
function turnPage(element: HTMLElement | null) {
  if (element && !window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    element.animate(
      [
        { transform: 'perspective(90rem) rotateY(-28deg)', transformOrigin: 'left', opacity: 0.35 },
        { transform: 'perspective(90rem) rotateY(0)', transformOrigin: 'left', opacity: 1 },
      ],
      { duration: 200, easing: 'cubic-bezier(0.2, 0.7, 0.3, 1)' },
    )
  }
}

/** Hoja sin dibujar: en blanco mientras se abre, y con renglones si el navegador no puede con el PDF. */
function Silhouette({ empty }: { empty: boolean }) {
  return (
    <div data-slot={empty ? undefined : 'silhouette'} className="aspect-[1/1.414] w-full bg-[#fff] p-[10%]">
      {!empty && (
        <div className="flex h-full flex-col gap-[3%] *:h-[1.6%] *:bg-muted">
          {['w-2/5 h-[3.5%]!', 'w-1/4', 'w-full mt-[8%]', 'w-11/12', 'w-full', 'w-3/4', 'w-1/3 ml-auto mt-[8%]', 'w-1/4 ml-auto'].map(
            (line) => (
              <div key={line} className={line} />
            ),
          )}
        </div>
      )}
    </div>
  )
}
