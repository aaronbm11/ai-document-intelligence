import { Ban, Check, Info, Stamp } from 'lucide-react'
import { useId } from 'react'
import { Button } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import { ReviewerFields } from './ReviewerFields'
import { useCurrentReview } from './ReviewContext'
import { isClosed } from './reviewState'
import { SendingProblems } from './SendingProblems'

/** «Tu revisión»: quién revisa y cómo termina. Un documento cerrado no la tiene. */
export function ReviewPanel() {
  const { t } = useI18n()
  const { document, editable, analysis, activity, dialog, openDialog } = useCurrentReview()
  const id = useId()
  if (isClosed(document)) {
    return null
  }
  const dirty = analysis.count > 0
  const blocked = dirty || activity.phase !== 'idle'
  const button = { disabled: blocked, focusableWhenDisabled: true, 'aria-describedby': dirty ? id : undefined }
  return (
    <section
      aria-label={t('review.title')}
      data-slot="review-panel"
      tabIndex={-1}
      className="sheet scroll-my-4 -outline-offset-2"
    >
      <h2 className="type-title border-b px-4 py-3 sm:px-5">{t('review.title')}</h2>
      <div className="flex flex-col gap-3 px-4 py-4 sm:px-5">
        <p role="status" className="font-[550] text-ok empty:hidden">
          {activity.saved && (
            <>
              <Check aria-hidden className="mr-1.5 inline size-4 align-[-0.2em]" />
              {t('draft.saved')}
            </>
          )}
        </p>
        {!editable && <p className="text-muted-foreground">{t('review.onlyReject')}</p>}
        <ReviewerFields />
        {!dirty && !dialog && <SendingProblems />}
        {dirty && (
          <p id={id} className="bg-info-surface px-3 py-2 text-info">
            <Info aria-hidden className="mr-1.5 inline size-4 align-[-0.2em]" />
            {t('review.pendingDraft')}
          </p>
        )}
        <div className="flex flex-wrap justify-between gap-3 max-sm:*:grow">
          <Button variant="destructive" {...button} onClick={() => openDialog('REJECTION')}>
            <Ban aria-hidden />
            {t('review.reject')}
          </Button>
          {editable && (
            <Button {...button} className="aria-disabled:border-border aria-disabled:bg-muted aria-disabled:text-muted-foreground" onClick={() => openDialog('APPROVAL')}>
              <Stamp aria-hidden />
              {t('review.approve')}
            </Button>
          )}
        </div>
      </div>
    </section>
  )
}
