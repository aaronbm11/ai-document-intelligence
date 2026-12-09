import { useQueryClient } from '@tanstack/react-query'
import { createContext, type ReactNode, useCallback, useContext, useMemo, useRef, useState } from 'react'
import { ApiError, uploadPdf } from '@/api/client'
import { readUploadEvents } from '@/api/eventStream'
import { type Language, useI18n } from '@/i18n'
import { applyEvent, finish, startUpload, type Upload } from './uploadState'

interface UploadContextValue {
  upload: Upload | null
  /** Envía un PDF, y puede costar dinero: solo se llama desde el manejador de una pulsación, nunca desde un efecto. */
  send: (file: File) => void
  /** El final se está viendo. */
  markSeen: () => void
  /** Deja la pantalla de subida como al principio. No hace nada con una subida en curso. */
  reset: () => void
}

const UploadContext = createContext<UploadContextValue | null>(null)

/** La subida vive por encima de las rutas: cambiar de pantalla no la corta. Solo hay una cada vez. */
export function UploadProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient()
  const { language } = useI18n()
  const [upload, setUpload] = useState<Upload | null>(null)
  // Marca síncrona: el estado de React aún no ha cambiado cuando llega la segunda pulsación de un doble clic.
  const busy = useRef(false)

  const run = useCallback(
    async (file: File, requestLanguage: Language) => {
      let current = startUpload(file, performance.now())
      const update = (next: Upload) => {
        current = next
        setUpload(next)
      }
      update(current)
      try {
        for await (const event of readUploadEvents(await uploadPdf(file, requestLanguage))) {
          update(applyEvent(current, event, performance.now()))
        }
      } catch (error) {
        if (error instanceof ApiError) {
          update(finish(current, { kind: 'failed', failure: error.failure }, performance.now()))
        }
      }
      if (!current.outcome) {
        update(finish(current, { kind: 'lost' }, performance.now()))
      }
      busy.current = false
      // También si no se sabe cómo ha acabado: puede haber un documento nuevo.
      void queryClient.invalidateQueries({ queryKey: ['documents'] })
    },
    [queryClient],
  )

  const markSeen = useCallback(() => setUpload((current) => current && { ...current, seen: true }), [])

  const value = useMemo<UploadContextValue>(
    () => ({
      upload,
      send(file) {
        if (!busy.current) {
          busy.current = true
          void run(file, language)
        }
      },
      markSeen,
      reset() {
        if (!busy.current) {
          setUpload(null)
        }
      },
    }),
    [upload, run, language, markSeen],
  )
  return <UploadContext value={value}>{children}</UploadContext>
}

export function useUpload(): UploadContextValue {
  const value = useContext(UploadContext)
  if (!value) {
    throw new Error('useUpload fuera de UploadProvider')
  }
  return value
}
