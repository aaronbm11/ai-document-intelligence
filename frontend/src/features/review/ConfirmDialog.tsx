import {
  AlertDialog,
  AlertDialogActions,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import { Button } from '@/components/ui/button'

/** Pregunta antes de perder lo escrito. Lo primero, y lo que hace `Escape`, es conservarlo. */
export function ConfirmDialog({
  open,
  title,
  detail,
  keep,
  lose,
  onKeep,
  onLose,
}: {
  open: boolean
  title: string
  detail: string
  keep: string
  lose: string
  onKeep: () => void
  onLose: () => void
}) {
  return (
    <AlertDialog open={open} onOpenChange={(next) => !next && onKeep()}>
      <AlertDialogContent>
        <AlertDialogTitle>{title}</AlertDialogTitle>
        <AlertDialogDescription>{detail}</AlertDialogDescription>
        <AlertDialogActions>
          <Button onClick={onKeep}>{keep}</Button>
          <Button variant="outline" onClick={onLose}>
            {lose}
          </Button>
        </AlertDialogActions>
      </AlertDialogContent>
    </AlertDialog>
  )
}
