import type { Step } from '@/api/schemas'
import { useI18n } from '@/i18n'
import { type Outcome, type Upload } from './uploadState'

/** Textos del procesado, iguales en el tique, en la cabecera y en los anuncios. */
export function useUploadText() {
  const { t } = useI18n()

  function stepLabel(step: Step): string {
    return step.step === 'OCR'
      ? t('step.OCR', { page: String(step.page), total: String(step.pageCount) })
      : t(`step.${step.step}`)
  }

  /** Lo que se sabe de un paso además de su nombre: el tipo detectado y el modelo. */
  function stepDetails(step: Step): { type: string | null; model: string | null } {
    switch (step.step) {
      case 'CLASSIFICATION':
        return { type: null, model: step.model ?? t('processing.unknownModel') }
      case 'EXTRACTION':
        return { type: t(`documentType.${step.documentType}`), model: step.model ?? t('processing.unknownModel') }
      default:
        return { type: null, model: null }
    }
  }

  /** Título y explicación de un final. */
  function outcomeText(outcome: Outcome): { title: string; detail: string | null } {
    switch (outcome.kind) {
      case 'document': {
        const { document } = outcome.saved
        return document.outcome === 'EXTRACTED'
          ? { title: t(`documentType.${document.documentType ?? 'none'}`), detail: null }
          : { title: t(`outcome.${document.outcome}.title`), detail: document.classification?.reason ?? null }
      }
      case 'unreadable':
        return { title: t('processing.ready'), detail: t('result.unreadable') }
      case 'failed': {
        const { failure } = outcome
        return failure.kind === 'problem'
          ? { title: failure.problem.title, detail: failure.problem.detail }
          : {
              title: t(`error.${failure.kind}.title`),
              detail: failure.kind === 'unreachable' ? t('error.unreachable.detail') : null,
            }
      }
      case 'lost':
        return { title: t('result.lost.title'), detail: t('result.lost.detail') }
    }
  }

  /** Cómo va la subida, en una frase: el paso en curso o el final. */
  function announcement({ lines, outcome }: Upload): string {
    if (outcome) {
      const { title, detail } = outcomeText(outcome)
      const saved = outcome.kind === 'document' ? outcome.saved : null
      return [
        saved && !saved.created ? t('result.duplicate') : null,
        title,
        saved?.document.outcome === 'EXTRACTED' ? t(`status.${saved.document.status}`) : detail,
      ]
        .filter(Boolean)
        .map((part) => part?.replace(/\.$/, ''))
        .join('. ')
    }
    const last = lines.at(-1)
    if (!last) {
      return t('processing.sending')
    }
    const { type, model } = stepDetails(last.step)
    return [stepLabel(last.step), type, model].filter(Boolean).join(', ')
  }

  return { stepLabel, stepDetails, outcomeText, announcement }
}
