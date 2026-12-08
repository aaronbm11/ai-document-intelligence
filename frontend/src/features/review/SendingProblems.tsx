import { CircleHelp } from 'lucide-react'
import { useFailureText } from '@/components/ErrorNotice'
import { Button } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import { useCurrentReview } from './ReviewContext'

/** Junto a los botones: no se sabe si un envío se guardó, o ha fallado por algo que no es de ningún campo. */
export function SendingProblems() {
  const { t } = useI18n()
  const { activity, check } = useCurrentReview()
  const failureText = useFailureText()
  const failure = activity.failure && failureText(activity.failure)
  if (!failure && activity.check === null) {
    return null
  }
  return (
    <div role="alert" className="flex flex-col gap-2">
      {failure && (
        <p className="bg-destructive-surface px-3 py-2 text-destructive">
          <span className="font-[600]">{failure.title}</span>
          {'. '}
          {failure.detail}
        </p>
      )}
      {activity.check !== null && (
        <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 bg-warn-surface px-3 py-2 text-warn">
          <p className="min-w-0 grow basis-48">
            <CircleHelp aria-hidden className="mr-1.5 inline size-4 align-[-0.2em]" />
            <span className="font-[600]">{t(`check.${activity.check}`)}</span>{' '}
            {activity.check === 'unknown' && t('check.unknownDetail')}
          </p>
          <Button variant="outline" disabled={activity.phase !== 'idle'} focusableWhenDisabled onClick={check}>
            {t(activity.phase === 'checking' ? 'check.checking' : 'check.action')}
          </Button>
        </div>
      )}
    </div>
  )
}
