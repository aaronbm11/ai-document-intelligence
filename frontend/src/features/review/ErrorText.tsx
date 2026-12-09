import { cn } from 'cn'
import { CircleX } from 'lucide-react'
import type { ReactNode } from 'react'

/** Error de un control, debajo de él. El control lo señala con `aria-describedby`. */
export function ErrorText({ id, className, children }: { id?: string; className?: string; children: ReactNode }) {
  return (
    <p id={id} className={cn('text-sm font-[550] text-destructive', className)}>
      <CircleX aria-hidden className="mr-1 inline size-4 align-[-0.2em]" />
      {children}
    </p>
  )
}
