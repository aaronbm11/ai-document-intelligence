import { useEffect, useState } from 'react'
import { openPdf, type PDFDocumentProxy } from './openPdf'

/** Un PDF que se está abriendo, abierto, o que no se puede abrir. */
export type PdfState = { status: 'loading' } | { status: 'ready'; pdf: PDFDocumentProxy } | { status: 'failed' }

const loading: PdfState = { status: 'loading' }

/**
 * Abre el PDF que da `load` y lo libera al terminar o al cambiar de función, que por eso tiene que ser estable. Con `null`
 * no hay nada que abrir.
 */
export function usePdf(load: ((signal: AbortSignal) => Promise<ArrayBuffer>) | null): PdfState {
  const [opened, setOpened] = useState<{ load: typeof load; state: PdfState } | null>(null)

  useEffect(() => {
    if (!load) {
      return undefined
    }
    const controller = new AbortController()
    const { signal } = controller
    load(signal)
      .then((data) => openPdf(data, signal))
      .then(
        (pdf): PdfState => ({ status: 'ready', pdf }),
        (): PdfState => ({ status: 'failed' }),
      )
      .then((state) => {
        if (!signal.aborted) {
          setOpened({ load, state })
        }
      })
    return () => controller.abort()
  }, [load])

  // El de la función anterior ya está liberado.
  return opened && opened.load === load ? opened.state : loading
}
