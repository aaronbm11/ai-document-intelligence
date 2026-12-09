import { CircleCheck, Lock, Users, X } from 'lucide-react'
import type { ReactNode } from 'react'
import { Button } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import { formatOf } from './documentView'
import { parsePath } from './history'
import { useCurrentReview } from './ReviewContext'
import type { Aside } from './reviewState'
import { useFormats } from './useFormats'

/** Lo que ha pasado con el documento mientras la persona lo revisaba, y lo que escribió y ya no tiene sitio. */
export function ReviewNotices() {
  const { t } = useI18n()
  const { notices, aside, dismissNotices } = useCurrentReview()
  if (!Object.values(notices).some(Boolean) && aside.length === 0) {
    return null
  }
  return (
    <section
      aria-label={t('notice.label')}
      data-slot="review-notices"
      tabIndex={-1}
      className="flex max-h-[45dvh] shrink-0 scroll-my-4 items-start gap-3 overflow-y-auto rounded-sm border border-info bg-info-surface py-2 pr-1 pl-4 -outline-offset-2"
    >
      <div role="alert" className="flex min-w-0 grow flex-col gap-2 py-2">
        {notices.conflict && <Message icon={<Users aria-hidden />}>{t('notice.conflict')}</Message>}
        {notices.changed && <Message icon={<Users aria-hidden />}>{t('notice.changed')}</Message>}
        {notices.earlierSaved && <Message icon={<CircleCheck aria-hidden />}>{t('notice.earlierSaved')}</Message>}
        {notices.closed && (
          <>
            <Message icon={<Lock aria-hidden />}>{t('notice.closed')}</Message>
            {aside.length > 0 && <p>{t('notice.closedDetail')}</p>}
          </>
        )}
        {aside.length > 0 && (
          <div>
            {!notices.closed && <h2 className="font-[600]">{t('notice.aside')}</h2>}
            <ul className="mt-1 flex flex-col gap-1.5">
              {aside.map((item, index) => (
                <li key={index} className="wrap-anywhere">
                  <AsideItem item={item} />
                </li>
              ))}
            </ul>
          </div>
        )}
      </div>
      <Button
        variant="ghost"
        size="icon"
        aria-label={t('notice.dismiss')}
        title={t('notice.dismiss')}
        onClick={dismissNotices}
      >
        <X aria-hidden />
      </Button>
    </section>
  )
}

function Message({ icon, children }: { icon: ReactNode; children: string }) {
  return (
    <p className="flex items-start gap-2 font-[600] text-info [&_svg]:mt-0.5 [&_svg]:size-4 [&_svg]:shrink-0">
      {icon}
      {children}
    </p>
  )
}

/** Un cambio apartado, con el texto seleccionable para copiarlo. */
function AsideItem({ item }: { item: Aside }) {
  const { t } = useI18n()
  const { formatPath, formatValue, translateLabel } = useFormats()
  const { document } = useCurrentReview()
  const type = document.review.extraction?.type ?? 'INVOICE'
  if (item.kind === 'reason') {
    return (
      <>
        {t('review.reason')}: <bdi className="font-[600]">{item.text}</bdi>
      </>
    )
  }
  const isLine = parsePath(item.path.replace('[]', ''))?.root === 'lines'
  const newEntry = t(isLine ? 'notice.newLine' : 'notice.newTax')
  if (item.kind !== 'edit') {
    return item.kind === 'added' ? newEntry : t('history.removed', { entry: formatPath(type, item.path) ?? item.path })
  }
  const { edit, path, gone } = item
  // Una entrada nueva no tiene puesto: su nombre sale del de cualquiera.
  const name = path.includes('[]')
    ? `${newEntry} · ${formatPath(type, path.replace('[]', '[0]'))?.split(' · ').at(-1) ?? ''}`
    : (formatPath(type, path) ?? path)
  const value =
    edit.kind === 'value'
      ? formatValue(edit.value, formatOf(type, path), null)
      : edit.kind === 'error'
        ? edit.text
        : edit.kind === 'clear'
          ? t('edit.clear')
          : translateLabel('evidence.absent')
  return (
    <>
      {name}: <bdi className="font-[600] tabular-nums">{value}</bdi>
      {gone && <span className="text-muted-foreground"> · {t(isLine ? 'notice.goneLine' : 'notice.goneTax')}</span>}
    </>
  )
}
