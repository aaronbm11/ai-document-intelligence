import { type FormEvent, useId } from 'react'
import type { FieldControl as Control } from '@/api/catalog'
import { Input } from '@/components/ui/input'
import { useI18n } from '@/i18n'
import { clear, type Edit, write } from './draft'
import { toInputText } from './input'
import { useCurrentReview } from './ReviewContext'

/** Control de un campo. Lo que se escribe va al borrador en cada pulsación; nada se envía hasta guardar. */
export function FieldControl({
  slot,
  control,
  name,
  value,
  unrecognised,
  edit,
  invalid,
  describedBy,
}: {
  slot: string
  control: Control
  name: string
  /** Valor actual del documento. */
  value: string | null
  /** El documento tiene algo, pero con un formato no reconocido. */
  unrecognised: boolean
  edit: Edit | undefined
  invalid: boolean
  describedBy: string | undefined
}) {
  const { language } = useI18n()
  const review = useCurrentReview()
  const shared = {
    'data-control': slot,
    'aria-label': name,
    'aria-invalid': invalid || undefined,
    'aria-describedby': describedBy,
  }
  if (control === 'affirmative') {
    const chosen = edit ? edit.kind === 'value' : unrecognised ? null : value !== null
    return <AffirmativeControl slot={slot} name={name} chosen={chosen} />
  }

  const text = edit ? editText(edit, control) : value === null ? '' : toInputText(control, value, language)

  function editText(current: Edit, kind: Control): string {
    switch (current.kind) {
      case 'value':
        // En otro idioma, un valor válido se escribe en su formato; un error conserva su texto.
        return current.language === language ? current.text : toInputText(kind, current.value, language)
      case 'error':
        return current.text
      default:
        return ''
    }
  }

  function change(next: { text: string; badInput?: boolean }) {
    review.edit((draft) => write(draft, slot, control, next, language), slot)
  }

  if (control === 'date') {
    /** Al escribir una fecha a medias, su valor sigue vacío y no hay evento de cambio: hay que mirarla también aquí. */
    const inspect = ({ currentTarget: { value: date, validity } }: FormEvent<HTMLInputElement>) => {
      const incomplete = edit?.kind === 'error' && edit.error.kind === 'incompleteDate'
      if (validity.badInput !== incomplete || date !== text) {
        change({ text: date, badInput: validity.badInput })
      }
    }
    return (
      <Input type="date" max="9999-12-31" value={text} onChange={inspect} onKeyUp={inspect} onBlur={inspect} {...shared} />
    )
  }
  return (
    <Input
      type="text"
      inputMode={control === 'decimal' ? 'decimal' : control === 'integer' ? 'numeric' : 'text'}
      autoComplete="off"
      autoCapitalize={control === 'currency' || control === 'taxId' ? 'characters' : undefined}
      spellCheck={control === 'text'}
      value={text}
      onChange={(event) => change({ text: event.target.value })}
      {...shared}
    />
  )
}

/** Firma de recepción: la API solo admite «sí» o ausente. `chosen` es `null` si ninguna de las dos describe lo que hay. */
function AffirmativeControl({ slot, name, chosen }: { slot: string; name: string; chosen: boolean | null }) {
  const { t, language } = useI18n()
  const review = useCurrentReview()
  const group = useId()
  const options = [
    {
      label: t('value.yes'),
      checked: chosen === true,
      // El foco va a la opción marcada o, si no hay, a la primera.
      focusable: chosen !== false,
      choose: () => review.edit((draft) => write(draft, slot, 'affirmative', { text: 'true' }, language), slot),
    },
    {
      label: t('edit.absent'),
      checked: chosen === false,
      focusable: chosen === false,
      choose: () => review.edit((draft) => clear(draft, slot), slot),
    },
  ]
  return (
    <div role="radiogroup" aria-label={name} className="flex flex-wrap gap-x-5">
      {options.map(({ label, checked, focusable, choose }) => (
        <label key={label} className="flex h-11 cursor-pointer items-center gap-2">
          <input
            type="radio"
            name={group}
            checked={checked}
            onChange={choose}
            data-control={focusable ? slot : undefined}
            className="size-5 accent-primary"
          />
          {label}
        </label>
      ))}
    </div>
  )
}
