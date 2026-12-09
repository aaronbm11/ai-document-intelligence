import { cn } from 'cn'
import { type CSSProperties, useEffect, useLayoutEffect, useRef, useState } from 'react'
import { findQuote } from './findQuote'
import { loadPdfjs, type PDFDocumentProxy, type PDFPageProxy } from './openPdf'

/** Píxeles de un lienzo a partir de los que algunos navegadores lo dejan en blanco. */
const MAX_CANVAS_PIXELS = 16_000_000
/** `AnnotationMode.DISABLE` de pdf.js: ni enlaces, ni formularios, ni adjuntos. */
const NO_ANNOTATIONS = 0
const A4 = { width: 595, height: 842 }

/** Rectángulo en tanto por ciento de la página: vale para cualquier ampliación. */
export interface Highlight {
  left: number
  top: number
  width: number
  height: number
}

interface TextLayer {
  page: PDFPageProxy
  texts: string[]
  elements: HTMLElement[]
}

/**
 * Una página del PDF: el dibujo, los subrayados de las citas y, encima, el texto transparente de pdf.js, que permite
 * seleccionarlo y localizarlo. Mide `width` píxeles de ancho y siempre es blanca.
 */
export function PdfPage({
  pdf,
  number,
  width,
  quotes,
  onReady,
  className,
  highlightClassName,
  highlightStyle,
}: {
  pdf: PDFDocumentProxy
  number: number
  width: number
  /** Citas que hay que señalar. Tiene que ser estable: al cambiar se buscan otra vez. */
  quotes: readonly string[]
  /** La página está dibujada y las citas, buscadas. */
  onReady?: (highlights: Highlight[]) => void
  className?: string
  highlightClassName?: string
  highlightStyle?: (index: number, count: number) => CSSProperties
}) {
  const frame = useRef<HTMLDivElement>(null)
  const [page, setPage] = useState<PDFPageProxy | null>(null)
  const current = page?.pageNumber === number ? page : null
  const size = page ? page.getViewport({ scale: 1 }) : A4
  const scale = width / size.width

  useEffect(() => {
    let cancelled = false
    pdf.getPage(number).then(
      (next) => {
        if (!cancelled) {
          setPage(next)
        }
      },
      // La página está rota: se queda en blanco, como en cualquier visor.
      () => {},
    )
    return () => {
      cancelled = true
    }
  }, [pdf, number])

  const [drawn, canvas] = useDrawnPage(current, scale)
  const [layer, textContainer] = useTextLayer(current)
  const highlights = useHighlights(frame, layer?.page === current ? layer : null, quotes)
  const ready = drawn === current && current !== null

  const notify = useRef(onReady)
  useLayoutEffect(() => {
    notify.current = onReady
  })
  useEffect(() => {
    if (ready && highlights) {
      notify.current?.(highlights)
    }
  }, [ready, highlights])

  return (
    <div
      ref={frame}
      data-slot="pdf-page"
      data-page={ready ? number : undefined}
      className={cn('relative shrink-0 overflow-hidden bg-[#fff]', className)}
      style={{ width, height: size.height * scale, '--total-scale-factor': scale } as CSSProperties}
    >
      <div ref={canvas} className="absolute inset-0 [&>canvas]:block [&>canvas]:size-full" />
      <div aria-hidden className="pointer-events-none absolute inset-0 mix-blend-multiply">
        {highlights?.map(({ left, top, width: w, height }, index) => (
          <div
            key={index}
            data-slot="highlight"
            className={cn('absolute bg-marker', highlightClassName)}
            style={{
              left: `${left}%`,
              top: `${top}%`,
              width: `${w}%`,
              height: `${height}%`,
              ...highlightStyle?.(index, highlights.length),
            }}
          />
        ))}
      </div>
      <div ref={textContainer} className="pdf-text" />
    </div>
  )
}

/** Dibuja la página a la resolución de la pantalla. El dibujo anterior se queda hasta que el nuevo está listo. */
function useDrawnPage(page: PDFPageProxy | null, scale: number) {
  const container = useRef<HTMLDivElement>(null)
  const [drawn, setDrawn] = useState<PDFPageProxy | null>(null)

  useEffect(() => {
    if (!page || scale <= 0) {
      return undefined
    }
    const { width, height } = page.getViewport({ scale })
    const wanted = window.devicePixelRatio || 1
    const ratio = Math.min(wanted, Math.sqrt(MAX_CANVAS_PIXELS / (width * height)))
    const viewport = page.getViewport({ scale: scale * ratio })
    const canvas = document.createElement('canvas')
    canvas.width = Math.floor(viewport.width)
    canvas.height = Math.floor(viewport.height)
    const task = page.render({ canvas, viewport, annotationMode: NO_ANNOTATIONS })
    let cancelled = false
    task.promise.then(
      () => {
        if (!cancelled) {
          container.current?.replaceChildren(canvas)
          setDrawn(page)
        }
      },
      () => {},
    )
    return () => {
      cancelled = true
      task.cancel()
    }
  }, [page, scale])

  return [drawn, container] as const
}

