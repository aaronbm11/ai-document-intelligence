import { cn } from 'cn'
import { type ReactNode, useEffect } from 'react'
import { useI18n } from '@/i18n'

/**
 * Encabezado principal de una pantalla, que también da título a la página. Al cambiar de ruta, `Layout` lleva el foco
 * aquí, así que cada pantalla tiene que pintarlo desde el primer momento, también mientras carga.
 */
export function PageHeading({ title, className, children }: { title: string; className?: string; children?: ReactNode }) {
  const { t } = useI18n()
  const name = t('app.name')

  useEffect(() => {
    document.title = `${title} · ${name}`
  }, [title, name])

  return (
    <h1 tabIndex={-1} className={cn('type-title rounded-sm text-xl sm:text-2xl', className)}>
      {children ?? title}
    </h1>
  )
}
