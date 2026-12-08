import { useId } from 'react'
import { Input } from '@/components/ui/input'
import { useI18n } from '@/i18n'
import { ErrorText } from './ErrorText'
import { useCurrentReview } from './ReviewContext'
import { useReviewer } from './ReviewerContext'
import { useInputText } from './useInputText'
import { MAX_REVIEWER_LENGTH } from './useReview'

/** Nombre de quien revisa. Es el mismo dato en «Tu revisión» y en los diálogos. */
export function ReviewerFields() {
  const { t } = useI18n()
  const { name, setName, remembered, setRemembered } = useReviewer()
  const { activity, forgetReviewerError } = useCurrentReview()
  const { textErrorText } = useInputText()
  const id = useId()
  const error = activity.reviewerError
  return (
    <div>
      <label htmlFor={id} className="type-label text-muted-foreground">
        {t('review.name')}
      </label>
      <Input
        id={id}
        data-control="reviewer"
        autoComplete="name"
        value={name}
        aria-invalid={error ? true : undefined}
        aria-describedby={error ? `${id}-error ${id}-nota` : `${id}-nota`}
        onChange={(event) => {
          setName(event.target.value)
          forgetReviewerError()
        }}
        className="mt-1"
      />
      {error && (
        <ErrorText id={`${id}-error`} className="mt-1.5">
          {textErrorText(error, 'review.nameRequired', MAX_REVIEWER_LENGTH)}
        </ErrorText>
      )}
      <p id={`${id}-nota`} className="mt-1.5 text-sm text-muted-foreground">
        {t('history.nameNotice')}
      </p>
      <label className="flex min-h-11 cursor-pointer items-center gap-2.5">
        <input
          type="checkbox"
          checked={remembered}
          onChange={(event) => setRemembered(event.target.checked)}
          className="size-5 shrink-0 accent-primary"
        />
        {t('review.remember')}
      </label>
    </div>
  )
}
