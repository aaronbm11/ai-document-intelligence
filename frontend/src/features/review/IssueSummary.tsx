import { ArrowDown, Check, TriangleAlert } from 'lucide-react'
import type { ExtractionType, ReviewDocument } from '@/api/schemas'
import { useI18n } from '@/i18n'
import type { PlacedFinding } from './documentView'
import { FindingMessage } from './FindingMessage'
import { targetId } from './targets'
import { useFormats } from './useFormats'

/** Lleva a un campo, una entrada o un grupo, y le da el foco. */
function goTo(path: string) {
  const target = document.getElementById(targetId(path))
  target?.focus({ preventScroll: true })
  target?.scrollIntoView({ block: 'center' })
}

/** Todos los hallazgos, los errores primero. Cada uno lleva a su sitio, si se reconoce. */
export function IssueSummary({ type, findings }: { type: ExtractionType; findings: PlacedFinding[] }) {
  const { t, tn } = useI18n()
  const { formatPath } = useFormats()
  const sorted = findings.toSorted((a, b) => Number(b.finding.severity === 'ERROR') - Number(a.finding.severity === 'ERROR'))

  return (
    <section aria-label={t('issues.label')} className="sheet">
      <h2 className="type-title flex items-center gap-2 px-4 py-3 sm:px-5">
        {findings.length === 0 && <Check aria-hidden className="size-4 text-ok" />}
        {findings.length === 0 ? t('issues.none') : tn('issues.count', findings.length)}
      </h2>
      {sorted.length > 0 && (
        <ul className="border-t">
          {sorted.map(({ finding, target }, index) => {
            const path = formatPath(type, finding.path)
            const message = (
              <FindingMessage finding={finding} name={path && <span className="font-[600]">{path}: </span>} />
            )
            return (
              <li key={index} className="not-first:border-t">
                {target === null ? (
                  <div className="px-4 py-3 sm:px-5">{message}</div>
                ) : (
                  <button
                    type="button"
                    onClick={() => goTo(target)}
                    className="flex min-h-11 w-full cursor-pointer items-center justify-between gap-3 px-4 py-3 -outline-offset-2 hover:bg-muted sm:px-5"
                  >
                    {message}
                    <ArrowDown aria-hidden className="size-4 shrink-0 text-muted-foreground" />
                  </button>
                )}
              </li>
            )
          })}
        </ul>
      )}
    </section>
  )
}

/** Avisos del procesado del PDF: no son de ningún campo, pero explican por qué puede faltar algo. */
export function ProcessingWarnings({ warnings }: { warnings: ReviewDocument['processing']['warnings'] }) {
  const { t } = useI18n()
  return warnings.length === 0 ? null : (
    <section aria-label={t('issues.processing')} className="sheet px-4 py-3 sm:px-5">
      <h2 className="type-label text-muted-foreground">{t('issues.processing')}</h2>
      <ul className="mt-1.5 flex flex-col gap-1">
        {warnings.map(({ message }, index) => (
          <li key={index} className="flex items-start gap-1.5 text-sm">
            <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0 text-warn" />
            <bdi>{message}</bdi>
          </li>
        ))}
      </ul>
    </section>
  )
}
