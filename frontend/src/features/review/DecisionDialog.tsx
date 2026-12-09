import { Ban, Stamp, TriangleAlert } from 'lucide-react'
import { useId } from 'react'
import {
  AlertDialog,
  AlertDialogActions,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogTitle,
} from '@/components/ui/alert-dialog'
import { Button } from '@/components/ui/button'
import { Textarea } from '@/components/ui/input'
import { useI18n } from '@/i18n'
import { singleClick } from '@/lib/singleClick'
import { ErrorText } from './ErrorText'
import { FindingMessage } from './FindingMessage'
import { ReviewerFields } from './ReviewerFields'
import { useCurrentReview } from './ReviewContext'
import type { DecisionType } from './reviewState'
import { SendingProblems } from './SendingProblems'
import { useFormats } from './useFormats'
import { useInputText } from './useInputText'
import { isReasonRequired, MAX_REASON_LENGTH, selectors } from './useReview'

/** Confirmación de aprobar o rechazar. Al cerrarse porque el documento ha cambiado, el foco va a lo que lo explica. */
export function DecisionDialog() {
  const { dialog, closeDialog } = useCurrentReview()
  return (
    <AlertDialog open={dialog !== null} onOpenChange={(open) => !open && closeDialog()}>
      <AlertDialogContent
        finalFocus={() => {
          const explanation = document.querySelector<HTMLElement>(`${selectors.notices}, ${selectors.closed}`)
          // Aquí y no devolviéndolo: el diálogo enfocaría su primer botón.
          explanation?.focus()
          return explanation === null
        }}
      >
        {dialog && <Decision type={dialog.type} />}
      </AlertDialogContent>
    </AlertDialog>
  )
}

function Decision({ type }: { type: DecisionType }) {
  const { t } = useI18n()
  const { formatPath } = useFormats()
  const { textErrorText } = useInputText()
  const { document, reasons, setReason, activity, closeDialog, decide } = useCurrentReview()
  const id = useId()
  const { validation, extraction } = document.review
  const findings = type === 'APPROVAL' ? (validation?.findings ?? []) : []
  const required = isReasonRequired(document, type)
  const error = activity.reasonError
  const sending = activity.phase === 'sending'
  return (
    <>
      <AlertDialogTitle>{t(type === 'APPROVAL' ? 'review.approveTitle' : 'review.rejectTitle')}</AlertDialogTitle>
      <AlertDialogDescription className="-mt-2 flex items-center gap-1.5 font-[550] text-warn">
        <TriangleAlert aria-hidden className="size-4 shrink-0" />
        {t('review.final')}
      </AlertDialogDescription>
      {findings.length > 0 && extraction && (
        <div>
          <h3 className="type-label text-muted-foreground">{t('review.remaining')}</h3>
          <ul className="mt-1.5 flex flex-col gap-1.5">
            {findings.map((finding, index) => {
              const path = formatPath(extraction.type, finding.path)
              return (
                <li key={index}>
                  <FindingMessage finding={finding} name={path && <span className="font-[600]">{path}: </span>} />
                </li>
              )
            })}
          </ul>
        </div>
      )}
      <div>
        <label htmlFor={id} className="type-label text-muted-foreground">
          {t(required ? 'review.reason' : 'review.reasonOptional')}
        </label>
        <Textarea
          id={id}
          data-control="reason"
          rows={2}
          value={reasons[type]}
          aria-required={required}
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? `${id}-error` : undefined}
          // La API no admite saltos de línea en el motivo.
          onChange={(event) => setReason(type, event.target.value.replace(/[\r\n]+/g, ' '))}
          className="mt-1"
        />
        {error && (
          <ErrorText id={`${id}-error`} className="mt-1.5">
            {textErrorText(error, 'review.reasonRequired', MAX_REASON_LENGTH)}
          </ErrorText>
        )}
      </div>
      <ReviewerFields />
      <SendingProblems />
      <AlertDialogActions>
        <Button variant="outline" disabled={sending} focusableWhenDisabled onClick={closeDialog}>
          {t('review.cancel')}
        </Button>
        <Button
          variant={type === 'APPROVAL' ? 'default' : 'destructive'}
          disabled={activity.phase !== 'idle'}
          focusableWhenDisabled
          onClick={singleClick(decide)}
        >
          {type === 'APPROVAL' ? <Stamp aria-hidden /> : <Ban aria-hidden />}
          {t(sending ? 'review.sending' : type === 'APPROVAL' ? 'review.approve' : 'review.reject')}
        </Button>
      </AlertDialogActions>
    </>
  )
}
