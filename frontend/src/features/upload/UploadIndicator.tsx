import { cn } from 'cn'
import { Check, CircleAlert } from 'lucide-react'
import { Link, useLocation } from 'react-router'
import { useI18n } from '@/i18n'
import { useUpload } from './UploadContext'
import { useUploadText } from './useUploadText'

/** En la cabecera de las demás pantallas: el paso en curso o el final, con un enlace de vuelta. */
export function UploadIndicator() {
  const { t } = useI18n()
  const { upload } = useUpload()
  const { stepLabel } = useUploadText()
  const { pathname } = useLocation()
  if (!upload || upload.seen || pathname === '/') {
    return null
  }
  const { outcome, lines } = upload
  const last = lines.at(-1)
  const ready = outcome?.kind === 'document' || outcome?.kind === 'unreadable'
  const text = outcome
    ? t(ready ? 'processing.ready' : outcome.kind === 'lost' ? 'result.lost.title' : 'processing.notReady')
    : last
      ? stepLabel(last.step)
      : t('processing.sending')
  return (
    <Link
      to="/"
      className="mr-3 ml-auto flex h-11 min-w-0 items-center gap-2 rounded-md px-2 text-sm -outline-offset-2 hover:bg-muted sm:my-1.5 sm:mr-0"
    >
      {outcome ? (
        ready ? (
          <Check aria-hidden className="size-4 shrink-0 text-ok" />
        ) : (
          <CircleAlert aria-hidden className="size-4 shrink-0 text-destructive" />
        )
      ) : (
        <span aria-hidden className="tique-cursor shrink-0" />
      )}
      <span className={cn('truncate', outcome && 'font-[600]')}>{text}</span>
    </Link>
  )
}
