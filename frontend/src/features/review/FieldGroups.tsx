import { cn } from 'cn'
import { Circle, Plus, Trash2, Undo2 } from 'lucide-react'
import { flushSync } from 'react-dom'
import { Button } from '@/components/ui/button'
import { useI18n } from '@/i18n'
import { type EntryView, type FieldView, type GroupView, newEntryFields } from './documentView'
import { addEntry, listOf, removeEntry, undoRemove } from './draft'
import { ErrorText } from './ErrorText'
import { FieldItem, Findings } from './FieldItem'
import { useCurrentReview } from './ReviewContext'
import { targetId } from './targets'
import { useFormats } from './useFormats'

/** Los campos del documento, en una hoja por grupo. */
export function FieldGroups({ groups, currency }: { groups: GroupView[]; currency: string | null }) {
  return groups.map((group) => <FieldGroup key={group.id} group={group} currency={currency} />)
}

function FieldGroup({ group, currency }: { group: GroupView; currency: string | null }) {
  const { t } = useI18n()
  const { translateLabel } = useFormats()
  const { draft, editable } = useCurrentReview()
  const label = translateLabel(group.label)
  const keys = draft.entries[group.id] ?? []
  const added = group.entries ? draft.added.filter((key) => listOf(key) === group.id) : []
  return (
    <section aria-label={label} className="sheet @container">
      <div
        id={targetId(group.id)}
        tabIndex={-1}
        className="scroll-my-4 border-b px-4 py-2.5 -outline-offset-2 sm:px-5"
      >
        <div className="flex items-center justify-between gap-3">
          <h2 className="type-title">
            {label}
            {group.entries && <span className="font-[450] text-muted-foreground"> · {group.entries.length}</span>}
          </h2>
          {group.entries && editable && <AddButton list={group.id} />}
        </div>
        <Findings findings={group.findings} />
      </div>
      {group.entries ? (
        <>
          {group.entries.length + added.length > 0 ? (
            <ol>
              {group.entries.map((entry, index) => (
                <Entry key={keys[index] ?? entry.path} entryKey={keys[index] ?? ''} entry={entry} currency={currency} />
              ))}
              {added.map((key, index) => (
                <NewEntry key={key} entryKey={key} number={index + 1} currency={currency} />
              ))}
            </ol>
          ) : (
            <p className="px-4 py-3 text-muted-foreground sm:px-5">{t('group.empty')}</p>
          )}
        </>
      ) : (
        <div className="divide-y">
          {group.fields.map((field) => (
            <FieldItem key={field.path} field={field} slot={field.path} name={translateLabel(field.label)} currency={currency} />
          ))}
        </div>
      )}
    </section>
  )
}

function AddButton({ list }: { list: string }) {
  const { t } = useI18n()
  const { edit } = useCurrentReview()
  return (
    <Button
      variant="ghost"
      data-add={list}
      className="-my-2.5 -mr-3 px-3"
      onClick={(event) => {
        const section = event.currentTarget.closest('section')
        flushSync(() => edit((draft) => addEntry(draft, list)))
        const entry = [...(section?.querySelectorAll('[data-slot=new-entry]') ?? [])].at(-1)
        const control = entry?.querySelector<HTMLElement>('[data-control]')
        control?.focus({ preventScroll: true })
        entry?.scrollIntoView({ block: 'nearest' })
      }}
    >
      <Plus aria-hidden />
      {t(list === 'lines' ? 'entry.addLine' : 'entry.addTax')}
    </Button>
  )
}

