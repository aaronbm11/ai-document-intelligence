import { Link } from 'react-router'
import { Notice } from '@/components/Notice'
import { buttonVariants } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import { PageHeading } from './PageHeading'

export function NotFoundPage() {
  const { t } = useI18n()
  return (
    <div className="flex flex-col gap-6">
      <PageHeading title={t('notFound.title')} />
      <Notice
        detail={t('notFound.detail')}
        action={
          <Link to="/documents" className={buttonVariants()}>
            {t('notFound.link')}
          </Link>
        }
      />
    </div>
  )
}
