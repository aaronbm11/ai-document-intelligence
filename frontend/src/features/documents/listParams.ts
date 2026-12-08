import { enums, type ReviewStatus } from '@/api/catalog'

/** Filtro y página de la lista. La página va de 1 a `MAX_PAGE`, como en la URL; la API empieza en 0. */
export interface ListParams {
  reviewStatus: ReviewStatus | null
  page: number
}

export const PAGE_SIZE = 20
/** La API admite `page` hasta 100000. */
const MAX_PAGE = 100_001

/** Lee el filtro y la página de la URL. Un valor que no vale es «todos» o la primera página. */
export function parseListParams(search: URLSearchParams): ListParams {
  const reviewStatus = enums.ReviewStatus.find((status) => status === search.get('reviewStatus')) ?? null
  const text = search.get('page') ?? ''
  const page = /^[1-9]\d{0,5}$/.test(text) ? Number(text) : 1
  return { reviewStatus, page: page <= MAX_PAGE ? page : 1 }
}

/** Ruta de la lista con ese filtro y esa página, sin los valores por defecto. */
export function listPath({ reviewStatus, page }: ListParams): string {
  const search = new URLSearchParams()
  if (reviewStatus) {
    search.set('reviewStatus', reviewStatus)
  }
  if (page > 1) {
    search.set('page', String(page))
  }
  return search.size > 0 ? `/documents?${search}` : '/documents'
}

/** Petición a la API de esa página. */
export function listRequest({ reviewStatus, page }: ListParams): string {
  const search = new URLSearchParams(reviewStatus ? { reviewStatus } : {})
  search.set('page', String(page - 1))
  search.set('size', String(PAGE_SIZE))
  return `/api/documents?${search}`
}
