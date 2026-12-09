import { cn } from 'cn'
import type { ComponentProps } from 'react'

/** Silueta de un contenido que está cargando, con un brillo lento. */
export function Skeleton({ className, ...props }: ComponentProps<'div'>) {
  return <div data-slot="skeleton" className={cn('animate-pulse rounded-sm bg-muted', className)} {...props} />
}
