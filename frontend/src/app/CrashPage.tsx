import { Notice } from '@/components/Notice'
import { Button } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import { PageHeading } from './PageHeading'

/** Fallo de la propia web al pintar. Sustituye a la pantalla de React Router, que enseña la traza. */
export function CrashPage() {
  const { t } = useI18n()
  return (
    <main className="mx-auto flex max-w-6xl flex-col gap-6 px-4 py-10 sm:px-6">
      <PageHeading title={t('app.crash.title')} />
      <Notice
        role="alert"
        detail={t('app.crash.detail')}
        action={<Button onClick={() => window.location.reload()}>{t('app.crash.reload')}</Button>}
      />
    </main>
  )
}
