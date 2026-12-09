import type { ReactNode } from 'react'
import type { ReviewDocument } from '@/api/schemas'
import { type MessageKey, useI18n } from '@/i18n'
import { formatSeconds } from '@/lib/measures'
import { formatCost, formatDecimal } from '@/lib/numbers'
import { Disclosure } from './Disclosure'

const literal = (text: string) => <bdi className="font-mono wrap-anywhere">{text}</bdi>

/** Cada llamada al LLM en una columna, para que quepa al lado del PDF y en un teléfono. */
export function LlmData({ llm }: { llm: ReviewDocument['llm'] }) {
  const { t, language } = useI18n()
  const { calls } = llm
  const tokens = (count: number) => formatDecimal(String(count), language)
  const cost = (value: string | null) => (value === null ? t('llm.unknownCost') : formatCost(value, language))

  const rows: { label: MessageKey & `llm.${string}`; values: ReactNode[]; total: ReactNode }[] = [
    { label: 'llm.provider', values: calls.map(({ provider }) => literal(provider)), total: null },
    { label: 'llm.model', values: calls.map(({ model }) => literal(model)), total: null },
    { label: 'llm.prompt', values: calls.map(({ promptVersion }) => literal(promptVersion)), total: null },
    {
      label: 'llm.inputTokens',
      values: calls.map(({ inputTokens }) => tokens(inputTokens)),
      total: tokens(llm.totalInputTokens),
    },
    {
      label: 'llm.outputTokens',
      values: calls.map(({ outputTokens }) => tokens(outputTokens)),
      total: tokens(llm.totalOutputTokens),
    },
    {
      label: 'llm.latency',
      values: calls.map(({ latencyMillis }) => formatSeconds(latencyMillis, language)),
      total: formatSeconds(llm.totalLatencyMillis, language),
    },
    {
      label: 'llm.cost',
      values: calls.map(({ estimatedCostUsd }) => cost(estimatedCostUsd)),
      total: cost(llm.totalEstimatedCostUsd),
    },
  ]

  return (
    <Disclosure title={t('llm.title')}>
      {calls.length === 0 ? (
        <p className="text-muted-foreground">{t('llm.unused')}</p>
      ) : (
        <table aria-label={t('llm.title')} className="w-full table-fixed text-left text-sm tabular-nums">
          <thead>
            <tr className="type-label border-b text-muted-foreground [&>th]:py-2 [&>th]:pr-2 [&>th]:font-[550]">
              <th scope="col">{t('llm.call')}</th>
              {calls.map(({ stage }, index) => (
                <th key={index} scope="col">
                  {t(`llm.${stage}`)}
                </th>
              ))}
              <th scope="col">{t('llm.total')}</th>
            </tr>
          </thead>
          <tbody className="divide-y">
            {rows.map(({ label, values, total }) => (
              <tr key={label} className="align-top [&>*]:py-2 [&>*]:pr-2">
                <th scope="row" className="type-label text-muted-foreground">
                  {(t as (key: string) => string)(label)}
                </th>
                {values.map((value, index) => (
                  <td key={index}>{value}</td>
                ))}
                <td className="font-[550]">{total}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Disclosure>
  )
}
