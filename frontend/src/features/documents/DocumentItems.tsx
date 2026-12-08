import { cn } from 'cn'
import type { ReactNode } from 'react'
import { Link, useLocation } from 'react-router'
import type { DocumentListItem } from '@/api/schemas'
import { ReviewStatusLabel, StatusLabel } from '@/components/StatusLabel'
import { Skeleton } from '@/components/ui/skeleton'
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from '@/components/ui/table'
import { useI18n } from '@/i18n'
import { formatInstant, formatInstantParts } from '@/lib/dates'
import { useMediaQuery, WIDE_SCREEN } from '@/lib/useMediaQuery'

/** Los documentos de una página: una tabla o, en pantallas estrechas, una ficha por documento. */
export function DocumentItems({ items }: { items: DocumentListItem[] }) {
  return useMediaQuery(WIDE_SCREEN) ? <DocumentTable items={items} /> : <DocumentCards items={items} />
}

function DocumentTable({ items }: { items: DocumentListItem[] }) {
  const { tn, language } = useI18n()
  return (
    <TableSheet>
      {items.map((item) => {
        const created = formatInstantParts(item.createdAt, language)
        return (
          <TableRow key={item.id}>
            <TableCell>
              <FileName item={item} className="line-clamp-2" />
              <p className="text-sm text-muted-foreground">{tn('pages', item.pageCount)}</p>
            </TableCell>
            <TableCell>
              <TypeName item={item} />
            </TableCell>
            <TableCell>
              <StatusLabel status={item.status} />
            </TableCell>
            <TableCell>
              <ReviewStatusLabel status={item.reviewStatus} />
            </TableCell>
            <TableCell>
              <Models item={item} />
            </TableCell>
            <TableCell className="tabular-nums">
              <time dateTime={item.createdAt}>
                {created.day} <span className="block text-sm text-muted-foreground">{created.time}</span>
              </time>
            </TableCell>
          </TableRow>
        )
      })}
    </TableSheet>
  )
}

/** Hoja con la cabecera de la tabla. Los anchos son fijos para que no salte al cambiar de página. */
function TableSheet({ children }: { children: ReactNode }) {
  const { t } = useI18n()
  return (
    <div className="sheet">
      <Table aria-label={t('list.title')} className="table-fixed">
        <TableHeader>
          <TableRow>
            <TableHead className="pl-5">{t('list.column.file')}</TableHead>
            <TableHead className="w-30">{t('list.column.type')}</TableHead>
            <TableHead className="w-45">{t('list.column.status')}</TableHead>
            <TableHead className="w-48">{t('list.column.review')}</TableHead>
            <TableHead className="w-44">{t('list.column.models')}</TableHead>
            <TableHead className="w-33 pr-5">{t('list.column.date')}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody className="[&_td:first-child]:pl-5 [&_td:last-child]:pr-5">{children}</TableBody>
      </Table>
    </div>
  )
}

function DocumentCards({ items }: { items: DocumentListItem[] }) {
  const { t, tn, language } = useI18n()
  return (
    <ul aria-label={t('list.title')} className="flex flex-col gap-3">
      {items.map((item) => (
        <li key={item.id} className="sheet flex flex-col gap-3 p-4">
          <div>
            <FileName item={item} />
            <p className="text-sm text-muted-foreground">
              <TypeName item={item} /> · {tn('pages', item.pageCount)}
            </p>
          </div>
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            <ReviewStatusLabel status={item.reviewStatus} />
            <StatusLabel status={item.status} />
          </div>
          <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 border-t pt-3 text-sm">
            <Models item={item} />
            <time dateTime={item.createdAt} className="text-muted-foreground tabular-nums">
              {formatInstant(item.createdAt, language)}
            </time>
          </div>
        </li>
      ))}
    </ul>
  )
}

/**
 * Nombre del fichero y enlace al detalle, que recuerda de qué filtro y página se viene. El nombre viene de fuera: va como
 * texto y en `bdi`, para que no altere lo de alrededor.
 */
function FileName({ item, className }: { item: DocumentListItem; className?: string }) {
  const { t } = useI18n()
  const { pathname, search } = useLocation()
  return (
    <Link
      to={`/documents/${encodeURIComponent(item.id)}`}
      state={{ from: pathname + search }}
      className="block w-fit max-w-full rounded-sm text-primary underline decoration-transparent underline-offset-3 hover:decoration-current"
    >
      {item.fileName ? (
        <bdi className={cn('font-[600] wrap-anywhere', className ?? 'block')} title={item.fileName}>
          {item.fileName}
        </bdi>
      ) : (
        t('document.noName')
      )}
    </Link>
  )
}

function TypeName({ item }: { item: DocumentListItem }) {
  const { t } = useI18n()
  return (
    <span className={cn(!item.documentType && 'text-muted-foreground')}>
      {t(`documentType.${item.documentType ?? 'none'}`)}
    </span>
  )
}

function Models({ item }: { item: DocumentListItem }) {
  const { t } = useI18n()
  const { calls } = item.llm
  return calls.length === 0 ? (
    <span className="text-muted-foreground">{t('list.noAi')}</span>
  ) : (
    <ul className="font-mono text-sm">
      {calls.map(({ stage, model }) => (
        <li key={stage} className="wrap-anywhere">
          <bdi>{model}</bdi>
        </li>
      ))}
    </ul>
  )
}

const skeletonRows = ['w-3/4', 'w-1/2', 'w-2/3', 'w-5/6', 'w-1/2', 'w-3/5']

/** Silueta de la lista, con la forma de la tabla o de las fichas. */
export function DocumentItemsSkeleton() {
  const { t } = useI18n()
  const wide = useMediaQuery(WIDE_SCREEN)
  return (
    <div role="status">
      <span className="sr-only">{t('list.loading')}</span>
      <div aria-hidden>
        {wide ? (
          <TableSheet>
            {skeletonRows.map((width, row) => (
              <TableRow key={row}>
                <TableCell className="flex flex-col gap-2 py-3.5">
                  <Skeleton className={cn('h-4', width)} />
                  <Skeleton className="h-3 w-12" />
                </TableCell>
                {['w-1/2', 'w-3/4', 'w-3/5', 'w-4/5', 'w-3/4'].map((cell, column) => (
                  <TableCell key={column}>
                    <Skeleton className={cn('mt-0.5 h-4', cell)} />
                  </TableCell>
                ))}
              </TableRow>
            ))}
          </TableSheet>
        ) : (
          <div className="flex flex-col gap-3">
            {skeletonRows.slice(0, 4).map((width, row) => (
              <div key={row} className="sheet flex flex-col gap-3 p-4">
                <Skeleton className={cn('h-4', width)} />
                <Skeleton className="h-3 w-24" />
                <Skeleton className="h-5 w-3/4" />
                <Skeleton className="mt-3 h-3 w-full" />
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  )
}
