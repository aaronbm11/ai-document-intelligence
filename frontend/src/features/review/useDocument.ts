import { queryOptions, useQuery } from '@tanstack/react-query'
import { getJson } from '@/api/client'
import { documentSchema } from '@/api/schemas'
import { type Language, useI18n } from '@/i18n'

export const documentPath = (id: string) => `/api/documents/${encodeURIComponent(id)}`

export const documentQuery = (id: string, language: Language) =>
  queryOptions({
    queryKey: ['document', id, language],
    queryFn: ({ signal }) => getJson(documentPath(id), documentSchema, { language, signal }),
  })

/** Un documento. Los mensajes vienen en el idioma de la petición; al cambiarlo, se ve el anterior hasta tener el nuevo. */
export function useDocument(id: string) {
  const { language } = useI18n()
  return useQuery({
    ...documentQuery(id, language),
    placeholderData: (previous, query) => (query?.queryKey[1] === id ? previous : undefined),
  })
}
