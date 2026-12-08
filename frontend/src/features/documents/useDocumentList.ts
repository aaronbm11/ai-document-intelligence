import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { getJson } from '@/api/client'
import { documentListSchema } from '@/api/schemas'
import { useI18n } from '@/i18n'
import { type ListParams, listRequest } from './listParams'

/** Una página de la lista. Mientras llega otra se conserva la anterior, y al volver a la ventana se pide de nuevo. */
export function useDocumentList(params: ListParams) {
  const { language } = useI18n()
  const path = listRequest(params)
  return useQuery({
    queryKey: ['documents', language, path],
    queryFn: ({ signal }) => getJson(path, documentListSchema, { language, signal }),
    placeholderData: keepPreviousData,
    refetchOnWindowFocus: true,
    refetchOnReconnect: true,
  })
}
