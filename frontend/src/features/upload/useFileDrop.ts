import { useEffect, useRef, useState } from 'react'

/**
 * Ficheros soltados en cualquier parte de la ventana. Con `null` se descartan, pero se siguen capturando: si no, el navegador
 * saldría de la web para abrir el PDF. Devuelve si hay un fichero encima.
 */
export function useFileDrop(onDrop: ((files: File[]) => void) | null): boolean {
  const [over, setOver] = useState(false)
  const handler = useRef(onDrop)
  useEffect(() => {
    handler.current = onDrop
  })

  useEffect(() => {
    function onDragOver(event: DragEvent) {
      if (event.dataTransfer?.types.includes('Files')) {
        event.preventDefault()
        event.dataTransfer.dropEffect = handler.current ? 'copy' : 'none'
        setOver(true)
      }
    }
    function onDragLeave(event: DragEvent) {
      // Sin elemento de destino, el puntero ha salido de la ventana.
      if (event.relatedTarget === null) {
        setOver(false)
      }
    }
    function onDropped(event: DragEvent) {
      const files = [...(event.dataTransfer?.files ?? [])]
      setOver(false)
      if (files.length > 0) {
        event.preventDefault()
        handler.current?.(files)
      }
    }
    window.addEventListener('dragover', onDragOver)
    window.addEventListener('dragleave', onDragLeave)
    window.addEventListener('drop', onDropped)
    return () => {
      window.removeEventListener('dragover', onDragOver)
      window.removeEventListener('dragleave', onDragLeave)
      window.removeEventListener('drop', onDropped)
    }
  }, [])

  return over && onDrop !== null
}
