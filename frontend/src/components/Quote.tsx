import { cn } from 'cn'
import { useI18n } from '@/i18n'

const marks = { es: ['«', '»'], en: ['“', '”'] } as const

/** Texto literal del documento, entre comillas y aislado para que no altere lo de alrededor. */
export function Quote({ children, className }: { children: string; className?: string }) {
  const { language } = useI18n()
  const [open, close] = marks[language]
  return (
    <span className={cn('font-mono text-sm wrap-anywhere', className)}>
      {open}
      <bdi>{children}</bdi>
      {close}
    </span>
  )
}
