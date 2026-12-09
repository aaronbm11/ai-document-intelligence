import { Button as ButtonPrimitive } from '@base-ui/react/button'
import { cva, type VariantProps } from 'class-variance-authority'
import { cn } from 'cn'

/** También da aspecto de botón a un enlace: `<Link className={buttonVariants()}>`. */
export const buttonVariants = cva(
  "inline-flex shrink-0 cursor-pointer items-center justify-center gap-2 rounded-md border text-base font-[550] whitespace-nowrap transition-colors select-none disabled:cursor-default aria-disabled:cursor-default [&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*='size-'])]:size-4",
  {
    variants: {
      variant: {
        default:
          'border-primary bg-primary text-primary-foreground not-disabled:not-aria-disabled:hover:bg-[color-mix(in_oklab,var(--primary),var(--foreground)_18%)]',
        outline:
          'border-input bg-card text-foreground not-disabled:not-aria-disabled:hover:bg-muted aria-expanded:bg-muted disabled:border-border disabled:text-muted-foreground aria-disabled:border-border aria-disabled:text-muted-foreground',
        // Lo destructivo nunca va relleno: así no se confunde con la acción, que tiene una claridad parecida.
        destructive:
          'border-destructive bg-card text-destructive not-disabled:not-aria-disabled:hover:bg-destructive-surface disabled:border-border disabled:text-muted-foreground aria-disabled:border-border aria-disabled:text-muted-foreground',
        ghost:
          'border-transparent text-foreground not-disabled:not-aria-disabled:hover:bg-muted aria-expanded:bg-muted',
      },
      size: {
        default: 'h-11 px-4',
        icon: 'size-11',
      },
    },
    defaultVariants: { variant: 'default', size: 'default' },
  },
)

export function Button({
  className,
  variant,
  size,
  ...props
}: Omit<ButtonPrimitive.Props, 'className'> & VariantProps<typeof buttonVariants> & { className?: string }) {
  return <ButtonPrimitive data-slot="button" className={cn(buttonVariants({ variant, size }), className)} {...props} />
}
