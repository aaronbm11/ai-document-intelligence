import { cn } from 'cn'
import { CircleX, TriangleAlert } from 'lucide-react'
import type { ReactNode } from 'react'
import type { Finding } from '@/api/schemas'
import { useI18n } from '@/i18n'
import { formatFindingMessage } from '@/lib/findings'

const severities = {
  ERROR: { icon: CircleX, color: 'text-destructive' },
  WARNING: { icon: TriangleAlert, color: 'text-warn' },
}

/** Un hallazgo con su gravedad, en icono y texto. `name` es el campo al que se refiere, si no está a su lado. */
export function FindingMessage({ finding, name }: { finding: Finding; name?: ReactNode }) {
  const { t, language } = useI18n()
  const { icon: Icon, color } = severities[finding.severity]
  return (
    <span className="block min-w-0 text-left text-sm wrap-anywhere">
      <span className={cn('mr-1.5 font-[600] whitespace-nowrap', color)}>
        <Icon aria-hidden className="mr-1 inline size-4 align-[-0.2em]" />
        {t(`issues.severity.${finding.severity}`)}
      </span>
      {name}
      <bdi>{formatFindingMessage(finding.code, finding.message, language)}</bdi>
    </span>
  )
}
