import { AlertDialog as AlertDialogPrimitive } from '@base-ui/react/alert-dialog'
import { cn } from 'cn'

export function AlertDialog(props: AlertDialogPrimitive.Root.Props) {
  return <AlertDialogPrimitive.Root data-slot="alert-dialog" {...props} />
}

/** Hoja centrada sobre la mesa. Pulsar fuera no la cierra; `Escape`, sí. */
export function AlertDialogContent({
  className,
  ...props
}: Omit<AlertDialogPrimitive.Popup.Props, 'className'> & { className?: string }) {
  return (
    <AlertDialogPrimitive.Portal>
      <AlertDialogPrimitive.Backdrop className="fixed inset-0 z-40 bg-[#0c1413]/60 transition-opacity duration-150 data-ending-style:opacity-0 data-starting-style:opacity-0" />
      <AlertDialogPrimitive.Popup
        data-slot="alert-dialog-content"
        className={cn(
          'fixed inset-x-4 top-1/2 z-50 mx-auto flex max-h-[calc(100dvh-2rem)] max-w-lg -translate-y-1/2 flex-col gap-4 overflow-y-auto rounded-sm border border-input bg-popover p-5 text-popover-foreground transition-opacity duration-150 data-ending-style:opacity-0 data-starting-style:opacity-0 sm:p-6',
          className,
        )}
        {...props}
      />
    </AlertDialogPrimitive.Portal>
  )
}

export function AlertDialogTitle({
  className,
  ...props
}: Omit<AlertDialogPrimitive.Title.Props, 'className'> & { className?: string }) {
  return <AlertDialogPrimitive.Title className={cn('type-title text-lg', className)} {...props} />
}

export function AlertDialogDescription(props: AlertDialogPrimitive.Description.Props) {
  return <AlertDialogPrimitive.Description {...props} />
}

/** Botones al final: en el teléfono, a partes iguales. */
export function AlertDialogActions({ className, ...props }: React.ComponentProps<'div'>) {
  return <div className={cn('flex flex-wrap justify-end gap-3 max-sm:*:grow', className)} {...props} />
}
