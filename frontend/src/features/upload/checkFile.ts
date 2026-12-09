import { MAX_FILE_SIZE_BYTES } from '@/api/catalog'

export type FileProblem = 'notPdf' | 'tooLarge' | 'unreadable'

const SIGNATURE = '%PDF-'

/** Comprueba el contenido y el tamaño antes de enviar. La extensión y el tipo que declara el navegador no dicen nada. */
export async function checkFile(file: File): Promise<FileProblem | null> {
  let start: string
  try {
    start = await file.slice(0, SIGNATURE.length).text()
  } catch {
    // Movido o borrado después de elegirlo, o una carpeta.
    return 'unreadable'
  }
  if (start !== SIGNATURE) {
    return 'notPdf'
  }
  return file.size > MAX_FILE_SIZE_BYTES ? 'tooLarge' : null
}
