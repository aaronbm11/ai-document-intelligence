import { useQuery } from '@tanstack/react-query'
import { getJson } from '@/api/client'
import { documentSchema } from '@/api/schemas'
import { useI18n } from '@/i18n'

/** Un documento. Los mensajes vienen en el idioma de la petición; al cambiarlo, se ve el anterior hasta tener el nuevo. */
export function useDocument(id: string) {
  const { language } = useI18n()
  return useQuery({
    queryKey: ['document', id, language],
    queryFn: ({ signal }) => getJson(`/api/documents/${encodeURIComponent(id)}`, documentSchema, { language, signal }),
    placeholderData: (previous, query) => (query?.queryKey[1] === id ? previous : undefined),
  })
}
