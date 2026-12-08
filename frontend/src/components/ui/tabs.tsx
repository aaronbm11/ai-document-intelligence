import { Tabs as TabsPrimitive } from '@base-ui/react/tabs'
import { cn } from 'cn'

export function Tabs({ className, ...props }: Omit<TabsPrimitive.Root.Props, 'className'> & { className?: string }) {
  return <TabsPrimitive.Root data-slot="tabs" className={cn('flex flex-col', className)} {...props} />
}

export function TabsList({ className, ...props }: Omit<TabsPrimitive.List.Props, 'className'> & { className?: string }) {
  return <TabsPrimitive.List data-slot="tabs-list" className={cn('flex gap-1', className)} {...props} />
}

/** Pestaña de archivador, como los filtros de la lista. */
export function TabsTrigger({ className, ...props }: Omit<TabsPrimitive.Tab.Props, 'className'> & { className?: string }) {
  return (
    <TabsPrimitive.Tab
      data-slot="tabs-trigger"
      className={cn(
        'flex h-11 grow cursor-pointer items-center justify-center gap-2 rounded-t-md border border-b-0 border-transparent px-4 text-muted-foreground -outline-offset-2 hover:text-foreground data-active:border-border data-active:bg-card data-active:font-[600] data-active:text-foreground',
        className,
      )}
      {...props}
    />
  )
}

export function TabsContent(props: TabsPrimitive.Panel.Props) {
  return <TabsPrimitive.Panel data-slot="tabs-content" {...props} />
}
