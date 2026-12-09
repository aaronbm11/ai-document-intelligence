import { cn } from 'cn'
import type { ComponentProps } from 'react'

/** Aspecto de un control de escritura. Con 16 px en pantallas estrechas, que si no algunos teléfonos amplían la página. */
const control =
  'w-full min-w-0 rounded-md border border-input bg-card px-3 text-foreground aria-invalid:border-2 aria-invalid:border-destructive max-sm:text-[1rem]'

export function Input({ className, ...props }: ComponentProps<'input'>) {
  return <input data-slot="input" className={cn(control, 'h-11', className)} {...props} />
}

export function Textarea({ className, ...props }: ComponentProps<'textarea'>) {
  return <textarea data-slot="textarea" className={cn(control, 'min-h-20 resize-y py-2.5', className)} {...props} />
}
