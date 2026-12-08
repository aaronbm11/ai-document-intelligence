import { cn } from 'cn'
import { Ban, Check, Clock, FileX, type LucideIcon, Minus, Stamp, TriangleAlert } from 'lucide-react'
import type { DocumentStatus, ReviewStatus } from '@/api/catalog'
import { useI18n } from '@/i18n'

const statuses: Record<DocumentStatus, { icon: LucideIcon; color: string }> = {
  VALID: { icon: Check, color: 'text-ok' },
  NEEDS_REVIEW: { icon: TriangleAlert, color: 'text-warn' },
  UNSUPPORTED: { icon: FileX, color: 'text-muted-foreground' },
}

const reviewStatuses: Record<ReviewStatus, { icon: LucideIcon; color: string }> = {
  NOT_REQUIRED: { icon: Minus, color: 'bg-muted text-muted-foreground' },
  PENDING: { icon: Clock, color: 'bg-warn-surface text-warn' },
  APPROVED: { icon: Stamp, color: 'bg-ok-surface text-ok' },
  REJECTED: { icon: Ban, color: 'bg-destructive-surface text-destructive' },
}

/** Resultado del procesado: icono y texto. */
export function StatusLabel({ status }: { status: DocumentStatus }) {
  const { t } = useI18n()
  const { icon: Icon, color } = statuses[status]
  return (
    <span className={cn('inline-flex items-center gap-1.5 whitespace-nowrap', color)}>
      <Icon aria-hidden className="size-4 shrink-0" />
      {t(`status.${status}`)}
    </span>
  )
}

/** Estado de la revisión: icono y texto sobre fondo, como un sello, para que sea lo primero que se ve de una fila. */
export function ReviewStatusLabel({ status }: { status: ReviewStatus }) {
  const { t } = useI18n()
  const { icon: Icon, color } = reviewStatuses[status]
  return (
    <span
      className={cn(
        '-my-0.5 inline-flex items-center gap-1.5 rounded-sm px-2 py-0.5 font-[550] whitespace-nowrap',
        color,
      )}
    >
      <Icon aria-hidden className="size-4 shrink-0" />
      {t(`reviewStatus.${status}`)}
    </span>
  )
}
