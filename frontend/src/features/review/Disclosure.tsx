import { ChevronRight } from 'lucide-react'
import type { ReactNode } from 'react'

/** Hoja que se abre al pulsar su título: lo que se consulta de vez en cuando. */
export function Disclosure({ title, children }: { title: string; children: ReactNode }) {
  return (
    <details className="group sheet">
      <summary className="type-title flex min-h-11 cursor-pointer list-none items-center gap-2 px-4 py-2.5 -outline-offset-2 hover:bg-muted sm:px-5 [&::-webkit-details-marker]:hidden">
        <ChevronRight aria-hidden className="size-4 shrink-0 transition-transform group-open:rotate-90" />
        {title}
      </summary>
      <div className="border-t px-4 py-3 sm:px-5">{children}</div>
    </details>
  )
}
