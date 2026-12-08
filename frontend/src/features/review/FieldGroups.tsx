import { Plus } from 'lucide-react'
import { useI18n } from '@/i18n'
import type { EntryView, GroupView } from './documentView'
import { FieldItem, Findings } from './FieldItem'
import { targetId } from './targets'
import { useFormats } from './useFormats'

/** Los campos del documento, en una hoja por grupo. */
export function FieldGroups({ groups, currency }: { groups: GroupView[]; currency: string | null }) {
  return groups.map((group) => <FieldGroup key={group.id} group={group} currency={currency} />)
}

function FieldGroup({ group, currency }: { group: GroupView; currency: string | null }) {
  const { t } = useI18n()
  const { translateLabel } = useFormats()
  const label = translateLabel(group.label)
  return (
    <section aria-label={label} className="sheet @container">
      <div
        id={targetId(group.id)}
        tabIndex={-1}
        className="scroll-my-4 border-b px-4 py-2.5 -outline-offset-2 sm:px-5"
      >
        <h2 className="type-title">
          {label}
          {group.entries && <span className="font-[450] text-muted-foreground"> · {group.entries.length}</span>}
        </h2>
        <Findings findings={group.findings} />
      </div>
      {group.entries ? (
        group.entries.length > 0 ? (
          <ol>
            {group.entries.map((entry) => (
              <Entry key={entry.path} entry={entry} currency={currency} />
            ))}
          </ol>
        ) : (
          <p className="px-4 py-3 text-muted-foreground sm:px-5">{t('group.empty')}</p>
        )
      ) : (
        <div className="divide-y">
          {group.fields.map((field) => (
            <FieldItem key={field.path} field={field} currency={currency} />
          ))}
        </div>
      )}
    </section>
  )
}

/** Una línea o una entrada de IVA. La descripción ocupa todo el ancho y las cifras van en columnas, como en el papel. */
function Entry({ entry, currency }: { entry: EntryView; currency: string | null }) {
  const { t } = useI18n()
  const wide = entry.fields.filter(({ label }) => label === 'field.description')
  const narrow = entry.fields.filter(({ label }) => label !== 'field.description')
  return (
    <li className="not-first:border-t">
      <div
        id={targetId(entry.path)}
        tabIndex={-1}
        className="scroll-my-4 bg-muted/50 px-4 py-1.5 -outline-offset-2 sm:px-5"
      >
        <h3 className="type-label flex flex-wrap items-center gap-x-3">
          {t(entry.label, { number: String(entry.number) })}
          {entry.addedByHand && (
            <span className="inline-flex items-center gap-1 text-info">
              <Plus aria-hidden className="size-3.5" />
              {t('entry.added')}
            </span>
          )}
        </h3>
        <Findings findings={entry.findings} />
      </div>
      {wide.map((field) => (
        <FieldItem key={field.path} field={field} currency={currency} />
      ))}
      <div className="grid @md:grid-cols-3">
        {narrow.map((field) => (
          <FieldItem key={field.path} field={field} currency={currency} stacked />
        ))}
      </div>
    </li>
  )
}
