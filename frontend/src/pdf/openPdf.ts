import type { PDFDocumentLoadingTask, PDFDocumentProxy, PDFPageProxy } from 'pdfjs-dist'
// oxlint-disable-next-line import/default -- con ?url, Vite da la dirección del fichero.
import workerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url'

export type { PDFDocumentProxy, PDFPageProxy }

/** pdf.js se descarga la primera vez que hace falta. */
export async function loadPdfjs() {
  const pdfjs = await import('pdfjs-dist')
  pdfjs.GlobalWorkerOptions.workerSrc = workerUrl
  return pdfjs
}

/**
 * Abre un PDF que ya está en memoria. Todo lo que pdf.js necesita sale del propio servidor (`public/pdfjs/`) y sin
 * WebAssembly, que la CSP no permite. Los scripts y las anotaciones del PDF no se cargan. Si `signal` se cancela, libera
 * el documento.
 */
export async function openPdf(data: ArrayBuffer, signal: AbortSignal): Promise<PDFDocumentProxy> {
  const pdfjs = await loadPdfjs()
  signal.throwIfAborted()
  const task: PDFDocumentLoadingTask = pdfjs.getDocument({
    data,
    useWasm: false,
    wasmUrl: '/pdfjs/decoders/',
    cMapUrl: '/pdfjs/cmaps/',
    cMapPacked: true,
    standardFontDataUrl: '/pdfjs/standard_fonts/',
    enableXfa: false,
    verbosity: pdfjs.VerbosityLevel.ERRORS,
  })
  signal.addEventListener('abort', () => void task.destroy(), { once: true })
  return task.promise
}