/** Una línea o una entrada de IVA del documento. Si se va a borrar, queda resumida y tachada. */
function Entry({ entry, entryKey, currency }: { entry: EntryView; entryKey: string; currency: string | null }) {
  const { t } = useI18n()
  const { formatValue } = useFormats()
  const { draft, edit, editable, activity } = useCurrentReview()
  const name = t(entry.label, { number: String(entry.number) })
  const removed = draft.removed.includes(entryKey)

  function toggle(button: HTMLElement) {
    const item = button.closest('li')
    flushSync(() => edit((current) => (removed ? undoRemove : removeEntry)(current, entryKey), entryKey))
    item?.querySelector<HTMLElement>('[data-action=toggle-entry]')?.focus()
  }

  return (
    <li
      data-removed={removed || undefined}
      className={cn(
        'relative not-first:border-t',
        removed &&
          'before:absolute before:inset-y-0 before:left-0 before:z-1 before:border-l-4 before:border-dashed before:border-info',
      )}
    >
      <div
        id={targetId(entry.path)}
        data-entry={entryKey}
        tabIndex={-1}
        className="scroll-my-4 bg-muted/50 px-4 py-1.5 -outline-offset-2 sm:px-5"
      >
        <div className="flex items-center justify-between gap-3">
          <h3 className="type-label flex flex-wrap items-center gap-x-3">
            <span className={cn(removed && 'line-through')}>{name}</span>
            {entry.addedByHand && (
              <span className="inline-flex items-center gap-1 text-info">
                <Plus aria-hidden className="size-3.5" />
                {t('entry.added')}
              </span>
            )}
            {removed && (
              <span className="inline-flex items-center gap-1.5 text-info">
                <Circle aria-hidden className="size-2.5 fill-current" />
                {t('entry.removed')}
              </span>
            )}
          </h3>
          {editable &&
            (removed ? (
              <Button
                variant="ghost"
                data-action="toggle-entry"
                aria-label={t('entry.undoRemove', { entry: name })}
                className="-my-1.5 -mr-3 px-3 text-sm"
                onClick={(event) => toggle(event.currentTarget)}
              >
                <Undo2 aria-hidden />
                {t('edit.undo')}
              </Button>
            ) : (
              <RemoveButton name={name} onClick={toggle} />
            ))}
        </div>
        {!removed && <Findings findings={entry.findings} />}
        {activity.fieldErrors[entryKey] !== undefined && <ErrorText>{activity.fieldErrors[entryKey]}</ErrorText>}
      </div>
      {removed ? (
        <p className="px-4 py-2.5 wrap-anywhere text-muted-foreground tabular-nums line-through sm:px-5">
          {entry.fields
            .flatMap(({ value, rawValue, format }) =>
              value === null ? (rawValue ?? []) : formatValue(value, format, currency),
            )
            .join(' · ')}
        </p>
      ) : (
        <EntryFields fields={entry.fields} entryKey={entryKey} entryName={name} currency={currency} />
      )}
    </li>
  )
}

/** Una entrada que se creará al guardar, con todos sus controles abiertos. */
function NewEntry({ entryKey, number, currency }: { entryKey: string; number: number; currency: string | null }) {
  const { t } = useI18n()
  const { document, edit, focus, activity } = useCurrentReview()
  const list = listOf(entryKey)
  const name = t(list === 'lines' ? 'entry.newLine' : 'entry.newTax', { number: String(number) })
  return (
    <li
      data-slot="new-entry"
      className="relative not-first:border-t before:absolute before:inset-y-0 before:left-0 before:border-l-4 before:border-dashed before:border-info"
    >
      <div
        data-entry={entryKey}
        tabIndex={-1}
        className="flex items-center justify-between gap-3 bg-muted/50 px-4 py-1.5 -outline-offset-2 sm:px-5"
      >
        <h3 className="type-label flex flex-wrap items-center gap-x-3">
          {name}
          <span className="inline-flex items-center gap-1.5 text-info">
            <Circle aria-hidden className="size-2.5 fill-current" />
            {t('evidence.unsaved')}
          </span>
        </h3>
        <RemoveButton
          name={name}
          onClick={() => {
            edit((draft) => removeEntry(draft, entryKey), entryKey)
            focus(`[data-add=${list}]`)
          }}
        />
      </div>
      {activity.fieldErrors[entryKey] !== undefined && (
        <ErrorText className="px-4 pt-2 sm:px-5">{activity.fieldErrors[entryKey]}</ErrorText>
      )}
      <EntryFields
        fields={newEntryFields(document.review.extraction?.type ?? 'INVOICE', list)}
        entryKey={entryKey}
        entryName={name}
        currency={currency}
        isNew
      />
    </li>
  )
}

function RemoveButton({ name, onClick }: { name: string; onClick: (button: HTMLElement) => void }) {
  const { t } = useI18n()
  const label = t('entry.remove', { entry: name })
  return (
    <Button
      variant="ghost"
      size="icon"
      data-action="toggle-entry"
      aria-label={label}
      title={label}
      className="-my-1.5 -mr-3 text-muted-foreground hover:text-foreground"
      onClick={(event) => onClick(event.currentTarget)}
    >
      <Trash2 aria-hidden />
    </Button>
  )
}

/** La descripción ocupa todo el ancho y las cifras van en columnas, como en el papel. */
function EntryFields({
  fields,
  entryKey,
  entryName,
  currency,
  isNew = false,
}: {
  fields: FieldView[]
  entryKey: string
  entryName: string
  currency: string | null
  isNew?: boolean
}) {
  const { translateLabel } = useFormats()
  const item = (field: FieldView, stacked: boolean) => {
    const leaf = field.path.slice(field.path.lastIndexOf('.') + 1)
    return (
      <FieldItem
        key={leaf}
        field={field}
        slot={`${entryKey}.${leaf}`}
        name={`${entryName} · ${translateLabel(field.label)}`}
        currency={currency}
        stacked={stacked}
        isNew={isNew}
      />
    )
  }
  return (
    <>
      {fields.filter(({ label }) => label === 'field.description').map((field) => item(field, false))}
      <div className="grid @md:grid-cols-3">
        {fields.filter(({ label }) => label !== 'field.description').map((field) => item(field, true))}
      </div>
    </>
  )
}
