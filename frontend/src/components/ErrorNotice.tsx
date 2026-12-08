import { CircleAlert } from 'lucide-react'
import { ApiError } from '@/api/client'
import { useI18n } from '@/i18n'
import { Notice } from './Notice'
import { Button } from './ui/button'

/** Fallo al leer de la API: los textos de la API si los hay y, si no, los propios. Siempre se puede reintentar. */
export function ErrorNotice({ error, retrying, onRetry }: { error: Error; retrying: boolean; onRetry: () => void }) {
  const { t } = useI18n()
  const failure = error instanceof ApiError ? error.failure : { kind: 'unexpected' as const }
  const { title, detail } =
    failure.kind === 'problem'
      ? failure.problem
      : { title: t(`error.${failure.kind}.title`), detail: t(`error.${failure.kind}.detail`) }

  return (
    <Notice
      role="alert"
      icon={<CircleAlert aria-hidden className="text-destructive" />}
      title={title}
      detail={detail}
      action={
        <Button disabled={retrying} focusableWhenDisabled onClick={onRetry}>
          {t(retrying ? 'error.retrying' : 'error.retry')}
        </Button>
      }
    />
  )
}
