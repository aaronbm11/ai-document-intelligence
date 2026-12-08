import { Circle } from 'lucide-react'
import { useEffect, useState } from 'react'
import { useBlocker } from 'react-router'
import { Button } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import { singleClick } from '@/lib/singleClick'
import { ConfirmDialog } from './ConfirmDialog'
import { MAX_OPERATIONS } from './draft'
import { ErrorText } from './ErrorText'
import { useCurrentReview } from './ReviewContext'
import { SendingProblems } from './SendingProblems'

/** Barra fija con los cambios sin guardar. Solo existe si hay alguno. */
export function DraftBar() {
  const { t, tn } = useI18n()
  const { analysis, activity, save, discard } = useCurrentReview()
  const [discarding, setDiscarding] = useState(false)
  if (analysis.count === 0) {
    return null
  }
  const tooMany = analysis.operations.length > MAX_OPERATIONS
  const idle = activity.phase === 'idle'
  return (
    <section
      aria-label={t('draft.label')}
      data-slot="draft-bar"
      className="sheet z-10 flex flex-col gap-2 border-input px-4 py-3 max-lg:sticky max-lg:bottom-0 max-lg:-mx-4 max-lg:-mb-3 max-lg:rounded-none max-lg:border-x-0 max-lg:border-b-0 sm:px-5"
    >
      <SendingProblems />
      {tooMany && <ErrorText id="borrador-limite">{t('draft.tooMany')}</ErrorText>}
      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <p role="status" className="flex items-center gap-2 font-[600] text-info">
          <Circle aria-hidden className="size-2.5 fill-current" />
          {tn('draft.count', analysis.count)}
        </p>
        <div className="flex gap-3 max-sm:w-full max-sm:*:grow">
          <Button variant="outline" disabled={!idle} focusableWhenDisabled onClick={() => setDiscarding(true)}>
            {t('draft.discard')}
          </Button>
          <Button
            disabled={!idle || tooMany}
            focusableWhenDisabled
            aria-describedby={tooMany ? 'borrador-limite' : undefined}
            onClick={singleClick(save)}
          >
            {t(activity.phase === 'sending' ? 'draft.saving' : 'draft.save')}
          </Button>
        </div>
      </div>
      <ConfirmDialog
        open={discarding}
        title={t('draft.discardTitle')}
        detail={t('draft.discardDetail')}
        keep={t('draft.keep')}
        lose={t('draft.discardConfirm')}
        onKeep={() => setDiscarding(false)}
        onLose={() => {
          setDiscarding(false)
          discard()
        }}
      />
    </section>
  )
}

/** Con cambios sin guardar, pregunta antes de cambiar de pantalla, y el navegador, antes de recargar o cerrar. */
export function LeaveGuard() {
  const { t } = useI18n()
  const dirty = useCurrentReview().analysis.count > 0
  const blocker = useBlocker(
    ({ currentLocation, nextLocation }) => dirty && currentLocation.pathname !== nextLocation.pathname,
  )
  useEffect(() => {
    if (!dirty) {
      return undefined
    }
    const ask = (event: BeforeUnloadEvent) => event.preventDefault()
    window.addEventListener('beforeunload', ask)
    return () => window.removeEventListener('beforeunload', ask)
  }, [dirty])
  return (
    <ConfirmDialog
      open={blocker.state === 'blocked'}
      title={t('leave.title')}
      detail={t('leave.detail')}
      keep={t('leave.stay')}
      lose={t('leave.leave')}
      onKeep={() => blocker.reset?.()}
      onLose={() => blocker.proceed?.()}
    />
  )
}
