import { cn } from 'cn'
import { Ban, Stamp } from 'lucide-react'
import type { ReviewDocument } from '@/api/schemas'
import { useI18n } from '@/i18n'
import { formatInstant } from '@/lib/dates'

/** Quién cerró la revisión, cuándo y por qué. */
export function ClosedReview({ document: { review } }: { document: ReviewDocument }) {
  const { t, language } = useI18n()
  const { status } = review
  const closing = review.history.findLast(({ type }) => type !== 'CORRECTION')
  if (!closing || (status !== 'APPROVED' && status !== 'REJECTED')) {
    return null
  }
  const approved = status === 'APPROVED'
  const Icon = approved ? Stamp : Ban
  const title = t(`review.closedBy.${status}`, { reviewer: `⁨${closing.reviewer}⁩` })
  return (
    <section
      aria-label={t(`reviewStatus.${status}`)}
      data-slot="review-closed"
      tabIndex={-1}
      className="sheet px-4 py-4 -outline-offset-2 sm:px-5"
    >
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <h2 className={cn('type-title flex items-center gap-2 text-lg wrap-anywhere', approved ? 'text-ok' : 'text-destructive')}>
          <Icon aria-hidden className="size-5 shrink-0" />
          {title}
        </h2>
        <time dateTime={closing.createdAt} className="text-sm text-muted-foreground tabular-nums">
          {formatInstant(closing.createdAt, language)}
        </time>
      </div>
      {closing.reason !== null && (
        <p className="mt-2 wrap-anywhere">
          <span className="text-muted-foreground">{t('history.reason')}: </span>
          <bdi>{closing.reason}</bdi>
        </p>
      )}
    </section>
  )
}
