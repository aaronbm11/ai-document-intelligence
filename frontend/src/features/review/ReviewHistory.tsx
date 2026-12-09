import { cn } from 'cn'
import { ArrowRight, Ban, PencilLine, Stamp } from 'lucide-react'
import type { ExtractionType, ReviewAction } from '@/api/schemas'
import { useI18n } from '@/i18n'
import { formatInstant } from '@/lib/dates'
import { Disclosure } from './Disclosure'
import { formatOf } from './documentView'
import { useFormats } from './useFormats'

const actions = {
  CORRECTION: { icon: PencilLine, color: 'text-info' },
  APPROVAL: { icon: Stamp, color: 'text-ok' },
  REJECTION: { icon: Ban, color: 'text-destructive' },
}

/** Todas las acciones de la revisión, la más reciente primero. `type` es `null` si el documento no tiene datos. */
export function ReviewHistory({ history, type }: { history: ReviewAction[]; type: ExtractionType | null }) {
  const { t, language } = useI18n()
  return (
    <Disclosure title={t('history.title')}>
      {history.length === 0 ? (
        <p className="text-muted-foreground">{t('history.empty')}</p>
      ) : (
        <>
          <p className="text-sm text-muted-foreground">{t('history.nameNotice')}</p>
          <ol aria-label={t('history.title')} className="mt-2 divide-y">
            {history.toReversed().map((action) => {
              const { icon: Icon, color } = actions[action.type]
              return (
                <li key={action.version} className="py-3 last:pb-1">
                  <p className="flex flex-wrap items-baseline justify-between gap-x-4">
                    <span className="flex items-center gap-1.5 font-[600]">
                      <Icon aria-hidden className={cn('size-4 shrink-0', color)} />
                      {t(`history.${action.type}`)}{' '}
                      <span className="font-[450]">
                        · <bdi className="wrap-anywhere">{action.reviewer}</bdi>
                      </span>
                    </span>
                    <time dateTime={action.createdAt} className="text-sm text-muted-foreground tabular-nums">
                      {formatInstant(action.createdAt, language)}
                    </time>
                  </p>
                  {action.reason !== null && (
                    <p className="mt-1 wrap-anywhere whitespace-pre-line">
                      <span className="text-muted-foreground">{t('history.reason')}: </span>
                      <bdi>{action.reason}</bdi>
                    </p>
                  )}
                  {type && action.changes.length > 0 && (
                    <ul className="mt-1.5 flex flex-col gap-1.5 text-sm">
                      {action.changes.map((change, index) => (
                        <li key={index}>
                          <Change change={change} type={type} />
                        </li>
                      ))}
                    </ul>
                  )}
                </li>
              )
            })}
          </ol>
        </>
      )}
    </Disclosure>
  )
}

/** Un cambio. Los índices de sus rutas son los que había al hacerlo. */
function Change({ change, type }: { change: ReviewAction['changes'][number]; type: ExtractionType }) {
  const { t } = useI18n()
  const { formatPath, formatValue } = useFormats()
  const { op, path, previousValue, newValue, removedEntry } = change
  const name = formatPath(type, path) ?? path
  const show = (value: string | null, valuePath: string) =>
    value === null ? t('evidence.absent') : formatValue(value, formatOf(type, valuePath), null)

  if (op === 'ADD') {
    return <p className="font-[550]">{t(path === 'lines' ? 'history.added.line' : 'history.added.tax')}</p>
  }
  if (op === 'REMOVE') {
    const values = Object.entries(removedEntry ?? {}).filter(([, value]) => value !== null)
    return (
      <p className="wrap-anywhere">
        <span className="font-[550]">{t('history.removed', { entry: name })}</span>
        {values.map(([field, value]) => (
          <span key={field} className="text-muted-foreground">
            {' · '}
            <bdi className="tabular-nums line-through">{show(value, `${path}.${field}`)}</bdi>
          </span>
        ))}
      </p>
    )
  }
  return (
    <p className="wrap-anywhere tabular-nums">
      <span className="font-[550]">{name}: </span>
      {previousValue === newValue && newValue !== null ? (
        <>
          <bdi>{show(newValue, path)}</bdi> · {t('history.confirmed')}
        </>
      ) : (
        <>
          <span className="sr-only">{t('history.from')} </span>
          <bdi className="text-muted-foreground">{show(previousValue, path)}</bdi>
          <ArrowRight aria-hidden className="mx-1.5 inline size-3.5 align-[-0.15em] text-muted-foreground" />
          <span className="sr-only"> {t('history.to')} </span>
          <bdi>{show(newValue, path)}</bdi>
        </>
      )}
    </p>
  )
}
