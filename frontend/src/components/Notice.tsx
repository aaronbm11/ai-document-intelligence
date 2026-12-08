import type { ReactNode } from 'react'

/** Hoja con un mensaje en lugar de datos: un vacío, un error o una página que no existe. */
export function Notice({
  icon,
  title,
  detail,
  action,
  role,
}: {
  icon?: ReactNode
  title?: string
  detail: string
  action: ReactNode
  role?: 'alert'
}) {
  return (
    <div role={role} className="sheet flex gap-3 px-5 py-8 sm:px-8 sm:py-10">
      {icon && <span className="shrink-0 [&_svg]:size-5">{icon}</span>}
      <div className="max-w-prose">
        {title && <p className="type-title text-lg">{title}</p>}
        <p className="mt-1.5 mb-5 text-muted-foreground first:mt-0">{detail}</p>
        {action}
      </div>
    </div>
  )
}
