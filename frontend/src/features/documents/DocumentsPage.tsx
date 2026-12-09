import { cn } from 'cn'
import { ChevronLeft, ChevronRight } from 'lucide-react'
import { useEffect, useRef } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import type { ReviewStatus } from '@/api/catalog'
import type { DocumentList } from '@/api/schemas'
import { PageHeading } from '@/app/PageHeading'
import { ErrorNotice } from '@/components/ErrorNotice'
import { Notice } from '@/components/Notice'
import { Button, buttonVariants } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import { DocumentItems, DocumentItemsSkeleton } from './DocumentItems'
import { type ListParams, listPath, PAGE_SIZE, parseListParams } from './listParams'
import { useDocumentList } from './useDocumentList'

export function DocumentsPage() {
  const { t, tn } = useI18n()
  const [search] = useSearchParams()
  const params = parseListParams(search)
  const { data, error, isPending, isFetching, isPlaceholderData, refetch } = useDocumentList(params)

  return (
    <>
      <div className="flex flex-wrap items-baseline justify-between gap-x-6 gap-y-1">
        <PageHeading title={t('list.title')} />
        {data && <p className="text-muted-foreground tabular-nums">{tn('list.count', data.totalItems)}</p>}
      </div>
      <ReviewFilter current={params.reviewStatus} />
      <div className="flex flex-col gap-4">
        {error && <ErrorNotice error={error} retrying={isFetching} onRetry={() => void refetch()} />}
        {isPending && <DocumentItemsSkeleton />}
        {data && (
          <div aria-busy={isPlaceholderData} className="transition-opacity aria-busy:opacity-60">
            {data.items.length > 0 ? <DocumentItems items={data.items} /> : <EmptyList params={params} list={data} />}
          </div>
        )}
        {data && data.items.length > 0 && <Pagination params={params} totalItems={data.totalItems} />}
      </div>
    </>
  )
}

const filters: (ReviewStatus | null)[] = [null, 'PENDING', 'NOT_REQUIRED', 'APPROVED', 'REJECTED']

/** Pestañas de archivador sobre la hoja de la lista. Son enlaces: el filtro está en la URL. */
function ReviewFilter({ current }: { current: ReviewStatus | null }) {
  const { t } = useI18n()
  return (
    <nav
      aria-label={t('list.filter.label')}
      className="relative -mx-4 mt-6 -mb-px overflow-x-auto px-4 [scrollbar-width:none] sm:mx-0 sm:px-0"
    >
      <ul className="flex w-max gap-1">
        {filters.map((status) => (
          <li key={status ?? 'all'}>
            <FilterTab to={listPath({ reviewStatus: status, page: 1 })} current={status === current}>
              {t(status ? `list.filter.${status}` : 'list.filter.all')}
            </FilterTab>
          </li>
        ))}
      </ul>
    </nav>
  )
}

function FilterTab({ to, current, children }: { to: string; current: boolean; children: string }) {
  const link = useRef<HTMLAnchorElement>(null)

  // En un teléfono no caben todas: la actual tiene que verse.
  useEffect(() => {
    const nav = link.current?.closest('nav')
    if (current && link.current && nav) {
      nav.scrollLeft = link.current.offsetLeft - (nav.clientWidth - link.current.offsetWidth) / 2
    }
  }, [current])

  return (
    <Link
      ref={link}
      to={to}
      aria-current={current ? 'page' : undefined}
      className={cn(
        'flex h-11 items-center rounded-t-md border border-b-0 px-2.5 text-sm -outline-offset-2 sm:px-4 sm:text-base',
        current
          ? 'bg-card font-[600]'
          : 'border-transparent text-muted-foreground hover:bg-muted hover:text-foreground',
      )}
    >
      {children}
    </Link>
  )
}

function EmptyList({ params, list }: { params: ListParams; list: DocumentList }) {
  const { t } = useI18n()
  const { kind, to } =
    list.totalItems > 0
      ? { kind: 'emptyPage' as const, to: listPath({ ...params, page: 1 }) }
      : params.reviewStatus
        ? { kind: 'emptyFilter' as const, to: '/documents' }
        : { kind: 'empty' as const, to: '/' }
  return (
    <Notice
      title={t(`list.${kind}.title`)}
      detail={t(`list.${kind}.detail`)}
      action={
        <Link to={to} className={buttonVariants()}>
          {t(`list.${kind}.link`)}
        </Link>
      }
    />
  )
}

function Pagination({ params, totalItems }: { params: ListParams; totalItems: number }) {
  const { t } = useI18n()
  const navigate = useNavigate()
  const { page } = params
  const total = Math.ceil(totalItems / PAGE_SIZE)

  function step(delta: 1 | -1) {
    const target = page + delta
    return {
      variant: 'outline',
      disabled: target < 1 || target > total,
      focusableWhenDisabled: true,
      onClick: () => void navigate(listPath({ ...params, page: target })),
    } as const
  }

  return (
    <nav aria-label={t('list.pagination.label')} className="flex items-center justify-between gap-4 sm:justify-end">
      <Button {...step(-1)}>
        <ChevronLeft aria-hidden />
        {t('list.pagination.previous')}
      </Button>
      <p aria-live="polite" className="tabular-nums">
        {t('list.pagination.position', { page: String(page), total: String(total) })}
      </p>
      <Button {...step(1)}>
        {t('list.pagination.next')}
        <ChevronRight aria-hidden />
      </Button>
    </nav>
  )
}
