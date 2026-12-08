import { useLocation } from 'react-router'
import { useUpload } from './UploadContext'
import { useUploadText } from './useUploadText'

/**
 * Anuncia cada paso y el resultado a los lectores de pantalla, también desde otra pantalla. Está en la de subida desde antes
 * de enviar nada, porque una región activa que aparece ya con texto no se lee, y no lleva contadores.
 */
export function UploadAnnouncer() {
  const { upload } = useUpload()
  const { announcement } = useUploadText()
  const { pathname } = useLocation()
  if (!upload && pathname !== '/') {
    return null
  }
  return (
    <p role="status" data-slot="upload-announcer" className="sr-only">
      {upload && announcement(upload)}
    </p>
  )
}
