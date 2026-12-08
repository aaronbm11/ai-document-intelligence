import { useI18n } from '@/i18n'
import type { Edit } from './draft'
import { type InputError, MAX_TEXT_LENGTH, toInputText } from './input'
import type { TextError } from './useReview'

/** Textos de los errores de lo que escribe una persona, en el idioma actual. */
export function useInputText() {
  const { t, language } = useI18n()
  const number = (value: string) => toInputText('decimal', value, language)

  /** `typedIn` es el idioma en el que se escribió: un número ambiguo lo sigue siendo al cambiarlo. */
  function errorText(error: InputError, typedIn = language): string {
    switch (error.kind) {
      case 'ambiguous':
        return t(typedIn === language ? 'input.ambiguous' : 'input.ambiguousAgain', {
          whole: number(error.whole),
          decimal: number(error.decimal),
        })
      case 'number':
        return t('input.number', { example: number('1234.50') })
      case 'tooLong':
        return t('input.tooLong', { max: String(MAX_TEXT_LENGTH) })
      default:
        return t(`input.${error.kind}`)
    }
  }

  function editErrorText(edit: Edit | undefined, error: InputError): string {
    return errorText(error, edit?.kind === 'error' ? edit.language : language)
  }

  /** Error del nombre o del motivo: propio o el mensaje de la API. */
  function textErrorText(
    error: TextError | { message: string },
    required: 'review.nameRequired' | 'review.reasonRequired',
    max: number,
  ): string {
    if (typeof error === 'object') {
      return error.message
    }
    switch (error) {
      case 'required':
        return t(required)
      case 'tooLong':
        return t('input.tooLong', { max: String(max) })
      case 'characters':
        return t('input.characters')
    }
  }

  return { editErrorText, textErrorText }
}