/** Pone el texto de la página en su sitio. Sus medidas dependen de `--total-scale-factor`, así que se hace una vez. */
function useTextLayer(page: PDFPageProxy | null) {
  const container = useRef<HTMLDivElement>(null)
  const [layer, setLayer] = useState<TextLayer | null>(null)

  useEffect(() => {
    const target = container.current
    if (!page || !target) {
      return undefined
    }
    let cancelled = false
    const content = document.createElement('div')
    async function build(current: PDFPageProxy) {
      const [{ TextLayer: PdfTextLayer }, textContent] = await Promise.all([loadPdfjs(), current.getTextContent()])
      if (cancelled) {
        return
      }
      content.className = 'pdf-text-content'
      target?.replaceChildren(content)
      const textLayer = new PdfTextLayer({
        textContentSource: textContent,
        container: content,
        viewport: current.getViewport({ scale: 1 }),
      })
      await textLayer.render()
      if (!cancelled) {
        setLayer({ page: current, texts: textLayer.textContentItemsStr, elements: textLayer.textDivs })
      }
    }
    build(page).catch(() => {
      if (!cancelled) {
        // Sin texto no hay citas que señalar, como en un escaneo.
        setLayer({ page, texts: [], elements: [] })
      }
    })
    return () => {
      cancelled = true
      content.remove()
    }
  }, [page])

  return [layer, container] as const
}

/** Rectángulos de las citas sobre la página, o `null` mientras no se conoce su texto. */
function useHighlights(
  frame: React.RefObject<HTMLElement | null>,
  layer: TextLayer | null,
  quotes: readonly string[],
): Highlight[] | null {
  const [found, setFound] = useState<{ layer: TextLayer; quotes: readonly string[]; highlights: Highlight[] } | null>(
    null,
  )

  useLayoutEffect(() => {
    if (layer && frame.current) {
      // oxlint-disable-next-line react/set-state-in-effect -- solo se puede medir con el texto ya colocado.
      setFound({ layer, quotes, highlights: locate(frame.current, layer, quotes) })
    }
  }, [frame, layer, quotes])

  return found && found.layer === layer && found.quotes === quotes ? found.highlights : null
}

function locate(frame: HTMLElement, { texts, elements }: TextLayer, quotes: readonly string[]): Highlight[] {
  const bounds = frame.getBoundingClientRect()
  const highlights = quotes.flatMap((quote) =>
    findQuote(texts, quote).flatMap((slices) => {
      const rects = slices.flatMap(({ index, start, end }) => {
        const node = elements[index]?.firstChild
        if (!node) {
          return []
        }
        const range = document.createRange()
        range.setStart(node, start)
        range.setEnd(node, end)
        return [...range.getClientRects()]
      })
      return joinLines(rects).map((rect) => ({
        left: ((rect.left - bounds.left) / bounds.width) * 100,
        top: ((rect.top - bounds.top) / bounds.height) * 100,
        width: ((rect.right - rect.left) / bounds.width) * 100,
        height: ((rect.bottom - rect.top) / bounds.height) * 100,
      }))
    }),
  )
  // En el orden en que se leen.
  return highlights.toSorted((a, b) => a.top - b.top || a.left - b.left)
}

interface Box {
  left: number
  top: number
  right: number
  bottom: number
}

/** Une los trozos seguidos de un mismo renglón, para que el subrayado sea un solo trazo. */
function joinLines(rects: Box[]): Box[] {
  const lines: Box[] = []
  for (const { left, top, right, bottom } of rects) {
    const last = lines.at(-1)
    const middle = (top + bottom) / 2
    const gap = last ? left - last.right : 0
    // Dos columnas separadas no se unen: entre ellas puede haber otra cosa.
    if (last && middle > last.top && middle < last.bottom && gap > -1 && gap < (bottom - top) * 2) {
      last.right = Math.max(last.right, right)
      last.top = Math.min(last.top, top)
      last.bottom = Math.max(last.bottom, bottom)
    } else {
      lines.push({ left, top, right, bottom })
    }
  }
  return lines
}
